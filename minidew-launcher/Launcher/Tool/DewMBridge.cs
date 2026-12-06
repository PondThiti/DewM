using Android.App;
using Android.Content;
using Android.OS;
using Android.Provider;
using Android.Widget;
using SharpCompress.Archives;
using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Linq;

namespace Launcher.Tool;

/// <summary>
/// Shared storage and companion bridge between DewM (mod manager / SMAPI downloader)
/// and MiniDew (standalone SMAPI-based mod runner).
/// </summary>
internal static class DewMBridge
{
    public const string DewMPackage = "com.nomedesu.dewm";
    public const string DewMRootDir = "/storage/emulated/0/DewM";
    public const string DewMModsDir = "/storage/emulated/0/DewM/Mods";
    public const string DewMSmapiDir = "/storage/emulated/0/DewM/SMAPI";
    public const string DewMLogsDir = "/storage/emulated/0/DewM/Logs";
    public const string DewMLatestLogPath = "/storage/emulated/0/DewM/Logs/MiniDew-latest.txt";

    /// <summary>Optional Intent string extra sent by DewM with a downloaded SMAPI Android .zip path.</summary>
    public const string ExtraSmapiZipPath = "com.nomedesu.minidew.EXTRA_SMAPI_ZIP_PATH";

    /// <summary>Optional Intent string extra sent by DewM with a FileProvider content:// URI (works without All Files Access).</summary>
    public const string ExtraSmapiZipUri = "com.nomedesu.minidew.EXTRA_SMAPI_ZIP_URI";

    public static bool HasAllFilesAccess()
    {
        try
        {
            if (Build.VERSION.SdkInt >= BuildVersionCodes.R)
                return Android.OS.Environment.IsExternalStorageManager;
            return true;
        }
        catch
        {
            return false;
        }
    }

    public static bool IsUsingSharedDewMMods => HasAllFilesAccess();

    public static string GetActiveModsDir()
    {
        if (HasAllFilesAccess())
        {
            try
            {
                Directory.CreateDirectory(DewMModsDir);
                return DewMModsDir;
            }
            catch (Exception ex)
            {
                Console.WriteLine($"[MiniDew] Could not access {DewMModsDir}: {ex.Message}");
            }
        }

        string fallback = Path.Combine(FileTool.ExternalFilesDir, "Mods");
        try { Directory.CreateDirectory(fallback); } catch { }
        return fallback;
    }

    public static int CountInstalledMods()
    {
        try
        {
            string dir = GetActiveModsDir();
            if (!Directory.Exists(dir))
                return 0;

            var list = new System.Collections.Generic.List<string>();
            Launcher.UI.ModTool.FindManifestFile(dir, list);
            return list.Count;
        }
        catch
        {
            return 0;
        }
    }

    public static void RequestAllFilesAccess(Context context)
    {
        if (Build.VERSION.SdkInt < BuildVersionCodes.R)
            return;

        try
        {
            var intent = new Intent(
                Settings.ActionManageAppAllFilesAccessPermission,
                Android.Net.Uri.Parse($"package:{context.PackageName}"));
            intent.AddFlags(ActivityFlags.NewTask);
            context.StartActivity(intent);
        }
        catch
        {
            try
            {
                var fallback = new Intent(Settings.ActionManageAllFilesAccessPermission);
                fallback.AddFlags(ActivityFlags.NewTask);
                context.StartActivity(fallback);
            }
            catch (Exception ex)
            {
                Toast.MakeText(context, $"Cannot open storage settings: {ex.Message}", ToastLength.Short)?.Show();
            }
        }
    }

    public static string? FindLatestStagedSmapiZip()
    {
        if (!HasAllFilesAccess())
            return null;

        try
        {
            if (!Directory.Exists(DewMSmapiDir))
                return null;

            var zips = Directory.GetFiles(DewMSmapiDir, "*.zip")
                .Select(p => new FileInfo(p))
                .OrderByDescending(f => f.LastWriteTimeUtc);

            foreach (var f in zips)
            {
                if (IsValidSmapiAndroidZip(f.FullName))
                    return f.FullName;
            }
        }
        catch (Exception ex)
        {
            Console.WriteLine($"[MiniDew] FindLatestStagedSmapiZip failed: {ex.Message}");
        }

        return null;
    }

