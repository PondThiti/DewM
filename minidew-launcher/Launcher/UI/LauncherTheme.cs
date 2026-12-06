using Android.Content;
using Android.Graphics;
using Xamarin.Essentials;

namespace Launcher.UI;

/// <summary>
/// Design tokens ของ launcher — สี/ฟอนต์/รัศมีที่ทุกหน้าใช้ร่วมกัน
/// สีเป็น property เพราะสลับธีมได้ตอนรัน (Settings page) — แก้ palette ที่ <see cref="Apply"/> ที่เดียว
/// </summary>
internal static class LauncherTheme
{
    public const string DarkName = "dark";
    public const string ChristmasName = "christmas";
    public const string PrefKey = "launcher_theme";

    public static string CurrentName { get; private set; } = DarkName;

    /// <summary>ธีมพื้นสว่าง — ใช้เลือกไอคอนแบบสีเข้ม (ไอคอนขาวจะมองไม่เห็น)</summary>
    public static bool IsLightTheme => CurrentName == ChristmasName;

    /// <summary>ไอคอน status bar เป็นสีเข้ม (พื้นสว่าง) หรือสีขาว (พื้นเข้ม)</summary>
    public static bool StatusBarDarkIcons { get; private set; }

    /// <summary>ไอคอน system navigation bar เป็นสีเข้ม (พื้นสว่าง)</summary>
    public static bool NavBarDarkIcons { get; private set; }

    // พื้นผิว (MiniDew Black & Mint Obsidian by NomeDesu)
    public static string BackgroundHex { get; private set; } = "#0E1316";
    public static string HeaderBackgroundHex { get; private set; } = "#11181C";
    public static string CardBackgroundHex { get; private set; } = "#141C20";
    public static string SurfaceVariantHex { get; private set; } = "#1B272C";
    public static string NavBarBackgroundHex { get; private set; } = "#101619";

    /// <summary>สีข้อความ/ไอคอนบน header (ต้องอ่านออกบน HeaderBackgroundHex)</summary>
    public static string HeaderTextHex { get; private set; } = "#EBF6F1";

    /// <summary>พื้นปุ่มใน header (เช่น install/sort/reload)</summary>
    public static string HeaderPillHex { get; private set; } = "#1B272C";

    /// <summary>สีหัวข้อการ์ด</summary>
    public static string CardTitleHex { get; private set; } = "#98FFD4";

    // การ์ดที่กำลังถูกเลือก/เปิด action อยู่
    public static string SelectedCardBackgroundHex { get; private set; } = "#133329";

    // สีหลัก (ดำ-มิ้น MiniDew) และสีเน้น
    public static string PrimaryHex { get; private set; } = "#008F5D";
    public static string AccentHex { get; private set; } = "#4FFFB0";

    // ตัวอักษร
    public static string TextPrimaryHex { get; private set; } = "#EBF6F1";
    public static string TextSecondaryHex { get; private set; } = "#8EA8A0";
    public static string TextOnPrimaryHex { get; private set; } = "#FFFFFF";

    // เส้นคั่น
    public static string DividerHex { get; private set; } = "#224FFFB0";

    // สถานะ (pill อ่อนบนพื้นเข้ม)
    public static string StatusOkTextHex { get; private set; } = "#4FFFB0";
    public static string StatusOkBackgroundHex { get; private set; } = "#133329";
    public static string StatusErrorTextHex { get; private set; } = "#FF8E97";
    public static string StatusErrorBackgroundHex { get; private set; } = "#3A1C20";

    // ระดับของ log
    public static string WarningTextHex { get; private set; } = "#F2CA74";
    public static string LogContinuationHex { get; private set; } = "#C1D6CE";

    /// <summary>พื้นแถวสลับของ log list — ต่างจาก BackgroundHex แค่นิดเดียว</summary>
    public static string LogAltRowHex { get; private set; } = "#11181C";

    /// <summary>พื้นปุ่ม "Update" ใน SMAPI card (สีส้ม = มีเวอร์ชันใหม่)</summary>
    public const string UpdateButtonHex = "#E07B39";

    // scrollbar
    public static string ScrollThumbHex { get; private set; } = "#4A6960";

    /// <summary>สีไอคอน/ข้อความของ bottom nav: selected = accent, ปกติ = เทากลาง</summary>
    public static string NavInactiveHex { get; private set; } = "#6C877E";

    /// <summary>สี ripple ของการแตะ (สว่างบนพื้นเข้ม, เข้มบนพื้นสว่าง)</summary>
    public static string RippleHex { get; private set; } = "#33FFFFFF";

