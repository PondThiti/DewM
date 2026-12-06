using Android.App;
using Android.Content;
using Octokit;
using Launcher.Tool;
using SharpCompress.Archives;
using StardewValley.Network;
using System;
using System.Collections.Generic;
using System.Data;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Net.Http;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using Xamarin.Essentials;

namespace Launcher.UI;

internal static class SMAPIInstaller
{
    public const string GithubOwner = "NRTnarathip";
    public const string GithubRepoName = "SMAPI-Android-1.6";
    public const string NexusModsUrl = "https://www.nexusmods.com/stardewvalley/mods/44436";
    public const string GithubReleasesUrl = "https://github.com/NRTnarathip/SMAPI-Android-1.6/releases";

    // Built-in SMAPI 4.5.2.1 compiled directly against Stardew Valley 1.6.15.3 (Android 11+)
    public const string BundledSmapiAssetPath = "smapi/SMAPI-Android-4.5.2.1-(1796557080).zip";
    public const string BundledSmapiFileName = "SMAPI-Android-4.5.2.1-(1796557080).zip";
    public const string BundledSmapiDisplayVersion = "4.5.2.1";
    public const string BundledSmapiGameTarget = "1.6.15.3";
    public static readonly Version BundledSmapiVersion = new(4, 5, 2, 1);
    public const long BundledSmapiBuildCode = 1796557080L;

    private const string SmapiPrefsName = "minidew_smapi_prefs";
    private const string PrefAutoInstalledBuildCode = "auto_installed_bundled_build_code";
    private const string PrefUserUninstalledBuildCode = "user_uninstalled_bundled_build_code";

    public static bool HasBundledSmapiAsset(Context? context = null)
    {
        try
        {
            var ctx = context ?? Android.App.Application.Context;
            using var stream = ctx?.Assets?.Open(BundledSmapiAssetPath);
            return stream != null;
        }
        catch
        {
            return false;
        }
    }

    /// <summary>
    /// Extracts and installs the built-in SMAPI 4.5.2.1 Android .zip bundled in MiniDew assets.
    /// Works 100% offline with zero external storage permission required.
    /// </summary>
    public static bool TryInstallBundledSmapi(Context? context, out string? error, bool mirrorToDewM = true)
    {
        error = null;
        string? tempZip = null;
        try
        {
            var ctx = context ?? Android.App.Application.Context;
            if (ctx?.Assets == null)
            {
                error = "Android asset manager is unavailable.";
                return false;
            }

            var cacheDir = Path.Combine(ctx.CacheDir.AbsolutePath, "smapi_bundled");
            Directory.CreateDirectory(cacheDir);
            tempZip = Path.Combine(cacheDir, BundledSmapiFileName);

            using (var input = ctx.Assets.Open(BundledSmapiAssetPath))
            using (var output = File.Create(tempZip))
            {
                input.CopyTo(output);
            }

            if (!TryInstallFromStagedZip(tempZip, out error))
                return false;

            SaveBundledInstallState(ctx, autoInstalledCode: BundledSmapiBuildCode, userUninstalledCode: 0L);

            if (mirrorToDewM && DewMBridge.HasAllFilesAccess())
            {
                try
                {
                    Directory.CreateDirectory(DewMBridge.DewMSmapiDir);
                    File.Copy(tempZip, Path.Combine(DewMBridge.DewMSmapiDir, BundledSmapiFileName), overwrite: true);
                }
                catch { }
            }

            return true;
        }
        catch (Exception ex)
        {
            error = $"Failed to install built-in SMAPI {BundledSmapiDisplayVersion}: {ex.Message}";
            Console.WriteLine($"[MiniDew] {error}");
            return false;
        }
        finally
        {
            if (!string.IsNullOrEmpty(tempZip))
            {
                try { File.Delete(tempZip); } catch { }
            }
        }
    }

    /// <summary>
    /// Auto-installs built-in SMAPI 4.5.2.1 on first launch or upgrades older SMAPI installations once per build.
    /// Respects an explicit user Uninstall until the user taps Install Built-in or Play Game.
    /// </summary>
    public static bool EnsureBundledSmapiInstalled(Context? context, bool forceIfMissing = false)
    {
        try
        {
            var ctx = context ?? Android.App.Application.Context;
            if (ctx == null || !HasBundledSmapiAsset(ctx))
                return false;

            var prefs = ctx.GetSharedPreferences(SmapiPrefsName, FileCreationMode.Private);
            long autoInstalledCode = prefs?.GetLong(PrefAutoInstalledBuildCode, 0L) ?? 0L;
            long userUninstalledCode = prefs?.GetLong(PrefUserUninstalledBuildCode, 0L) ?? 0L;

            bool needsInstall = false;
            if (!IsInstalled)
            {
                needsInstall = forceIfMissing || userUninstalledCode != BundledSmapiBuildCode;
            }
            else if (GetCurrentVersion() < BundledSmapiVersion && autoInstalledCode < BundledSmapiBuildCode)
            {
                needsInstall = true;
            }

            if (!needsInstall)
                return false;

            return TryInstallBundledSmapi(ctx, out _, mirrorToDewM: true);
        }
        catch (Exception ex)
        {
            Console.WriteLine($"[MiniDew] EnsureBundledSmapiInstalled skipped: {ex.Message}");
            return false;
        }
    }