    public readonly record struct SmapiArchiveResolution(
        bool IsValid,
        string? ResolvedArchivePath,
        string? ErrorReason,
        bool IsTempFile,
        bool UseSharpCompress);

    public static string NormalizeEntryPath(string? rawPath)
    {
        if (string.IsNullOrEmpty(rawPath))
            return string.Empty;
        var norm = rawPath.Replace('\\', '/').Trim();
        while (norm.StartsWith("./", StringComparison.Ordinal))
            norm = norm.Substring(2);
        return norm.TrimStart('/');
    }

    public static string GetNormalizedEntryFileName(string? rawPath)
    {
        var norm = NormalizeEntryPath(rawPath).TrimEnd('/');
        int idx = norm.LastIndexOf('/');
        return idx >= 0 ? norm.Substring(idx + 1) : norm;
    }

    /// <summary>
    /// Validates entries inside a mod archive (.zip / .rar) BEFORE extraction into Mods/.
    /// Returns null if valid (contains manifest.json and is not a SMAPI installer),
    /// or a clear human-readable error message explaining why extraction was blocked.
    /// </summary>
    public static string? ValidateModArchiveEntries(IEnumerable<string?> rawEntryPaths)
    {
        bool hasManifest = false;
        bool isPcSmapiInstaller = false;
        bool hasSmapiDll = false;
        bool isSourceCode = false;
        bool hasAndroidManifest = false;
        bool hasClassesDex = false;

        foreach (var raw in rawEntryPaths)
        {
            var norm = NormalizeEntryPath(raw);
            if (string.IsNullOrWhiteSpace(norm)
                || norm.StartsWith("__MACOSX/", StringComparison.OrdinalIgnoreCase)
                || norm.EndsWith("/", StringComparison.Ordinal))
                continue;

            var fileName = GetNormalizedEntryFileName(norm);
            if (fileName.Equals("manifest.json", StringComparison.OrdinalIgnoreCase))
                hasManifest = true;

            if (fileName.Equals("install on Windows.bat", StringComparison.OrdinalIgnoreCase)
                || fileName.Equals("install on Linux.sh", StringComparison.OrdinalIgnoreCase)
                || fileName.Equals("install on macOS.command", StringComparison.OrdinalIgnoreCase)
                || fileName.Equals("install.dat", StringComparison.OrdinalIgnoreCase)
                || fileName.Equals("SMAPI.Installer.dll", StringComparison.OrdinalIgnoreCase)
                || fileName.Equals("SMAPI.Installer.exe", StringComparison.OrdinalIgnoreCase))
            {
                isPcSmapiInstaller = true;
            }

            if (fileName.Equals("StardewModdingAPI.dll", StringComparison.OrdinalIgnoreCase))
                hasSmapiDll = true;

            if (fileName.Equals("StardewModdingAPI.csproj", StringComparison.OrdinalIgnoreCase)
                || norm.Contains("/src/SMAPI/", StringComparison.OrdinalIgnoreCase))
            {
                isSourceCode = true;
            }

            if (norm.Equals("AndroidManifest.xml", StringComparison.OrdinalIgnoreCase))
                hasAndroidManifest = true;
            if (norm.Equals("classes.dex", StringComparison.OrdinalIgnoreCase))
                hasClassesDex = true;
        }

        if (isPcSmapiInstaller && !hasManifest)
        {
            return "This is the PC SMAPI Installer (not a Stardew Valley mod) and cannot run on Android.\n\n" +
                   "MiniDew already includes SMAPI Android 4.5.2.1 built-in — do NOT install SMAPI into the Mods folder.";
        }

        if (hasSmapiDll && !hasManifest)
        {
            return "This is SMAPI Android API (not a mod).\n\n" +
                   "MiniDew already includes SMAPI 4.5.2.1 built-in, or install it from the Runner tab → SMAPI card.";
        }

        if (isSourceCode && !hasManifest)
            return "This archive contains source code, not a compiled Stardew Valley mod.";

        if (hasAndroidManifest && hasClassesDex && !hasManifest)
            return "This is an Android APK file, not a Stardew Valley mod archive.";

        if (!hasManifest)
            return "Not found manifest.json — this archive is not a valid SMAPI mod.";

        return null;
    }

