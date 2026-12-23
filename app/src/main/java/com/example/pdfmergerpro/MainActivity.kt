package com.example.pdfmergerpro

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.content.Intent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { App() } } }
    }
}

data class Picked(val uri: Uri, val name: String)

@Composable
fun App() {
    val ctx = LocalContext.current
    var loggedIn by remember { mutableStateOf(Backend.ready(ctx) && Backend.loggedIn) }
    var screen by remember { mutableStateOf<Boolean?>(null) } // null=home, false=merge, true=carbon
    var admin by remember { mutableStateOf(false) }
    val s = screen
    if (!Backend.ready(ctx)) SetupNeeded()
    else if (!loggedIn) AuthScreen { loggedIn = true }
    else if (admin) AdminScreen { admin = false }
    else if (s == null) Home(onPick = { screen = it }, onAdmin = { admin = true }, onLogout = { Backend.logout(); loggedIn = false })
    else MergeScreen(carbon = s) { screen = null }
}

@Composable
fun SetupNeeded() {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Setup baaki hai", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Text("Login ke liye Firebase chahiye. google-services.json file app folder mein daal kar app dobara build karein.")
    }
}

@Composable
fun AuthScreen(onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(0) } // 0 login, 1 signup, 2 forgot
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(110.dp))
        Spacer(Modifier.height(12.dp))
        Text(
            when (mode) { 0 -> "Login"; 1 -> "Naya account banayein"; else -> "Password bhool gaye?" },
            style = MaterialTheme.typography.headlineSmall
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = email, onValueChange = { email = it }, singleLine = true,
            label = { Text("Email (User ID)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth()
        )
        if (mode != 2) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = pass, onValueChange = { pass = it }, singleLine = true,
                label = { Text("Password") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(16.dp))
        Button(
            enabled = !busy && email.isNotBlank() && (mode == 2 || pass.isNotEmpty()),
            modifier = Modifier.fillMaxWidth().height(50.dp),
            onClick = {
                scope.launch {
                    busy = true; msg = ""
                    try {
                        when (mode) {
                            0 -> { Backend.login(email, pass); onDone() }
                            1 -> {
                                if (pass.length < 6) throw IllegalArgumentException("Password kam se kam 6 akshar ka rakhein")
                                Backend.signUp(email, pass); onDone()
                            }
                            else -> { Backend.reset(email); msg = "Password reset link email par bhej diya gaya hai. Spam folder bhi dekhein." }
                        }
                    } catch (e: Exception) {
                        msg = e.message ?: "Kuch galat hua"
                    } finally { busy = false }
                }
            }
        ) { Text(when (mode) { 0 -> "Login"; 1 -> "Account banayein"; else -> "Reset link bhejein" }) }
        if (msg.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(msg) }
        Spacer(Modifier.height(8.dp))
        if (mode == 0) {
            TextButton(onClick = { mode = 2; msg = "" }) { Text("Forgot password?") }
            TextButton(onClick = { mode = 1; msg = "" }) { Text("Naya account banayein") }
        } else {
            TextButton(onClick = { mode = 0; msg = "" }) { Text("← Login par wapas") }
        }
    }
}

@Composable
fun Home(onPick: (Boolean) -> Unit, onAdmin: () -> Unit, onLogout: () -> Unit) {
    var bal by remember { mutableStateOf<Long?>(null) }
    var refresh by remember { mutableStateOf(0) }
    var showRecharge by remember { mutableStateOf(false) }
    LaunchedEffect(refresh) { bal = runCatching { Backend.balance() }.getOrNull() }

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Wallet: ₹${bal ?: "-"}", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { refresh++ }) { Text("↻") }
            }
            TextButton(onClick = onLogout) { Text("Logout") }
        }
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(120.dp))
            Spacer(Modifier.height(8.dp))
            Text("PDF Merger Pro", style = MaterialTheme.typography.headlineMedium)
            Text("Har merge par ₹1 wallet se katega")
            Spacer(Modifier.height(24.dp))
            Button(onClick = { onPick(false) }, modifier = Modifier.fillMaxWidth().height(64.dp)) { Text("Merge PDF") }
            Spacer(Modifier.height(16.dp))
            Button(onClick = { onPick(true) }, modifier = Modifier.fillMaxWidth().height(64.dp)) { Text("Merge PDF with Carbon Black") }
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { showRecharge = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Wallet recharge") }
            if (Backend.email.equals(Config.ADMIN_EMAIL, ignoreCase = true)) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onAdmin) { Text("Admin: pending recharge") }
            }
        }
    }
    if (showRecharge) RechargeDialog(onDismiss = { showRecharge = false; refresh++ })
}