    static void SaveBundledInstallState(Context? context, long? autoInstalledCode = null, long? userUninstalledCode = null)
    {
        try
        {
            var ctx = context ?? Android.App.Application.Context;
            var editor = ctx?.GetSharedPreferences(SmapiPrefsName, FileCreationMode.Private)?.Edit();
            if (editor == null) return;
            if (autoInstalledCode.HasValue)
                editor.PutLong(PrefAutoInstalledBuildCode, autoInstalledCode.Value);
            if (userUninstalledCode.HasValue)
                editor.PutLong(PrefUserUninstalledBuildCode, userUninstalledCode.Value);
            editor.Apply();
        }
        catch { }
    }
    public static long GetBuildCode()
    {
        try
        {
            if (IsInstalled is false)
            {
                return 0;
            }

            using var stream = File.OpenRead(GetInstallFilePath);
            var assembly = Mono.Cecil.AssemblyDefinition.ReadAssembly(stream);
            var SMAPIAndroidBuild = assembly.MainModule.Types.Single(t => t.FullName == "StardewModdingAPI.Mobile.SMAPIAndroidBuild");
            string buildString = SMAPIAndroidBuild.Fields.Single(p => p.Name == "BuildCode").Constant as string;
            return long.Parse(buildString);
        }
        catch (Exception ex)
        {
            //ErrorDialogTool.Show(ex);
            return 0;
        }
    }

    public static Version GetCurrentVersion()
    {
        try
        {
            if (IsInstalled is false)
            {
                return new Version(0, 0, 0, 0);
            }

            using var stream = File.OpenRead(GetInstallFilePath);
            var assembly = Mono.Cecil.AssemblyDefinition.ReadAssembly(stream);
            var constantsType = assembly.MainModule.Types.Single(t => t.FullName == "StardewModdingAPI.EarlyConstants");
            var RawApiVersionForAndroidField = constantsType.Fields.Single(p => p.Name == "RawApiVersionForAndroid");
            string version = RawApiVersionForAndroidField.Constant as string;
            return new Version(version);
        }
        catch
        {
            return new Version(0, 0, 0, 0);
        }
    }

    public async static Task<Version?> AsyncGetGitLatestVersion()
    {
        try
        {
            var github = new GitHubClient(new ProductHeaderValue("SMAPI-Android-Launcher"));
            var release = await github.Repository.Release.GetLatest(
                SMAPIInstaller.GithubOwner, SMAPIInstaller.GithubRepoName);

            return ParseVersion(release.TagName);
        }
        catch
        {
        }
        return null;
    }

    public static Version ParseVersion(string tag)
    {
        var match = Regex.Match(tag ?? "", @"\d+(?:\.\d+)+");
        return match.Success && Version.TryParse(match.Value, out var version) ? version : null;
    }

    public static Action OnInstalledSMAPI;

    public static async void OnClickInstallSMAPIZip(object sender, EventArgs eventArgs)
    {
        try
        {
            // Use SAF ACTION_OPEN_DOCUMENT + CopyUriToCache (fixes Android 11-16 content:// & UnauthorizedAccessException)
            var (cancelled, cachedPath, pickError) = await FilePickerTool.PickSingleArchiveToCacheAsync();
            if (cancelled)
                return;

            if (!string.IsNullOrEmpty(pickError) || string.IsNullOrEmpty(cachedPath))
            {
                DialogTool.Show("SMAPI Installer Error", pickError ?? "Could not read selected file.");
                return;
            }

            if (!TryInstallFromStagedZip(cachedPath, out var installError))
            {
                var msg = installError ?? "Selected zip does not contain StardewModdingAPI.dll for Android.";
                if (HasBundledSmapiAsset(LauncherActivity.Instance))
                {
                    DialogTool.Show(
                        "SMAPI Installer Error",
                        msg,
                        buttonOKName: $"Install Built-in {BundledSmapiDisplayVersion}",
                        buttonCancelName: "Close",
                        onClickYes: () =>
                        {
                            if (TryInstallBundledSmapi(LauncherActivity.Instance, out var bundleErr))
                                ToastNotifyTool.Notify($"Installed built-in SMAPI v{GetCurrentVersion()}");
                            else
                                DialogTool.Show("SMAPI Installer Error", bundleErr ?? "Could not install built-in SMAPI.");
                        },
                        onClickCancel: () => { });
                }
                else if (Connectivity.NetworkAccess == NetworkAccess.Internet && LauncherActivity.Instance != null)
                {
                    DialogTool.Show(
                        "SMAPI Installer Error",
                        msg,
                        buttonOKName: "Auto Download SMAPI",
                        buttonCancelName: "Close",
                        onClickYes: () => DownloadAndInstallLatestFromGitHub(LauncherActivity.Instance),
                        onClickCancel: () => { });
                }
                else
                {
                    DialogTool.Show("SMAPI Installer Error", msg);
                }
                return;
            }

            ToastNotifyTool.Notify($"Installed SMAPI v{GetCurrentVersion()}");
        }
        catch (Exception ex)
        {
            DialogTool.Show("SMAPI Installer Error", $"Installation failed: {ex.Message}");
            Console.WriteLine(ex);
        }
    }

