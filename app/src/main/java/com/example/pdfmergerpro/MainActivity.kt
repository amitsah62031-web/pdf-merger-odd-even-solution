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
        Notifier.schedule(this)
    }

    override fun onStart() {
        super.onStart()
        Notifier.checkNow(this)
    }
}

data class Picked(val uri: Uri, val name: String)

@Composable
fun App() {
    val ctx = LocalContext.current
    var loggedIn by remember { mutableStateOf(Backend.ready(ctx) && Backend.loggedIn) }
    var screen by remember { mutableStateOf<Boolean?>(null) } // null=home, false=merge, true=carbon
    var adminPage by remember { mutableStateOf(0) } // 0 none, 1 recharge requests, 2 app update
    var update by remember { mutableStateOf<Backend.UpdateInfo?>(null) }
    var later by remember { mutableStateOf(false) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(loggedIn) {
        if (loggedIn && android.os.Build.VERSION.SDK_INT >= 33) {
            notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(loggedIn) {
        if (loggedIn && Backend.ready(ctx)) {
            val info = runCatching { Backend.getUpdate() }.getOrNull()
            if (info != null && info.apkUrl.isNotBlank() && info.versionCode > Backend.currentVersion(ctx)) update = info
        }
    }
    val s = screen
    val u = update
    val isAdminUser = loggedIn && Backend.email.equals(Config.ADMIN_EMAIL, ignoreCase = true)
    if (!Backend.ready(ctx)) SetupNeeded()
    else if (!loggedIn) AuthScreen { loggedIn = true }
    else if (u != null && u.mandatory && !isAdminUser) UpdateScreen(u)
    else if (adminPage == 1) AdminScreen { adminPage = 0 }
    else if (adminPage == 2) AdminUpdateScreen { adminPage = 0 }
    else if (adminPage == 3) HistoryScreen { adminPage = 0 }
    else if (adminPage == 4) SupportScreen { adminPage = 0 }
    else if (adminPage == 5) AdminInfoScreen { adminPage = 0 }
    else if (s == null) Home(
        onPick = { screen = it }, onAdmin = { adminPage = 1 }, onAdminUpdate = { adminPage = 2 },
        onHistory = { adminPage = 3 }, onSupport = { adminPage = 4 }, onAdminInfo = { adminPage = 5 },
        onLogout = { Backend.logout(); loggedIn = false; update = null }
    )
    else MergeScreen(carbon = s) { screen = null }

    if (loggedIn && u != null && !u.mandatory && !later) UpdateDialog(u) { later = true }
}

@Composable
fun SetupNeeded() {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Setup required", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Text("Firebase is required for login. Add the google-services.json file to the app folder and rebuild the app.")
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
            when (mode) { 0 -> "Login"; 1 -> "Create new account"; else -> "Forgot your password?" },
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
                                if (pass.length < 6) throw IllegalArgumentException("Password must be at least 6 characters")
                                Backend.signUp(email, pass); onDone()
                            }
                            else -> { Backend.reset(email); msg = "Password reset link sent to your email. Please check your spam folder too." }
                        }
                    } catch (e: Exception) {
                        msg = e.message ?: "Something went wrong"
                    } finally { busy = false }
                }
            }
        ) { Text(when (mode) { 0 -> "Login"; 1 -> "Create account"; else -> "Send reset link" }) }
        if (msg.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(msg) }
        Spacer(Modifier.height(8.dp))
        if (mode == 0) {
            TextButton(onClick = { mode = 2; msg = "" }) { Text("Forgot password?") }
            TextButton(onClick = { mode = 1; msg = "" }) { Text("Create new account") }
        } else {
            TextButton(onClick = { mode = 0; msg = "" }) { Text("← Back to Login") }
        }
    }
}

