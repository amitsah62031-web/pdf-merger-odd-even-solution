package com.example.pdfmergerpro

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    var mode by remember { mutableStateOf<Boolean?>(null) } // null=home, false=merge, true=carbon
    val m = mode
    if (m == null) Home { mode = it } else MergeScreen(carbon = m) { mode = null }
}

@Composable
fun Home(onPick: (Boolean) -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("PDF Merger Pro", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(32.dp))
        Button(onClick = { onPick(false) }, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Text("Merge PDF")
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = { onPick(true) }, modifier = Modifier.fillMaxWidth().height(64.dp)) {
            Text("Merge PDF with Carbon Black")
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

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { files += Picked(it, PdfTools.nameOf(ctx, it)) }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { dest ->
        if (dest != null) scope.launch {
            busy = true; progress = 0f; status = "Processing..."
            try {
                PdfTools.run(ctx, files.map { it.uri }, dest, if (carbon) level else null) { progress = it }
                status = "Saved successfully ✓"
            } catch (e: Throwable) {
                status = "Error: ${e.message}"
            } finally { busy = false }
        }
    }
    // File manager opens as soon as the screen opens
    LaunchedEffect(Unit) { picker.launch(arrayOf("application/pdf")) }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !busy) { Text("← Back") }
            Text(if (carbon) "Merge PDF with Carbon Black" else "Merge PDF",
                style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { picker.launch(arrayOf("application/pdf")) }, enabled = !busy) {
            Text("+ Add PDFs")
        }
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
                    FilterChip(selected = level == l, onClick = { level = l },
                        label = { Text(l.label) }, enabled = !busy)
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
        ) { Text("Merge & Save") }
    }
}