    public static bool TryInstallFromStagedZip(string zipPath, out string? error)
    {
        error = null;
        DewMBridge.SmapiArchiveResolution res = default;
        try
        {
            res = DewMBridge.ResolveSmapiArchive(zipPath, allowNestedExtraction: true);
            if (!res.IsValid || string.IsNullOrEmpty(res.ResolvedArchivePath))
            {
                error = res.ErrorReason ?? "Selected file is not a valid Android SMAPI .zip (missing StardewModdingAPI.dll).";
                return false;
            }

            InstallSMAPIFromArchive(res.ResolvedArchivePath, res.UseSharpCompress);

            if (!IsInstalled)
            {
                error = "Extraction completed but StardewModdingAPI.dll was not found in target folder.";
                return false;
            }

            MainThread.BeginInvokeOnMainThread(() => OnInstalledSMAPI?.Invoke());
            return true;
        }
        catch (Exception ex)
        {
            error = $"Failed to install SMAPI archive: {ex.Message}";
            return false;
        }
        finally
        {
            if (res.IsTempFile && !string.IsNullOrEmpty(res.ResolvedArchivePath))
            {
                try { File.Delete(res.ResolvedArchivePath); } catch { }
            }
        }
    }

    public static void InstallSMAPIFromZipFile(string smapiZipFilePath)
        => InstallSMAPIFromArchive(smapiZipFilePath, useSharpCompress: false);

    public static void InstallSMAPIFromArchive(string archivePath, bool useSharpCompress)
    {
        var stardewDir = GameAssemblyManager.AssembliesDirPath;
        FileTool.MakeSureDirectory(stardewDir);

        if (!useSharpCompress)
        {
            using var zip = ZipFile.OpenRead(archivePath);
            var fileEntries = zip.Entries
                .Where(e => !FileTool.IsEntryDirectory(e)
                            && !DewMBridge.NormalizeEntryPath(e.FullName).StartsWith("__MACOSX/", StringComparison.OrdinalIgnoreCase))
                .ToList();

            string? commonRootPrefix = FindSmapiRootPrefix(fileEntries.Select(e => e.FullName));

            foreach (var entry in fileEntries)
            {
                var normName = DewMBridge.NormalizeEntryPath(entry.FullName);
                if (commonRootPrefix != null)
                {
                    if (!normName.StartsWith(commonRootPrefix, StringComparison.OrdinalIgnoreCase))
                        continue;
                    normName = normName.Substring(commonRootPrefix.Length);
                }

                if (string.IsNullOrWhiteSpace(normName) || normName.EndsWith("/"))
                    continue;

                var destExtractFilePath = FileTool.SafeJoin(stardewDir, normName);
                ZipFileTool.Extract(entry, destExtractFilePath);
            }
            return;
        }

        using var archive = ArchiveFactory.OpenArchive(archivePath);
        var entries = archive.Entries
            .Where(e => !e.IsDirectory
                        && !DewMBridge.NormalizeEntryPath(e.Key).StartsWith("__MACOSX/", StringComparison.OrdinalIgnoreCase))
            .ToList();

        string? rootPrefix = FindSmapiRootPrefix(entries.Select(e => e.Key));

        foreach (var entry in entries)
        {
            var normName = DewMBridge.NormalizeEntryPath(entry.Key);
            if (rootPrefix != null)
            {
                if (!normName.StartsWith(rootPrefix, StringComparison.OrdinalIgnoreCase))
                    continue;
                normName = normName.Substring(rootPrefix.Length);
            }

            if (string.IsNullOrWhiteSpace(normName) || normName.EndsWith("/"))
                continue;

            var destPath = FileTool.SafeJoin(stardewDir, normName);
            FileTool.MakeSureFilePath(destPath);
            using var input = entry.OpenEntryStream();
            using var output = File.Create(destPath);
            input.CopyTo(output);
        }
    }

