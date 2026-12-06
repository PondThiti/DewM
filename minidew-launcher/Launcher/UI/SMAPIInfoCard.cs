using Android.Content;
using Android.Graphics;
using Android.Graphics.Drawables;
using Android.Util;
using Android.Views;
using Android.Widget;
using Launcher.Tool;
using Octokit;
using System;
using System.Text.RegularExpressions;
using Xamarin.Essentials;

namespace Launcher.UI;

public class SMAPIInfoCard : InfoCard
{
    const string GithubReleasesUrl = "https://github.com/NRTnarathip/SMAPI-Android-1.6/releases";

    enum UpdateState { Idle, Checking, CanUpdate, Latest }

    readonly TextView _currentVersion;
    readonly TextView _gitLatestVersion;
    readonly TextView _buildCode;
    readonly TextView _buildDate;
    readonly TextView _stagedDewMRow;
    readonly TextView _status;
    readonly TextView _newVersionBadge;
    readonly Button _installButton;
    readonly Button _importDewMButton;
    readonly Button _uninstallButton;
    readonly Button _updateButton;
    string? _stagedZipPath;
    UpdateState _updateState;

    public SMAPIInfoCard(Context context) : base(context)
    {
        _status = AddHeader("SMAPI API (Mod Runtime)");

        _newVersionBadge = AddHeaderBadge(_status);
        _newVersionBadge.Text = "New Version";
        _newVersionBadge.SetTextColor(LauncherTheme.Parse(LauncherTheme.TextOnPrimaryHex));
        if (_newVersionBadge.Background is GradientDrawable badgeBg)
            badgeBg.SetColor(LauncherTheme.Parse(LauncherTheme.UpdateButtonHex));
        _newVersionBadge.Visibility = ViewStates.Gone;

        AddDivider();

        _currentVersion = AddRow("Installed API");
        _gitLatestVersion = AddRow("Latest Web Release");
        _buildCode = AddRow("Build Code");
        _buildDate = AddRow("Build Date");
        _stagedDewMRow = AddRow("DewM Staged Zip");

        var actions = new LinearLayout(Context) { Orientation = Orientation.Horizontal };
        actions.SetGravity(GravityFlags.CenterHorizontal);
        actions.SetPadding(0, UI.Dp(Context, 14), 0, 0);

        _uninstallButton = CreateActionButton("Uninstall", OnClickUninstall, primary: false);
        actions.AddView(_uninstallButton, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WrapContent, ViewGroup.LayoutParams.WrapContent)
        {
            RightMargin = UI.Dp(Context, 8)
        });

