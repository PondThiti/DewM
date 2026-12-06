using Android.Content;
using Android.Graphics.Drawables;
using Android.Util;
using Android.Views;
using Android.Widget;
using Octokit;
using System;
using Xamarin.Essentials;

namespace Launcher.UI;

public class GameInfoCard : InfoCard
{
    const string Owner = "PondThiti";
    const string Repo = "DewM";
    const string ReleasesUrl = "https://github.com/" + Owner + "/" + Repo + "/releases/latest";

    enum UpdateState { Idle, Checking, CanUpdate, Latest }

    readonly TextView _status;
    readonly TextView _newVersionBadge;
    readonly TextView _latestVersion;
    readonly TextView _gameVersionRow;
    readonly TextView _verifyRow;
    readonly TextView _modsPathRow;
    readonly LinearLayout _actions;
    readonly Button _checkButton;
    UpdateState _state;

    public GameInfoCard(Context context) : base(context)
    {
        var installed = GameApkTool.IsInstalled;

        _status = AddHeader("MiniDew & Stardew Valley");
        SetStatus(_status, installed, "Installed", "Missing");

        _newVersionBadge = AddHeaderBadge(_status);
        _newVersionBadge.Text = "New Version";
        _newVersionBadge.SetTextColor(LauncherTheme.Parse(LauncherTheme.TextOnPrimaryHex));
        if (_newVersionBadge.Background is GradientDrawable badgeBg)
            badgeBg.SetColor(LauncherTheme.Parse(LauncherTheme.UpdateButtonHex));
        _newVersionBadge.Visibility = ViewStates.Gone;

        AddDivider();

        AddRow("MiniDew Version", $"v{AppInfo.VersionString} (by NomeDesu)");
        _latestVersion = AddRow("DewM Latest Release");
        _gameVersionRow = AddRow("Stardew Valley", GameApkTool.CurrentGameVersion.ToString());
        AddRow("Minimum Game Version", GameApkTool.SupportMinimumGameVersion.ToString());
        _modsPathRow = AddRow("Active Mods Folder");
        _verifyRow = AddRow("Source", GetVerifyText(installed));

        _actions = new LinearLayout(Context) { Orientation = Orientation.Horizontal };
        _actions.SetGravity(GravityFlags.CenterHorizontal);
        _actions.SetPadding(0, UI.Dp(Context, 16), 0, 0);
        _checkButton = CreateActionButton("Check Update", OnClickCheck, primary: false);
        _actions.AddView(_checkButton);
        Content.AddView(_actions);

        SetState(UpdateState.Idle);
        Refresh();

        UpdateCheckVisibility();
        if (Connectivity.NetworkAccess == NetworkAccess.Internet)
            OnClickCheck(null, null);
    }

    public void Refresh()
    {
        GameApkTool.Refresh();
        var installed = GameApkTool.IsInstalled;
        SetStatus(_status, installed, "Installed", "Missing");
        _gameVersionRow.Text = GameApkTool.CurrentGameVersion.ToString();
        _verifyRow.Text = GetVerifyText(installed);
        int modCount = Launcher.Tool.DewMBridge.CountInstalledMods();
        string pathLabel = Launcher.Tool.DewMBridge.IsUsingSharedDewMMods
            ? $"/DewM/Mods ({modCount} mods)"
            : $"App Mods ({modCount} mods)";
        _modsPathRow.Text = pathLabel;
    }

    protected override void OnAttachedToWindow()
    {
        base.OnAttachedToWindow();
        // ไม่ใช้ Connectivity.ConnectivityChanged: Essentials 1.7.7 ลงทะเบียน receiver
        // แบบไม่มี flags แล้ว Android 14+ (targetSdk 34+) โยน SecurityException ตอน start
        UpdateCheckVisibility();
    }

    void UpdateCheckVisibility()
    {
        bool online = Connectivity.NetworkAccess == NetworkAccess.Internet;
        _actions.Visibility = online ? ViewStates.Visible : ViewStates.Gone;

        if (!online)
        {
            _latestVersion.Text = "-";
            SetState(UpdateState.Idle);
        }
    }

    static Version CurrentVersion =>
        Version.TryParse(AppInfo.VersionString, out var version) ? version : new Version(0, 0, 0);

    async void OnClickCheck(object sender, EventArgs e)
    {
        if (_state == UpdateState.CanUpdate)
        {
            OpenReleasePage();
            return;
        }

        if (_state != UpdateState.Idle)
            return;

        SetState(UpdateState.Checking);
        try
        {
            var github = new GitHubClient(new ProductHeaderValue("SMAPI-Android-Launcher"));
            var release = await github.Repository.Release.GetLatest(Owner, Repo);
            var latest = SMAPIInstaller.ParseVersion(release.TagName);
            if (latest == null)
            {
                SetState(UpdateState.Idle);
                Toast.MakeText(Context, "Failed to check update", ToastLength.Short)?.Show();
                return;
            }

            _latestVersion.Text = latest.ToString();
            SetState(latest > CurrentVersion ? UpdateState.CanUpdate : UpdateState.Latest);
        }
        catch (Exception ex)
        {
            Console.WriteLine("Check launcher update failed: " + ex);
            SetState(UpdateState.Idle);
            Toast.MakeText(Context, "Failed to check update", ToastLength.Short)?.Show();
        }
    }

    void OpenReleasePage()
    {
        try
        {
            Context.StartActivity(new Intent(Intent.ActionView, Android.Net.Uri.Parse(ReleasesUrl)));
        }
        catch (Exception)
        {
            Toast.MakeText(Context, "No app can open this link", ToastLength.Short)?.Show();
        }
    }

    void SetState(UpdateState state)
    {
        _state = state;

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
                text = "Download";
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

        _checkButton.Text = text;
        _checkButton.Enabled = enabled;
        _checkButton.Alpha = enabled ? 1f : 0.6f;
        _checkButton.SetTextColor(LauncherTheme.Parse(textHex));
        _checkButton.Background = UI.CreateRippleDrawable(
            Context, backgroundHex, LauncherTheme.ChipRadiusDp);
    }

    static string GetVerifyText(bool installed)
    {
        if (installed)
            return $"Installed From {GameApkTool.GameInstalledFromStoreName}";

        if (GameApkTool.CurrentPackageInfo != null)
            return $"Please Download Game Official From {GameApkTool.GameInstalledFromStoreName}";

        return "Please Download Game Official From Play Store Or Galaxy Store";
    }

    static string GetLauncherBuildDateText()
    {
        var buildTime = DateTimeOffset
            .FromUnixTimeSeconds(long.Parse(AppInfo.BuildString))
            .ToLocalTime();
        return $"{buildTime:HH:mm:ss dd/MM/yyyy} (d/m/y)";
    }
}
