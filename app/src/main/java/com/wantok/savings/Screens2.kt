@file:OptIn(ExperimentalMaterial3Api::class)

package com.wantok.savings

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wantok.savings.data.*
import kotlinx.coroutines.launch

// ---------- start / create / join ----------
@Composable
fun LangSwitch(prefs: Prefs) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Tok Pisin")
        Spacer(Modifier.width(8.dp))
        Switch(checked = tokPisin, onCheckedChange = { tokPisin = it; prefs.tok = it })
    }
}

@Composable
fun StartScreen(prefs: Prefs, onCreate: () -> Unit, onJoin: () -> Unit) {
    Page("Wantok Savings", null) {
        LangSwitch(prefs)
        Spacer(Modifier.height(12.dp))
        Text(tr("Start a new savings group, or join an existing one from another phone using Bluetooth.", "Statim nupela grup, o joinim wanpela grup long narapela fon wantaim Bluetooth."))
        Spacer(Modifier.height(20.dp))
        Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(tr("Create a group", "Mekim grup"), fontSize = 18.sp) }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onJoin, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(tr("Join a group (Bluetooth)", "Joinim grup (Bluetooth)"), fontSize = 18.sp) }
    }
}

@Composable
fun CreateGroupScreen(prefs: Prefs, back: () -> Unit, onCreate: (Grp) -> Unit) {
    var name by remember { mutableStateOf("") }
    var amt by remember { mutableStateOf("") }
    var freq by remember { mutableStateOf("MONTHLY") }
    var code by remember { mutableStateOf("") }
    Page(tr("Create a group", "Mekim grup"), back) {
        Field(tr("Group name", "Nem bilong grup"), name) { name = it }
        Text(tr("Currency: PGK (Kina)", "Moni: PGK (Kina)"), Modifier.padding(vertical = 8.dp), fontWeight = FontWeight.Bold)
        Field(tr("Contribution amount", "Hamas moni long olgeta taim"), amt, true) { amt = it }
        Chips(
            listOf(
                "WEEKLY" to tr("Weekly", "Olgeta wik"),
                "FORTNIGHTLY" to tr("Fortnightly", "Olgeta tupela wik"),
                "MONTHLY" to tr("Monthly", "Olgeta mun")
            ), freq
        ) { freq = it }
        Field(tr("Admin code, 4-6 digits (share only with other admins)", "Admin kod, 4-6 namba (givim ol admin tasol)"), code) { code = it.filter(Char::isDigit).take(6) }
        Spacer(Modifier.height(16.dp))
        Button(
            enabled = name.isNotBlank() && code.length >= 4, modifier = Modifier.fillMaxWidth().height(56.dp),
            onClick = {
                prefs.role = "ADMIN"; prefs.adminCode = code; isAdmin = true
                onCreate(Grp(name = name.trim(), currency = "PGK", amount = amt.toDoubleOrNull() ?: 0.0, frequency = freq, startDate = startOfDay(System.currentTimeMillis())))
            }
        ) { Text(tr("Create group", "Mekim grup"), fontSize = 18.sp) }
    }
}