        _installButton = CreateActionButton("Install Zip", OnClickInstall, primary: true);
        actions.AddView(_installButton, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WrapContent, ViewGroup.LayoutParams.WrapContent)
        {
            RightMargin = UI.Dp(Context, 8)
        });

        _updateButton = CreateActionButton("Web API", OnClickCheckUpdate, primary: false);
        actions.AddView(_updateButton, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WrapContent, ViewGroup.LayoutParams.WrapContent));

        Content.AddView(actions);

        // Quick 1-tap import when DewM downloaded a SMAPI zip into /storage/emulated/0/DewM/SMAPI/
        _importDewMButton = CreateActionButton("Install SMAPI from DewM", OnClickImportFromDewM, primary: true);
        var importParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MatchParent, ViewGroup.LayoutParams.WrapContent)
        {
            TopMargin = UI.Dp(Context, 10)
        };
        _importDewMButton.Visibility = ViewStates.Gone;
        Content.AddView(_importDewMButton, importParams);

        Refresh();
    }

    public void Refresh()
    {
        var installed = SMAPIInstaller.IsInstalled;
        var buildCode = SMAPIInstaller.GetBuildCode();

        _currentVersion.Text = installed ? SMAPIInstaller.GetCurrentVersion().ToString() : "Not Installed";
        _gitLatestVersion.Text = "-";
        _buildCode.Text = buildCode > 0 ? buildCode.ToString() : "-";
        _buildDate.Text = buildCode > 0 ? FormatBuildDate(buildCode) : "-";
        SetStatus(_status, installed, "Installed", "Missing");

        _stagedZipPath = Launcher.Tool.DewMBridge.FindLatestStagedSmapiZip();
        if (_stagedZipPath != null)
        {
            _stagedDewMRow.Text = System.IO.Path.GetFileName(_stagedZipPath);
            _importDewMButton.Visibility = ViewStates.Visible;
        }
        else
        {
            _stagedDewMRow.Text = Launcher.Tool.DewMBridge.HasAllFilesAccess()
                ? "None in /DewM/SMAPI"
                : "Grant storage access";
            _importDewMButton.Visibility = ViewStates.Gone;
        }

        _installButton.Text = installed ? "Reinstall Zip" : "Install Zip";
        _uninstallButton.Enabled = installed;
        _uninstallButton.Alpha = installed ? 1f : 0.4f;

        SetUpdateState(UpdateState.Idle);
        UpdateCheckVisibility();
        if (Connectivity.NetworkAccess == NetworkAccess.Internet)
            OnClickCheckUpdate(null, null);
    }

    void OnClickImportFromDewM(object sender, EventArgs e)
    {
        if (string.IsNullOrEmpty(_stagedZipPath))
            return;

        if (SMAPIInstaller.TryInstallFromStagedZip(_stagedZipPath, out var error))
        {
            Toast.MakeText(Context, $"Installed SMAPI v{SMAPIInstaller.GetCurrentVersion()} from DewM!", ToastLength.Short)?.Show();
            Refresh();
        }
        else
        {
            DialogTool.Show("SMAPI Import Error", error ?? "Failed to install SMAPI zip.");
        }
    }

    protected override void OnAttachedToWindow()
    {
        base.OnAttachedToWindow();
        // ไม่ใช้ Connectivity.ConnectivityChanged: Essentials 1.7.7 ลงทะเบียน receiver
        // แบบไม่มี flags แล้ว Android 14+ (targetSdk 34+) โยน SecurityException ตอน start
        UpdateCheckVisibility();
    }

    /// <summary>ไม่มีเน็ต (wifi/mobile ปิด) = ไม่ต้องแสดงปุ่ม Check Update</summary>
    void UpdateCheckVisibility()
    {
        bool online = Connectivity.NetworkAccess == NetworkAccess.Internet;
        _updateButton.Visibility = online ? ViewStates.Visible : ViewStates.Gone;

        if (!online)
        {
            _gitLatestVersion.Text = "-";
            SetUpdateState(UpdateState.Idle);
        }
    }

    async void OnClickCheckUpdate(object sender, EventArgs e)
    {
        if (_updateState == UpdateState.CanUpdate)
        {
            OpenUpdateLink();
            return;
        }

        if (_updateState != UpdateState.Idle)
            return;

        SetUpdateState(UpdateState.Checking);
        try
        {
            var latestVersion = await SMAPIInstaller.AsyncGetGitLatestVersion();
            if (latestVersion == null)
            {
                SetUpdateState(UpdateState.Idle);
                return;
            }
            _gitLatestVersion.Text = latestVersion.ToString();
            SetUpdateState(latestVersion > SMAPIInstaller.GetCurrentVersion()
                ? UpdateState.CanUpdate
                : UpdateState.Latest);
        }
        catch (Exception ex)
        {
            Console.WriteLine("Check SMAPI update failed: " + ex);
            SetUpdateState(UpdateState.Idle);
            Toast.MakeText(Context, "Failed to check update", ToastLength.Short)?.Show();
        }
    }

    void SetUpdateState(UpdateState state)
    {
        _updateState = state;

        string text, backgroundHex, textHex;
        bool enabled = true;
        switch (state)
        {
            case UpdateState.Checking:
                text = "Checking…";
                backgroundHex = LauncherTheme.SurfaceVariantHex;
                textHex = LauncherTheme.TextSecondaryHex;
                enabled = false;
                break;
            case UpdateState.CanUpdate:
                text = $"Download";
                backgroundHex = LauncherTheme.UpdateButtonHex;
                textHex = LauncherTheme.TextOnPrimaryHex;
                break;
            case UpdateState.Latest:
                text = "Latest";
                backgroundHex = LauncherTheme.SurfaceVariantHex;
                textHex = LauncherTheme.TextSecondaryHex;
                enabled = false;
                break;
            default:
                text = "Check Update";
                backgroundHex = LauncherTheme.SurfaceVariantHex;
                textHex = LauncherTheme.TextPrimaryHex;
                break;
        }

        _newVersionBadge.Visibility =
            state == UpdateState.CanUpdate ? ViewStates.Visible : ViewStates.Gone;

        _updateButton.Text = text;
        _updateButton.Enabled = enabled;
        _updateButton.Alpha = enabled ? 1f : 0.6f;
        _updateButton.SetTextColor(LauncherTheme.Parse(textHex));
        _updateButton.Background = UI.CreateRippleDrawable(
            Context, backgroundHex, LauncherTheme.ChipRadiusDp);
    }

    void OpenUpdateLink()
    {
        try
        {
            Context.StartActivity(new Intent(
                Intent.ActionView, Android.Net.Uri.Parse(GithubReleasesUrl)));
        }
        catch (Exception)
        {
            Toast.MakeText(Context, "No app can open this link", ToastLength.Short)?.Show();
        }
    }

    void OnClickUninstall(object sender, EventArgs e)
    {
        SMAPIInstaller.UninstallSMAPI();
        Refresh();
    }

    void OnClickInstall(object sender, EventArgs e)
    {
        SMAPIInstaller.OnInstalledSMAPI = Refresh;
        SMAPIInstaller.OnClickInstallSMAPIZip(sender, e);
    }

    static string FormatBuildDate(long buildCode)
    {
        var localTime = DateTimeOffset.FromUnixTimeSeconds(buildCode).ToLocalTime();
        return $"{localTime:HH:mm:ss dd/MM/yyyy} (d/m/y)";
    }
}
