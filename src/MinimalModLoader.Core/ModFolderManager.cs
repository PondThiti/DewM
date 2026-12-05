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
