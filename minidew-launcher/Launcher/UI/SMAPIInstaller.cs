using Octokit;
using Launcher.Tool;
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

    static bool IsSMAPIZipFromPickFile(FileResult pick)
    {
        var fileName = pick.FileName;
        if (fileName.EndsWith(".zip", StringComparison.OrdinalIgnoreCase) is false)
            return false;

        return DewMBridge.IsValidSmapiAndroidZip(pick.FullPath);
    }

    public static Action OnInstalledSMAPI;
    public static async void OnClickInstallSMAPIZip(object sender, EventArgs eventArgs)
    {
        try
        {
            var pick = await FilePickerTool.PickZipFile(title: "Select SMAPI Android .zip (SMAPI-4.x.x.zip)");
            if (pick == null)
                return;

            if (IsSMAPIZipFromPickFile(pick) is false)
            {
                DialogTool.Show("SMAPI Installer Error", "Selected zip does not contain StardewModdingAPI.dll for Android.");
                return;
            }

            InstallSMAPIFromZipFile(pick.FullPath);
            ToastNotifyTool.Notify($"Installed SMAPI v{GetCurrentVersion()}");
            OnInstalledSMAPI?.Invoke();
        }
        catch (Exception ex)
        {
            ToastNotifyTool.Notify(ex.ToString());
            Console.WriteLine(ex);
        }
    }

    public static bool TryInstallFromStagedZip(string zipPath, out string? error)
    {
        error = null;
        try
        {
            if (!DewMBridge.IsValidSmapiAndroidZip(zipPath))
            {
                error = "Selected file is not a valid Android SMAPI .zip (missing StardewModdingAPI.dll).";
                return false;
            }

            InstallSMAPIFromZipFile(zipPath);
            OnInstalledSMAPI?.Invoke();
            return true;
        }
        catch (Exception ex)
        {
            error = ex.Message;
            return false;
        }
    }

    public static void InstallSMAPIFromZipFile(string smapiZipFilePath)
    {
        using (var zip = ZipFile.OpenRead(smapiZipFilePath))
        {
            var stardewDir = GameAssemblyManager.AssembliesDirPath;
            FileTool.MakeSureDirectory(stardewDir);

            // Detect whether entries are nested under a single top-level folder (e.g. SMAPI-4.3.2.1/StardewModdingAPI.dll)
            var fileEntries = zip.Entries.Where(e => !FileTool.IsEntryDirectory(e)).ToList();
            string? commonRootPrefix = null;
            var smapiDllEntry = fileEntries.FirstOrDefault(e =>
                e.Name.Equals(StardewModdingAPIFileName, StringComparison.OrdinalIgnoreCase));
            if (smapiDllEntry != null)
            {
                var norm = smapiDllEntry.FullName.Replace('\\', '/');
                int idx = norm.LastIndexOf('/');
                if (idx >= 0)
                    commonRootPrefix = norm.Substring(0, idx + 1);
            }

            foreach (var entry in fileEntries)
            {
                var normName = entry.FullName.Replace('\\', '/');
                string relPath = commonRootPrefix != null && normName.StartsWith(commonRootPrefix, StringComparison.OrdinalIgnoreCase)
                    ? normName.Substring(commonRootPrefix.Length)
                    : normName;

                if (string.IsNullOrWhiteSpace(relPath))
                    continue;

                var destExtractFilePath = FileTool.SafeJoin(stardewDir, relPath);
                ZipFileTool.Extract(entry, destExtractFilePath);
            }
        }
    }
    public static void UninstallSMAPI()
    {
        if (IsInstalled is false)
            return;
        File.Delete(GetInstallFilePath);
    }

    public const string StardewModdingAPIFileName = "StardewModdingAPI.dll";
    public static string GetInstallFilePath => Path.Combine(GameAssemblyManager.AssembliesDirPath, StardewModdingAPIFileName);
    public static bool IsInstalled => File.Exists(GetInstallFilePath);
}