@Composable
fun JoinScreen(vm: Vm, prefs: Prefs, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    var role by remember { mutableStateOf("MEMBER") }
    var code by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Page(tr("Join a group", "Joinim grup"), back) {
        Text(tr("1. On the admin phone: open Wantok Savings > Sync > Start hosting.\n2. Pair the two phones in Bluetooth settings (first time only).\n3. Tap the admin phone below.", "1. Long fon bilong admin: opim Wantok Savings > Sync > Start hosting.\n2. Pearim tupela fon long Bluetooth seting (nambawan taim tasol).\n3. Tatsim fon bilong admin aninit."))
        Spacer(Modifier.height(8.dp))
        Chips(listOf("MEMBER" to tr("Member (view only)", "Memba (lukluk tasol)"), "ADMIN" to "Admin"), role) { role = it }
        if (role == "ADMIN") Field(tr("Admin code", "Admin kod"), code) { code = it.filter(Char::isDigit).take(6) }
        BtGate {
            Text(tr("Tap the admin phone:", "Tatsim fon bilong admin:"), fontWeight = FontWeight.Bold)
            DevicePicker { dev ->
                if (busy || (role == "ADMIN" && code.length < 4)) return@DevicePicker
                scope.launch {
                    busy = true
                    status = tr("Syncing...", "Sync i go...")
                    status = try {
                        val r = btSync(vm.dao, vm.sync, prefs, dev, role, code)
                        prefs.role = role
                        if (role == "ADMIN") prefs.adminCode = code
                        isAdmin = role == "ADMIN"
                        r
                    } catch (e: Exception) {
                        tr("Failed: ", "I no inap: ") + (e.message ?: "")
                    }
                    busy = false
                }
            }
        }
        if (status.isNotBlank()) Text(status, Modifier.padding(top = 8.dp))
    }
}

