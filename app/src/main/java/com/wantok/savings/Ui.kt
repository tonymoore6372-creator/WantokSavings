@file:OptIn(ExperimentalMaterial3Api::class)

package com.wantok.savings

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wantok.savings.data.*
import java.text.SimpleDateFormat
import java.util.*

// ---------- language ----------
var tokPisin by mutableStateOf(false)
fun tr(en: String, tp: String) = if (tokPisin) tp else en

// ---------- helpers ----------
fun money(c: String, v: Double) = "$c ${"%,.2f".format(v)}"
fun day(t: Long): String = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(t))
fun today(): String = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())
fun parseDay(s: String): Long = try {
    SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).apply { isLenient = false }.parse(s.trim())!!.time
} catch (e: Exception) { System.currentTimeMillis() }

fun typeLabel(t: String) = when (t) {
    T.CONTRIBUTION -> tr("Contribution", "Putim moni")
    T.LOAN -> tr("Loan", "Lon")
    T.REPAYMENT -> tr("Repayment", "Pe bek")
    else -> tr("Expense", "Spen")
}

fun saved(m: Long, t: List<Txn>) = t.filter { it.memberId == m && it.type == T.CONTRIBUTION }.sumOf { it.amount }
fun owed(m: Long, t: List<Txn>): Double {
    val loans = t.filter { it.memberId == m && it.type == T.LOAN }.sumOf { it.amount * (1 + it.interestRate / 100) }
    val paid = t.filter { it.memberId == m && it.type == T.REPAYMENT }.sumOf { it.amount }
    return (loans - paid).coerceAtLeast(0.0)
}
fun cash(t: List<Txn>): Double =
    t.sumOf {
        when (it.type) {
            T.CONTRIBUTION, T.REPAYMENT -> it.amount
            else -> -it.amount
        }
    }

fun nextDue(g: Grp): Long {
    val c = Calendar.getInstance().apply { timeInMillis = g.startDate }
    val limit = System.currentTimeMillis() - 86_400_000L
    while (c.timeInMillis < limit) {
        when (g.frequency) {
            "WEEKLY" -> c.add(Calendar.DAY_OF_YEAR, 7)
            "FORTNIGHTLY" -> c.add(Calendar.DAY_OF_YEAR, 14)
            else -> c.add(Calendar.MONTH, 1)
        }
    }
    return c.timeInMillis
}

fun summary(g: Grp, ms: List<Member>, t: List<Txn>): String = buildString {
    appendLine("${g.name} - ${day(System.currentTimeMillis())}")
    appendLine("${tr("Balance", "Mani i stap")}: ${money(g.currency, cash(t))}")
    appendLine()
    ms.forEach {
        append("${it.name}: ${tr("saved", "seivim")} ${money(g.currency, saved(it.id, t))}")
        val o = owed(it.id, t)
        if (o > 0) append(" | ${tr("owes", "i gat det")} ${money(g.currency, o)}")
        appendLine()
    }
}

fun shareText(ctx: Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    ctx.startActivity(Intent.createChooser(i, null))
}

// ---------- navigation ----------
sealed interface Scr {
    object Home : Scr
    object Members : Scr
    object AddMember : Scr
    data class Prof(val id: Long) : Scr
    data class AddRec(val memberId: Long?, val type: String) : Scr
    object Loans : Scr
    object Ledger : Scr
    object Report : Scr
    object Settings : Scr
}

