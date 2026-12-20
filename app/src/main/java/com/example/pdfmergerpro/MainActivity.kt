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
import androidx.compose.foundation.lazy.itemsIndexed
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
    val s = screen
    if (!Backend.ready(ctx)) SetupNeeded()
    else if (!loggedIn) AuthScreen { loggedIn = true }
    else if (s == null) Home(onPick = { screen = it }, onLogout = { Backend.logout(); loggedIn = false })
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
fun Home(onPick: (Boolean) -> Unit, onLogout: () -> Unit) {
    var bal by remember { mutableStateOf<Long?>(null) }
    var refresh by remember { mutableStateOf(0) }
    var showRecharge by remember { mutableStateOf(false) }
    LaunchedEffect(refresh) { bal = runCatching { Backend.balance() }.getOrNull() }

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Wallet: ₹${bal ?: "-"}", style = MaterialTheme.typography.titleMedium)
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
        }
    }
    if (showRecharge) RechargeDialog(onDismiss = { showRecharge = false }, onAdded = { showRecharge = false; refresh++ })
}

@Composable
fun RechargeDialog(onDismiss: () -> Unit, onAdded: () -> Unit) {
    val scope = rememberCoroutineScope()
    var amount by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Wallet recharge") },
        text = {
            Column {
                Text("Test mode: abhi asli paisa nahi katega.")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it.filter(Char::isDigit) }, singleLine = true,
                    label = { Text("Amount (₹, kam se kam 1)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                if (msg.isNotEmpty()) Text(msg)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                val a = amount.toLongOrNull() ?: 0L
                if (a < 1) { msg = "Kam se kam ₹1 daalein"; return@TextButton }
                scope.launch {
                    busy = true
                    try { Backend.change(a); onAdded() } catch (e: Exception) { msg = e.message ?: "Error" } finally { busy = false }
                }
            }) { Text("Add") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } }
    )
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

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { files += Picked(it, PdfTools.nameOf(ctx, it)) }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { dest ->
        if (dest != null) scope.launch {
            busy = true; progress = 0f; status = "Processing..."
            var charged = false
            try {
                Backend.change(-1L); charged = true // ₹1 per merge
                PdfTools.run(ctx, files.map { it.uri }, dest, if (carbon) level else null) { progress = it }
                status = "Saved successfully ✓ (₹1 wallet se kata)"
            } catch (e: Throwable) {
                if (charged) runCatching { Backend.change(1L) } // refund on failure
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
        if (busy) { LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp)) }
        if (status.isNotEmpty()) Text(status)
        Button(
            onClick = { saver.launch(if (carbon) "merged_clean.pdf" else "merged.pdf") },
            enabled = files.size >= 1 && !busy,
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { Text("Merge & Save (₹1)") }
    }
}