// ---------- Bluetooth widgets ----------
@Composable
fun BtGate(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var ok by remember { mutableStateOf(hasBt(ctx)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok = it }
    if (!ok) {
        Column {
            Text(tr("Bluetooth permission is needed to sync.", "Mi nidim Bluetooth permission long sync."))
            Button(onClick = { launcher.launch(Manifest.permission.BLUETOOTH_CONNECT) }) { Text(tr("Allow Bluetooth", "Larim Bluetooth")) }
        }
    } else {
        Column { content() }
    }
}

@Composable
fun DevicePicker(onPick: (BluetoothDevice) -> Unit) {
    val ctx = LocalContext.current
    var devices by remember { mutableStateOf(pairedDevices(ctx)) }
    if (devices.isEmpty()) Text(tr("No paired phones yet. Pair them in Bluetooth settings first.", "I no gat pea fon yet. Pearim long Bluetooth seting pastaim."))
    devices.forEach { d ->
        OutlinedButton(onClick = { onPick(d) }, modifier = Modifier.fillMaxWidth()) { Text(devName(d)) }
    }
    Row {
        TextButton(onClick = { devices = pairedDevices(ctx) }) { Text(tr("Refresh", "Nupela")) }
        TextButton(onClick = { tryStart(ctx, Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }) { Text(tr("Bluetooth settings", "Bluetooth seting")) }
    }
}

@Composable
fun SyncScreen(vm: Vm, prefs: Prefs, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    val host = remember { BtHost(vm.sync, vm.dao, prefs) }
    val log = remember { mutableStateListOf<String>() }
    var hosting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { host.stop() } }
    Page(tr("Bluetooth sync", "Bluetooth sync"), back) {
        Text(
            if (isAdmin) tr("This phone: Admin", "Dispela fon: Admin") else tr("This phone: Member (view only)", "Dispela fon: Memba (lukluk tasol)"),
            fontWeight = FontWeight.Bold
        )
        if (prefs.lastSync > 0) Text(tr("Last synced: ", "Las sync: ") + day(prefs.lastSync))
        Spacer(Modifier.height(8.dp))
        BtGate {
            if (isAdmin) {
                Text(tr("Let other phones sync with this one. Keep this screen open.", "Larim ol narapela fon i sync wantaim dispela. Larim dispela skrin i op."), fontWeight = FontWeight.Bold)
                if (!hosting) {
                    Button(onClick = { host.start(scope) { log.add(it) }; hosting = true }, modifier = Modifier.fillMaxWidth()) { Text(tr("Start hosting", "Start hosting")) }
                } else {
                    OutlinedButton(onClick = { host.stop(); hosting = false; log.add("Stopped") }, modifier = Modifier.fillMaxWidth()) { Text(tr("Stop hosting", "Stop hosting")) }
                }
                Spacer(Modifier.height(16.dp))
            }
            Text(tr("Sync with an admin phone that is hosting:", "Sync wantaim fon bilong admin i hosting:"), fontWeight = FontWeight.Bold)
            DevicePicker { dev ->
                if (busy) return@DevicePicker
                scope.launch {
                    busy = true
                    log.add(tr("Syncing...", "Sync i go..."))
                    log.add(try { btSync(vm.dao, vm.sync, prefs, dev, if (isAdmin) "ADMIN" else "MEMBER", null) } catch (e: Exception) { tr("Failed: ", "I no inap: ") + (e.message ?: "") })
                    busy = false
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        log.takeLast(8).forEach { Text(it, fontSize = 13.sp) }
    }
}

// ---------- home ----------
@Composable
fun HomeScreen(g: Grp, members: List<Member>, turns: List<Turn>, txns: List<Txn>, lastSync: Long, go: (Scr) -> Unit) {
    val order = orderOf(turns, members)
    val c = curCycle(g)
    val recipient = if (order.isEmpty()) null else order[c % order.size]
    val paid = recipient != null && txns.any { it.type == T.PAYOUT && it.memberId == recipient.id && it.date >= dateOf(g, c) }
    Page(g.name, null) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary)) {
            Column(Modifier.padding(20.dp).fillMaxWidth()) {
                Text(tr("Group balance", "Mani i stap"), color = Color.White)
                Text(money(g.currency, cash(txns)), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(tr("Next contribution: ", "Nekis taim bilong putim moni: ") + day(nextDue(g)), color = MaterialTheme.colorScheme.tertiary)
                if (recipient != null) {
                    Text(
                        tr("Payout this round: ", "Kisim moni long dispela raun: ") + recipient.name + if (paid) " (" + tr("paid", "pinis") + ")" else "",
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                if (lastSync > 0) Text(tr("Last synced: ", "Las sync: ") + day(lastSync), color = Color.White, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        if (isAdmin) {
            Button(onClick = { go(Scr.AddRec(null, T.CONTRIBUTION)) }, modifier = Modifier.fillMaxWidth().height(60.dp)) {
                Text(tr("Add record", "Putim rekod"), fontSize = 18.sp)
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { go(Scr.Members) }, Modifier.weight(1f)) { Text(tr("Members", "Ol memba")) }
            OutlinedButton(onClick = { go(Scr.Loans) }, Modifier.weight(1f)) { Text(tr("Loans", "Ol lon")) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { go(Scr.Ledger) }, Modifier.weight(1f)) { Text(tr("Ledger", "Buk bilong moni")) }
            OutlinedButton(onClick = { go(Scr.Rotation) }, Modifier.weight(1f)) { Text(tr("Payouts", "Kisim moni")) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isAdmin) OutlinedButton(onClick = { go(Scr.Remind) }, Modifier.weight(1f)) { Text(tr("Remind", "Tokim")) }
            OutlinedButton(onClick = { go(Scr.Sync) }, Modifier.weight(1f)) { Text("Sync") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { go(Scr.Report) }, Modifier.weight(1f)) { Text(tr("Report", "Ripot")) }
            OutlinedButton(onClick = { go(Scr.Settings) }, Modifier.weight(1f)) { Text(tr("Settings", "Seting")) }
        }
        Spacer(Modifier.height(12.dp))
        Text(tr("Recent", "Nupela"), fontWeight = FontWeight.Bold)
        if (txns.isEmpty()) Text(tr("Nothing recorded yet.", "I no gat rekod yet."))
        txns.take(5).forEach { TxnRow(it, members, g.currency) }
    }
}

// ---------- rotating payouts ----------
fun <E> swap(l: List<E>, a: Int, b: Int): List<E> = l.toMutableList().also { val x = it[a]; it[a] = it[b]; it[b] = x }

@Composable
fun RotationScreen(
    g: Grp, members: List<Member>, turns: List<Turn>, txns: List<Txn>,
    back: () -> Unit, go: (Scr) -> Unit, onOrder: (List<Long>) -> Unit
) {
    val order = orderOf(turns, members)
    val out = members.filter { m -> order.none { it.id == m.id } }
    val n = order.size
    val pot = g.amount * n
    val c = curCycle(g)
    val ids = order.map { it.id }
    Page(tr("Payout rotation", "Rotesen bilong kisim moni"), back, scroll = false) {
        LazyColumn {
            item {
                Text("${tr("Pot per round", "Pot long wanpela raun")}: ${money(g.currency, pot)}", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
            }
            if (n == 0) {
                item { Text(tr("Add members to the rotation below.", "Putim ol memba long rotesen aninit.")) }
            } else {
                item { Text(tr("Schedule", "Skedyul"), fontWeight = FontWeight.Bold) }
                items(n) { i ->
                    val k = c + i
                    val r = order[k % n]
                    val paid = i == 0 && txns.any { it.type == T.PAYOUT && it.memberId == r.id && it.date >= dateOf(g, c) }
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.name, fontWeight = FontWeight.Bold)
                            Text(
                                day(dateOf(g, k)) + " - " + when {
                                    i > 0 -> tr("Upcoming", "Bihain")
                                    paid -> tr("Paid", "Pinis")
                                    else -> tr("This round", "Dispela raun")
                                },
                                fontSize = 12.sp
                            )
                        }
                        if (i == 0 && !paid && isAdmin) {
                            Button(onClick = { go(Scr.AddRec(r.id, T.PAYOUT, pot)) }) { Text(tr("Pay out", "Givim")) }
                        }
                    }
                    HorizontalDivider()
                }
            }
            if (isAdmin) {
                item {
                    Spacer(Modifier.height(16.dp))
                    Text(tr("Order", "Orda"), fontWeight = FontWeight.Bold)
                }
                itemsIndexed(order) { i, m ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}. ${m.name}", Modifier.weight(1f))
                        TextButton(enabled = i > 0, onClick = { onOrder(swap(ids, i, i - 1)) }) { Text("^") }
                        TextButton(enabled = i < n - 1, onClick = { onOrder(swap(ids, i, i + 1)) }) { Text("v") }
                        TextButton(onClick = { onOrder(ids.filter { it != m.id }) }) { Text("x") }
                    }
                }
                if (n > 1) item {
                    OutlinedButton(onClick = { onOrder(ids.shuffled()) }, modifier = Modifier.fillMaxWidth()) { Text(tr("Shuffle (draw order)", "Miksim (drow orda)")) }
                }
                if (out.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(12.dp))
                        Text(tr("Not in rotation", "Ol i no stap long rotesen"), fontWeight = FontWeight.Bold)
                    }
                    items(out) { m ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.name, Modifier.weight(1f))
                            TextButton(onClick = { onOrder(ids + m.id) }) { Text(tr("Add", "Putim")) }
                        }
                    }
                }
            }
        }
    }
}