    static string? FindSmapiRootPrefix(IEnumerable<string?> rawEntryPaths)
    {
        foreach (var raw in rawEntryPaths)
        {
            if (DewMBridge.GetNormalizedEntryFileName(raw).Equals(StardewModdingAPIFileName, StringComparison.OrdinalIgnoreCase))
            {
                var norm = DewMBridge.NormalizeEntryPath(raw);
                int idx = norm.LastIndexOf('/');
                return idx >= 0 ? norm.Substring(0, idx + 1) : null;
            }
        }
        return null;
    }

    /// <summary>
    /// 1-tap auto download and install of the newest compiled Android SMAPI .zip release from GitHub.
    /// Automatically skips releases that only contain Source Code (e.g. Nexus-only tag).
    /// </summary>
    public static void DownloadAndInstallLatestFromGitHub(Android.App.Activity activity)
    {
        TaskTool.Run(activity, async () =>
        {
            TaskTool.SetTitle("Downloading SMAPI API");
            TaskTool.NewLine("Checking NRTnarathip/SMAPI-Android-1.6 releases...");
            TaskTool.SetProgress(10);

            var github = new GitHubClient(new ProductHeaderValue("MiniDew-ModRunner"));
            var releases = await github.Repository.Release.GetAll(GithubOwner, GithubRepoName, new ApiOptions { PageSize = 10, PageCount = 1 });

            Release? targetRelease = null;
            ReleaseAsset? targetAsset = null;
            foreach (var rel in releases)
            {
                var asset = rel.Assets?.FirstOrDefault(a =>
                    a.Name.EndsWith(".zip", StringComparison.OrdinalIgnoreCase) && a.Size > 100_000);
                if (asset != null)
                {
                    targetRelease = rel;
                    targetAsset = asset;
                    break;
                }
            }

            if (targetRelease == null || targetAsset == null)
            {
                TaskTool.Fail("No direct compiled .zip asset found on GitHub. Please download from Nexus Mods and use 'Install Zip'.");
                return;
            }

            TaskTool.NewLine($"Found {targetRelease.TagName}: {targetAsset.Name} ({targetAsset.Size / 1024} KB)");
            TaskTool.SetProgress(25);

            var dlDir = Path.Combine(activity.CacheDir.AbsolutePath, "smapi_download");
            Directory.CreateDirectory(dlDir);
            var safeAssetName = Path.GetFileName(targetAsset.Name);
            var destPath = Path.Combine(dlDir, safeAssetName);

            using var http = new HttpClient();
            http.DefaultRequestHeaders.UserAgent.ParseAdd("MiniDew/2.5.0");
            using (var resp = await http.GetAsync(targetAsset.BrowserDownloadUrl, HttpCompletionOption.ResponseHeadersRead))
            {
                resp.EnsureSuccessStatusCode();
                var total = resp.Content.Headers.ContentLength ?? targetAsset.Size;
                await using var input = await resp.Content.ReadAsStreamAsync();
                await using var output = File.Create(destPath);
                var buf = new byte[32 * 1024];
                long readTotal = 0;
                int read;
                while ((read = await input.ReadAsync(buf, 0, buf.Length)) > 0)
                {
                    await output.WriteAsync(buf, 0, read);
                    readTotal += read;
                    if (total > 0)
                    {
                        int pct = 25 + (int)((readTotal * 55L) / total);
                        TaskTool.SetProgress(Math.Clamp(pct, 25, 80));
                    }
                }
            }

            TaskTool.NewLine("Verifying StardewModdingAPI.dll & installing...");
            TaskTool.SetProgress(88);

            // Mirror copy to /DewM/SMAPI if storage permission is granted
            if (DewMBridge.HasAllFilesAccess())
            {
                try
                {
                    Directory.CreateDirectory(DewMBridge.DewMSmapiDir);
                    File.Copy(destPath, Path.Combine(DewMBridge.DewMSmapiDir, safeAssetName), overwrite: true);
                }
                catch { }
            }

            if (!TryInstallFromStagedZip(destPath, out var err))
            {
                TaskTool.Fail(err ?? "Downloaded zip could not be installed.");
                return;
            }

            TaskTool.SetProgress(100);
            TaskTool.NewLine($"Installed SMAPI v{GetCurrentVersion()} successfully!");
            ToastNotifyTool.Notify($"Installed SMAPI v{GetCurrentVersion()}");
        });
    }
    public static void UninstallSMAPI(Context? context = null)
    {
        if (IsInstalled)
            File.Delete(GetInstallFilePath);
        SaveBundledInstallState(context, userUninstalledCode: BundledSmapiBuildCode);
    }

    public const string StardewModdingAPIFileName = "StardewModdingAPI.dll";
    public static string GetInstallFilePath => Path.Combine(GameAssemblyManager.AssembliesDirPath, StardewModdingAPIFileName);
    public static bool IsInstalled => File.Exists(GetInstallFilePath);
}