@Composable
fun App(vm: Vm, prefs: Prefs) {
    val opt by vm.group.collectAsState()
    val members by vm.members.collectAsState()
    val txns by vm.txns.collectAsState()
    val audits by vm.audits.collectAsState()
    var unlocked by remember { mutableStateOf(prefs.pinHash == null) }
    val stack = remember { mutableStateListOf<Scr>(Scr.Home) }
    BackHandler(enabled = stack.size > 1) { stack.removeAt(stack.lastIndex) }

    val o = opt
    when {
        o == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        !unlocked -> LockScreen(prefs) { unlocked = true }
        o.g == null -> CreateGroupScreen(prefs) { vm.createGroup(it) }
        else -> {
            val g = o.g!!
            val go: (Scr) -> Unit = { stack.add(it) }
            val back: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
            when (val s = stack.last()) {
                Scr.Home -> HomeScreen(g, members, txns, go)
                Scr.Members -> MembersScreen(g, members, txns, back, go)
                Scr.AddMember -> AddMemberScreen(back) { vm.addMember(it) }
                is Scr.Prof -> ProfileScreen(g, members.find { it.id == s.id }, members, txns, back, go)
                is Scr.AddRec -> AddRecScreen(g, members, s, back) { vm.addTxn(it) }
                Scr.Loans -> LoansScreen(g, members, txns, back)
                Scr.Ledger -> LedgerScreen(g, members, txns, audits, back) { vm.delete(it) }
                Scr.Report -> ReportScreen(g, members, txns, back)
                Scr.Settings -> SettingsScreen(g, prefs, back)
            }
        }
    }
}

// ---------- shared widgets ----------
@Composable
fun Page(title: String, back: (() -> Unit)?, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = {
                if (back != null) TextButton(onClick = back, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                    Text("<", fontSize = 22.sp)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.primary,
                titleContentColor = Color.White
            )
        )
    }) { pad ->
        var m = Modifier.padding(pad).padding(16.dp).fillMaxSize()
        if (scroll) m = m.verticalScroll(rememberScrollState())
        Column(m, content = content)
    }
}

@Composable
fun Field(label: String, v: String, num: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = v, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        keyboardOptions = KeyboardOptions(keyboardType = if (num) KeyboardType.Decimal else KeyboardType.Text)
    )
}

@Composable
fun Chips(options: List<Pair<String, String>>, sel: String, onSel: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (k, label) -> FilterChip(selected = sel == k, onClick = { onSel(k) }, label = { Text(label) }) }
    }
}

@Composable
fun MemberPick(members: List<Member>, sel: Long?, onSel: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(members.find { it.id == sel }?.name ?: tr("Choose member", "Makim memba"))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            members.forEach { m -> DropdownMenuItem(text = { Text(m.name) }, onClick = { onSel(m.id); open = false }) }
        }
    }
}

@Composable
fun TxnRow(t: Txn, members: List<Member>, cur: String) {
    val inflow = t.type == T.CONTRIBUTION || t.type == T.REPAYMENT
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text(members.find { it.id == t.memberId }?.name ?: tr("Group", "Grup"), fontWeight = FontWeight.Bold)
            Text("${typeLabel(t.type)} - ${day(t.date)}", fontSize = 12.sp)
            if (t.note.isNotBlank()) Text(t.note, fontSize = 12.sp)
        }
        Text(
            (if (inflow) "+" else "-") + money(cur, t.amount),
            color = if (inflow) Color(0xFF1B7F3B) else Color(0xFFC8102E),
            fontWeight = FontWeight.Bold
        )
    }
    HorizontalDivider()
}

