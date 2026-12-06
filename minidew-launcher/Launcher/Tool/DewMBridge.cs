using Android.App;
using Android.Content;
using Android.OS;
using Android.Provider;
using Android.Widget;
using System;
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

    public static bool IsValidSmapiAndroidZip(string zipPath)
    {
        try
        {
            var fi = new FileInfo(zipPath);
            if (!fi.Exists || fi.Length <= 0 || FileTool.ConvertBytesToMB(fi.Length) > 25f)
                return false;

            using var zip = ZipFile.OpenRead(zipPath);
            return zip.Entries.Any(e =>
                e.Name.Equals("StardewModdingAPI.dll", StringComparison.OrdinalIgnoreCase));
        }
        catch
        {
            return false;
        }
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