@Composable
fun RechargeDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var upi by remember { mutableStateOf(Config.UPI_ID) }
    LaunchedEffect(Unit) { upi = runCatching { Backend.getUpi() }.getOrDefault(Config.UPI_ID) }
    var amount by remember { mutableStateOf("") }
    var utr by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Wallet recharge") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("1. Amount chunein (kam se kam ₹1)")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(10, 20, 50, 100).forEach { v ->
                        OutlinedButton(
                            onClick = { amount = v.toString() },
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) { Text("₹$v") }
                    }
                }
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it.filter(Char::isDigit) }, singleLine = true,
                    label = { Text("Amount (₹)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Spacer(Modifier.height(8.dp))
                Text("2. UPI se payment karein")
                Text("UPI ID: ${upi}", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { clip.setText(AnnotatedString(upi)); msg = "UPI ID copy ho gayi" }) { Text("Copy ID") }
                    Button(onClick = {
                        val a = amount.toLongOrNull() ?: 0L
                        if (a < 1) { msg = "Pehle amount likhein" } else {
                            val uri = Uri.parse(
                                "upi://pay?pa=${upi}&pn=${Uri.encode(Config.PAYEE_NAME)}&am=$a&cu=INR&tn=Wallet+recharge"
                            )
                            runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, uri), "UPI app chunein")) }
                                .onFailure { msg = "UPI app nahi khuli. UPI ID copy karke khud payment karein." }
                        }
                    }) { Text("Pay with UPI") }
                }
                Spacer(Modifier.height(8.dp))
                Text("3. Payment ke baad 12 ank ka UTR / Transaction ID likhein")
                OutlinedTextField(
                    value = utr, onValueChange = { utr = it.filter(Char::isDigit).take(12) }, singleLine = true,
                    label = { Text("UTR (12 ank)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                if (msg.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(msg) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && !sent, onClick = {
                val a = amount.toLongOrNull() ?: 0L
                if (a < 1) { msg = "Kam se kam ₹1 likhein"; return@TextButton }
                if (utr.length != 12) { msg = "UTR 12 ank ka hona chahiye"; return@TextButton }
                scope.launch {
                    busy = true
                    try {
                        Backend.requestTopup(a, utr); sent = true
                        msg = "Request bhej di gayi ✓ Admin ke approve karte hi balance judega."
                    } catch (e: Exception) { msg = e.message ?: "Error" } finally { busy = false }
                }
            }) { Text("Request bhejein") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun AdminScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Backend.Topup>>(emptyList()) }
    var msg by remember { mutableStateOf("Loading...") }
    var reload by remember { mutableStateOf(0) }
    var upi by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { upi = runCatching { Backend.getUpi() }.getOrDefault(Config.UPI_ID) }
    LaunchedEffect(reload) {
        try {
            list = Backend.pendingTopups()
            msg = if (list.isEmpty()) "Koi pending request nahi" else ""
        } catch (e: Exception) { msg = "Error: ${e.message}" }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Back") }
            Text("Pending recharge", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { reload++ }) { Text("Refresh") }
        }
        OutlinedTextField(
            value = upi, onValueChange = { upi = it.trim() }, singleLine = true,
            label = { Text("Recharge UPI ID (users ko yahi dikhegi)") }, modifier = Modifier.fillMaxWidth()
        )
        Button(enabled = upi.contains("@"), onClick = {
            scope.launch {
                try { Backend.setUpi(upi); msg = "UPI ID update ho gayi ✓" } catch (e: Exception) { msg = e.message ?: "Error" }
            }
        }) { Text("UPI ID save karein") }
        Spacer(Modifier.height(8.dp))
        Text("Bank/UPI app mein UTR match karne ke baad hi Approve dabayein.")
        if (msg.isNotEmpty()) Text(msg)
        LazyColumn(Modifier.weight(1f)) {
            items(list) { t ->
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(t.email)
                    Text("₹${t.amount}   UTR: ${t.utr}", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                try { Backend.decide(t, true); msg = "Approved ✓"; reload++ } catch (e: Exception) { msg = e.message ?: "Error" }
                            }
                        }) { Text("Approve") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                try { Backend.decide(t, false); msg = "Rejected"; reload++ } catch (e: Exception) { msg = e.message ?: "Error" }
                            }
                        }) { Text("Reject") }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MergeScreen(carbon: Boolean, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val files = remember { mutableStateListOf<Picked>() }
    var level by remember { mutableStateOf(Level.MEDIUM) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var status by remember { mutableStateOf("") }
    val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var pageNumbers by remember { mutableStateOf(prefs.getBoolean("page_numbers", false)) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { files += Picked(it, PdfTools.nameOf(ctx, it)) }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { dest ->
        if (dest != null) scope.launch {
            busy = true; progress = 0f; savedUri = null; status = "Processing..."
            try {
                if (Backend.balance() < 1) throw IllegalStateException("Balance kam hai. Pehle wallet recharge karein.")
                PdfTools.run(ctx, files.map { it.uri }, dest, if (carbon) level else null, pageNumbers) { progress = it }
                Backend.change(-1L) // ₹1 sirf merge kamyab hone ke baad katta hai
                savedUri = dest
                status = "Saved successfully ✓ (₹1 wallet se kata)"
            } catch (e: Throwable) {
                status = "Error: ${e.message}"
            } finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { picker.launch(arrayOf("application/pdf")) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !busy) { Text("← Back") }
            Text(if (carbon) "Merge PDF with Carbon Black" else "Merge PDF", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { picker.launch(arrayOf("application/pdf")) }, enabled = !busy) { Text("+ Add PDFs") }
        LazyColumn(Modifier.weight(1f).padding(vertical = 8.dp)) {
            itemsIndexed(files) { i, f ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ${f.name}", Modifier.weight(1f), maxLines = 1)
                    TextButton(enabled = !busy && i > 0, onClick = { files.add(i - 1, files.removeAt(i)) }) { Text("↑") }
                    TextButton(enabled = !busy && i < files.size - 1, onClick = { files.add(i + 1, files.removeAt(i)) }) { Text("↓") }
                    TextButton(enabled = !busy, onClick = { files.removeAt(i) }) { Text("✕") }
                }
            }
        }
        if (carbon) {
            Text("Cleaning intensity")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Level.values().forEach { l ->
                    FilterChip(selected = level == l, onClick = { level = l }, label = { Text(l.label) }, enabled = !busy)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = pageNumbers, onCheckedChange = { pageNumbers = it; prefs.edit().putBoolean("page_numbers", it).apply() }, enabled = !busy)
            Text("Page number likhein (har page ke upar right mein)")
        }
        if (busy) { LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp)) }
        if (status.isNotEmpty()) Text(status)
        savedUri?.let { u ->
            OutlinedButton(onClick = {
                runCatching {
                    ctx.startActivity(
                        Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/pdf")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    )
                }.onFailure { status = "PDF kholne ke liye koi PDF viewer app nahi mili" }
            }, modifier = Modifier.fillMaxWidth()) { Text("Open PDF") }
        }
        Button(
            onClick = { saver.launch(if (carbon) "merged_clean.pdf" else "merged.pdf") },
            enabled = files.size >= 1 && !busy,
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { Text("Merge & Save (₹1)") }
    }
}