    /// <summary>
    /// Safely detects and deletes stray non-mod SMAPI installer / SMAPI runtime folders sitting inside
    /// Mods/ (e.g. "SMAPI 4.5.2 installer" accidentally extracted from Nexus Mods #2400).
    /// NEVER deletes any folder that contains a manifest.json anywhere inside it.
    /// </summary>
    public static IReadOnlyList<string> CleanupInvalidNonModFolders(string? modsDirOverride = null)
    {
        var removed = new List<string>();
        try
        {
            string modsDir = string.IsNullOrWhiteSpace(modsDirOverride)
                ? GetActiveModsDir()
                : modsDirOverride;
            if (!Directory.Exists(modsDir))
                return removed;

            foreach (var dir in Directory.GetDirectories(modsDir))
            {
                try
                {
                    if (!IsConfirmedInvalidSmapiFolder(dir))
                        continue;

                    var name = Path.GetFileName(dir);
                    Directory.Delete(dir, recursive: true);
                    removed.Add(name);
                    Console.WriteLine($"[MiniDew] Auto-removed invalid non-mod folder from Mods: {name}");
                }
                catch (Exception ex)
                {
                    Console.WriteLine($"[MiniDew] Could not remove invalid folder '{dir}': {ex.Message}");
                }
            }
        }
        catch (Exception ex)
        {
            Console.WriteLine($"[MiniDew] CleanupInvalidNonModFolders skipped: {ex.Message}");
        }
        return removed;
    }

    static bool IsConfirmedInvalidSmapiFolder(string dirPath)
    {
        // Hard safety guard: NEVER touch any directory that contains a manifest.json anywhere inside
        if (ContainsManifestRecursive(dirPath, maxDepth: 4))
            return false;

        // 1. PC SMAPI Installer signature (e.g. "SMAPI 4.5.2 installer")
        if (File.Exists(Path.Combine(dirPath, "install on Windows.bat"))
            || File.Exists(Path.Combine(dirPath, "install on Linux.sh"))
            || File.Exists(Path.Combine(dirPath, "install on macOS.command")))
        {
            return true;
        }

        string internalDir = Path.Combine(dirPath, "internal");
        if (Directory.Exists(internalDir))
        {
            string[] platforms = { "windows", "linux", "macos" };
            foreach (var plat in platforms)
            {
                string platDir = Path.Combine(internalDir, plat);
                if (File.Exists(Path.Combine(platDir, "install.dat"))
                    || File.Exists(Path.Combine(platDir, "SMAPI.Installer.dll"))
                    || File.Exists(Path.Combine(platDir, "SMAPI.Installer.exe")))
                {
                    return true;
                }
            }
        }

        // 2. Misplaced Android SMAPI API folder (e.g. "SMAPI-Android-4.5.2.1")
        bool hasSmapiApiAtRoot = File.Exists(Path.Combine(dirPath, "StardewModdingAPI.dll"))
            && (Directory.Exists(Path.Combine(dirPath, "smapi-internal"))
                || File.Exists(Path.Combine(dirPath, "SMAPI.Toolkit.dll")));
        if (hasSmapiApiAtRoot)
            return true;

        // 3. Misplaced SMAPI GitHub source code folder
        if (File.Exists(Path.Combine(dirPath, "StardewModdingAPI.csproj"))
            || File.Exists(Path.Combine(dirPath, "src", "SMAPI", "StardewModdingAPI.csproj")))
        {
            return true;
        }

        return false;
    }

