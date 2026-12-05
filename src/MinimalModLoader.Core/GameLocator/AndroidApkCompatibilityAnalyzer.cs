using System.Buffers.Binary;
using System.IO.Compression;

namespace MinimalModLoader.Core.GameLocator;

public enum ApkIssueSeverity
{
    Info,
    Warning,
    Critical
}

public sealed record ApkCompatibilityIssue(
    string Code,
    ApkIssueSeverity Severity,
    string Title,
    string Detail);

public sealed record ApkCompatibilityReport(
    string ApkPath,
    string? PackageName,
    string? VersionName,
    int Arm64LibraryCount,
    int Arm64ElfUnder16KbCount,
    int CompressedNativeLibCount,
    int Unaligned16KbZipLibCount,
    bool HasDotNetAssemblyStore,
    IReadOnlyList<string> DetectedThirdPartyInjectors,
    IReadOnlyList<ApkCompatibilityIssue> Issues)
{
    public bool IsUniversal16KbReady =>
        Arm64ElfUnder16KbCount == 0 &&
        CompressedNativeLibCount == 0 &&
        Unaligned16KbZipLibCount == 0 &&
        DetectedThirdPartyInjectors.Count == 0;
}

/// <summary>
/// Inspects an Android APK for modern device compatibility issues — specifically Android 14–16
/// 16KB memory page devices (e.g., Xiaomi POCO X8 Pro / HyperOS / Snapdragon 8 / Dimensity 8400+):
/// - ELF64 PT_LOAD p_align >= 0x4000 (16KB) on arm64-v8a libraries
/// - Uncompressed .so ZIP data offset alignment (offset % 16384 == 0)
/// - Compressed native .so libraries that fail when extractNativeLibs=false
/// - Known third-party native hook injectors (e.g. libAPKVISION.so / libstub.so / DobbyHook)
/// - .NET for Android XABA Assembly Store presence
/// </summary>
public static class AndroidApkCompatibilityAnalyzer
{
    private const int Page16Kb = 16384;

    private static readonly (string Pattern, string Label)[] KnownInjectors =
    [
        ("libAPKVISION.so", "APKVision DobbyHook Mod Menu (libAPKVISION.so)"),
        ("libstub.so", "NP Manager Dex2C Native Stub (libstub.so)"),
        ("assets/AVConfig.json", "APKVision Overlay Font Config (assets/AVConfig.json)")
    ];

