package com.wantok.savings

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.wantok.savings.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.UUID

const val SYNC_UUID = "8f3c6d1a-5b7e-4c2a-9d41-7a6f2b3e9c10"

/** Builds and merges full snapshots. Records are matched by uid, deletes win. */
class SyncEngine(private val dao: SavingsDao) {

    suspend fun snapshot(): JSONObject {
        val g = dao.groupOnce()
        val ms = dao.membersOnce()
        val ts = dao.txnsAll()
        val tu = dao.turnsOnce()
        val uidOf = ms.associate { it.id to it.uid }
        val root = JSONObject()
        if (g != null) {
            root.put(
                "group",
                JSONObject().put("uid", g.uid).put("name", g.name).put("currency", g.currency)
                    .put("amount", g.amount).put("frequency", g.frequency).put("startDate", g.startDate)
            )
        }
        val ma = JSONArray()
        ms.forEach { ma.put(JSONObject().put("uid", it.uid).put("name", it.name).put("phone", it.phone).put("role", it.role)) }
        root.put("members", ma)
        val ta = JSONArray()
        ts.forEach { t ->
            ta.put(
                JSONObject().put("uid", t.uid)
                    .put("memberUid", t.memberId?.let { uidOf[it] } ?: JSONObject.NULL)
                    .put("type", t.type).put("amount", t.amount).put("date", t.date).put("note", t.note)
                    .put("interestRate", t.interestRate).put("dueDate", t.dueDate ?: JSONObject.NULL)
                    .put("deleted", t.deleted).put("createdAt", t.createdAt)
            )
        }
        root.put("txns", ta)
        val ra = JSONArray()
        tu.forEach { x -> uidOf[x.memberId]?.let { u -> ra.put(JSONObject().put("memberUid", u).put("position", x.position)) } }
        root.put("turns", ra)
        return root
    }

    /** Returns the number of new or changed records. Throws if the data is from a different group. */
    suspend fun merge(j: JSONObject): Int {
        var changed = 0
        val local = dao.groupOnce()
        val rg = j.optJSONObject("group")
        if (local == null) {
            if (rg == null) return 0
            dao.saveGroup(
                Grp(
                    name = rg.getString("name"), currency = "PGK", amount = rg.getDouble("amount"),
                    frequency = rg.getString("frequency"), startDate = rg.getLong("startDate"), uid = rg.getString("uid")
                )
            )
        } else if (rg != null && rg.getString("uid") != local.uid) {
            throw IllegalStateException("This phone belongs to a different group")
        }

        val idByUid = dao.membersOnce().associate { it.uid to it.id }.toMutableMap()
        val ma = j.optJSONArray("members") ?: JSONArray()
        for (i in 0 until ma.length()) {
            val m = ma.getJSONObject(i)
            val u = m.getString("uid")
            if (u !in idByUid) {
                val id = dao.addMember(Member(name = m.getString("name"), phone = m.optString("phone"), role = m.optString("role", "member"), uid = u))
                idByUid[u] = id
                changed++
            }
        }

        val have = dao.txnsAll().associateBy { it.uid }
        val ta = j.optJSONArray("txns") ?: JSONArray()
        for (i in 0 until ta.length()) {
            val t = ta.getJSONObject(i)
            val u = t.getString("uid")
            val del = t.optBoolean("deleted", false)
            val ex = have[u]
            if (ex == null) {
                val mu = if (t.isNull("memberUid")) null else t.getString("memberUid")
                dao.addTxn(
                    Txn(
                        memberId = mu?.let { idByUid[it] }, type = t.getString("type"), amount = t.getDouble("amount"),
                        date = t.getLong("date"), note = t.optString("note"), interestRate = t.optDouble("interestRate", 0.0),
                        dueDate = if (t.isNull("dueDate")) null else t.getLong("dueDate"), deleted = del,
                        createdAt = t.optLong("createdAt", System.currentTimeMillis()), uid = u
                    )
                )
                changed++
            } else if (del && !ex.deleted) {
                dao.softDeleteUid(u)
                changed++
            }
        }

        val ra = j.optJSONArray("turns")
        if (ra != null && ra.length() > 0) {
            val list = ArrayList<Turn>()
            for (i in 0 until ra.length()) {
                val x = ra.getJSONObject(i)
                idByUid[x.getString("memberUid")]?.let { list.add(Turn(it, x.getInt("position"))) }
            }
            dao.clearTurns()
            dao.addTurns(list)
        }
        if (changed > 0) dao.addAudit(Audit(txnId = 0, action = "SYNC", detail = "$changed updates received"))
        return changed
    }
}