    static bool ContainsManifestRecursive(string dirPath, int maxDepth, int depth = 0)
    {
        try
        {
            if (depth > maxDepth)
                return false;

            foreach (var file in Directory.EnumerateFiles(dirPath))
            {
                if (Path.GetFileName(file).Equals("manifest.json", StringComparison.OrdinalIgnoreCase))
                    return true;
            }

            if (depth == maxDepth)
                return false;

            foreach (var sub in Directory.EnumerateDirectories(dirPath))
            {
                if (ContainsManifestRecursive(sub, maxDepth, depth + 1))
                    return true;
            }
        }
        catch
        {
            // Err on the side of safety: if unreadable, pretend manifest might exist so we never delete it
            return true;
        }
        return false;
    }

    public static bool IsValidSmapiAndroidZip(string zipPath)
    {
        var res = ResolveSmapiArchive(zipPath, allowNestedExtraction: true);
        if (res.IsTempFile && !string.IsNullOrEmpty(res.ResolvedArchivePath))
        {
            try { File.Delete(res.ResolvedArchivePath); } catch { }
        }
        return res.IsValid;
    }

    public static SmapiArchiveResolution ResolveSmapiArchive(string archivePath, bool allowNestedExtraction = true)
    {
        if (string.IsNullOrWhiteSpace(archivePath))
            return new SmapiArchiveResolution(false, null, "No file path was provided.", false, false);

        FileInfo fi;
        try
        {
            fi = new FileInfo(archivePath);
        }
        catch (Exception ex)
        {
            return new SmapiArchiveResolution(false, null, $"Invalid file path ({ex.Message}).", false, false);
        }

        if (!fi.Exists)
            return new SmapiArchiveResolution(false, null, $"Selected file could not be found or accessed:\n{archivePath}\n\nIf you picked from external storage without All Files Access, try again with Install Zip or grant Storage Access.", false, false);

        if (fi.Length <= 0)
            return new SmapiArchiveResolution(false, null, $"Selected file '{fi.Name}' is empty (0 bytes). Please re-download the SMAPI Android .zip.", false, false);

        if (FileTool.ConvertBytesToMB(fi.Length) > 100f)
            return new SmapiArchiveResolution(false, null, $"Selected file '{fi.Name}' is too large ({FileTool.ConvertBytesToMB(fi.Length):0.0} MB) to be SMAPI Android API (normally ~1.5–5 MB).", false, false);

        // Try standard System.IO.Compression.ZipFile first
        try
        {
            using var zip = ZipFile.OpenRead(archivePath);
            var fileEntries = zip.Entries
                .Where(e => !FileTool.IsEntryDirectory(e) && !NormalizeEntryPath(e.FullName).StartsWith("__MACOSX/", StringComparison.OrdinalIgnoreCase))
                .ToList();

            if (fileEntries.Any(e => GetNormalizedEntryFileName(e.FullName).Equals("StardewModdingAPI.dll", StringComparison.OrdinalIgnoreCase)))
                return new SmapiArchiveResolution(true, archivePath, null, false, false);

            // Check for a nested .zip (e.g., Nexus/Discord repack containing SMAPI-Android-4.x.x.zip inside)
            if (allowNestedExtraction)
            {
                var nestedZipEntries = fileEntries
                    .Where(e => GetNormalizedEntryFileName(e.FullName).EndsWith(".zip", StringComparison.OrdinalIgnoreCase)
                                && e.Length > 0 && e.Length <= 80L * 1024 * 1024)
                    .OrderByDescending(e => GetNormalizedEntryFileName(e.FullName).Contains("SMAPI", StringComparison.OrdinalIgnoreCase))
                    .ThenByDescending(e => GetNormalizedEntryFileName(e.FullName).Contains("Android", StringComparison.OrdinalIgnoreCase))
                    .Take(4)
                    .ToList();

                foreach (var nested in nestedZipEntries)
                {
                    var tempPath = ExtractNestedEntryToTemp(nested.Open(), GetNormalizedEntryFileName(nested.FullName));
                    if (tempPath != null)
                    {
                        var innerRes = ResolveSmapiArchive(tempPath, allowNestedExtraction: false);
                        if (innerRes.IsValid)
                            return new SmapiArchiveResolution(true, tempPath, null, true, innerRes.UseSharpCompress);
                        try { File.Delete(tempPath); } catch { }
                    }
                }
            }

            var entryPaths = fileEntries.Select(e => NormalizeEntryPath(e.FullName)).ToList();
            return new SmapiArchiveResolution(false, null, DiagnoseInvalidSmapiEntries(fi.Name, fi.Length, entryPaths), false, false);
        }
        catch (UnauthorizedAccessException ex)
        {
            return new SmapiArchiveResolution(false, null, $"Permission denied reading '{fi.Name}': {ex.Message}\n\nPlease tap 'Grant Storage Access' or use 'Install Zip'.", false, false);
        }
        catch (InvalidDataException)
        {
            // Fall through to SharpCompress (handles .rar, .7z, or non-standard .zip archives)
        }
        catch (Exception ex)
        {
            Console.WriteLine($"[MiniDew] ZipFile.OpenRead failed for {archivePath}: {ex.Message}");
            // Fall through to SharpCompress as secondary attempt
        }

        // Secondary attempt: SharpCompress (supports .rar, .7z, non-standard zip)
        try
        {
            using var archive = ArchiveFactory.OpenArchive(archivePath);
            var fileEntries = archive.Entries
                .Where(e => !e.IsDirectory && !NormalizeEntryPath(e.Key).StartsWith("__MACOSX/", StringComparison.OrdinalIgnoreCase))
                .ToList();

            if (fileEntries.Any(e => GetNormalizedEntryFileName(e.Key).Equals("StardewModdingAPI.dll", StringComparison.OrdinalIgnoreCase)))
                return new SmapiArchiveResolution(true, archivePath, null, false, true);

            if (allowNestedExtraction)
            {
                var nestedEntries = fileEntries
                    .Where(e => GetNormalizedEntryFileName(e.Key).EndsWith(".zip", StringComparison.OrdinalIgnoreCase)
                                && e.Size > 0 && e.Size <= 80L * 1024 * 1024)
                    .OrderByDescending(e => GetNormalizedEntryFileName(e.Key).Contains("SMAPI", StringComparison.OrdinalIgnoreCase))
                    .Take(4)
                    .ToList();

                foreach (var nested in nestedEntries)
                {
                    using var stream = nested.OpenEntryStream();
                    var tempPath = ExtractNestedEntryToTemp(stream, GetNormalizedEntryFileName(nested.Key));
                    if (tempPath != null)
                    {
                        var innerRes = ResolveSmapiArchive(tempPath, allowNestedExtraction: false);
                        if (innerRes.IsValid)
                            return new SmapiArchiveResolution(true, tempPath, null, true, innerRes.UseSharpCompress);
                        try { File.Delete(tempPath); } catch { }
                    }
                }
            }

            var entryPaths = fileEntries.Select(e => NormalizeEntryPath(e.Key)).ToList();
            return new SmapiArchiveResolution(false, null, DiagnoseInvalidSmapiEntries(fi.Name, fi.Length, entryPaths), false, true);
        }
        catch (Exception ex)
        {
            return new SmapiArchiveResolution(false, null,
                $"Cannot open '{fi.Name}' as a valid archive ({ex.Message}).\n\nThe download may be incomplete/corrupted or an HTML webpage instead of a .zip file.",
                false, false);
        }
    }