// ---------- reminders ----------
fun reminderText(g: Grp, order: List<Member>): String {
    val k = dueIndex(g)
    val base = tr(
        "${g.name}: contribution of ${money(g.currency, g.amount)} is due on ${day(dateOf(g, k))}. Please pay on time.",
        "${g.name}: ${money(g.currency, g.amount)} i mas kamap long ${day(dateOf(g, k))}. Plis putim long taim."
    )
    return if (order.isEmpty()) base else base + "\n" + tr("Payout this round: ", "Kisim moni long dispela raun: ") + order[k % order.size].name
}

@Composable
fun RemindScreen(g: Grp, members: List<Member>, turns: List<Turn>, txns: List<Txn>, back: () -> Unit) {
    val ctx = LocalContext.current
    val start = dateOf(g, curCycle(g))
    val unpaid = members.filter { m -> txns.none { it.type == T.CONTRIBUTION && it.memberId == m.id && it.date >= start } }
    val text = reminderText(g, orderOf(turns, members))
    Page(tr("Remind members", "Tokim ol memba"), back, scroll = false) {
        Card(Modifier.fillMaxWidth()) { Text(text, Modifier.padding(12.dp)) }
        Spacer(Modifier.height(8.dp))
        Button(onClick = { shareText(ctx, text) }, modifier = Modifier.fillMaxWidth()) {
            Text(tr("Share to WhatsApp group or other app", "Serim long WhatsApp grup o narapela app"))
        }
        Spacer(Modifier.height(12.dp))
        Text("${tr("Not paid this round", "I no pe long dispela raun")}: ${unpaid.size}", fontWeight = FontWeight.Bold)
        LazyColumn {
            items(unpaid) { m ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(m.name, Modifier.weight(1f))
                    TextButton(enabled = m.phone.isNotBlank(), onClick = {
                        tryStart(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:+" + intlPhone(m.phone))).putExtra("sms_body", text))
                    }) { Text("SMS") }
                    TextButton(enabled = m.phone.isNotBlank(), onClick = {
                        tryStart(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + intlPhone(m.phone) + "?text=" + Uri.encode(text))))
                    }) { Text("WhatsApp") }
                }
            }
        }
    }
}

