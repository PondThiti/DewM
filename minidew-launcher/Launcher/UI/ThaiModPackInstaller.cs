using Android.App;
using Android.Content;
using Launcher.Tool;
using Newtonsoft.Json;
using Newtonsoft.Json.Linq;
using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Threading.Tasks;

namespace Launcher.UI;

internal readonly record struct BundledThaiModSpec(
    string DisplayName,
    string UniqueId,
    string BundledVersion,
    string ExpectedFolderName,
    string AssetPath,
    string ZipFileName);

internal readonly record struct InstalledThaiModState(
    BundledThaiModSpec Spec,
    bool IsInstalled,
    bool IsEnabled,
    string? InstalledVersion,
    string? FolderPath);

internal readonly record struct ThaiModPackStatus(
    IReadOnlyList<InstalledThaiModState> Items,
    string TargetModsDir,
    bool IsSharedDewMDir)
{
    public int TotalCount => Items.Count;
    public int InstalledCount => Items.Count(i => i.IsInstalled);
    public int EnabledCount => Items.Count(i => i.IsInstalled && i.IsEnabled);
    public int DisabledCount => Items.Count(i => i.IsInstalled && !i.IsEnabled);
    public bool AllInstalled => InstalledCount == TotalCount;
    public bool AllReady => EnabledCount == TotalCount;
}

/// <summary>
/// Offline installer for the built-in Thai Mod Pack bundled in MiniDew assets:
/// Content Patcher 2.8.1 + Thai Font Adjuster 1.0.2 + Stardew Valley - THAI 2.5.3.
/// Extracts cleanly into the active Mods folder (/storage/emulated/0/DewM/Mods or app-internal Mods).
/// </summary>
internal static class ThaiModPackInstaller
{
    public static readonly IReadOnlyList<BundledThaiModSpec> BundledMods = new[]
    {
        new BundledThaiModSpec(
            DisplayName: "Content Patcher",
            UniqueId: "Pathoschild.ContentPatcher",
            BundledVersion: "2.8.1",
            ExpectedFolderName: "ContentPatcher",
            AssetPath: "mods/thai/Content Patcher 2.8.1-1915-2-8-1-1761499050.zip",
            ZipFileName: "Content Patcher 2.8.1-1915-2-8-1-1761499050.zip"),
        new BundledThaiModSpec(
            DisplayName: "Thai Font Adjuster",
            UniqueId: "ELL.ThaiFontAdjuster",
            BundledVersion: "1.0.2",
            ExpectedFolderName: "ThaiFontAdjuster",
            AssetPath: "mods/thai/Thai Font Adjuster-9586-1-0-2-1732461284.zip",
            ZipFileName: "Thai Font Adjuster-9586-1-0-2-1732461284.zip"),
        new BundledThaiModSpec(
            DisplayName: "Stardew Valley - THAI",
            UniqueId: "ELL.StardewValleyTHAI",
            BundledVersion: "2.5.3",
            ExpectedFolderName: "Stardew Valley - THAI",
            AssetPath: "mods/thai/Stardew Valley - THAI-7052-2-5-3-1734858986.zip",
            ZipFileName: "Stardew Valley - THAI-7052-2-5-3-1734858986.zip"),
    };

    static readonly JsonLoadSettings LenientJsonSettings = new()
    {
        CommentHandling = CommentHandling.Ignore,
        LineInfoHandling = LineInfoHandling.Ignore
    };

    public static bool HasAllBundledAssets(Context? context = null)
    {
        try
        {
            var ctx = context ?? Application.Context;
            if (ctx?.Assets == null)
                return false;

            foreach (var spec in BundledMods)
            {
                using var stream = ctx.Assets.Open(spec.AssetPath);
                if (stream == null)
                    return false;
            }
            return true;
        }
        catch
        {
            return false;
        }
    }