    public static ApkCompatibilityReport Analyze(string apkPath)
    {
        if (string.IsNullOrWhiteSpace(apkPath) || !File.Exists(apkPath))
            throw new FileNotFoundException($"APK file not found: '{apkPath}'.", apkPath);

        var meta = AndroidBinaryXmlInspector.InspectApkFile(apkPath);
        var issues = new List<ApkCompatibilityIssue>();
        var detectedInjectors = new List<string>();
        var arm64LibCount = 0;
        var arm64ElfUnder16Kb = 0;
        var compressedSoCount = 0;
        var unaligned16KbCount = 0;
        var hasXaba = false;

        // Read ZIP central directory + local headers directly to verify real data offsets
        var zipEntries = ReadZipEntryOffsets(apkPath);

        using var archive = ZipFile.OpenRead(apkPath);
        foreach (var entry in archive.Entries)
        {
            var name = entry.FullName;

            foreach (var (pattern, label) in KnownInjectors)
            {
                if (name.EndsWith(pattern, StringComparison.OrdinalIgnoreCase) &&
                    !detectedInjectors.Contains(label, StringComparer.OrdinalIgnoreCase))
                {
                    detectedInjectors.Add(label);
                }
            }

            if (name.EndsWith("libassemblies.arm64-v8a.blob.so", StringComparison.OrdinalIgnoreCase))
                hasXaba = true;

            if (!name.StartsWith("lib/", StringComparison.OrdinalIgnoreCase) ||
                !name.EndsWith(".so", StringComparison.OrdinalIgnoreCase))
            {
                continue;
            }

            if (zipEntries.TryGetValue(name, out var zipMeta))
            {
                if (zipMeta.CompressionMethod != 0)
                {
                    compressedSoCount++;
                }
                else if (name.StartsWith("lib/arm64-v8a/", StringComparison.OrdinalIgnoreCase) &&
                         zipMeta.DataOffset % Page16Kb != 0)
                {
                    unaligned16KbCount++;
                }
            }

            if (name.StartsWith("lib/arm64-v8a/", StringComparison.OrdinalIgnoreCase))
            {
                arm64LibCount++;
                var minPtLoadAlign = ReadMinElf64PtLoadAlign(entry);
                if (minPtLoadAlign is > 0 and < Page16Kb)
                {
                    arm64ElfUnder16Kb++;
                    issues.Add(new ApkCompatibilityIssue(
                        Code: "ELF_UNDER_16KB",
                        Severity: ApkIssueSeverity.Critical,
                        Title: $"4KB ELF alignment in {Path.GetFileName(name)}",
                        Detail: $"'{name}' has PT_LOAD p_align=0x{minPtLoadAlign.Value:X} (< 0x4000). Crashes on 16KB-page Android 15/16 devices (e.g., Xiaomi POCO X8 Pro)."));
                }
            }
        }

        if (detectedInjectors.Count > 0)
        {
            issues.Add(new ApkCompatibilityIssue(
                Code: "THIRD_PARTY_INJECTOR",
                Severity: ApkIssueSeverity.Critical,
                Title: "Third-party native hook/stub detected",
                Detail: $"Found injected components: {string.Join(", ", detectedInjectors)}. Inline native hooks (DobbyHook) and Dex2C stubs frequently crash on HyperOS / Android 14–16 ARMv9 devices."));
        }

        if (compressedSoCount > 0)
        {
            issues.Add(new ApkCompatibilityIssue(
                Code: "COMPRESSED_NATIVE_LIBS",
                Severity: ApkIssueSeverity.Critical,
                Title: $"{compressedSoCount} compressed native .so library(s)",
                Detail: "Native libraries stored with DEFLATE fail or become unstable on Android 14+ when extractNativeLibs=false."));
        }

        if (unaligned16KbCount > 0)
        {
            issues.Add(new ApkCompatibilityIssue(
                Code: "ZIP_UNALIGNED_16KB",
                Severity: ApkIssueSeverity.Warning,
                Title: $"{unaligned16KbCount} arm64-v8a .so file(s) not 16KB ZIP-aligned",
                Detail: "Uncompressed .so data offsets are not aligned to 16384-byte boundaries (zipalign -P 16), causing dlopen instability on 16KB-page Android 15+ devices."));
        }

        if (issues.Count == 0)
        {
            issues.Add(new ApkCompatibilityIssue(
                Code: "UNIVERSAL_OK",
                Severity: ApkIssueSeverity.Info,
                Title: "Universal Android 14–16 / 16KB Compatible",
                Detail: "All arm64-v8a libraries are uncompressed, 16KB ELF-aligned, 16KB ZIP-aligned, and free of known hook conflicts."));
        }

        return new ApkCompatibilityReport(
            ApkPath: Path.GetFullPath(apkPath),
            PackageName: meta?.PackageName,
            VersionName: meta?.VersionName,
            Arm64LibraryCount: arm64LibCount,
            Arm64ElfUnder16KbCount: arm64ElfUnder16Kb,
            CompressedNativeLibCount: compressedSoCount,
            Unaligned16KbZipLibCount: unaligned16KbCount,
            HasDotNetAssemblyStore: hasXaba,
            DetectedThirdPartyInjectors: detectedInjectors,
            Issues: issues);
    }

    private static ulong? ReadMinElf64PtLoadAlign(ZipArchiveEntry entry)
    {
        try
        {
            using var stream = entry.Open();
            var header = new byte[64];
            if (!ReadExact(stream, header, 64))
                return null;

            // ELF magic + ELFCLASS64 (2) + little-endian (1)
            if (header[0] != 0x7F || header[1] != (byte)'E' || header[2] != (byte)'L' || header[3] != (byte)'F')
                return null;
            if (header[4] != 2 || header[5] != 1)
                return null;

            var phoff = BinaryPrimitives.ReadUInt64LittleEndian(header.AsSpan(32, 8));
            var phentsize = BinaryPrimitives.ReadUInt16LittleEndian(header.AsSpan(54, 2));
            var phnum = BinaryPrimitives.ReadUInt16LittleEndian(header.AsSpan(56, 2));
            if (phentsize < 56 || phnum == 0 || phoff > 1024 * 1024)
                return null;

            var skip = (long)phoff - 64;
            if (skip < 0)
                return null;

            if (skip > 0 && !SkipBytes(stream, skip))
                return null;

            var phTableLen = phentsize * phnum;
            if (phTableLen > 256 * 1024)
                return null;

            var phTable = new byte[phTableLen];
            if (!ReadExact(stream, phTable, phTableLen))
                return null;

            ulong? minAlign = null;
            for (var i = 0; i < phnum; i++)
            {
                var off = i * phentsize;
                var pType = BinaryPrimitives.ReadUInt32LittleEndian(phTable.AsSpan(off, 4));
                if (pType != 1) // PT_LOAD
                    continue;

                var pAlign = BinaryPrimitives.ReadUInt64LittleEndian(phTable.AsSpan(off + 48, 8));
                if (minAlign is null || pAlign < minAlign.Value)
                    minAlign = pAlign;
            }

            return minAlign;
        }
        catch
        {
            return null;
        }
    }

