package com.nomedesu.minidew.engine

import android.content.Context
import android.os.Build
import android.os.Environment
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

enum class ConsoleLevel {
    TRACE,
    INFO,
    WARN,
    ERROR,
    ALERT
}

data class ConsoleLine(
    val timestamp: String,
    val level: ConsoleLevel,
    val source: String,
    val message: String
) {
    fun format(): String {
        val lvl = level.name.padEnd(5)
        return "[$timestamp $lvl $source] $message"
    }
}

@Serializable
data class MiniDewStampedConfig(
    val builder: String = "DewM",
    val developer: String = "NomeDesu",
    val loaderVersion: String = "2.1.0",
    val modsRelativePath: String = "DewM/Mods",
    val logsRelativePath: String = "DewM/Logs",
    val targetGamePackage: String = "com.chucklefish.stardewvalley",
    val targetGameVersion: String = "unknown",
    val builtAtUtc: String = "",
    val activeModCountAtBuild: Int = 0
)

data class ParsedModDep(
    val uniqueId: String,
    val minimumVersion: String? = null,
    val isRequired: Boolean = true
)

data class DiscoveredMod(
    val uniqueId: String,
    val name: String,
    val author: String,
    val version: String,
    val description: String,
    val entryDll: String?,
    val contentPackFor: ParsedModDep?,
    val dependencies: List<ParsedModDep>,
    val minimumApiVersion: String?,
    val folderPath: String,
    val folderName: String,
    val isPeDllValid: Boolean,
    val hasContentJson: Boolean
) {
    val isCodeMod: Boolean get() = !entryDll.isNullOrBlank()
    val isContentPack: Boolean get() = contentPackFor != null
}

data class SkippedModEntry(
    val name: String,
    val folderPath: String,
    val reason: String
)

data class MiniDewLoadSession(
    val config: MiniDewStampedConfig,
    val modsDir: File,
    val logFile: File?,
    val embeddedRuntimeDlls: List<String>,
    val loadedCodeMods: List<DiscoveredMod>,
    val loadedContentPacks: List<DiscoveredMod>,
    val skippedMods: List<SkippedModEntry>,
    val healthReport: ApkHealthReport,
    val consoleLines: List<ConsoleLine>
)

/**
 * MiniDew Android Mod Loader Engine — 1:1 Android runtime counterpart of MinimalModLoader.Core (v2.1.0).
 * Reads mods directly from /storage/emulated/0/DewM/Mods (Android 11–16 friendly), parses JSONC manifest.json,
 * validates PE .NET EntryDlls & content.json packs, resolves SemVer dependencies in topological order,
 * checks Stardew Valley APK 16KB compatibility, and writes PC StardewModdingAPI-style MiniDew-latest.txt logs.
 */
