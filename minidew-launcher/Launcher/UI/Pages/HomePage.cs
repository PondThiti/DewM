using Android.Content;
using Android.Graphics;
using Android.Util;
using Android.Views;
using Android.Widget;
using AndroidX.CardView.Widget;
using Launcher.Tool;
using System;
using Orientation = Android.Widget.Orientation;

namespace Launcher.UI.Pages;

public class HomePage : LinearLayout
{
    enum PlayGameState
    {
        GameNotInstalled,
        GameInstalled,
        GameInstalledButNotSupport,
    }

    readonly GameInfoCard _gameCard;
    readonly SMAPIInfoCard _smapiCard;
    readonly ThaiModPackCard _thaiModCard;
    readonly CardView _storageBanner;
    readonly PrimaryActionButton _playGameButton;

    public HomePage(Context context) : base(context)
    {
        Orientation = Orientation.Vertical;
        SetBackgroundColor(LauncherTheme.Parse(LauncherTheme.BackgroundHex));
        LayoutParameters = new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MatchParent,
            ViewGroup.LayoutParams.MatchParent);

        string headerTitle = "MiniDew";
        if (ApkTool.IsDebugMode) headerTitle += " (Debug)";
        AddView(new PageHeader(context, headerTitle), new LayoutParams(
            ViewGroup.LayoutParams.MatchParent,
            ViewGroup.LayoutParams.WrapContent));

        var body = CreateBody(context);
        var scroll = new ScrollView(context) { FillViewport = false };
        scroll.AddView(body, new ScrollView.LayoutParams(
            ViewGroup.LayoutParams.MatchParent,
            ViewGroup.LayoutParams.WrapContent));
        AddView(scroll, new LayoutParams(
            ViewGroup.LayoutParams.MatchParent, 0, 1f));

        var cardLayoutParams = new LayoutParams(
            ViewGroup.LayoutParams.MatchParent,
            ViewGroup.LayoutParams.WrapContent)
        {
            BottomMargin = UI.Dp(context, 12)
        };

        // 1. MiniDew Black & Mint Chicken Hero Banner
        body.AddView(CreateHeroBanner(context), cardLayoutParams);

        // 2. Android 11+ All Files Access banner for shared /storage/emulated/0/DewM/Mods
        _storageBanner = CreateStorageBanner(context);
        body.AddView(_storageBanner, cardLayoutParams);

        // 3. Game, SMAPI API & Built-in Thai Mod Pack cards
        _gameCard = new GameInfoCard(context);
        _smapiCard = new SMAPIInfoCard(context);
        _thaiModCard = new ThaiModPackCard(context);
        body.AddView(_gameCard, cardLayoutParams);
        body.AddView(_smapiCard, cardLayoutParams);
        body.AddView(_thaiModCard, cardLayoutParams);

        // 4. Primary Play Modded Game button
        _playGameButton = CreatePrimaryButton(context, GetPlayGameButtonText());
        _playGameButton.Click += OnPlayButtonClick;
        body.AddView(_playGameButton);

        // 5. Companion button to open DewM (mod browser, downloader, SMAPI web downloader)
        body.AddView(CreateOpenDewMButton(context));