@Composable
fun Home(
    onPick: (Boolean) -> Unit, onAdmin: () -> Unit, onAdminUpdate: () -> Unit,
    onHistory: () -> Unit, onSupport: () -> Unit, onAdminInfo: () -> Unit, onLogout: () -> Unit
) {
    var bal by remember { mutableStateOf<Long?>(null) }
    var refresh by remember { mutableStateOf(0) }
    var showRecharge by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    LaunchedEffect(refresh) {
        bal = runCatching { Backend.balance() }.getOrNull()
        notice = runCatching { Backend.getNotice() }.getOrDefault("")
    }

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        if (notice.isNotBlank()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("📢 Notice", style = MaterialTheme.typography.titleSmall)
                    Text(notice)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Wallet: ₹${bal ?: "-"}", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { refresh++ }) { Text("↻") }
            }
            TextButton(onClick = onLogout) { Text("Logout") }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(120.dp))
            Spacer(Modifier.height(8.dp))
            Text("PDF Merger Pro", style = MaterialTheme.typography.headlineMedium)
            Text("₹1 is deducted from your wallet for each merge")
            Spacer(Modifier.height(24.dp))
            Button(onClick = { onPick(false) }, modifier = Modifier.fillMaxWidth().height(64.dp)) { Text("Merge PDF") }
            Spacer(Modifier.height(16.dp))
            Button(onClick = { onPick(true) }, modifier = Modifier.fillMaxWidth().height(64.dp)) { Text("Merge PDF with Carbon Black") }
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { showRecharge = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Wallet recharge") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onHistory, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Wallet history") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSupport, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Support") }
            if (Backend.email.equals(Config.ADMIN_EMAIL, ignoreCase = true)) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onAdmin) { Text("Admin: pending recharge") }
                TextButton(onClick = onAdminUpdate) { Text("Admin: app update") }
                TextButton(onClick = onAdminInfo) { Text("Admin: notice & support") }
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
                Text("1. Choose amount (minimum ₹1)")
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
                Text("2. Pay using UPI")
                Text("UPI ID: ${upi}", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { clip.setText(AnnotatedString(upi)); msg = "UPI ID copied" }) { Text("Copy ID") }
                    Button(onClick = {
                        val a = amount.toLongOrNull() ?: 0L
                        if (a < 1) { msg = "Enter the amount first" } else {
                            val uri = Uri.parse(
                                "upi://pay?pa=${upi}&pn=${Uri.encode(Config.PAYEE_NAME)}&am=$a&cu=INR&tn=Wallet+recharge"
                            )
                            runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, uri), "Choose a UPI app")) }
                                .onFailure { msg = "Could not open a UPI app. Copy the UPI ID and pay manually." }
                        }
                    }) { Text("Pay with UPI") }
                }
                Spacer(Modifier.height(8.dp))
                Text("3. After paying, enter the 12-digit UTR / Transaction ID")
                OutlinedTextField(
                    value = utr, onValueChange = { utr = it.filter(Char::isDigit).take(12) }, singleLine = true,
                    label = { Text("UTR (12 digits)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                if (msg.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(msg) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && !sent, onClick = {
                val a = amount.toLongOrNull() ?: 0L
                if (a < 1) { msg = "Enter at least ₹1"; return@TextButton }
                if (utr.length != 12) { msg = "UTR must be 12 digits"; return@TextButton }
                scope.launch {
                    busy = true
                    try {
                        Backend.requestTopup(a, utr); sent = true
                        msg = "Request sent ✓ Your balance will be added once the admin approves it."
                    } catch (e: Exception) { msg = e.message ?: "Error" } finally { busy = false }
                }
            }) { Text("Submit request") }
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
            msg = if (list.isEmpty()) "No pending requests" else ""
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
            label = { Text("Recharge UPI ID (shown to users)") }, modifier = Modifier.fillMaxWidth()
        )
        Button(enabled = upi.contains("@"), onClick = {
            scope.launch {
                try { Backend.setUpi(upi); msg = "UPI ID updated ✓" } catch (e: Exception) { msg = e.message ?: "Error" }
            }
        }) { Text("Save UPI ID") }
        Spacer(Modifier.height(8.dp))
        Text("Tap Approve only after matching the UTR in your bank/UPI app.")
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
                if (Backend.balance() < 1) throw IllegalStateException("Insufficient balance. Please recharge your wallet first.")
                PdfTools.run(ctx, files.map { it.uri }, dest, if (carbon) level else null, pageNumbers) { progress = it }
                Backend.change(-1L, if (carbon) "Merge PDF with Carbon Black" else "Merge PDF")
                savedUri = dest
                status = "Saved successfully ✓ (₹1 deducted from wallet)"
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
            Text("Add page numbers (top right of every page)")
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
                }.onFailure { status = "No PDF viewer app found to open the file" }
            }, modifier = Modifier.fillMaxWidth()) { Text("Open PDF") }
        }
        Button(
            onClick = { saver.launch(if (carbon) "merged_clean.pdf" else "merged.pdf") },
            enabled = files.size >= 1 && !busy,
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { Text("Merge & Save (₹1)") }
    }
}