object MiniDewModEngine {
    const val ENGINE_VERSION = "2.1.0"
    const val APP_VERSION = "1.0.0"

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        allowTrailingComma = true
        prettyPrint = true
    }

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun hasStorageAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    fun readStampedConfig(context: Context): MiniDewStampedConfig {
        return runCatching {
            context.assets.open("minidew/minidew_config.json").bufferedReader().use { reader ->
                json.decodeFromString<MiniDewStampedConfig>(reader.readText())
            }
        }.getOrDefault(MiniDewStampedConfig())
    }

    fun listEmbeddedRuntimeDlls(context: Context): List<String> {
        return runCatching {
            context.assets.list("minidew/runtime")?.filter { it.endsWith(".dll", ignoreCase = true) }
                ?.sorted()
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    @Suppress("DEPRECATION")
    fun resolveModsDir(config: MiniDewStampedConfig): File {
        val clean = config.modsRelativePath.trim().trim('/').ifBlank { "DewM/Mods" }
        return File(Environment.getExternalStorageDirectory(), clean)
    }

    @Suppress("DEPRECATION")
    fun resolveLogsDir(config: MiniDewStampedConfig): File {
        val clean = config.logsRelativePath.trim().trim('/').ifBlank { "DewM/Logs" }
        return File(Environment.getExternalStorageDirectory(), clean)
    }

    fun runBootSequence(context: Context): MiniDewLoadSession {
        val lines = mutableListOf<ConsoleLine>()
        fun log(level: ConsoleLevel, source: String, msg: String) {
            lines += ConsoleLine(timeFormat.format(Date()), level, source, msg)
        }

        val config = readStampedConfig(context)
        val runtimeDlls = listEmbeddedRuntimeDlls(context)
        val modsDir = resolveModsDir(config)
        val logsDir = resolveLogsDir(config)

        log(ConsoleLevel.INFO, "MiniDew", "MiniDew v$APP_VERSION (MinimalModLoader v$ENGINE_VERSION by NomeDesu)")
        log(ConsoleLevel.INFO, "MiniDew", "Running on Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | ${Build.MANUFACTURER} ${Build.MODEL}")
        log(ConsoleLevel.INFO, "MiniDew", "CPU ABI: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
        log(ConsoleLevel.INFO, "MiniDew", "Mods go here: ${modsDir.absolutePath}")
        if (runtimeDlls.isNotEmpty()) {
            log(ConsoleLevel.TRACE, "MiniDew", "Embedded C# MinimalModLoader runtime: ${runtimeDlls.joinToString(", ")}")
        }
        if (config.builtAtUtc.isNotBlank()) {
            log(ConsoleLevel.TRACE, "MiniDew", "APK built by ${config.builder} at ${config.builtAtUtc} (snapshot: ${config.activeModCountAtBuild} active mod(s))")
        }

        // 1. Inspect installed Stardew Valley + 16KB/POCO compatibility
        val health = MiniDewApkDiagnostics.inspectDeviceAndGame(context)
        val pageKb = health.devicePageSizeBytes / 1024L
        log(
            ConsoleLevel.INFO,
            "MiniDew",
            "Device RAM: ${String.format(Locale.US, "%.1f", health.totalRamGb)} GB | Memory Page Size: ${pageKb} KB"
        )
        if (health.game != null) {
            log(
                ConsoleLevel.INFO,
                "MiniDew",
                "Detected Stardew Valley v${health.game.versionName} (${health.game.packageName}, code ${health.game.versionCode})"
            )
            log(
                ConsoleLevel.TRACE,
                "MiniDew",
                "Game APK arm64-v8a libraries: ${health.arm64LibCount} | ELF <16KB: ${health.elfUnder16KbLibs.size} | Compressed .so: ${health.compressedNativeLibs.size} | Unaligned 16KB ZIP: ${health.unaligned16KbZipCount}"
            )
        }
        for (crit in health.criticalIssues) {
            log(ConsoleLevel.ERROR, "Compat", crit)
        }
        for (warn in health.warnings) {
            log(ConsoleLevel.WARN, "Compat", warn)
        }
        if (health.isCleanAndUniversal) {
            log(ConsoleLevel.ALERT, "Compat", "Stardew Valley APK passed Universal Android 14–16 / 16KB compatibility check!")
        }

        // 2. Scan Mods directory
        val loadedCode = mutableListOf<DiscoveredMod>()
        val loadedPacks = mutableListOf<DiscoveredMod>()
        val skipped = mutableListOf<SkippedModEntry>()

        if (!hasStorageAccess(context)) {
            log(ConsoleLevel.WARN, "MiniDew", "All Files Access permission is not granted yet. Tap 'Allow All Files Access' to read ${modsDir.absolutePath}.")
        } else {
            if (!modsDir.exists()) {
                runCatching { modsDir.mkdirs() }
            }
            val rawDiscovered = mutableListOf<DiscoveredMod>()
            scanRecursive(modsDir, depth = 0, outMods = rawDiscovered, outSkipped = skipped)

            // Resolve duplicate UniqueIDs & SemVer dependency graph (topological sort)
            val resolved = resolveDependencies(rawDiscovered, skipped, log = { lvl, src, m -> log(lvl, src, m) })
            loadedCode += resolved.first
            loadedPacks += resolved.second

            log(
                ConsoleLevel.ALERT,
                "MiniDew",
                "Loaded ${loadedCode.size} C# mod(s) and ${loadedPacks.size} content pack(s) from ${modsDir.name}."
            )
            if (loadedCode.isNotEmpty()) {
                log(ConsoleLevel.INFO, "MiniDew", "   Code mods (load order):")
                loadedCode.forEachIndexed { idx, mod ->
                    val peTag = if (mod.isPeDllValid) "DLL OK" else "DLL invalid"
                    log(ConsoleLevel.INFO, "MiniDew", "     ${idx + 1}. ${mod.name} ${mod.version} by ${mod.author} [${mod.uniqueId}] ($peTag)")
                }
            }
            if (loadedPacks.isNotEmpty()) {
                log(ConsoleLevel.INFO, "MiniDew", "   Content packs:")
                loadedPacks.forEach { pack ->
                    val cpTag = if (pack.hasContentJson) "content.json OK" else "no content.json"
                    log(ConsoleLevel.INFO, "MiniDew", "     + ${pack.name} ${pack.version} by ${pack.author} -> ${pack.contentPackFor?.uniqueId} ($cpTag)")
                }
            }
            if (skipped.isNotEmpty()) {
                log(ConsoleLevel.WARN, "MiniDew", "Skipped ${skipped.size} mod(s):")
                skipped.forEach { s ->
                    log(ConsoleLevel.WARN, "MiniDew", "   - ${s.name}: ${s.reason}")
                }
            }
        }

        // 3. Persist PC-style MiniDew-latest.txt log + minidew-session.json
        val logFile = writeSessionFiles(context, logsDir, modsDir, config, loadedCode, loadedPacks, skipped, lines)
        if (logFile != null) {
            log(ConsoleLevel.TRACE, "MiniDew", "Session log saved: ${logFile.absolutePath}")
            // Append final line to file too
            runCatching { logFile.appendText(lines.last().format() + "\n") }
        }

        log(ConsoleLevel.INFO, "MiniDew", "Type 'help' for console commands, or tap Launch Stardew Valley.")

        return MiniDewLoadSession(
            config = config,
            modsDir = modsDir,
            logFile = logFile,
            embeddedRuntimeDlls = runtimeDlls,
            loadedCodeMods = loadedCode,
            loadedContentPacks = loadedPacks,
            skippedMods = skipped,
            healthReport = health,
            consoleLines = lines
        )
    }

    private fun scanRecursive(
        dir: File,
        depth: Int,
        outMods: MutableList<DiscoveredMod>,
        outSkipped: MutableList<SkippedModEntry>
    ) {
        if (depth > 3 || !dir.exists() || !dir.isDirectory) return
        val children = dir.listFiles()?.sortedBy { it.name.lowercase() } ?: return

        if (depth > 0) {
            val manifestFile = children.firstOrNull {
                it.isFile && it.name.equals("manifest.json", ignoreCase = true)
            }
            if (manifestFile != null) {
                parseManifest(dir, manifestFile, outMods, outSkipped)
                return
            }
        }

        for (child in children) {
            if (!child.isDirectory) continue
            // Dot-prefixed folders are intentionally disabled (SMAPI/MinimalModLoader convention)
            if (child.name.startsWith(".")) continue
            scanRecursive(child, depth + 1, outMods, outSkipped)
        }
    }

    private fun parseManifest(
        modDir: File,
        manifestFile: File,
        outMods: MutableList<DiscoveredMod>,
        outSkipped: MutableList<SkippedModEntry>
    ) {
        runCatching {
            val raw = stripJsonCommentsAndBom(manifestFile.readText(Charsets.UTF_8))
            val obj = json.parseToJsonElement(raw).jsonObject

            val name = obj.strCI("Name")?.takeIf { it.isNotBlank() } ?: modDir.name
            val author = obj.strCI("Author")?.takeIf { it.isNotBlank() } ?: "Unknown"
            val version = obj.strCI("Version")?.takeIf { it.isNotBlank() } ?: "1.0.0"
            val uniqueId = obj.strCI("UniqueID")?.takeIf { it.isNotBlank() }
                ?: run {
                    outSkipped += SkippedModEntry(name, modDir.absolutePath, "Missing required 'UniqueID' in manifest.json.")
                    return
                }
            val desc = obj.strCI("Description").orEmpty()
            val entryDll = obj.strCI("EntryDll")?.takeIf { it.isNotBlank() }
            val minApi = obj.strCI("MinimumApiVersion") ?: obj.strCI("MinimumLoaderVersion")

            val cpObj = obj.objCI("ContentPackFor")
            val contentPackFor = cpObj?.strCI("UniqueID")?.takeIf { it.isNotBlank() }?.let { targetId ->
                ParsedModDep(
                    uniqueId = targetId,
                    minimumVersion = cpObj.strCI("MinimumVersion"),
                    isRequired = true
                )
            }

            if (entryDll == null && contentPackFor == null) {
                outSkipped += SkippedModEntry(name, modDir.absolutePath, "Manifest must declare either 'EntryDll' or 'ContentPackFor'.")
                return
            }

            var isPeValid = false
            if (entryDll != null) {
                val dllFile = File(modDir, entryDll)
                if (!dllFile.exists() || !dllFile.isFile) {
                    outSkipped += SkippedModEntry(name, modDir.absolutePath, "EntryDll '$entryDll' not found in mod folder.")
                    return
                }
                isPeValid = isValidDotNetPeFile(dllFile)
            }

            val hasContentJson = File(modDir, "content.json").isFile

            val deps = obj.arrCI("Dependencies")?.mapNotNull { elem ->
                val d = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
                val depId = d.strCI("UniqueID")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ParsedModDep(
                    uniqueId = depId,
                    minimumVersion = d.strCI("MinimumVersion"),
                    isRequired = d.boolCI("IsRequired") ?: true
                )
            }.orEmpty()

            outMods += DiscoveredMod(
                uniqueId = uniqueId,
                name = name,
                author = author,
                version = version,
                description = desc,
                entryDll = entryDll,
                contentPackFor = contentPackFor,
                dependencies = deps,
                minimumApiVersion = minApi,
                folderPath = modDir.absolutePath,
                folderName = modDir.name,
                isPeDllValid = isPeValid,
                hasContentJson = hasContentJson
            )
        }.onFailure { err ->
            outSkipped += SkippedModEntry(modDir.name, modDir.absolutePath, "Invalid manifest.json: ${err.message}")
        }
    }

    private fun resolveDependencies(
        discovered: List<DiscoveredMod>,
        skipped: MutableList<SkippedModEntry>,
        log: (ConsoleLevel, String, String) -> Unit
    ): Pair<List<DiscoveredMod>, List<DiscoveredMod>> {
        // 1. Deduplicate UniqueID
        val byId = LinkedHashMap<String, DiscoveredMod>()
        for (mod in discovered) {
            val key = mod.uniqueId.lowercase()
            val existing = byId[key]
            if (existing != null) {
                skipped += SkippedModEntry(
                    mod.name,
                    mod.folderPath,
                    "Duplicate UniqueID '${mod.uniqueId}' (already loaded from '${existing.folderName}')."
                )
                continue
            }
            byId[key] = mod
        }

        // 2. Split code mods vs content packs & validate required dependencies iteratively
        val active = LinkedHashMap(byId)
        var changed = true
        while (changed) {
            changed = false
            val toRemove = mutableListOf<Pair<String, String>>()
            for ((key, mod) in active) {
                val allReqs = buildList {
                    mod.contentPackFor?.let { add(it) }
                    addAll(mod.dependencies.filter { it.isRequired })
                }
                for (req in allReqs) {
                    val target = active[req.uniqueId.lowercase()]
                    if (target == null) {
                        toRemove += key to "Missing required dependency '${req.uniqueId}'."
                        break
                    }
                    if (!req.minimumVersion.isNullOrBlank() && compareSemVer(target.version, req.minimumVersion) < 0) {
                        toRemove += key to "Dependency '${req.uniqueId}' is v${target.version}, requires >= v${req.minimumVersion}."
                        break
                    }
                }
            }
            for ((key, reason) in toRemove) {
                val removed = active.remove(key) ?: continue
                skipped += SkippedModEntry(removed.name, removed.folderPath, reason)
                changed = true
            }
        }

        val codeMods = active.values.filter { it.isCodeMod }
        val contentPacks = active.values.filter { !it.isCodeMod && it.isContentPack }

        // 3. Kahn's topological sort for code mods
        val codeById = codeMods.associateBy { it.uniqueId.lowercase() }
        val inDegree = HashMap<String, Int>()
        val dependents = HashMap<String, MutableList<String>>()
        for (k in codeById.keys) {
            inDegree[k] = 0
            dependents[k] = mutableListOf()
        }
        for ((k, mod) in codeById) {
            for (dep in mod.dependencies) {
                val dk = dep.uniqueId.lowercase()
                if (dk in codeById && dk != k) {
                    dependents[dk]!!.add(k)
                    inDegree[k] = (inDegree[k] ?: 0) + 1
                }
            }
        }

        val queue = ArrayDeque<String>()
        inDegree.filterValues { it == 0 }.keys.sorted().forEach { queue.add(it) }
        val orderedCode = mutableListOf<DiscoveredMod>()
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            codeById[cur]?.let { orderedCode += it }
            for (next in dependents[cur].orEmpty().sorted()) {
                val deg = (inDegree[next] ?: 1) - 1
                inDegree[next] = deg
                if (deg == 0) queue.add(next)
            }
        }

        if (orderedCode.size < codeMods.size) {
            val orderedKeys = orderedCode.map { it.uniqueId.lowercase() }.toSet()
            for (mod in codeMods) {
                if (mod.uniqueId.lowercase() !in orderedKeys) {
                    log(ConsoleLevel.WARN, "Resolver", "Circular dependency involving '${mod.uniqueId}' — skipped.")
                    skipped += SkippedModEntry(mod.name, mod.folderPath, "Circular dependency cycle detected.")
                }
            }
        }

        return orderedCode to contentPacks.sortedBy { it.name.lowercase() }
    }

    private fun isValidDotNetPeFile(file: File): Boolean {
        return runCatching {
            if (file.length() < 128L) return false
            file.inputStream().use { input ->
                val buf = ByteArray(128)
                if (input.read(buf) < 64) return false
                // DOS header MZ signature
                buf[0] == 'M'.code.toByte() && buf[1] == 'Z'.code.toByte()
            }
        }.getOrDefault(false)
    }

    private fun writeSessionFiles(
        context: Context,
        logsDir: File,
        modsDir: File,
        config: MiniDewStampedConfig,
        codeMods: List<DiscoveredMod>,
        packs: List<DiscoveredMod>,
        skipped: List<SkippedModEntry>,
        lines: List<ConsoleLine>
    ): File? {
        val targetDir = if (hasStorageAccess(context)) {
            runCatching { logsDir.mkdirs() }
            if (logsDir.exists() && logsDir.canWrite()) logsDir else File(context.filesDir, "logs").apply { mkdirs() }
        } else {
            File(context.filesDir, "logs").apply { mkdirs() }
        }

        return runCatching {
            val logFile = File(targetDir, "MiniDew-latest.txt")
            logFile.writeText(lines.joinToString("\n") { it.format() } + "\n", Charsets.UTF_8)

            @Serializable
            data class SessionModDto(val uniqueId: String, val name: String, val version: String, val author: String, val entryDll: String? = null)
            @Serializable
            data class SessionPayloadDto(
                val loader: String,
                val engineVersion: String,
                val developer: String,
                val modsDirectory: String,
                val targetGamePackage: String,
                val codeMods: List<SessionModDto>,
                val contentPacks: List<SessionModDto>,
                val skippedCount: Int
            )

            val sessionFile = File(targetDir, "minidew-session.json")
            val payload = SessionPayloadDto(
                loader = "MiniDew",
                engineVersion = ENGINE_VERSION,
                developer = "NomeDesu",
                modsDirectory = modsDir.absolutePath,
                targetGamePackage = config.targetGamePackage,
                codeMods = codeMods.map { SessionModDto(it.uniqueId, it.name, it.version, it.author, it.entryDll) },
                contentPacks = packs.map { SessionModDto(it.uniqueId, it.name, it.version, it.author) },
                skippedCount = skipped.size
            )
            sessionFile.writeText(json.encodeToString(payload), Charsets.UTF_8)
            logFile
        }.getOrNull()
    }

    private fun compareSemVer(a: String, b: String): Int {
        fun parseParts(v: String): List<Int> {
            val core = v.trim().removePrefix("v").substringBefore('-').substringBefore('+')
            return core.split('.').map { it.toIntOrNull() ?: 0 }.let {
                listOf(it.getOrElse(0) { 0 }, it.getOrElse(1) { 0 }, it.getOrElse(2) { 0 })
            }
        }
        val pa = parseParts(a)
        val pb = parseParts(b)
        for (i in 0..2) {
            if (pa[i] != pb[i]) return pa[i].compareTo(pb[i])
        }
        return 0
    }

    private fun stripJsonCommentsAndBom(input: String): String {
        val text = input.removePrefix("\uFEFF")
        val sb = StringBuilder(text.length)
        var i = 0
        var inString = false
        var escaped = false
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                sb.append(c)
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inString = false
                i++
            } else {
                if (c == '"') {
                    inString = true
                    sb.append(c)
                    i++
                } else if (c == '/' && i + 1 < text.length && text[i + 1] == '/') {
                    i += 2
                    while (i < text.length && text[i] != '\n') i++
                } else if (c == '/' && i + 1 < text.length && text[i + 1] == '*') {
                    i += 2
                    while (i + 1 < text.length && !(text[i] == '*' && text[i + 1] == '/')) i++
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun JsonObject.strCI(key: String): String? =
        entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value?.let {
            runCatching { it.jsonPrimitive.contentOrNull }.getOrNull()
        }

    private fun JsonObject.boolCI(key: String): Boolean? =
        entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value?.let {
            runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull()
        }

    private fun JsonObject.objCI(key: String): JsonObject? =
        entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value?.let {
            runCatching { it.jsonObject }.getOrNull()
        }

    private fun JsonObject.arrCI(key: String): JsonArray? =
        entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value?.let {
            runCatching { it.jsonArray }.getOrNull()
        }
}