        RefreshAll();
    }

    public void RefreshAll()
    {
        _storageBanner.Visibility = DewMBridge.HasAllFilesAccess()
            ? ViewStates.Gone
            : ViewStates.Visible;
        _gameCard.Refresh();
        _smapiCard.Refresh();
        _thaiModCard.Refresh();
        _playGameButton.Text = GetPlayGameButtonText();
    }

    static CardView CreateHeroBanner(Context context)
    {
        var card = new CardView(context)
        {
            Radius = UI.Dp(context, LauncherTheme.CardRadiusDp),
            CardElevation = 0,
            UseCompatPadding = false
        };
        card.SetCardBackgroundColor(LauncherTheme.Parse(LauncherTheme.CardBackgroundHex));

        var row = new LinearLayout(context) { Orientation = Orientation.Horizontal };
        row.SetGravity(GravityFlags.CenterVertical);
        row.SetPadding(UI.Dp(context, 16), UI.Dp(context, 14), UI.Dp(context, 16), UI.Dp(context, 14));
        row.Background = LauncherTheme.CreateSurfaceDrawable(
            context, LauncherTheme.CardBackgroundHex, LauncherTheme.CardRadiusDp, LauncherTheme.DividerHex);

        var icon = new ImageView(context);
        icon.SetImageResource(Resource.Drawable.smapi_icon);
        icon.SetScaleType(ImageView.ScaleType.CenterCrop);
        int iconSize = UI.Dp(context, 54);
        row.AddView(icon, new LayoutParams(iconSize, iconSize)
        {
            RightMargin = UI.Dp(context, 14)
        });

        var col = new LinearLayout(context) { Orientation = Orientation.Vertical };
        var title = new TextView(context) { Text = "MiniDew Mod Runner" };
        title.SetTextSize(ComplexUnitType.Sp, 18);
        title.SetTextColor(LauncherTheme.Parse(LauncherTheme.AccentHex));
        title.SetTypeface(LauncherTheme.TitleTypeface, TypefaceStyle.Bold);
        col.AddView(title);

        var sub = new TextView(context)
        {
            Text = "Stardew Valley Mod Runner by NomeDesu\nBuilt-in SMAPI 4.5.2.1 + Thai Mod Pack • /DewM/Mods"
        };
        sub.SetTextSize(ComplexUnitType.Sp, 12.5f);
        sub.SetTextColor(LauncherTheme.Parse(LauncherTheme.TextSecondaryHex));
        sub.SetPadding(0, UI.Dp(context, 3), 0, 0);
        col.AddView(sub);

        row.AddView(col, new LayoutParams(0, ViewGroup.LayoutParams.WrapContent, 1f));
        card.AddView(row);
        return card;
    }

    static CardView CreateStorageBanner(Context context)
    {
        var card = new CardView(context)
        {
            Radius = UI.Dp(context, LauncherTheme.CardRadiusDp),
            CardElevation = 0,
            UseCompatPadding = false
        };
        card.SetCardBackgroundColor(LauncherTheme.Parse(LauncherTheme.CardBackgroundHex));

        var box = new LinearLayout(context) { Orientation = Orientation.Vertical };
        box.SetPadding(UI.Dp(context, 16), UI.Dp(context, 14), UI.Dp(context, 16), UI.Dp(context, 14));
        box.Background = LauncherTheme.CreateSurfaceDrawable(
            context, LauncherTheme.CardBackgroundHex, LauncherTheme.CardRadiusDp, LauncherTheme.WarningTextHex);

        var msg = new TextView(context)
        {
            Text = "Grant All Files Access so MiniDew can load mods directly from /DewM/Mods and import SMAPI zip from DewM."
        };
        msg.SetTextSize(ComplexUnitType.Sp, 13);
        msg.SetTextColor(LauncherTheme.Parse(LauncherTheme.WarningTextHex));
        box.AddView(msg);

        var btn = new Button(context)
        {
            Text = "Grant Storage Access (/DewM/Mods)"
        };
        btn.SetAllCaps(false);
        btn.SetTextSize(ComplexUnitType.Sp, 13);
        btn.SetTextColor(LauncherTheme.Parse(LauncherTheme.TextOnPrimaryHex));
        btn.Background = UI.CreateRippleDrawable(context, LauncherTheme.PrimaryHex, LauncherTheme.ChipRadiusDp);
        btn.SetPadding(UI.Dp(context, 14), UI.Dp(context, 8), UI.Dp(context, 14), UI.Dp(context, 8));
        btn.Click += (s, e) => DewMBridge.RequestAllFilesAccess(context);
        box.AddView(btn, new LayoutParams(ViewGroup.LayoutParams.WrapContent, ViewGroup.LayoutParams.WrapContent)
        {
            TopMargin = UI.Dp(context, 10)
        });

        card.AddView(box);
        return card;
    }

    static Button CreateOpenDewMButton(Context context)
    {
        var btn = new Button(context)
        {
            Text = "Open DewM (Download Mods & SMAPI API)"
        };
        btn.SetAllCaps(false);
        btn.SetTextSize(ComplexUnitType.Sp, 14);
        btn.SetTypeface(LauncherTheme.TitleTypeface, TypefaceStyle.Normal);
        btn.SetTextColor(LauncherTheme.Parse(LauncherTheme.AccentHex));
        btn.Background = UI.CreateRippleDrawable(
            context, LauncherTheme.SurfaceVariantHex, LauncherTheme.ButtonRadiusDp, LauncherTheme.DividerHex);
        btn.SetPadding(UI.Dp(context, 16), UI.Dp(context, 12), UI.Dp(context, 16), UI.Dp(context, 12));
        btn.LayoutParameters = new LayoutParams(
            ViewGroup.LayoutParams.MatchParent,
            ViewGroup.LayoutParams.WrapContent)
        {
            TopMargin = UI.Dp(context, 4),
            BottomMargin = UI.Dp(context, 8)
        };
        btn.Click += (s, e) => DewMBridge.OpenDewM(context);
        return btn;
    }

    PlayGameState GetPlayGameState()
    {
        if (GameApkTool.IsInstalled is false)
            return PlayGameState.GameNotInstalled;
        if (GameApkTool.IsGameVersionSupport is false)
            return PlayGameState.GameInstalledButNotSupport;
        return PlayGameState.GameInstalled;
    }

    string GetPlayGameButtonText()
    {
        switch (GetPlayGameState())
        {
            case PlayGameState.GameNotInstalled:
                return "Download Stardew Valley (Play Store)";
            case PlayGameState.GameInstalledButNotSupport:
                return "Please Update Stardew Valley";
            case PlayGameState.GameInstalled:
                return "Play Game (Run Mods)";
            default:
                throw new ArgumentOutOfRangeException();
        }
    }

    static LinearLayout CreateBody(Context context)
    {
        var body = new LinearLayout(context) { Orientation = Orientation.Vertical };
        body.SetPadding(
            UI.Dp(context, 16), UI.Dp(context, 16),
            UI.Dp(context, 16), UI.Dp(context, 20));
        return body;
    }

    static PrimaryActionButton CreatePrimaryButton(Context context, string text)
    {
        var button = new PrimaryActionButton(context, text, Resource.Drawable.ic_play);
        button.LayoutParameters = new LayoutParams(
            ViewGroup.LayoutParams.MatchParent,
            ViewGroup.LayoutParams.WrapContent)
        {
            TopMargin = UI.Dp(context, 8),
            BottomMargin = UI.Dp(context, 8)
        };
        return button;
    }

    void OnPlayButtonClick(object sender, EventArgs e)
    {
        switch (GetPlayGameState())
        {
            case PlayGameState.GameNotInstalled:
            case PlayGameState.GameInstalledButNotSupport:
                OpenPlayStore(Context, GameApkTool.GamePlayStorePackageName);
                return;
        }

        LauncherActivity.Instance.OnClickStartGame();
    }

    public static void OpenPlayStore(Context context, string packageName)
    {
        var uri = Android.Net.Uri.Parse($"https://play.google.com/store/apps/details?id={packageName}");
        var intent = new Intent(Intent.ActionView, uri);
        intent.AddFlags(ActivityFlags.NewTask);
        try
        {
            context.StartActivity(intent);
        }
        catch (ActivityNotFoundException e)
        {
            ErrorDialogTool.Show(e);
        }
    }
}