// ---------- screens ----------
@Composable
fun LockScreen(prefs: Prefs, onOk: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    Page("Wantok Savings", null) {
        OutlinedTextField(
            value = pin, onValueChange = { pin = it.take(6); bad = false }, label = { Text("PIN") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            isError = bad, modifier = Modifier.fillMaxWidth()
        )
        if (bad) Text(tr("Wrong PIN", "PIN i no stret"), color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(12.dp))
        Button(onClick = { if (prefs.hash(pin) == prefs.pinHash) onOk() else bad = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(tr("Unlock", "Opim"))
        }
    }
}

@Composable
fun CreateGroupScreen(prefs: Prefs, onCreate: (Grp) -> Unit) {
    var name by remember { mutableStateOf("") }
    var cur by remember { mutableStateOf("PGK") }
    var amt by remember { mutableStateOf("") }
    var freq by remember { mutableStateOf("MONTHLY") }
    Page(tr("Create a group", "Mekim wanpela grup"), null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tok Pisin")
            Spacer(Modifier.width(8.dp))
            Switch(checked = tokPisin, onCheckedChange = { tokPisin = it; prefs.tok = it })
        }
        Field(tr("Group name", "Nem bilong grup"), name) { name = it }
        Field(tr("Currency", "Kain moni"), cur) { cur = it }
        Field(tr("Contribution amount", "Hamas moni long olgeta taim"), amt, true) { amt = it }
        Chips(
            listOf(
                "WEEKLY" to tr("Weekly", "Olgeta wik"),
                "FORTNIGHTLY" to tr("Fortnightly", "Olgeta tupela wik"),
                "MONTHLY" to tr("Monthly", "Olgeta mun")
            ), freq
        ) { freq = it }
        Spacer(Modifier.height(16.dp))
        Button(
            enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth().height(56.dp),
            onClick = {
                onCreate(Grp(name = name.trim(), currency = cur.trim().ifBlank { "PGK" }, amount = amt.toDoubleOrNull() ?: 0.0, frequency = freq, startDate = System.currentTimeMillis()))
            }
        ) { Text(tr("Create group", "Mekim grup"), fontSize = 18.sp) }
    }
}

@Composable
fun HomeScreen(g: Grp, members: List<Member>, txns: List<Txn>, go: (Scr) -> Unit) {
    Page(g.name, null) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary)) {
            Column(Modifier.padding(20.dp).fillMaxWidth()) {
                Text(tr("Group balance", "Mani i stap"), color = Color.White)
                Text(money(g.currency, cash(txns)), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(tr("Next contribution: ", "Nekis taim bilong putim moni: ") + day(nextDue(g)), color = MaterialTheme.colorScheme.tertiary)
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(onClick = { go(Scr.AddRec(null, T.CONTRIBUTION)) }, modifier = Modifier.fillMaxWidth().height(60.dp)) {
            Text(tr("Add record", "Putim rekod"), fontSize = 18.sp)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { go(Scr.Members) }, Modifier.weight(1f)) { Text(tr("Members", "Ol memba")) }
            OutlinedButton(onClick = { go(Scr.Loans) }, Modifier.weight(1f)) { Text(tr("Loans", "Ol lon")) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { go(Scr.Ledger) }, Modifier.weight(1f)) { Text(tr("Ledger", "Buk bilong moni")) }
            OutlinedButton(onClick = { go(Scr.Report) }, Modifier.weight(1f)) { Text(tr("Report", "Ripot")) }
        }
        OutlinedButton(onClick = { go(Scr.Settings) }, Modifier.fillMaxWidth()) { Text(tr("Settings", "Seting")) }
        Spacer(Modifier.height(12.dp))
        Text(tr("Recent", "Nupela"), fontWeight = FontWeight.Bold)
        if (txns.isEmpty()) Text(tr("Nothing recorded yet.", "I no gat rekod yet."))
        txns.take(5).forEach { TxnRow(it, members, g.currency) }
    }
}