    public static ThaiModPackStatus InspectStatus()
    {
        string modsDir = DewMBridge.GetActiveModsDir();
        bool isShared = DewMBridge.IsUsingSharedDewMMods;
        var foundById = new Dictionary<string, (bool Enabled, string? Version, string FolderPath)>(
            StringComparer.OrdinalIgnoreCase);

        try
        {
            if (Directory.Exists(modsDir))
            {
                var manifests = new List<string>();
                ModTool.FindManifestFile(modsDir, manifests);
                string rootFull = Path.GetFullPath(modsDir).TrimEnd(Path.DirectorySeparatorChar);

                foreach (var manifestPath in manifests)
                {
                    try
                    {
                        var text = File.ReadAllText(manifestPath).TrimStart('\uFEFF');
                        var obj = JObject.Parse(text, LenientJsonSettings);
                        var uniqueId = obj.Properties()
                            .FirstOrDefault(p => p.Name.Equals("UniqueID", StringComparison.OrdinalIgnoreCase))
                            ?.Value?.ToString()?.Trim();
                        if (string.IsNullOrWhiteSpace(uniqueId))
                            continue;

                        var version = obj.Properties()
                            .FirstOrDefault(p => p.Name.Equals("Version", StringComparison.OrdinalIgnoreCase))
                            ?.Value?.ToString()?.Trim();
                        var folderPath = Path.GetDirectoryName(manifestPath) ?? "";
                        bool enabled = IsPathEnabledUnderRoot(folderPath, rootFull);

                        if (!foundById.TryGetValue(uniqueId, out var existing) || (!existing.Enabled && enabled))
                        {
                            foundById[uniqueId] = (enabled, version, folderPath);
                        }
                    }
                    catch
                    {
                        // Ignore unreadable third-party manifests
                    }
                }
            }
        }
        catch (Exception ex)
        {
            Console.WriteLine($"[MiniDew] InspectStatus for Thai Mod Pack failed: {ex.Message}");
        }

        var items = new List<InstalledThaiModState>(BundledMods.Count);
        foreach (var spec in BundledMods)
        {
            if (foundById.TryGetValue(spec.UniqueId, out var hit))
            {
                items.Add(new InstalledThaiModState(
                    Spec: spec,
                    IsInstalled: true,
                    IsEnabled: hit.Enabled,
                    InstalledVersion: hit.Version,
                    FolderPath: hit.FolderPath));
            }
            else
            {
                items.Add(new InstalledThaiModState(
                    Spec: spec,
                    IsInstalled: false,
                    IsEnabled: false,
                    InstalledVersion: null,
                    FolderPath: null));
            }
        }

        return new ThaiModPackStatus(items, modsDir, isShared);
    }

    static bool IsPathEnabledUnderRoot(string folderPath, string rootFull)
    {
        try
        {
            var current = Path.GetFullPath(folderPath).TrimEnd(Path.DirectorySeparatorChar);
            while (!string.IsNullOrEmpty(current)
                && !current.Equals(rootFull, StringComparison.OrdinalIgnoreCase)
                && current.Length > rootFull.Length)
            {
                var name = Path.GetFileName(current);
                if (!string.IsNullOrEmpty(name) && name.StartsWith('.'))
                    return false;
                var parent = Path.GetDirectoryName(current);
                if (string.IsNullOrEmpty(parent) || parent == current)
                    break;
                current = parent;
            }
            return true;
        }
        catch
        {
            var name = Path.GetFileName(folderPath);
            return !string.IsNullOrEmpty(name) && !name.StartsWith('.');
        }
    }

    public static int EnableAllInstalledThaiMods()
    {
        var status = InspectStatus();
        int changed = 0;
        foreach (var item in status.Items)
        {
            if (!item.IsInstalled || item.IsEnabled || string.IsNullOrEmpty(item.FolderPath))
                continue;

            try
            {
                var oldPath = item.FolderPath;
                var parent = Path.GetDirectoryName(oldPath);
                var folderName = Path.GetFileName(oldPath);
                if (string.IsNullOrEmpty(parent) || string.IsNullOrEmpty(folderName) || !folderName.StartsWith('.'))
                    continue;

                var newPath = Path.Combine(parent, folderName.TrimStart('.'));
                if (Directory.Exists(newPath))
                    Directory.Delete(newPath, recursive: true);

                Directory.Move(oldPath, newPath);
                changed++;
            }
            catch (Exception ex)
            {
                Console.WriteLine($"[MiniDew] Failed to enable {item.Spec.DisplayName}: {ex.Message}");
            }
        }
        return changed;
    }

    public static void InstallThaiModPack(Activity? activity, Action? onCompleted = null)
    {
        var host = activity ?? LauncherActivity.Instance;
        if (host == null)
            return;

        if (!HasAllBundledAssets(host))
        {
            DialogTool.Show("Thai Mod Pack", "Built-in Thai Mod Pack assets were not found in this APK.");
            return;
        }

        TaskTool.Run(host, () =>
        {
            InstallThaiModPackInternal(host, onCompleted);
            return Task.CompletedTask;
        });
    }

