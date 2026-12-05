package com.stardewhub.app.core.apk

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

data class InspectedApkMetadata(
    val packageName: String,
    val versionName: String?,
    val versionCode: Long,
    val isBundle: Boolean,
    val innerApkCount: Int
)

/**
 * Lightweight, dependency-free inspector for Android APK binary XML (`AndroidManifest.xml`)
 * and `.apks`/`.xapk` split bundles.
 *
 * Used to verify SAF `content://` URIs and `.apks`/`.xapk` archives without copying 400+ MB
 * files to disk just to check the package name and version.
 */
object ApkManifestInspector {

    private const val RES_XML_TYPE = 0x0003
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_RESOURCE_MAP_TYPE = 0x0180
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val STRING_POOL_UTF8_FLAG = 0x0100

    private const val ATTR_ID_VERSION_CODE = 0x0101021b
    private const val ATTR_ID_VERSION_NAME = 0x0101021c
    private const val ATTR_ID_VERSION_CODE_MAJOR = 0x01010576

    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11

    private const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
    private const val MAX_JSON_BYTES = 2 * 1024 * 1024

    fun inspectApkFile(file: File): InspectedApkMetadata? {
        return runCatching {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("AndroidManifest.xml") ?: return@use null
                if (entry.size > MAX_MANIFEST_BYTES) return@use null
                val bytes = zip.getInputStream(entry).use { readBoundedBytes(it, MAX_MANIFEST_BYTES) }
                    ?: return@use null
                parseBinaryManifest(bytes)?.copy(isBundle = false, innerApkCount = 1)
            }
        }.getOrNull()
    }

    fun inspectBundleFile(file: File): InspectedApkMetadata? {
        return runCatching {
            ZipFile(file).use { zip ->
                val innerApks = mutableListOf<java.util.zip.ZipEntry>()
                var jsonMeta: InspectedApkMetadata? = null

                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        innerApks += entry
                    } else if (jsonMeta == null && isBundleMetadataJson(name) && entry.size <= MAX_JSON_BYTES) {
                        val jsonText = zip.getInputStream(entry).use {
                            readBoundedBytes(it, MAX_JSON_BYTES)?.toString(Charsets.UTF_8)
                        }
                        if (jsonText != null) {
                            jsonMeta = parseBundleJson(jsonText, innerApkCount = 1)
                        }
                    }
                }

                if (innerApks.isEmpty()) return@use null
                if (jsonMeta != null) {
                    return@use jsonMeta.copy(isBundle = true, innerApkCount = innerApks.size)
                }

                // Fallback: stream AndroidManifest.xml out of the nested base APK without extracting to disk
                val baseEntry = pickBaseApkEntry(innerApks) ?: return@use null
                val manifestBytes = zip.getInputStream(baseEntry).use { nestedApkStream ->
                    extractManifestFromApkZipStream(nestedApkStream)
                } ?: return@use null

                parseBinaryManifest(manifestBytes)?.copy(
                    isBundle = true,
                    innerApkCount = innerApks.size
                )
            }
        }.getOrNull()
    }

    fun inspectSafUri(
        context: Context,
        uri: Uri,
        displayName: String?
    ): InspectedApkMetadata? {
        val lowerName = displayName.orEmpty().lowercase()
        val isLikelyBundle = lowerName.endsWith(".apks") || lowerName.endsWith(".xapk")

        return runCatching {
            if (isLikelyBundle) {
                inspectSafBundleStream(context, uri) ?: inspectSafApkStream(context, uri)
            } else {
                inspectSafApkStream(context, uri) ?: inspectSafBundleStream(context, uri)
            }
        }.getOrNull()
    }

    private fun inspectSafApkStream(context: Context, uri: Uri): InspectedApkMetadata? {
        return context.contentResolver.openInputStream(uri)?.use { raw ->
            val manifestBytes = extractManifestFromApkZipStream(raw) ?: return@use null
            parseBinaryManifest(manifestBytes)?.copy(isBundle = false, innerApkCount = 1)
        }
    }

    private fun inspectSafBundleStream(context: Context, uri: Uri): InspectedApkMetadata? {
        var jsonMeta: InspectedApkMetadata? = null
        var innerApkCount = 0
        var nestedBaseManifest: InspectedApkMetadata? = null

        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(BufferedInputStream(raw, 64 * 1024)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val name = entry.name
                        if (isBundleMetadataJson(name) && jsonMeta == null) {
                            val bytes = readBoundedBytes(zis, MAX_JSON_BYTES)
                            if (bytes != null) {
                                jsonMeta = parseBundleJson(bytes.toString(Charsets.UTF_8), innerApkCount = 1)
                            }
                        } else if (name.endsWith(".apk", ignoreCase = true)) {
                            innerApkCount++
                            val baseFileName = name.substringAfterLast('/')
                            val isCandidateBase = baseFileName.equals("base.apk", ignoreCase = true) ||
                                baseFileName.equals("base-master.apk", ignoreCase = true) ||
                                (!baseFileName.startsWith("split_", ignoreCase = true) &&
                                    !baseFileName.contains("config.", ignoreCase = true))

                            if (jsonMeta == null && nestedBaseManifest == null && isCandidateBase) {
                                val manifestBytes = extractManifestFromApkZipStream(NonClosingInputStream(zis))
                                if (manifestBytes != null) {
                                    nestedBaseManifest = parseBinaryManifest(manifestBytes)
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: return null

        if (innerApkCount == 0) return null
        val chosen = jsonMeta ?: nestedBaseManifest ?: return null
        return chosen.copy(isBundle = true, innerApkCount = innerApkCount)
    }

    private fun extractManifestFromApkZipStream(apkStream: InputStream): ByteArray? {
        return runCatching {
            val zis = ZipInputStream(BufferedInputStream(apkStream, 32 * 1024))
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name == "AndroidManifest.xml") {
                    return@runCatching readBoundedBytes(zis, MAX_MANIFEST_BYTES)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
            null
        }.getOrNull()
    }

    fun parseBinaryManifest(data: ByteArray): InspectedApkMetadata? {
        if (data.size < 16) return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)

        val docType = buf.getShort(0).toInt() and 0xFFFF
        val docHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        if (docType != RES_XML_TYPE || docHeaderSize < 8 || docHeaderSize > data.size) return null

        var stringPool: Array<String>? = null
        var resourceMap: IntArray? = null

        var offset = docHeaderSize
        while (offset + 8 <= data.size) {
            val chunkType = buf.getShort(offset).toInt() and 0xFFFF
            val chunkHeaderSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(offset + 4)

            if (chunkSize < 8 || chunkHeaderSize < 8 || chunkHeaderSize > chunkSize || offset + chunkSize > data.size) {
                break
            }

            when (chunkType) {
                RES_STRING_POOL_TYPE -> {
                    stringPool = parseStringPool(data, buf, offset, chunkHeaderSize, chunkSize)
                }

                RES_XML_RESOURCE_MAP_TYPE -> {
                    resourceMap = parseResourceMap(buf, offset, chunkHeaderSize, chunkSize)
                }

                RES_XML_START_ELEMENT_TYPE -> {
                    val pool = stringPool
                    if (pool != null) {
                        val parsed = tryParseManifestElement(buf, offset, chunkHeaderSize, chunkSize, pool, resourceMap)
                        if (parsed != null) return parsed
                    }
                }
            }

            offset += chunkSize
        }

        return null
    }

    private fun parseStringPool(
        data: ByteArray,
        buf: ByteBuffer,
        chunkOffset: Int,
        headerSize: Int,
        chunkSize: Int
    ): Array<String> {
        if (chunkSize < 28) return emptyArray()
        val stringCount = buf.getInt(chunkOffset + 8)
        val flags = buf.getInt(chunkOffset + 16)
        val stringsStart = buf.getInt(chunkOffset + 20)
        val isUtf8 = (flags and STRING_POOL_UTF8_FLAG) != 0

        if (stringCount <= 0 || stringCount > 200_000) return emptyArray()
        if (headerSize.toLong() + stringCount.toLong() * 4L > chunkSize || stringsStart >= chunkSize) {
            return emptyArray()
        }

        val chunkEnd = chunkOffset + chunkSize
        val offsetsBase = chunkOffset + headerSize
        val dataBase = chunkOffset + stringsStart
        return Array(stringCount) { i ->
            val relOffset = buf.getInt(offsetsBase + i * 4)
            val pos = dataBase + relOffset
            if (pos < dataBase || pos >= chunkEnd) {
                ""
            } else if (isUtf8) {
                readUtf8PoolString(data, pos, chunkEnd)
            } else {
                readUtf16PoolString(data, buf, pos, chunkEnd)
            }
        }
    }

    private fun readUtf8PoolString(data: ByteArray, startPos: Int, limit: Int): String {
        var pos = startPos
        if (pos >= limit) return ""

        // 1) Skip UTF-16 char length (1 or 2 bytes)
        val first = data[pos++].toInt() and 0xFF
        if ((first and 0x80) != 0) {
            if (pos >= limit) return ""
            pos++
        }

        // 2) Read UTF-8 byte length (1 or 2 bytes)
        if (pos >= limit) return ""
        var byteLen = data[pos++].toInt() and 0xFF
        if ((byteLen and 0x80) != 0) {
            if (pos >= limit) return ""
            byteLen = ((byteLen and 0x7F) shl 8) or (data[pos++].toInt() and 0xFF)
        }

        if (byteLen <= 0 || pos + byteLen > limit) return ""
        return String(data, pos, byteLen, Charsets.UTF_8)
    }

    private fun readUtf16PoolString(data: ByteArray, buf: ByteBuffer, startPos: Int, limit: Int): String {
        var pos = startPos
        if (pos + 2 > limit) return ""

        var charLen = buf.getShort(pos).toInt() and 0xFFFF
        pos += 2
        if ((charLen and 0x8000) != 0) {
            if (pos + 2 > limit) return ""
            charLen = ((charLen and 0x7FFF) shl 16) or (buf.getShort(pos).toInt() and 0xFFFF)
            pos += 2
        }

        val byteLen = charLen * 2
        if (byteLen <= 0 || pos + byteLen > limit) return ""
        return String(data, pos, byteLen, Charsets.UTF_16LE)
    }

    private fun parseResourceMap(
        buf: ByteBuffer,
        chunkOffset: Int,
        headerSize: Int,
        chunkSize: Int
    ): IntArray {
        val payloadLen = chunkSize - headerSize
        if (payloadLen < 4) return IntArray(0)
        val count = payloadLen / 4
        return IntArray(count) { i ->
            buf.getInt(chunkOffset + headerSize + i * 4)
        }
    }

    private fun tryParseManifestElement(
        buf: ByteBuffer,
        chunkOffset: Int,
        headerSize: Int,
        chunkSize: Int,
        stringPool: Array<String>,
        resourceMap: IntArray?
    ): InspectedApkMetadata? {
        if (headerSize + 20 > chunkSize) return null
        val extOffset = chunkOffset + headerSize
        val chunkEnd = chunkOffset + chunkSize

        val elemNameIdx = buf.getInt(extOffset + 4)
        val elemName = stringPool.getOrNull(elemNameIdx)
        if (elemName != "manifest") return null

        val attrStart = buf.getShort(extOffset + 8).toInt() and 0xFFFF
        val attrSize = buf.getShort(extOffset + 10).toInt() and 0xFFFF
        val attrCount = buf.getShort(extOffset + 12).toInt() and 0xFFFF
        if (attrSize < 20) return null

        var packageName: String? = null
        var versionName: String? = null
        var versionCodeLow = 0
        var versionCodeMajor = 0

        for (i in 0 until attrCount) {
            val attrOffset = extOffset + attrStart + i * attrSize
            if (attrOffset + 20 > chunkEnd) break

            val attrNsIdx = buf.getInt(attrOffset)
            val attrNameIdx = buf.getInt(attrOffset + 4)
            val attrRawIdx = buf.getInt(attrOffset + 8)
            val valueType = buf.get(attrOffset + 15).toInt() and 0xFF
            val valueData = buf.getInt(attrOffset + 16)

            val attrName = stringPool.getOrNull(attrNameIdx)
            val resId = if (resourceMap != null && attrNameIdx in resourceMap.indices) {
                resourceMap[attrNameIdx]
            } else {
                0
            }

            when {
                attrNsIdx < 0 && attrName == "package" -> {
                    packageName = readAttrString(stringPool, attrRawIdx, valueType, valueData)
                }

                resId == ATTR_ID_VERSION_NAME || attrName == "versionName" -> {
                    versionName = readAttrString(stringPool, attrRawIdx, valueType, valueData)
                        ?: if (valueType == TYPE_INT_DEC || valueType == TYPE_INT_HEX) valueData.toString() else null
                }

                resId == ATTR_ID_VERSION_CODE || attrName == "versionCode" -> {
                    if (valueType == TYPE_INT_DEC || valueType == TYPE_INT_HEX) {
                        versionCodeLow = valueData
                    } else {
                        readAttrString(stringPool, attrRawIdx, valueType, valueData)?.toIntOrNull()?.let {
                            versionCodeLow = it
                        }
                    }
                }

                resId == ATTR_ID_VERSION_CODE_MAJOR || attrName == "versionCodeMajor" -> {
                    if (valueType == TYPE_INT_DEC || valueType == TYPE_INT_HEX) {
                        versionCodeMajor = valueData
                    }
                }
            }
        }

        val resolvedPkg = packageName?.takeIf { it.isNotBlank() } ?: return null
        val longVersionCode = if (versionCodeMajor != 0) {
            (versionCodeMajor.toLong() shl 32) or (versionCodeLow.toLong() and 0xFFFFFFFFL)
        } else {
            versionCodeLow.toLong()
        }

        return InspectedApkMetadata(
            packageName = resolvedPkg,
            versionName = versionName,
            versionCode = longVersionCode,
            isBundle = false,
            innerApkCount = 1
        )
    }

    private fun readAttrString(
        pool: Array<String>,
        rawIdx: Int,
        valueType: Int,
        valueData: Int
    ): String? {
        if (rawIdx in pool.indices) return pool[rawIdx]
        if (valueType == TYPE_STRING && valueData in pool.indices) return pool[valueData]
        return null
    }

    private fun isBundleMetadataJson(entryName: String): Boolean {
        val clean = entryName.trimStart('/')
        return clean.equals("manifest.json", ignoreCase = true) ||
            clean.equals("meta.sai.json", ignoreCase = true) ||
            clean.equals("info.json", ignoreCase = true)
    }

    private fun parseBundleJson(jsonText: String, innerApkCount: Int): InspectedApkMetadata? {
        return runCatching {
            val obj = JSONObject(jsonText.removePrefix("\uFEFF"))
            val pkg = listOf("package_name", "package", "packageName", "pname")
                .firstNotNullOfOrNull { key -> obj.optString(key).takeIf { it.isNotBlank() } }
                ?: return@runCatching null
            val verName = listOf("version_name", "versionName", "version")
                .firstNotNullOfOrNull { key -> obj.optString(key).takeIf { it.isNotBlank() } }
            val verCode = listOf("version_code", "versionCode")
                .firstNotNullOfOrNull { key ->
                    val raw = obj.opt(key)
                    when (raw) {
                        is Number -> raw.toLong()
                        is String -> raw.toLongOrNull()
                        else -> null
                    }
                } ?: 0L

            InspectedApkMetadata(
                packageName = pkg,
                versionName = verName,
                versionCode = verCode,
                isBundle = true,
                innerApkCount = innerApkCount
            )
        }.getOrNull()
    }

    private fun pickBaseApkEntry(entries: List<java.util.zip.ZipEntry>): java.util.zip.ZipEntry? {
        return entries.maxByOrNull { entry ->
            val fileName = entry.name.substringAfterLast('/')
            when {
                fileName.equals("base.apk", ignoreCase = true) -> 100
                fileName.equals("base-master.apk", ignoreCase = true) -> 90
                !fileName.startsWith("split_", ignoreCase = true) &&
                    !fileName.contains("config.", ignoreCase = true) -> 50
                else -> 10
            }
        }
    }

    private fun readBoundedBytes(stream: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private class NonClosingInputStream(private val delegate: InputStream) : InputStream() {
        override fun read(): Int = delegate.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int = delegate.read(b, off, len)
        override fun close() {
            // Do not close parent ZipInputStream when finishing nested entry read
        }
    }
}