@Composable
fun MembersScreen(g: Grp, members: List<Member>, txns: List<Txn>, back: () -> Unit, go: (Scr) -> Unit) {
    Page(tr("Members", "Ol memba"), back, scroll = false) {
        Button(onClick = { go(Scr.AddMember) }, modifier = Modifier.fillMaxWidth()) { Text(tr("Add member", "Putim memba")) }
        LazyColumn {
            items(members) { m ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { go(Scr.Prof(m.id)) }) {
                    Column(Modifier.padding(12.dp)) {
                        Text(m.name, fontWeight = FontWeight.Bold)
                        Text("${tr("Saved", "Seivim")}: ${money(g.currency, saved(m.id, txns))}")
                        val o = owed(m.id, txns)
                        if (o > 0) Text("${tr("Owes", "I gat det")}: ${money(g.currency, o)}", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
fun AddMemberScreen(back: () -> Unit, onSave: (Member) -> Unit) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("member") }
    Page(tr("Add member", "Putim memba"), back) {
        Field(tr("Name", "Nem"), name) { name = it }
        Field(tr("Phone", "Namba bilong fon"), phone) { phone = it }
        Chips(listOf("member" to tr("Member", "Memba"), "treasurer" to tr("Treasurer", "Trezera"), "admin" to "Admin"), role) { role = it }
        Spacer(Modifier.height(16.dp))
        Button(enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth().height(56.dp), onClick = {
            onSave(Member(name = name.trim(), phone = phone.trim(), role = role)); back()
        }) { Text(tr("Save", "Seivim")) }
    }
}

@Composable
fun ProfileScreen(g: Grp, m: Member?, members: List<Member>, txns: List<Txn>, back: () -> Unit, go: (Scr) -> Unit) {
    if (m == null) return
    Page(m.name, back, scroll = false) {
        if (m.phone.isNotBlank()) Text(m.phone)
        Text("${tr("Saved", "Seivim")}: ${money(g.currency, saved(m.id, txns))}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("${tr("Owes", "I gat det")}: ${money(g.currency, owed(m.id, txns))}", fontSize = 18.sp)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = { go(Scr.AddRec(m.id, T.CONTRIBUTION)) }, Modifier.weight(1f)) { Text(tr("Pay in", "Putim"), maxLines = 1) }
            OutlinedButton(onClick = { go(Scr.AddRec(m.id, T.LOAN)) }, Modifier.weight(1f)) { Text(tr("Loan", "Lon"), maxLines = 1) }
            OutlinedButton(onClick = { go(Scr.AddRec(m.id, T.REPAYMENT)) }, Modifier.weight(1f)) { Text(tr("Repay", "Pe bek"), maxLines = 1) }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn { items(txns.filter { it.memberId == m.id }) { TxnRow(it, members, g.currency) } }
    }
}

@Composable
fun AddRecScreen(g: Grp, members: List<Member>, s: Scr.AddRec, back: () -> Unit, onSave: (Txn) -> Unit) {
    var type by remember { mutableStateOf(s.type) }
    var mid by remember { mutableStateOf(s.memberId) }
    var amount by remember { mutableStateOf(if (s.type == T.CONTRIBUTION && g.amount > 0) g.amount.toString().removeSuffix(".0") else "") }
    var date by remember { mutableStateOf(today()) }
    var note by remember { mutableStateOf("") }
    var rate by remember { mutableStateOf("") }
    var due by remember { mutableStateOf("") }
    val amt = amount.toDoubleOrNull() ?: 0.0
    val ok = amt > 0 && (type == T.EXPENSE || mid != null)
    Page(tr("Add record", "Putim rekod"), back) {
        Chips(listOf(T.CONTRIBUTION, T.LOAN, T.REPAYMENT, T.EXPENSE).map { it to typeLabel(it) }, type) { type = it }
        if (type != T.EXPENSE) {
            if (members.isEmpty()) Text(tr("Add a member first.", "Putim wanpela memba pastaim."), color = MaterialTheme.colorScheme.error)
            else MemberPick(members, mid) { mid = it }
        }
        Field("${tr("Amount", "Hamas")} (${g.currency})", amount, true) { amount = it }
        Field(tr("Date (dd/mm/yyyy)", "De (dd/mm/yyyy)"), date) { date = it }
        if (type == T.LOAN) {
            Field(tr("Interest %", "Intres %"), rate, true) { rate = it }
            Field(tr("Due date (dd/mm/yyyy)", "De bilong pe bek (dd/mm/yyyy)"), due) { due = it }
        }
        Field(tr("Note", "Toktok"), note) { note = it }
        Spacer(Modifier.height(16.dp))
        Button(enabled = ok, modifier = Modifier.fillMaxWidth().height(56.dp), onClick = {
            onSave(
                Txn(
                    memberId = if (type == T.EXPENSE) null else mid, type = type, amount = amt, date = parseDay(date), note = note.trim(),
                    interestRate = if (type == T.LOAN) rate.toDoubleOrNull() ?: 0.0 else 0.0,
                    dueDate = if (type == T.LOAN && due.isNotBlank()) parseDay(due) else null
                )
            )
            back()
        }) { Text(tr("Save", "Seivim"), fontSize = 18.sp) }
    }
}

@Composable
fun LoansScreen(g: Grp, members: List<Member>, txns: List<Txn>, back: () -> Unit) {
    val debtors = members.filter { owed(it.id, txns) > 0 }
    Page(tr("Loans", "Ol lon"), back, scroll = false) {
        Text(tr("Outstanding", "Ol i no pinis yet"), fontWeight = FontWeight.Bold)
        if (debtors.isEmpty()) Text(tr("No open loans.", "I no gat lon i op."))
        debtors.forEach { Text("${it.name}: ${money(g.currency, owed(it.id, txns))}", color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(12.dp))
        Text(tr("Loans given", "Ol lon i go"), fontWeight = FontWeight.Bold)
        LazyColumn {
            items(txns.filter { it.type == T.LOAN }) { t ->
                val late = t.dueDate != null && t.dueDate < System.currentTimeMillis() && owed(t.memberId ?: -1, txns) > 0
                Column(Modifier.padding(vertical = 6.dp)) {
                    Text("${members.find { it.id == t.memberId }?.name ?: "?"} - ${money(g.currency, t.amount)} @ ${t.interestRate}%", fontWeight = FontWeight.Bold)
                    Text(
                        day(t.date) + (t.dueDate?.let { " > " + day(it) } ?: ""),
                        fontSize = 12.sp, color = if (late) MaterialTheme.colorScheme.error else Color.Unspecified
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
fun LedgerScreen(g: Grp, members: List<Member>, txns: List<Txn>, audits: List<Audit>, back: () -> Unit, onDelete: (Txn) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var del by remember { mutableStateOf<Txn?>(null) }
    Page(tr("Ledger", "Buk bilong moni"), back, scroll = false) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text(tr("Records", "Ol rekod")) })
            FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text(tr("Changes log", "Ol senis")) })
        }
        LazyColumn {
            if (tab == 0) items(txns) { t ->
                TxnRow(t, members, g.currency)
                TextButton(onClick = { del = t }) { Text(tr("Delete", "Rausim"), color = MaterialTheme.colorScheme.error) }
            } else items(audits) { a ->
                Text("${day(a.at)}  ${a.action}  ${a.detail}", Modifier.padding(vertical = 4.dp), fontSize = 13.sp)
            }
        }
    }
    del?.let { t ->
        AlertDialog(
            onDismissRequest = { del = null },
            title = { Text(tr("Delete this record?", "Rausim dispela rekod?")) },
            text = { Text(tr("It will be hidden and the change will be logged.", "Em bai i hait na senis bai i stap long log.")) },
            confirmButton = { TextButton(onClick = { onDelete(t); del = null }) { Text(tr("Delete", "Rausim")) } },
            dismissButton = { TextButton(onClick = { del = null }) { Text(tr("Cancel", "Nogat")) } }
        )
    }
}

@Composable
fun ReportScreen(g: Grp, members: List<Member>, txns: List<Txn>, back: () -> Unit) {
    val ctx = LocalContext.current
    val text = summary(g, members, txns)
    Page(tr("Report", "Ripot"), back) {
        Card(Modifier.fillMaxWidth()) { Text(text, Modifier.padding(16.dp)) }
        Spacer(Modifier.height(16.dp))
        Button(onClick = { shareText(ctx, text) }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text(tr("Share (WhatsApp, SMS...)", "Serim (WhatsApp, SMS...)"))
        }
    }
}

@Composable
fun SettingsScreen(g: Grp, prefs: Prefs, back: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var pinSet by remember { mutableStateOf(prefs.pinHash != null) }
    Page(tr("Settings", "Seting"), back) {
        Text(g.name, fontWeight = FontWeight.Bold)
        Text("${g.currency} ${g.amount.toString().removeSuffix(".0")} - ${g.frequency.lowercase()}")
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tok Pisin")
            Spacer(Modifier.width(8.dp))
            Switch(checked = tokPisin, onCheckedChange = { tokPisin = it; prefs.tok = it })
        }
        Spacer(Modifier.height(16.dp))
        Text("PIN: " + if (pinSet) tr("on", "i op") else tr("off", "i pas"))
        OutlinedTextField(
            value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(6) }, label = { Text(tr("New PIN (4-6 digits)", "Nupela PIN (4-6 namba)")) },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = pin.length >= 4, onClick = { prefs.pinHash = prefs.hash(pin); pinSet = true; pin = "" }) { Text(tr("Set PIN", "Putim PIN")) }
            if (pinSet) OutlinedButton(onClick = { prefs.pinHash = null; pinSet = false }) { Text(tr("Remove PIN", "Rausim PIN")) }
        }
    }
}