// ---------- settings ----------
@Composable
fun SettingsScreen(g: Grp, prefs: Prefs, back: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var pinSet by remember { mutableStateOf(prefs.pinHash != null) }
    var remind by remember { mutableStateOf(prefs.remindOn) }
    var days by remember { mutableStateOf(prefs.remindDays.toString()) }
    var code by remember { mutableStateOf("") }
    var codeSet by remember { mutableStateOf(prefs.adminCode != null) }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    Page(tr("Settings", "Seting"), back) {
        Text(g.name, fontWeight = FontWeight.Bold)
        Text("PGK ${fmtAmt(g.amount)} - ${g.frequency.lowercase()}")
        Text(if (isAdmin) tr("This phone: Admin", "Dispela fon: Admin") else tr("This phone: Member (view only)", "Dispela fon: Memba (lukluk tasol)"))
        Spacer(Modifier.height(12.dp))
        LangSwitch(prefs)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Reminders", "Tokim"), Modifier.weight(1f), fontWeight = FontWeight.Bold)
            Switch(checked = remind, onCheckedChange = {
                remind = it; prefs.remindOn = it
                if (it && Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
            })
        }
        if (remind) Chips(
            listOf(
                "0" to tr("Same day", "Sem de"), "1" to tr("1 day before", "1 de bipo"),
                "2" to tr("2 days before", "2 de bipo"), "3" to tr("3 days before", "3 de bipo")
            ), days
        ) { days = it; prefs.remindDays = it.toInt() }
        if (isAdmin) {
            Spacer(Modifier.height(16.dp))
            Text("${tr("Admin code", "Admin kod")}: " + if (codeSet) tr("set", "i stap") else tr("not set (needed for Bluetooth sync)", "i no stap (nid long Bluetooth sync)"))
            Field(tr("New admin code (4-6 digits)", "Nupela admin kod (4-6 namba)"), code) { code = it.filter(Char::isDigit).take(6) }
            Button(enabled = code.length >= 4, onClick = { prefs.adminCode = code; codeSet = true; code = "" }) { Text(tr("Save admin code", "Seivim admin kod")) }
        }
        Spacer(Modifier.height(16.dp))
        Text("PIN: " + if (pinSet) tr("on", "i op") else tr("off", "i pas"), fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(6) },
            label = { Text(tr("New PIN (4-6 digits)", "Nupela PIN (4-6 namba)")) }, singleLine = true,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = pin.length >= 4, onClick = { prefs.pinHash = prefs.hash(pin); pinSet = true; pin = "" }) { Text(tr("Set PIN", "Putim PIN")) }
            if (pinSet) OutlinedButton(onClick = { prefs.pinHash = null; pinSet = false }) { Text(tr("Remove PIN", "Rausim PIN")) }
        }
    }
}