fun directLink(url: String): String {
    val m = Regex("/file/d/([^/?]+)").find(url) ?: Regex("[?&]id=([^&]+)").find(url)
    return if (url.contains("drive.google.com") && m != null)
        "https://drive.google.com/uc?export=download&id=${m.groupValues[1]}" else url
}

fun openLink(ctx: android.content.Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(directLink(url.trim())))) }
}

@Composable
fun UpdateScreen(info: Backend.UpdateInfo) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(110.dp))
        Spacer(Modifier.height(16.dp))
        Text("Update required", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(info.message.ifBlank { "A new version of the app is available. Please update to continue." })
        Spacer(Modifier.height(16.dp))
        Button(onClick = { openLink(ctx, info.apkUrl) }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Update now") }
        Spacer(Modifier.height(8.dp))
        Text("After the download finishes, open the APK file and tap Install. It will replace the old version.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun UpdateDialog(info: Backend.UpdateInfo, onLater: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("Update available") },
        text = { Text(info.message.ifBlank { "A new version of the app is available." }) },
        confirmButton = { TextButton(onClick = { openLink(ctx, info.apkUrl) }) { Text("Update now") } },
        dismissButton = { TextButton(onClick = onLater) { Text("Later") } }
    )
}

@Composable
fun AdminUpdateScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var mandatory by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        runCatching { Backend.getUpdate() }.getOrNull()?.let {
            code = it.versionCode.toString(); name = it.versionName; link = it.apkUrl
            message = it.message; mandatory = it.mandatory
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        TextButton(onClick = onBack) { Text("← Back") }
        Text("App update", style = MaterialTheme.typography.titleMedium)
        Text("Version code of this installed app: ${Backend.currentVersion(ctx)}")
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = code, onValueChange = { code = it.filter(Char::isDigit).take(9) }, singleLine = true,
            label = { Text("Latest version code (build number)") }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
        )
        OutlinedTextField(
            value = name, onValueChange = { name = it }, singleLine = true,
            label = { Text("Version name (optional)") }, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = link, onValueChange = { link = it.trim() },
            label = { Text("APK download link (Google Drive etc.)") }, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = message, onValueChange = { message = it },
            label = { Text("Message for users (optional)") }, modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = mandatory, onCheckedChange = { mandatory = it })
            Spacer(Modifier.width(8.dp))
            Text(if (mandatory) "Mandatory: users must update to continue" else "Optional: users can skip")
        }
        Spacer(Modifier.height(8.dp))
        Button(
            enabled = code.isNotEmpty() && link.startsWith("http"),
            onClick = {
                scope.launch {
                    try {
                        Backend.setUpdate(Backend.UpdateInfo(code.toLong(), name.trim(), link, mandatory, message.trim()))
                        msg = "Update info saved ✓"
                    } catch (e: Exception) { msg = e.message ?: "Error" }
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { Text("Save") }
        if (msg.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(msg) }
        Spacer(Modifier.height(12.dp))
        Text(
            "To remove an update notice, set the version code equal to the installed version. Admin accounts are never blocked by a mandatory update.",
            style = MaterialTheme.typography.bodySmall
        )
    }
}


fun startSafe(ctx: android.content.Context, i: Intent) { runCatching { ctx.startActivity(i) } }

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    var txns by remember { mutableStateOf<List<Backend.Txn>>(emptyList()) }
    var reqs by remember { mutableStateOf<List<Backend.MyTopup>>(emptyList()) }
    var msg by remember { mutableStateOf("Loading...") }
    LaunchedEffect(Unit) {
        try {
            txns = Backend.history(); reqs = Backend.myTopups()
            msg = if (txns.isEmpty() && reqs.isEmpty()) "No transactions yet" else ""
        } catch (e: Exception) { msg = "Error: ${e.message}" }
    }
    val fmt = remember { java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a", java.util.Locale.getDefault()) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Back") }
            Text("Wallet history", style = MaterialTheme.typography.titleMedium)
        }
        if (msg.isNotEmpty()) Text(msg)
        LazyColumn(Modifier.weight(1f)) {
            if (reqs.isNotEmpty()) {
                item { Text("Recharge requests", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 8.dp)) }
                items(reqs) { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("₹${r.amount}   UTR ${r.utr}")
                            Text(fmt.format(java.util.Date(r.at)), style = MaterialTheme.typography.bodySmall)
                        }
                        Text(r.status.replaceFirstChar { it.uppercase() })
                    }
                }
                item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            }
            if (txns.isNotEmpty()) {
                item { Text("Transactions", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 8.dp)) }
                items(txns) { t ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(t.note)
                            Text(fmt.format(java.util.Date(t.at)), style = MaterialTheme.typography.bodySmall)
                        }
                        Text(if (t.amount > 0) "+₹${t.amount}" else "-₹${-t.amount}")
                    }
                }
            }
        }
    }
}

