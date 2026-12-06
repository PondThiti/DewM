using Android.Content;
using Android.Views;
using Android.Widget;
using Launcher.Tool;
using System;
using System.Collections.Generic;
using Orientation = Android.Widget.Orientation;

namespace Launcher.UI;

/// <summary>
/// HomePage card for the built-in Thai Mod Pack bundled offline inside MiniDew:
/// Content Patcher 2.8.1 + Thai Font Adjuster 1.0.2 + Stardew Valley - THAI 2.5.3.
/// </summary>
public sealed class ThaiModPackCard : InfoCard
{
    readonly TextView _status;
    readonly List<(BundledThaiModSpec Spec, TextView ValueView)> _modRows = new();
    readonly TextView _targetDirRow;
    readonly TextView _tipText;
    readonly Button _primaryButton;
    readonly Button _reinstallButton;

    public ThaiModPackCard(Context context) : base(context)
    {
        _status = AddHeader("Thai Mod Pack (Offline)");
        AddDivider();

        foreach (var spec in ThaiModPackInstaller.BundledMods)
        {
            var row = AddRow(spec.DisplayName);
            _modRows.Add((spec, row));
        }

        _targetDirRow = AddRow("Mods Target");
        _tipText = AddTextLine("In game: tap Language icon (speech bubble) → ภาษาไทย", textSizeSp: 12);

        _primaryButton = CreateActionButton(
            "Install Thai Mod Pack (3 Mods • Offline)",
            OnClickPrimary,
            primary: true);
        Content.AddView(_primaryButton, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MatchParent,
            ViewGroup.LayoutParams.WrapContent)
        {
            TopMargin = UI.Dp(Context, 12)
        });

        _reinstallButton = CreateActionButton(
            "Reinstall / Repair Thai Mod Pack",
            OnClickInstallPack,
            primary: false);
        Content.AddView(_reinstallButton, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MatchParent,
            ViewGroup.LayoutParams.WrapContent)
        {
            TopMargin = UI.Dp(Context, 8)
        });

        Refresh();
    }

    public void Refresh()
    {
        bool hasAssets = ThaiModPackInstaller.HasAllBundledAssets(Context);
        if (!hasAssets)
        {
            Visibility = ViewStates.Gone;
            return;
        }

        Visibility = ViewStates.Visible;
        var pack = ThaiModPackInstaller.InspectStatus();

        for (int i = 0; i < _modRows.Count && i < pack.Items.Count; i++)
        {
            var item = pack.Items[i];
            var view = _modRows[i].ValueView;
            if (item.IsInstalled && item.IsEnabled)
            {
                view.Text = $"v{item.InstalledVersion ?? item.Spec.BundledVersion} ✓";
                view.SetTextColor(LauncherTheme.Parse(LauncherTheme.StatusOkTextHex));
            }
            else if (item.IsInstalled)
            {
                view.Text = $"v{item.InstalledVersion ?? item.Spec.BundledVersion} (Disabled)";
                view.SetTextColor(LauncherTheme.Parse(LauncherTheme.WarningTextHex));
            }
            else
            {
                view.Text = $"Ready (v{item.Spec.BundledVersion})";
                view.SetTextColor(LauncherTheme.Parse(LauncherTheme.TextSecondaryHex));
            }
        }

        _targetDirRow.Text = pack.IsSharedDewMDir ? "/DewM/Mods" : "App Internal /Mods";

        if (pack.AllReady)
        {
            SetStatus(_status, true, $"Ready ({pack.EnabledCount}/{pack.TotalCount})", "");
            _primaryButton.Visibility = ViewStates.Gone;
            _reinstallButton.Visibility = ViewStates.Visible;
            _reinstallButton.Text = "Reinstall / Repair Thai Mod Pack";
            _tipText.Text = "All 3 Thai mods active! In game: tap Language icon → ภาษาไทย";
        }
        else if (pack.AllInstalled && pack.DisabledCount > 0)
        {
            SetStatus(_status, false, "", $"Disabled ({pack.DisabledCount})");
            _primaryButton.Visibility = ViewStates.Visible;
            _primaryButton.Text = $"Enable All Thai Mods ({pack.TotalCount}/{pack.TotalCount})";
            _reinstallButton.Visibility = ViewStates.Visible;
            _reinstallButton.Text = "Reinstall Thai Mod Pack (Offline)";
            _tipText.Text = "Some Thai mods are disabled. Tap above to enable all 3 mods.";
        }
        else
        {
            string badge = pack.InstalledCount > 0
                ? $"Partial ({pack.InstalledCount}/{pack.TotalCount})"
                : "Ready to Install";
            SetStatus(_status, false, "", badge);
            _primaryButton.Visibility = ViewStates.Visible;
            _primaryButton.Text = pack.InstalledCount > 0
                ? $"Complete Thai Mod Pack ({pack.InstalledCount}/{pack.TotalCount} → {pack.TotalCount})"
                : "Install Thai Mod Pack (3 Mods • Offline)";
            _reinstallButton.Visibility = ViewStates.Gone;
            _tipText.Text = "Includes Content Patcher + Thai Font Adjuster + Thai Translation. 100% offline.";
        }
    }

    void OnClickPrimary(object? sender, EventArgs e)
    {
        var pack = ThaiModPackInstaller.InspectStatus();
        if (pack.AllInstalled && pack.DisabledCount > 0)
        {
            int enabled = ThaiModPackInstaller.EnableAllInstalledThaiMods();
            Toast.MakeText(Context, $"Enabled {enabled} Thai mod(s)!", ToastLength.Short)?.Show();
            LauncherActivity.Instance?.RefreshModsAndHome();
            return;
        }

        OnClickInstallPack(sender, e);
    }

    void OnClickInstallPack(object? sender, EventArgs e)
    {
        ThaiModPackInstaller.InstallThaiModPack(
            LauncherActivity.Instance,
            onCompleted: Refresh);
    }
}