fun hasBt(ctx: Context): Boolean =
    Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
fun pairedDevices(ctx: Context): List<BluetoothDevice> {
    if (!hasBt(ctx)) return emptyList()
    val a = BluetoothAdapter.getDefaultAdapter() ?: return emptyList()
    return try { a.bondedDevices.toList() } catch (e: SecurityException) { emptyList() }
}

@SuppressLint("MissingPermission")
fun devName(d: BluetoothDevice): String = try { d.name ?: d.address } catch (e: SecurityException) { d.address }

/** Admin phone: listens for other phones while the Sync screen is open. */
class BtHost(private val engine: SyncEngine, private val dao: SavingsDao, private val prefs: Prefs) {
    @Volatile private var server: BluetoothServerSocket? = null

    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope, onEvent: (String) -> Unit) {
        if (server != null) return
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null || !adapter.isEnabled) { onEvent("Turn Bluetooth on first"); return }
        val s = try {
            adapter.listenUsingRfcommWithServiceRecord("WantokSync", UUID.fromString(SYNC_UUID))
        } catch (e: Exception) { onEvent("Cannot listen: ${e.message}"); return }
        server = s
        onEvent("Waiting for phones...")
        scope.launch(Dispatchers.IO) {
            while (server != null) {
                val sock = try { s.accept() } catch (e: IOException) { break }
                try { handle(sock, onEvent) }
                catch (e: Exception) { onEvent("Error: ${e.message}") }
                finally { try { sock.close() } catch (e: IOException) { } }
            }
        }
    }

    fun stop() {
        try { server?.close() } catch (e: IOException) { }
        server = null
    }

    private suspend fun handle(sock: BluetoothSocket, onEvent: (String) -> Unit) {
        val line = BufferedReader(InputStreamReader(sock.inputStream)).readLine() ?: return
        val req = JSONObject(line)
        val role = req.optString("role", "MEMBER")
        var reply = JSONObject()
        try {
            val g = dao.groupOnce()
            val theirs = if (req.isNull("groupUid")) null else req.optString("groupUid")
            val myHash = prefs.adminHash()
            if (g == null) {
                reply.put("error", "Host has no group")
            } else if (theirs != null && theirs != g.uid) {
                reply.put("error", "Different group")
            } else if (role == "ADMIN" && (myHash == null || req.optString("codeHash") != myHash)) {
                reply.put("error", "Wrong admin code")
            } else {
                var got = 0
                if (role == "ADMIN") {
                    val data = req.optJSONObject("data")
                    if (data != null) got = engine.merge(data)
                }
                reply.put("data", engine.snapshot())
                onEvent("Synced with a $role phone ($got updates received)")
            }
        } catch (e: Exception) {
            reply = JSONObject().put("error", e.message ?: "error")
        }
        sock.outputStream.write((reply.toString() + "\n").toByteArray())
        sock.outputStream.flush()
        delay(500)
    }
}

/** Connects to a paired admin phone and exchanges updates. Returns a message for the user. */
@SuppressLint("MissingPermission")
suspend fun btSync(
    dao: SavingsDao, engine: SyncEngine, prefs: Prefs,
    device: BluetoothDevice, asRole: String, code: String?
): String = withContext(Dispatchers.IO) {
    BluetoothAdapter.getDefaultAdapter()?.cancelDiscovery()
    val localGroup = dao.groupOnce()
    val codeHash = if (asRole == "ADMIN") ((code ?: prefs.adminCode)?.let { prefs.hashAdmin(it) } ?: "") else ""
    val req = JSONObject().put("role", asRole)
        .put("groupUid", localGroup?.uid ?: JSONObject.NULL)
        .put("codeHash", codeHash)
    if (asRole == "ADMIN" && localGroup != null) req.put("data", engine.snapshot())
    val sock = device.createRfcommSocketToServiceRecord(UUID.fromString(SYNC_UUID))
    try {
        sock.connect()
        sock.outputStream.write((req.toString() + "\n").toByteArray())
        sock.outputStream.flush()
        val line = BufferedReader(InputStreamReader(sock.inputStream)).readLine() ?: throw IOException("No reply. Is the admin phone hosting?")
        val reply = JSONObject(line)
        if (reply.has("error")) throw IllegalStateException(reply.getString("error"))
        val added = engine.merge(reply.getJSONObject("data"))
        prefs.lastSync = System.currentTimeMillis()
        "Synced. $added new updates received."
    } finally {
        try { sock.close() } catch (e: IOException) { }
    }
}
