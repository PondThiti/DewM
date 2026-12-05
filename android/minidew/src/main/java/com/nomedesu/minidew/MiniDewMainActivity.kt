package com.nomedesu.minidew

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nomedesu.minidew.engine.ConsoleLevel
import com.nomedesu.minidew.engine.ConsoleLine
import com.nomedesu.minidew.engine.MiniDewLoadSession
import com.nomedesu.minidew.engine.MiniDewModEngine
import com.nomedesu.minidew.ui.ConsoleError
import com.nomedesu.minidew.ui.ConsoleText
import com.nomedesu.minidew.ui.ConsoleTrace
import com.nomedesu.minidew.ui.ConsoleWarn
import com.nomedesu.minidew.ui.MiniDewTheme
import com.nomedesu.minidew.ui.MintContainer
import com.nomedesu.minidew.ui.MintNeon
import com.nomedesu.minidew.ui.MintSoft
import com.nomedesu.minidew.ui.ObsidianBg
import com.nomedesu.minidew.ui.ObsidianBorder
import com.nomedesu.minidew.ui.ObsidianCard
import com.nomedesu.minidew.ui.ObsidianSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MiniDewMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MiniDewTheme {
                MiniDewConsoleScreen()
            }
        }
    }
}

@Composable
private fun MiniDewConsoleScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var session by remember { mutableStateOf<MiniDewLoadSession?>(null) }
    var consoleLines by remember { mutableStateOf<List<ConsoleLine>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var commandText by remember { mutableStateOf("") }
    var hasStorage by remember { mutableStateOf(MiniDewModEngine.hasStorageAccess(context)) }

    fun nowTs(): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

    fun appendLine(level: ConsoleLevel, source: String, message: String) {
        consoleLines = consoleLines + ConsoleLine(nowTs(), level, source, message)
    }

    fun reloadSession() {
        scope.launch {
            isLoading = true
            hasStorage = MiniDewModEngine.hasStorageAccess(context)
            val result = withContext(Dispatchers.IO) {
                MiniDewModEngine.runBootSequence(context)
            }
            session = result
            consoleLines = result.consoleLines
            isLoading = false
        }
    }

    fun launchStardewGame() {
        val pkg = session?.healthReport?.game?.packageName ?: "com.chucklefish.stardewvalley"
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent != null) {
            appendLine(ConsoleLevel.ALERT, "MiniDew", "Launching Stardew Valley ($pkg)…")
            runCatching { context.startActivity(intent) }.onFailure { err ->
                appendLine(ConsoleLevel.ERROR, "MiniDew", "Failed to launch game: ${err.message}")
            }
        } else {
            appendLine(ConsoleLevel.ERROR, "MiniDew", "Stardew Valley ($pkg) is not installed on this device.")
            Toast.makeText(context, "Stardew Valley is not installed", Toast.LENGTH_SHORT).show()
        }
    }

    fun openDewMCompanion() {
        val intent = context.packageManager.getLaunchIntentForPackage("com.nomedesu.dewm")
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent != null) {
            runCatching { context.startActivity(intent) }
        } else {
            appendLine(ConsoleLevel.WARN, "MiniDew", "Dew-M companion app (com.nomedesu.dewm) not found.")
        }
    }

    fun executeCommand(raw: String) {
        val cmd = raw.trim()
        if (cmd.isEmpty()) return
        appendLine(ConsoleLevel.TRACE, "User", "> $cmd")
        when (cmd.lowercase()) {
            "help", "?" -> {
                appendLine(ConsoleLevel.INFO, "MiniDew", "Available commands:")
                appendLine(ConsoleLevel.INFO, "MiniDew", "  help   - Show available console commands")
                appendLine(ConsoleLevel.INFO, "MiniDew", "  list   - List loaded mods, content packs, and skipped mods")
                appendLine(ConsoleLevel.INFO, "MiniDew", "  diag   - Show Stardew Valley APK & 16KB / POCO compatibility report")
                appendLine(ConsoleLevel.INFO, "MiniDew", "  reload - Rescan /storage/emulated/0/DewM/Mods & rebuild dependency graph")
                appendLine(ConsoleLevel.INFO, "MiniDew", "  launch - Launch Stardew Valley")
                appendLine(ConsoleLevel.INFO, "MiniDew", "  clear  - Clear console output")
            }

            "list", "mods" -> {
                val s = session
                if (s == null) {
                    appendLine(ConsoleLevel.WARN, "MiniDew", "Session not loaded yet.")
                } else {
                    appendLine(ConsoleLevel.INFO, "MiniDew", "Loaded ${s.loadedCodeMods.size} code mod(s), ${s.loadedContentPacks.size} content pack(s), ${s.skippedMods.size} skipped:")
                    s.loadedCodeMods.forEach { m ->
                        appendLine(ConsoleLevel.INFO, "Mod", "  [CODE] ${m.name} v${m.version} (${m.uniqueId}) -> ${m.entryDll}")
                    }
                    s.loadedContentPacks.forEach { p ->
                        appendLine(ConsoleLevel.INFO, "Pack", "  [PACK] ${p.name} v${p.version} (${p.uniqueId}) -> for ${p.contentPackFor?.uniqueId}")
                    }
                    s.skippedMods.forEach { sk ->
                        appendLine(ConsoleLevel.WARN, "Skip", "  [SKIP] ${sk.name}: ${sk.reason}")
                    }
                }
            }

            "diag", "check" -> {
                val h = session?.healthReport
                if (h == null) {
                    appendLine(ConsoleLevel.WARN, "Compat", "Diagnostics unavailable.")
                } else {
                    appendLine(ConsoleLevel.INFO, "Compat", "Game: ${h.game?.packageName ?: "Not Installed"} v${h.game?.versionName ?: "-"}")
                    appendLine(ConsoleLevel.INFO, "Compat", "arm64 libs: ${h.arm64LibCount} | ELF <16KB: ${h.elfUnder16KbLibs.size} | Compressed .so: ${h.compressedNativeLibs.size} | ZIP unaligned 16KB: ${h.unaligned16KbZipCount}")
                    h.criticalIssues.forEach { appendLine(ConsoleLevel.ERROR, "Compat", it) }
                    h.warnings.forEach { appendLine(ConsoleLevel.WARN, "Compat", it) }
                    if (h.isCleanAndUniversal) {
                        appendLine(ConsoleLevel.ALERT, "Compat", "All 16KB & device compatibility checks passed!")
                    }
                }
            }

            "reload" -> reloadSession()
            "launch", "play" -> launchStardewGame()
            "clear", "cls" -> consoleLines = emptyList()
            else -> appendLine(ConsoleLevel.WARN, "MiniDew", "Unknown command '$cmd'. Type 'help' for commands.")
        }
        commandText = ""
    }

    LaunchedEffect(Unit) {
        reloadSession()
    }

    LaunchedEffect(consoleLines.size) {
        if (consoleLines.isNotEmpty()) {
            listState.animateScrollToItem(consoleLines.lastIndex)
        }
    }

    Scaffold(
        containerColor = ObsidianBg
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. MiniDew Black & Mint Chicken Hero Header
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianCard),
                border = BorderStroke(1.dp, ObsidianBorder),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(R.drawable.minidew_logo),
                        contentDescription = "MiniDew Logo",
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.5.dp, MintNeon, RoundedCornerShape(14.dp))
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "MiniDew",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MintNeon
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .background(MintContainer, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "v${MiniDewModEngine.APP_VERSION}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MintSoft,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.minidew_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = ConsoleTrace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val s = session
                        val modCount = (s?.loadedCodeMods?.size ?: 0) + (s?.loadedContentPacks?.size ?: 0)
                        val gameTag = s?.healthReport?.game?.let { "SDV v${it.versionName}" } ?: "No Game"
                        val compatColor = when {
                            s == null -> ConsoleTrace
                            s.healthReport.criticalIssues.isNotEmpty() -> ConsoleError
                            s.healthReport.warnings.isNotEmpty() -> ConsoleWarn
                            else -> MintNeon
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Mods: $modCount",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MintSoft
                            )
                            Text(
                                text = "• $gameTag",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = ConsoleText
                            )
                            Text(
                                text = if (s?.healthReport?.criticalIssues?.isNotEmpty() == true) "• APK Issue" else "• 16KB Safe",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = compatColor
                            )
                        }
                    }
                    IconButton(onClick = {
                        val all = consoleLines.joinToString("\n") { it.format() }
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("MiniDew Log", all))
                        Toast.makeText(context, "Copied MiniDew console log", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = stringResource(R.string.minidew_copy_log),
                            tint = MintSoft
                        )
                    }
                }
            }

            // 2. Android 11+ All Files Access Banner if missing
            if (!hasStorage) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF2B1C12)),
                    border = BorderStroke(1.dp, ConsoleWarn),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.minidew_storage_needed),
                            style = MaterialTheme.typography.bodySmall,
                            color = ConsoleWarn
                        )
                        Button(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    runCatching { context.startActivity(intent) }.onFailure {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        }
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MintNeon, contentColor = ObsidianBg)
                        ) {
                            Text(stringResource(R.string.minidew_grant_storage), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // 3. StardewModdingAPI-style Live Terminal Console
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
                border = BorderStroke(1.dp, ObsidianBorder),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ObsidianCard)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = null,
                            tint = MintNeon,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "MiniDew Console (StardewModdingAPI-style)",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = MintSoft
                        )
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        items(consoleLines) { line ->
                            val color = when (line.level) {
                                ConsoleLevel.TRACE -> ConsoleTrace
                                ConsoleLevel.INFO -> ConsoleText
                                ConsoleLevel.WARN -> ConsoleWarn
                                ConsoleLevel.ERROR -> ConsoleError
                                ConsoleLevel.ALERT -> MintNeon
                            }
                            Text(
                                text = line.format(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                lineHeight = 15.sp,
                                color = color
                            )
                        }
                    }
                }
            }

            // 4. Interactive Console Command Input
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = commandText,
                    onValueChange = { commandText = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.minidew_cmd_hint),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        color = MintSoft
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MintNeon,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedContainerColor = ObsidianSurface,
                        unfocusedContainerColor = ObsidianSurface
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { executeCommand(commandText) }),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { executeCommand(commandText) },
                    modifier = Modifier
                        .size(48.dp)
                        .background(MintContainer, RoundedCornerShape(12.dp))
                        .border(1.dp, MintNeon, RoundedCornerShape(12.dp))
                ) {
                    Icon(Icons.Default.Send, contentDescription = "Run", tint = MintNeon)
                }
            }

            // 5. Primary Launch & Quick Action Controls
            Button(
                onClick = { launchStardewGame() },
                enabled = !isLoading,
                colors = ButtonDefaults.buttonColors(containerColor = MintNeon, contentColor = ObsidianBg),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.minidew_launch_game),
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { reloadSession() },
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = MintSoft)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.minidew_reload), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MintSoft)
                }
                OutlinedButton(
                    onClick = { executeCommand("diag") },
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp), tint = MintSoft)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.minidew_diag), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MintSoft)
                }
                OutlinedButton(
                    onClick = { openDewMCompanion() },
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp), tint = MintSoft)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.minidew_open_dewm), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MintSoft)
                }
            }
        }
    }
}