    static string? ExtractNestedEntryToTemp(Stream entryStream, string fileName)
    {
        try
        {
            var dir = Path.Combine(Application.Context.CacheDir.AbsolutePath, "smapi_nested");
            Directory.CreateDirectory(dir);
            var safeName = string.IsNullOrWhiteSpace(fileName) ? "nested_smapi.zip" : Path.GetFileName(fileName);
            var tempPath = Path.Combine(dir, $"{Guid.NewGuid():N}_{safeName}");
            using (entryStream)
            using (var output = File.Create(tempPath))
            {
                entryStream.CopyTo(output);
            }
            return tempPath;
        }
        catch
        {
            return null;
        }
    }

    static string DiagnoseInvalidSmapiEntries(string fileName, long sizeBytes, List<string> entryPaths)
    {
        if (entryPaths.Any(p => p.EndsWith("StardewModdingAPI.csproj", StringComparison.OrdinalIgnoreCase)
                             || p.Contains("/src/SMAPI/", StringComparison.OrdinalIgnoreCase)))
        {
            return $"'{fileName}' is GitHub Source Code (not a compiled SMAPI Android build).\n\n" +
                   "Do NOT download 'Source code (zip)' on GitHub.\n" +
                   "Instead tap 'Auto Download' in MiniDew, or download the compiled SMAPI-Android .zip from Nexus Mods / DewM.";
        }

        if (entryPaths.Any(p => p.EndsWith("install on Windows.bat", StringComparison.OrdinalIgnoreCase)
                             || p.EndsWith("install on Linux.sh", StringComparison.OrdinalIgnoreCase)
                             || p.EndsWith("install.dat", StringComparison.OrdinalIgnoreCase)))
        {
            return $"'{fileName}' is the PC version of SMAPI Installer, which cannot run on Android.\n\n" +
                   "Please download SMAPI for Android (.zip) via 'Auto Download' in MiniDew or from DewM / Nexus Mods.";
        }

        if (entryPaths.Any(p => p.Equals("AndroidManifest.xml", StringComparison.OrdinalIgnoreCase))
            && entryPaths.Any(p => p.Equals("classes.dex", StringComparison.OrdinalIgnoreCase)))
        {
            return $"'{fileName}' is an Android APK file, not a SMAPI API .zip archive.";
        }

        if (entryPaths.Any(p => GetNormalizedEntryFileName(p).Equals("manifest.json", StringComparison.OrdinalIgnoreCase)))
        {
            return $"'{fileName}' looks like a Stardew Valley Mod (.zip), not SMAPI API.\n\n" +
                   "Please install mods from the 'Mods' tab (or via DewM), and install SMAPI Android .zip here.";
        }

        var preview = entryPaths.Take(4).ToList();
        var previewText = preview.Count > 0
            ? string.Join("\n• ", preview)
            : "(archive has no files)";
        return $"Selected zip does not contain StardewModdingAPI.dll for Android.\n\n" +
               $"File: {fileName} ({sizeBytes / 1024} KB)\n" +
               $"Entries found:\n• {previewText}";
    }

    public static void MirrorSmapiLogToDewM()
    {
        if (!HasAllFilesAccess())
            return;

        try
        {
            string src = SmapiLogTool.GetLogFilePath();
            if (!File.Exists(src))
                return;

            Directory.CreateDirectory(DewMLogsDir);
            File.Copy(src, DewMLatestLogPath, overwrite: true);
        }
        catch (Exception ex)
        {
            Console.WriteLine($"[MiniDew] MirrorSmapiLogToDewM skipped: {ex.Message}");
        }
    }

    public static bool IsDewMInstalled(Context context)
        => ApkTool.IsInstalled(DewMPackage);

    public static void OpenDewM(Context context)
    {
        try
        {
            var intent = context.PackageManager?.GetLaunchIntentForPackage(DewMPackage);
            if (intent != null)
            {
                intent.AddFlags(ActivityFlags.NewTask);
                context.StartActivity(intent);
            }
            else
            {
                Toast.MakeText(context, "DewM companion app is not installed.", ToastLength.Short)?.Show();
            }
        }
        catch (Exception ex)
        {
            Toast.MakeText(context, $"Cannot open DewM: {ex.Message}", ToastLength.Short)?.Show();
        }
    }
}