    private sealed record ZipEntryOffsetInfo(ushort CompressionMethod, long DataOffset);

    private static Dictionary<string, ZipEntryOffsetInfo> ReadZipEntryOffsets(string apkPath)
    {
        var map = new Dictionary<string, ZipEntryOffsetInfo>(StringComparer.Ordinal);
        using var fs = File.OpenRead(apkPath);
        if (fs.Length < 22)
            return map;

        // Locate EOCD signature 0x06054b50 from end of file
        var searchLen = (int)Math.Min(fs.Length, 65557);
        var tail = new byte[searchLen];
        fs.Position = fs.Length - searchLen;
        if (!ReadExact(fs, tail, searchLen))
            return map;

        var eocdPos = -1;
        for (var i = searchLen - 22; i >= 0; i--)
        {
            if (tail[i] == 0x50 && tail[i + 1] == 0x4B && tail[i + 2] == 0x05 && tail[i + 3] == 0x06)
            {
                eocdPos = i;
                break;
            }
        }
        if (eocdPos < 0)
            return map;

        var cdSize = BinaryPrimitives.ReadUInt32LittleEndian(tail.AsSpan(eocdPos + 12, 4));
        var cdOffset = BinaryPrimitives.ReadUInt32LittleEndian(tail.AsSpan(eocdPos + 16, 4));
        if (cdOffset + cdSize > fs.Length)
            return map;

        var cd = new byte[cdSize];
        fs.Position = cdOffset;
        if (!ReadExact(fs, cd, (int)cdSize))
            return map;

        var localHeaderBuf = new byte[30];
        var pos = 0;
        while (pos + 46 <= cd.Length)
        {
            if (cd[pos] != 0x50 || cd[pos + 1] != 0x4B || cd[pos + 2] != 0x01 || cd[pos + 3] != 0x02)
                break;

            var method = BinaryPrimitives.ReadUInt16LittleEndian(cd.AsSpan(pos + 10, 2));
            var nameLen = BinaryPrimitives.ReadUInt16LittleEndian(cd.AsSpan(pos + 28, 2));
            var extraLen = BinaryPrimitives.ReadUInt16LittleEndian(cd.AsSpan(pos + 30, 2));
            var commentLen = BinaryPrimitives.ReadUInt16LittleEndian(cd.AsSpan(pos + 32, 2));
            var localOffset = BinaryPrimitives.ReadUInt32LittleEndian(cd.AsSpan(pos + 42, 4));

            if (pos + 46 + nameLen > cd.Length)
                break;

            var entryName = System.Text.Encoding.UTF8.GetString(cd, pos + 46, nameLen);
            if (entryName.StartsWith("lib/", StringComparison.OrdinalIgnoreCase) &&
                entryName.EndsWith(".so", StringComparison.OrdinalIgnoreCase) &&
                localOffset + 30 <= fs.Length)
            {
                fs.Position = localOffset;
                if (ReadExact(fs, localHeaderBuf, 30))
                {
                    var lhNameLen = BinaryPrimitives.ReadUInt16LittleEndian(localHeaderBuf.AsSpan(26, 2));
                    var lhExtraLen = BinaryPrimitives.ReadUInt16LittleEndian(localHeaderBuf.AsSpan(28, 2));
                    long dataOffset = localOffset + 30L + lhNameLen + lhExtraLen;
                    map[entryName] = new ZipEntryOffsetInfo(method, dataOffset);
                }
            }

            pos += 46 + nameLen + extraLen + commentLen;
        }

        return map;
    }

    private static bool ReadExact(Stream stream, byte[] buffer, int count)
    {
        var offset = 0;
        while (offset < count)
        {
            var read = stream.Read(buffer, offset, count - offset);
            if (read <= 0)
                return false;
            offset += read;
        }
        return true;
    }

    private static bool SkipBytes(Stream stream, long count)
    {
        var sink = new byte[Math.Min(4096, count)];
        var remaining = count;
        while (remaining > 0)
        {
            var toRead = (int)Math.Min(sink.Length, remaining);
            var read = stream.Read(sink, 0, toRead);
            if (read <= 0)
                return false;
            remaining -= read;
        }
        return true;
    }
}
