package com.wantok.savings

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wantok.savings.data.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.security.MessageDigest

data class Opt(val g: Grp?)

class Vm(app: Application) : AndroidViewModel(app) {
    val dao = Db.get(app).dao()
    val sync = SyncEngine(dao)
    val group: StateFlow<Opt?> = dao.group().map<Grp?, Opt?> { Opt(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val members: StateFlow<List<Member>> = dao.members().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val txns: StateFlow<List<Txn>> = dao.txns().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val audits: StateFlow<List<Audit>> = dao.audits().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val turns: StateFlow<List<Turn>> = dao.turns().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun createGroup(g: Grp) { viewModelScope.launch { dao.saveGroup(g) } }
    fun addMember(m: Member) { viewModelScope.launch { dao.addMember(m) } }
    fun addTxn(t: Txn) {
        viewModelScope.launch {
            val id = dao.addTxn(t)
            dao.addAudit(Audit(txnId = id, action = "ADD", detail = "${t.type} ${t.amount}"))
        }
    }
    fun delete(t: Txn) {
        viewModelScope.launch {
            dao.softDelete(t.id)
            dao.addAudit(Audit(txnId = t.id, action = "DELETE", detail = "${t.type} ${t.amount}"))
        }
    }
    fun saveOrder(ids: List<Long>) {
        viewModelScope.launch {
            dao.clearTurns()
            dao.addTurns(ids.mapIndexed { i, id -> Turn(id, i) })
        }
    }
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("wantok", Context.MODE_PRIVATE)
    var tok: Boolean
        get() = sp.getBoolean("tok", false)
        set(v) { sp.edit().putBoolean("tok", v).apply() }
    var pinHash: String?
        get() = sp.getString("pin", null)
        set(v) { sp.edit().putString("pin", v).apply() }
    var role: String
        get() = sp.getString("role", "ADMIN") ?: "ADMIN"
        set(v) { sp.edit().putString("role", v).apply() }
    var adminCode: String?
        get() = sp.getString("adminCode", null)
        set(v) { sp.edit().putString("adminCode", v).apply() }
    var remindOn: Boolean
        get() = sp.getBoolean("remindOn", true)
        set(v) { sp.edit().putBoolean("remindOn", v).apply() }
    var remindDays: Int
        get() = sp.getInt("remindDays", 1)
        set(v) { sp.edit().putInt("remindDays", v).apply() }
    var lastNotified: String
        get() = sp.getString("lastNotified", "") ?: ""
        set(v) { sp.edit().putString("lastNotified", v).apply() }
    var lastSync: Long
        get() = sp.getLong("lastSync", 0L)
        set(v) { sp.edit().putLong("lastSync", v).apply() }

    fun hash(p: String): String =
        MessageDigest.getInstance("SHA-256").digest(("wantok$p").toByteArray()).joinToString("") { "%02x".format(it) }
    fun hashAdmin(c: String): String = hash("admin:$c")
    fun adminHash(): String? = adminCode?.let { hashAdmin(it) }
}