    static void InstallThaiModPackInternal(Activity activity, Action? onCompleted)
    {
        TaskTool.SetTitle("Installing Thai Mod Pack");
        var modsDir = DewMBridge.GetActiveModsDir();
        FileTool.MakeSureDirectory(modsDir);
        TaskTool.NewLine($"Target: {modsDir}");

        var cleanedInvalid = DewMBridge.CleanupInvalidNonModFolders(modsDir);
        if (cleanedInvalid.Count > 0)
            TaskTool.NewLine($"Auto-removed invalid non-mod folder(s): {string.Join(", ", cleanedInvalid)}");

        var results = new List<ModInstallResult>();
        var failures = new List<string>();
        var cacheDir = Path.Combine(activity.CacheDir!.AbsolutePath, "thai_mod_pack");
        Directory.CreateDirectory(cacheDir);

        for (int i = 0; i < BundledMods.Count; i++)
        {
            var spec = BundledMods[i];
            TaskTool.SetProgress((i * 100) / BundledMods.Count);
            TaskTool.NewLine($"[{i + 1}/{BundledMods.Count}] {spec.DisplayName} v{spec.BundledVersion}...");

            string tempZip = Path.Combine(cacheDir, spec.ZipFileName);
            try
            {
                using (var input = activity.Assets!.Open(spec.AssetPath))
                using (var output = File.Create(tempZip))
                {
                    input.CopyTo(output);
                }

                // Clean up any disabled duplicate (.ContentPatcher, .ThaiFontAdjuster, .Stardew Valley - THAI)
                RemoveDisabledDuplicateFolder(modsDir, spec.ExpectedFolderName);

                var res = ExtractBundledModZip(tempZip, modsDir, spec);
                results.Add(res);
                TaskTool.NewLine($"OK: {spec.DisplayName} v{spec.BundledVersion}");
            }
            catch (Exception ex)
            {
                failures.Add($"{spec.DisplayName}: {ex.Message}");
                TaskTool.NewLine($"Failed: {spec.DisplayName} — {ex.Message}");
                Console.WriteLine($"[MiniDew] Thai pack install error ({spec.DisplayName}): {ex}");
            }
            finally
            {
                try { if (File.Exists(tempZip)) File.Delete(tempZip); } catch { }
            }
        }

        TaskTool.SetProgress(100);
        TaskTool.NewLine($"Done: {results.Count}/{BundledMods.Count} mods installed.");
        TaskTool.CloseBusyDialog();

        TaskTool.RunMainThread(() =>
        {
            new ModInstallResultDialog(activity, results, failures).Show();
            if (failures.Count == 0)
            {
                ToastNotifyTool.Notify("Thai Mod Pack installed! In game: Language icon -> ภาษาไทย");
            }
            LauncherActivity.Instance?.RefreshModsAndHome();
            onCompleted?.Invoke();
        });
    }

    static void RemoveDisabledDuplicateFolder(string modsDir, string expectedFolderName)
    {
        try
        {
            var disabledPath = Path.Combine(modsDir, "." + expectedFolderName);
            if (Directory.Exists(disabledPath))
                Directory.Delete(disabledPath, recursive: true);

            // Also remove stray file with same name as target directory
            var conflictingFile = Path.Combine(modsDir, expectedFolderName);
            if (File.Exists(conflictingFile))
                File.Delete(conflictingFile);
        }
        catch (Exception ex)
        {
            Console.WriteLine($"[MiniDew] Cleanup disabled duplicate skipped for {expectedFolderName}: {ex.Message}");
        }
    }

    static ModInstallResult ExtractBundledModZip(string zipPath, string modsDir, BundledThaiModSpec spec)
    {
        using var zip = ZipFile.OpenRead(zipPath);
        var result = new ModInstallResult { ZipFileName = spec.ZipFileName };
        bool foundManifest = false;

        foreach (var entry in zip.Entries)
        {
            if (FileTool.IsEntryDirectory(entry))
                continue;

            var normPath = DewMBridge.NormalizeEntryPath(entry.FullName);
            if (string.IsNullOrWhiteSpace(normPath)
                || normPath.StartsWith("__MACOSX/", StringComparison.OrdinalIgnoreCase))
                continue;

            var destPath = FileTool.SafeJoin(modsDir, normPath);
            ZipFileTool.Extract(entry, destPath);

            if (DewMBridge.GetNormalizedEntryFileName(normPath)
                .Equals(ModTool.ManifiestFileName, StringComparison.OrdinalIgnoreCase))
            {
                foundManifest = true;
                try
                {
                    var jsonText = ModInstaller.ReadManifest(entry).TrimStart('\uFEFF');
                    var obj = JObject.Parse(jsonText, LenientJsonSettings);
                    result.Mods.Add((
                        obj["Name"]?.ToString() ?? spec.DisplayName,
                        obj["Version"]?.ToString() ?? spec.BundledVersion));
                }
                catch
                {
                    result.Mods.Add((spec.DisplayName, spec.BundledVersion));
                }
            }
        }

        if (!foundManifest)
            result.Mods.Add((spec.DisplayName, spec.BundledVersion));

        return result;
    }
}
