using System.IO.Compression;
using System.Text.Json;
using MinimalModLoader.Abstractions;

namespace MinimalModLoader.Core;

public sealed record ModInstallResult(
    int ExtractedFiles,
    IReadOnlyList<string> TopLevelFolders,
    string TargetModsDirectory);

public sealed record ModFolderEntry(
    string FolderName,
    string FolderPath,
    bool IsEnabled,
    ModManifest? Manifest);

/// <summary>
/// Android 11+ friendly Mods directory manager for DewM / MinimalModLoader.
/// Uses shared storage (/storage/emulated/0/DewM/Mods) on Android instead of restricted Android/data,
/// supports Zip-Slip-safe .zip installation, and SMAPI-compatible dot-prefix enable/disable toggling.
/// </summary>
public static class ModFolderManager
{
    public const string AndroidDefaultModsPath = "/storage/emulated/0/DewM/Mods";
    public const string ModsDirEnvironmentVariable = "DEWM_MODS_DIR";

    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        PropertyNameCaseInsensitive = true,
        ReadCommentHandling = JsonCommentHandling.Skip,
        AllowTrailingCommas = true
    };

    public static string ResolveDefaultModsDirectory(
        string? explicitModsDir = null,
        bool? isAndroidOverride = null,
        Func<string, string?>? envReader = null)
    {
        if (!string.IsNullOrWhiteSpace(explicitModsDir))
            return Path.GetFullPath(explicitModsDir);

        var env = (envReader ?? Environment.GetEnvironmentVariable)(ModsDirEnvironmentVariable);
        if (!string.IsNullOrWhiteSpace(env))
            return Path.GetFullPath(env);

        var isAndroid = isAndroidOverride ?? OperatingSystem.IsAndroid();
        if (isAndroid)
            return AndroidDefaultModsPath;

        return Path.Combine(AppContext.BaseDirectory, "Mods");
    }

    public static ModInstallResult InstallModZip(string zipFilePath, string modsDirectory)
    {
        if (string.IsNullOrWhiteSpace(zipFilePath) || !File.Exists(zipFilePath))
            throw new FileNotFoundException($"Mod archive not found: '{zipFilePath}'.", zipFilePath);

        Directory.CreateDirectory(modsDirectory);
        var fullTargetRoot = Path.GetFullPath(modsDirectory);
        if (!fullTargetRoot.EndsWith(Path.DirectorySeparatorChar))
            fullTargetRoot += Path.DirectorySeparatorChar;

        var fallbackFolder = Path.GetFileNameWithoutExtension(zipFilePath);
        var topFolders = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var extractedCount = 0;

        using var archive = ZipFile.OpenRead(zipFilePath);
        ValidateModZipArchive(archive);

        foreach (var entry in archive.Entries)
        {
            var normalized = NormalizeZipEntryPath(entry.FullName);
            if (normalized is null)
                throw new InvalidDataException($"Blocked unsafe ZIP entry path (Zip-Slip): '{entry.FullName}'.");

            if (normalized.Length == 0 || normalized.StartsWith("__MACOSX/", StringComparison.OrdinalIgnoreCase))
                continue;

            var segments = normalized.Split('/', StringSplitOptions.RemoveEmptyEntries);
            if (segments.Length == 0)
                continue;

            var isDirectory = entry.FullName.EndsWith('/') || entry.FullName.EndsWith('\\');
            var effectiveSegments = (!isDirectory && segments.Length == 1 && !string.IsNullOrWhiteSpace(fallbackFolder))
                ? [fallbackFolder, segments[0]]
                : segments;

            if (effectiveSegments.Length > 1 || isDirectory)
                topFolders.Add(effectiveSegments[0]);

            var relativeOsPath = Path.Combine(effectiveSegments);
            var destinationPath = Path.GetFullPath(Path.Combine(modsDirectory, relativeOsPath));

            if (!destinationPath.StartsWith(fullTargetRoot, StringComparison.OrdinalIgnoreCase))
                throw new InvalidDataException($"Blocked unsafe extraction path outside Mods root: '{entry.FullName}'.");

            if (isDirectory)
            {
                Directory.CreateDirectory(destinationPath);
            }
            else
            {
                var parentDir = Path.GetDirectoryName(destinationPath);
                if (!string.IsNullOrEmpty(parentDir))
                    Directory.CreateDirectory(parentDir);

                entry.ExtractToFile(destinationPath, overwrite: true);
                extractedCount++;
            }
        }

        return new ModInstallResult(
            extractedCount,
            topFolders.OrderBy(f => f, StringComparer.OrdinalIgnoreCase).ToArray(),
            modsDirectory);
    }

    /// <summary>
    /// Safely removes stray non-mod SMAPI installer / SMAPI runtime folders sitting inside Mods/
    /// (e.g. "SMAPI 4.5.2 installer" accidentally extracted from PC SMAPI).
    /// Never removes any folder containing a manifest.json anywhere inside it.
    /// </summary>
    public static IReadOnlyList<string> CleanupInvalidNonModFolders(string modsDirectory)
    {
        if (!Directory.Exists(modsDirectory))
            return [];

        var removed = new List<string>();
        foreach (var dir in Directory.EnumerateDirectories(modsDirectory))
        {
            if (!IsConfirmedInvalidSmapiFolder(dir))
                continue;

            var name = Path.GetFileName(dir);
            Directory.Delete(dir, recursive: true);
            removed.Add(name);
        }
        return removed;
    }

    private static void ValidateModZipArchive(ZipArchive archive)
    {
        var hasManifest = false;
        var isPcSmapiInstaller = false;
        var hasSmapiDll = false;
        var isSourceCode = false;
        var hasAndroidManifest = false;
        var hasClassesDex = false;

        foreach (var entry in archive.Entries)
        {
            var normalized = NormalizeZipEntryPath(entry.FullName);
            if (normalized is null)
                throw new InvalidDataException($"Blocked unsafe ZIP entry path (Zip-Slip): '{entry.FullName}'.");

            if (normalized.Length == 0 || normalized.StartsWith("__MACOSX/", StringComparison.OrdinalIgnoreCase))
                continue;

            var isDirectory = entry.FullName.EndsWith('/') || entry.FullName.EndsWith('\\');
            if (isDirectory)
                continue;

            var fileName = normalized.Contains('/')
                ? normalized[(normalized.LastIndexOf('/') + 1)..]
                : normalized;

            if (fileName.Equals("manifest.json", StringComparison.OrdinalIgnoreCase))
                hasManifest = true;

            if (fileName.Equals("install on Windows.bat", StringComparison.OrdinalIgnoreCase) ||
                fileName.Equals("install on Linux.sh", StringComparison.OrdinalIgnoreCase) ||
                fileName.Equals("install on macOS.command", StringComparison.OrdinalIgnoreCase) ||
                fileName.Equals("install.dat", StringComparison.OrdinalIgnoreCase) ||
                fileName.Equals("SMAPI.Installer.dll", StringComparison.OrdinalIgnoreCase) ||
                fileName.Equals("SMAPI.Installer.exe", StringComparison.OrdinalIgnoreCase))
            {
                isPcSmapiInstaller = true;
            }

            if (fileName.Equals("StardewModdingAPI.dll", StringComparison.OrdinalIgnoreCase))
                hasSmapiDll = true;

            if (fileName.Equals("StardewModdingAPI.csproj", StringComparison.OrdinalIgnoreCase) ||
                normalized.Contains("/src/SMAPI/", StringComparison.OrdinalIgnoreCase))
            {
                isSourceCode = true;
            }

            if (normalized.Equals("AndroidManifest.xml", StringComparison.OrdinalIgnoreCase))
                hasAndroidManifest = true;
            if (normalized.Equals("classes.dex", StringComparison.OrdinalIgnoreCase))
                hasClassesDex = true;
        }

        if (isPcSmapiInstaller && !hasManifest)
            throw new InvalidDataException("Archive is the PC SMAPI Installer, not a Stardew Valley mod (cannot be installed into Mods/).");

        if (hasSmapiDll && !hasManifest)
            throw new InvalidDataException("Archive is SMAPI Android API, not a Stardew Valley mod (do not extract into Mods/).");

        if (isSourceCode && !hasManifest)
            throw new InvalidDataException("Archive contains source code rather than a compiled mod.");

        if (hasAndroidManifest && hasClassesDex && !hasManifest)
            throw new InvalidDataException("Archive is an Android APK, not a Stardew Valley mod ZIP.");

        if (!hasManifest)
            throw new InvalidDataException("Archive does not contain a manifest.json and is not a valid SMAPI mod.");
    }

    private static bool IsConfirmedInvalidSmapiFolder(string dirPath)
    {
        if (ContainsManifestRecursive(dirPath, maxDepth: 4))
            return false;

        if (File.Exists(Path.Combine(dirPath, "install on Windows.bat")) ||
            File.Exists(Path.Combine(dirPath, "install on Linux.sh")) ||
            File.Exists(Path.Combine(dirPath, "install on macOS.command")))
        {
            return true;
        }

        var internalDir = Path.Combine(dirPath, "internal");
        if (Directory.Exists(internalDir))
        {
            foreach (var plat in new[] { "windows", "linux", "macos" })
            {
                var platDir = Path.Combine(internalDir, plat);
                if (File.Exists(Path.Combine(platDir, "install.dat")) ||
                    File.Exists(Path.Combine(platDir, "SMAPI.Installer.dll")) ||
                    File.Exists(Path.Combine(platDir, "SMAPI.Installer.exe")))
                {
                    return true;
                }
            }
        }

        if (File.Exists(Path.Combine(dirPath, "StardewModdingAPI.dll")) &&
            (Directory.Exists(Path.Combine(dirPath, "smapi-internal")) ||
             File.Exists(Path.Combine(dirPath, "SMAPI.Toolkit.dll"))))
        {
            return true;
        }

        if (File.Exists(Path.Combine(dirPath, "StardewModdingAPI.csproj")) ||
            File.Exists(Path.Combine(dirPath, "src", "SMAPI", "StardewModdingAPI.csproj")))
        {
            return true;
        }

        return false;
    }

    private static bool ContainsManifestRecursive(string dirPath, int maxDepth, int depth = 0)
    {
        if (depth > maxDepth)
            return false;

        try
        {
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
            return true;
        }

        return false;
    }

    public static string SetModEnabled(string modFolderPath, bool enable)
    {
        if (!Directory.Exists(modFolderPath))
            throw new DirectoryNotFoundException($"Mod folder not found: '{modFolderPath}'.");

        var trimmed = modFolderPath.TrimEnd(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar);
        var parent = Path.GetDirectoryName(trimmed)
            ?? throw new InvalidOperationException("Cannot resolve parent directory.");
        var currentName = Path.GetFileName(trimmed);

        var newName = enable
            ? currentName.TrimStart('.')
            : (currentName.StartsWith('.') ? currentName : "." + currentName);

        if (string.Equals(currentName, newName, StringComparison.Ordinal))
            return trimmed;

        var targetPath = Path.Combine(parent, newName);
        if (Directory.Exists(targetPath))
            throw new IOException($"Target folder already exists: '{targetPath}'.");

        Directory.Move(trimmed, targetPath);
        return targetPath;
    }

    public static IReadOnlyList<ModFolderEntry> ListAllMods(string modsDirectory)
    {
        if (!Directory.Exists(modsDirectory))
            return [];

        var results = new List<ModFolderEntry>();
        foreach (var dir in Directory.EnumerateDirectories(modsDirectory).OrderBy(d => d, StringComparer.OrdinalIgnoreCase))
        {
            var name = Path.GetFileName(dir);
            var enabled = !name.StartsWith('.');
            CollectEntries(dir, enabled, depth: 0, results);
        }
        return results;
    }

    private static void CollectEntries(string dir, bool isEnabled, int depth, List<ModFolderEntry> results)
    {
        if (depth > 3) return;
        var manifestPath = Path.Combine(dir, "manifest.json");
        if (File.Exists(manifestPath))
        {
            ModManifest? manifest = null;
            try
            {
                var raw = File.ReadAllText(manifestPath).TrimStart('\uFEFF');
                manifest = JsonSerializer.Deserialize<ModManifest>(raw, JsonOptions);
            }
            catch
            {
                // Keep entry visible even if manifest is malformed
            }
            results.Add(new ModFolderEntry(Path.GetFileName(dir), dir, isEnabled, manifest));
            return;
        }

        foreach (var sub in Directory.EnumerateDirectories(dir).OrderBy(d => d, StringComparer.OrdinalIgnoreCase))
        {
            var subEnabled = isEnabled && !Path.GetFileName(sub).StartsWith('.');
            CollectEntries(sub, subEnabled, depth + 1, results);
        }
    }

    private static string? NormalizeZipEntryPath(string raw)
    {
        var normalized = raw.Replace('\\', '/').TrimStart('/');
        var parts = normalized.Split('/', StringSplitOptions.RemoveEmptyEntries);
        foreach (var part in parts)
        {
            if (part == "..")
                return null;
        }
        return normalized.TrimEnd('/');
    }
}