    // รัศมีมุม
    public const float CardRadiusDp = 18;
    public const float ButtonRadiusDp = 16;
    public const float ChipRadiusDp = 12;

    // scrollbar — ใช้ร่วมกันทุกหน้าผ่าน RecyclerScrollBar (สี = ScrollThumbHex, ตอนลาก = AccentHex)
    public const float ScrollThumbWidthDp = 12;
    public const float ScrollThumbMinHeightDp = 24;
    public const float ScrollBarTouchSlopDp = 12;
    public const float ScrollThumbInsetDp = 1;

    /// <summary>โหลดธีมที่บันทึกไว้ — ต้องเรียกก่อนสร้าง UI</summary>
    public static void Load() => Apply(Preferences.Get(PrefKey, DarkName));

    /// <summary>เปลี่ยนธีมแล้วบันทึกไว้ (UI ต้อง recreate เองเพื่อใช้สีใหม่)</summary>
    public static void Set(string name)
    {
        Preferences.Set(PrefKey, name);
        Apply(name);
    }

    // shortcut: dialog/popup ของระบบยังใช้สีจาก styles.xml (Theme.SMAPILauncher) จึงเป็นโทนเขียวเดิมทุกธีม
    public static void Apply(string name)
    {
        var christmas = name == ChristmasName;
        CurrentName = christmas ? ChristmasName : DarkName;

        BackgroundHex = christmas ? "#FAF6EF" : "#0E1316";
        HeaderBackgroundHex = christmas ? "#1B7A3E" : "#11181C";
        HeaderTextHex = christmas ? "#FFFFFF" : "#EBF6F1";
        HeaderPillHex = christmas ? "#26FFFFFF" : "#1B272C";
        CardBackgroundHex = christmas ? "#FFFFFF" : "#141C20";
        CardTitleHex = christmas ? "#1B7A3E" : "#98FFD4";
        SurfaceVariantHex = christmas ? "#EDF4EC" : "#1B272C";
        NavBarBackgroundHex = christmas ? "#EDF4EC" : "#101619";
        SelectedCardBackgroundHex = christmas ? "#FFF3D1" : "#133329";
        PrimaryHex = christmas ? "#B3261E" : "#008F5D";
        AccentHex = christmas ? "#1B7A3E" : "#4FFFB0";
        TextPrimaryHex = christmas ? "#1C1B18" : "#EBF6F1";
        TextSecondaryHex = christmas ? "#666B62" : "#8EA8A0";
        TextOnPrimaryHex = "#FFFFFF";
        DividerHex = christmas ? "#1A000000" : "#224FFFB0";
        StatusOkTextHex = christmas ? "#1B7A3E" : "#4FFFB0";
        StatusOkBackgroundHex = christmas ? "#E3F3E6" : "#133329";
        StatusErrorTextHex = christmas ? "#B3261E" : "#FF8E97";
        StatusErrorBackgroundHex = christmas ? "#FBE6E3" : "#3A1C20";
        WarningTextHex = christmas ? "#8A6100" : "#F2CA74";
        LogContinuationHex = christmas ? "#3A3933" : "#C1D6CE";
        LogAltRowHex = christmas ? "#F2EEE6" : "#11181C";
        ScrollThumbHex = christmas ? "#9A968C" : "#4A6960";
        NavInactiveHex = christmas ? "#6F7A6C" : "#6C877E";
        RippleHex = christmas ? "#1A000000" : "#334FFFB0";

        // status bar = สี header (christmas เป็นเขียวเข้ม จึงต้องใช้ไอคอนขาว)
        StatusBarDarkIcons = false;
        NavBarDarkIcons = christmas;
    }

    public static Color Parse(string hex) => Color.ParseColor(hex);

    public static Typeface TitleTypeface => Typeface.Create("sans-serif-medium", TypefaceStyle.Normal);

    public static Typeface BodyTypeface => Typeface.Create("sans-serif", TypefaceStyle.Normal);

    /// <summary>พื้นหลังกลมมีขอบจาง ใช้กับการ์ด/ชิปที่ต้องการเส้นแบ่งชัดขึ้น</summary>
    public static Android.Graphics.Drawables.GradientDrawable CreateSurfaceDrawable(
        Context context, string fillHex, float radiusDp, string strokeHex = null)
    {
        var drawable = new Android.Graphics.Drawables.GradientDrawable();
        drawable.SetShape(Android.Graphics.Drawables.ShapeType.Rectangle);
        drawable.SetCornerRadius(UI.Dp(context, radiusDp));
        drawable.SetColor(Parse(fillHex));
        if (strokeHex is not null)
            drawable.SetStroke(UI.Dp(context, 1), Parse(strokeHex));
        return drawable;
    }
}