@Composable
fun SupportScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var info by remember { mutableStateOf<Backend.Support?>(null) }
    var msg by remember { mutableStateOf("Loading...") }
    LaunchedEffect(Unit) {
        try { info = Backend.getSupport(); msg = "" } catch (e: Exception) { msg = "Error: ${e.message}" }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Back") }
            Text("Support", style = MaterialTheme.typography.titleMedium)
        }
        if (msg.isNotEmpty()) Text(msg)
        val s = info
        if (s != null) {
            if (s.phone.isBlank() && s.whatsapp.isBlank() && s.email.isBlank()) Text("Support details are not available yet.")
            if (s.phone.isNotBlank()) {
                Button(onClick = { startSafe(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:${s.phone}"))) },
                    modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Call: ${s.phone}") }
                Spacer(Modifier.height(8.dp))
            }
            if (s.whatsapp.isNotBlank()) {
                val d = s.whatsapp.filter(Char::isDigit)
                val full = if (d.length == 10) "91$d" else d
                Button(onClick = { startSafe(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$full"))) },
                    modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("WhatsApp: ${s.whatsapp}") }
                Spacer(Modifier.height(8.dp))
            }
            if (s.email.isNotBlank()) {
                Button(onClick = { startSafe(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${s.email}"))) },
                    modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Email: ${s.email}") }
            }
        }
    }
}

@Composable
fun AdminInfoScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var notice by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var wa by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        notice = runCatching { Backend.getNotice() }.getOrDefault("")
        runCatching { Backend.getSupport() }.getOrNull()?.let { phone = it.phone; wa = it.whatsapp; email = it.email }
    }
    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
        TextButton(onClick = onBack) { Text("← Back") }
        Text("Notice board", style = MaterialTheme.typography.titleMedium)
        Text("Shown at the top of the home screen. Leave empty to hide it.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = notice, onValueChange = { notice = it }, minLines = 3,
            label = { Text("Notice text") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            scope.launch {
                try { Backend.setNotice(notice); msg = "Notice saved ✓" } catch (e: Exception) { msg = e.message ?: "Error" }
            }
        }) { Text("Save notice") }
        Spacer(Modifier.height(16.dp))
        Text("Support details", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value = phone, onValueChange = { phone = it }, singleLine = true,
            label = { Text("Mobile number") }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        OutlinedTextField(value = wa, onValueChange = { wa = it }, singleLine = true,
            label = { Text("WhatsApp number") }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        OutlinedTextField(value = email, onValueChange = { email = it.trim() }, singleLine = true,
            label = { Text("Support email") }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        Text("Leave a field empty to hide that option.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            scope.launch {
                try { Backend.setSupport(Backend.Support(phone, wa, email)); msg = "Support details saved ✓" } catch (e: Exception) { msg = e.message ?: "Error" }
            }
        }) { Text("Save support details") }
        if (msg.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Text(msg) }
    }
}
