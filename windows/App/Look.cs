using System.Globalization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using Microsoft.Win32;

namespace Raqib;

/// <summary>The identity, the same colours as design/mockup-2.html, and the few pieces every screen is made of.</summary>
record Palette(Brush Bg, Brush Card, Brush Ink, Brush Muted, Brush Line, Brush Brand, Brush On, Brush Soft, Brush Saffron, Brush Lock) {
    public static SolidColorBrush B(uint c, double a = 1) { var b = new SolidColorBrush(Color.FromArgb((byte)(a * 255), (byte)(c >> 16), (byte)(c >> 8), (byte)c)); b.Freeze(); return b; }
    public static readonly Palette Day = new(B(0xEEF3F5), B(0xFFFFFF), B(0x0C2A36), B(0x5A717B), B(0xD3DEE2), B(0x0F4C5F), B(0xFFFFFF), B(0xDCEBEF), B(0xE09F1F), B(0xB93C2A));
    public static readonly Palette Night = new(B(0x0A252F), B(0x103441), B(0xE9F2F4), B(0x93ADB6), B(0x1F4654), B(0x7CC3D6), B(0x06222C), B(0x174452), B(0xF2B845), B(0xEE7D68));
    public static bool Dark => Registry.GetValue(@"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize", "AppsUseLightTheme", 1) is 0;
    public static Brush Tint(Brush b) { var c = ((SolidColorBrush)b).Color; return new SolidColorBrush(Color.FromArgb(56, c.R, c.G, c.B)); }
}

class Look(Palette p) {
    public Palette P => p;
    static readonly Uri Pack = new("pack://application:,,,/Raqib;component/");
    public static readonly FontFamily HeadFont = new(Pack, "./fonts/#Alexandria"), BodyFont = new(Pack, "./fonts/#IBM Plex Sans Arabic"), StrongFont = new(Pack, "./fonts/#IBM Plex Sans Arabic SemiBold");
    public static readonly CultureInfo Ar = Culture();
    static CultureInfo Culture() { var c = (CultureInfo)new CultureInfo("ar-EG").Clone(); c.DateTimeFormat.Calendar = new GregorianCalendar(); c.NumberFormat.DigitSubstitution = DigitShapes.None; return c; }
    public static string Clock(DateTime t) => t.ToString("h:mm tt", Ar);

    public TextBlock Text(string s, double size = 14.5, Brush? c = null, bool strong = false) => new() { Text = s, FontSize = size, Foreground = c ?? p.Ink, FontFamily = strong ? StrongFont : BodyFont, TextWrapping = TextWrapping.Wrap, VerticalAlignment = VerticalAlignment.Center };
    public TextBlock Head(string s, double size = 17) => new() { Text = s, FontSize = size, Foreground = p.Ink, FontFamily = HeadFont, FontWeight = FontWeights.Bold, TextWrapping = TextWrapping.Wrap };
    public TextBlock Quiet(string s) => Text(s, 13, p.Muted);
    public static StackPanel Column(double gap, params UIElement?[] all) { var s = new StackPanel(); foreach (var e in all.OfType<FrameworkElement>()) { if (s.Children.Count > 0) e.Margin = new(e.Margin.Left, e.Margin.Top + gap, e.Margin.Right, e.Margin.Bottom); s.Children.Add(e); } return s; }
    /// <summary>Equal columns side by side.</summary>
    public static Grid Row(double gap, params FrameworkElement[] all) { var g = new Grid(); for (int i = 0; i < all.Length; i++) { g.ColumnDefinitions.Add(new()); Grid.SetColumn(all[i], i); all[i].Margin = new(i == 0 ? 0 : gap / 2, 0, i == all.Length - 1 ? 0 : gap / 2, 0); g.Children.Add(all[i]); } return g; }
    public static DockPanel Ends(UIElement start, UIElement end) { var d = new DockPanel(); DockPanel.SetDock(end, Dock.Right); d.Children.Add(end); d.Children.Add(start); return d; }
    public Border Panel(Brush? fill, params UIElement?[] all) => new() { Background = fill ?? p.Card, CornerRadius = new(18), Padding = new(16), Child = Column(8, all) };
    public Button Act(string s, Action run, bool main = false, Brush? fill = null, Brush? ink = null) {
        var b = new Button { Content = s, FontFamily = StrongFont, FontSize = 14.5, Foreground = ink ?? (main ? p.On : p.Ink), Background = fill ?? (main ? p.Brand : Brushes.Transparent), BorderBrush = main || fill != null ? Brushes.Transparent : p.Muted, BorderThickness = new(1.2), Padding = new(16, 8, 16, 8), Cursor = Cursors.Hand, Template = Round(11) };
        b.Click += (_, _) => run(); return b;
    }
    /// <summary>A destructive button that asks once more in place.</summary>
    public Button Sure(string s, Action run) { var sure = false; Button b = null!; b = Act(s, () => { if (sure) run(); sure = !sure; b.Content = sure ? "أكيد؟" : s; }); return b; }
    public static ControlTemplate Round(double r) {
        var f = new FrameworkElementFactory(typeof(Border)); f.SetValue(Border.CornerRadiusProperty, new CornerRadius(r));
        foreach (var (a, c) in new[] { (Border.BackgroundProperty, Control.BackgroundProperty), (Border.BorderBrushProperty, Control.BorderBrushProperty), (Border.BorderThicknessProperty, Control.BorderThicknessProperty), (Border.PaddingProperty, Control.PaddingProperty) }) f.SetValue(a, new TemplateBindingExtension(c));
        var t = new FrameworkElementFactory(typeof(ContentPresenter)); t.SetValue(FrameworkElement.HorizontalAlignmentProperty, new TemplateBindingExtension(Control.HorizontalContentAlignmentProperty)); t.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Center); f.AppendChild(t);
        var c2 = new ControlTemplate(typeof(ButtonBase)) { VisualTree = f }; var over = new Trigger { Property = UIElement.IsMouseOverProperty, Value = true }; over.Setters.Add(new Setter(UIElement.OpacityProperty, .86)); c2.Triggers.Add(over); return c2;
    }
    public UIElement Toggle(string name, string hint, bool on, Action<bool> set) {
        var b = new ToggleButton { IsChecked = on, Cursor = Cursors.Hand, Width = 42, Height = 24, Background = on ? p.Brand : p.Line, BorderThickness = new(0), Template = Round(12), HorizontalContentAlignment = on ? HorizontalAlignment.Right : HorizontalAlignment.Left,
            Content = new Border { Width = 18, Height = 18, CornerRadius = new(9), Background = p.Card, Margin = new(3, 0, 3, 0) }, VerticalAlignment = VerticalAlignment.Center };
        System.Windows.Automation.AutomationProperties.SetName(b, name); b.Click += (_, _) => set(!on); return Ends(Column(1, Text(name), Quiet(hint)), b);
    }
    /// <summary>A setting whose value changes with every press.</summary>
    public UIElement Pick(string name, string? hint, string value, Action next) { var b = Act(value, next, fill: p.Soft, ink: p.Brand); b.FontSize = 13.5; b.Padding = new(13, 5, 13, 5); b.Template = Round(16); b.VerticalAlignment = VerticalAlignment.Center; System.Windows.Automation.AutomationProperties.SetName(b, $"{name}: {value}"); return Ends(Column(1, Text(name), hint == null ? null : Quiet(hint)), b); }
    public static T Mid<T>(T e) where T : FrameworkElement { e.HorizontalAlignment = HorizontalAlignment.Center; if (e is TextBlock t) t.TextAlignment = TextAlignment.Center; return e; }
    public Border Divider() => new() { Height = 1, Background = p.Line };
}

/// <summary>The eyelid as a horizon: the sun rises behind it with the streak, and the seven lashes are the last seven days. The same drawing in every version.</summary>
class Sky : FrameworkElement {
    static readonly (uint, uint)[] Skies = [(0x061A22, 0x0C2A36), (0x071E2A, 0x14404F), (0x0A2738, 0x2B5566), (0x0F3247, 0x6B5A63), (0x12425A, 0xA8693F), (0x12526A, 0xB9792F), (0x0F5F7A, 0xA97C2C), (0x0F6785, 0xB88A2C)];
    public static Brush Back(int stage) { var (a, b) = Skies[Math.Min(stage, 7)]; return new LinearGradientBrush(((SolidColorBrush)Palette.B(a)).Color, ((SolidColorBrush)Palette.B(b)).Color, 90); }
    public static double RiseOf(int streak, int stage, double part) => streak == 0 ? 98 : Math.Max(-8, 40 - stage * 6.5 - part * 5);
    static readonly DependencyProperty RiseProperty = DependencyProperty.Register("Rise", typeof(double), typeof(Sky), new FrameworkPropertyMetadata(98.0, FrameworkPropertyMetadataOptions.AffectsRender));
    readonly int streak; readonly double goal; readonly DayKind[] week;
    public Sky(int streak, double goal, DayKind[] week, bool move) {
        this.streak = streak; this.goal = goal; this.week = week; Width = 330; Height = 172; FlowDirection = FlowDirection.LeftToRight; HorizontalAlignment = HorizontalAlignment.Center; SetValue(RiseProperty, goal);
        System.Windows.Automation.AutomationProperties.SetName(this, $"{streak} {Words.Unit(streak)}");
        if (move) BeginAnimation(RiseProperty, new System.Windows.Media.Animation.DoubleAnimation(110, goal, TimeSpan.FromSeconds(1.2)) { EasingFunction = new System.Windows.Media.Animation.CubicEase() });
    }
    static Point At(double t) { double a = (1 - t) * (1 - t), b = 2 * t * (1 - t), c = t * t; return new(a * 300 + b * 165 + c * 30, a * 92 + b * 176 + c * 92); }
    protected override void OnRender(DrawingContext d) {
        var y = 82 + (double)GetValue(RiseProperty); var gold = Palette.B(0xF2B845); Pen Pen(Brush b) => new(b, 7) { StartLineCap = PenLineCap.Round, EndLineCap = PenLineCap.Round };
        d.PushClip(Geometry.Parse("M-60,-60 L390,-60 L390,92 L300,92 Q165,176 30,92 L-60,92 Z"));
        var glow = new RadialGradientBrush(); glow.GradientStops.Add(new(Color.FromRgb(255, 217, 135), 0)); glow.GradientStops.Add(new(Color.FromArgb(128, 242, 184, 69), .5)); glow.GradientStops.Add(new(Color.FromArgb(0, 242, 184, 69), 1));
        d.DrawEllipse(glow, null, new(165, y), 92, 92); d.DrawEllipse(gold, null, new(165, y), 47, 47); d.Pop();
        d.DrawGeometry(null, Pen(Brushes.White), Geometry.Parse("M300,92 Q165,176 30,92"));
        for (int k = 0; k < 7; k++) { var t = .14 + k * .12; var o = At(t); Vector n = new(168 * (1 - 2 * t), 270); n.Normalize(); d.DrawLine(Pen(week[k] == DayKind.Kept ? gold : Palette.B(0xFFFFFF, week[k] == DayKind.Slip ? .75 : .28)), o + n * 11, o + n * 27); }
        var f = new FormattedText($"{streak}", CultureInfo.InvariantCulture, FlowDirection.LeftToRight, new Typeface(Look.HeadFont, FontStyles.Normal, FontWeights.Bold, FontStretches.Normal), 54, streak > 0 ? Palette.B(0x0C2A36) : Brushes.White, 1.5);
        d.DrawText(f, new(165 - f.Width / 2, (streak > 0 ? Math.Min(100, 82 + goal) : 88) - f.Height / 2));
    }
}

/// <summary>The countdown: a ring that empties around the number.</summary>
class Ring : FrameworkElement {
    readonly int of; int rest;
    public Ring(int of, int? rest = null) { this.of = of; this.rest = rest ?? of; Width = Height = 92; FlowDirection = FlowDirection.LeftToRight; HorizontalAlignment = HorizontalAlignment.Center; }
    public int Rest { set { rest = value; InvalidateVisual(); } }
    protected override void OnRender(DrawingContext d) {
        const double r = 42; Point c = new(46, 46); var gold = Palette.Night.Saffron; d.DrawEllipse(null, new(Palette.B(0xFFFFFF, .14), 7), c, r, r);
        if (rest >= of) d.DrawEllipse(null, new(gold, 7), c, r, r);
        else if (rest > 0) { var a = 2 * Math.PI * rest / of; var g = new StreamGeometry(); using (var p = g.Open()) { p.BeginFigure(new(46, 46 - r), false, false); p.ArcTo(new(46 - r * Math.Sin(a), 46 - r * Math.Cos(a)), new(r, r), 0, a > Math.PI, SweepDirection.Counterclockwise, true, true); } d.DrawGeometry(null, new(gold, 7) { StartLineCap = PenLineCap.Round, EndLineCap = PenLineCap.Round }, g); }
        var f = new FormattedText($"{rest}", CultureInfo.InvariantCulture, FlowDirection.LeftToRight, new Typeface(Look.HeadFont, FontStyles.Normal, FontWeights.Bold, FontStretches.Normal), 34, gold, 1.5); d.DrawText(f, new(46 - f.Width / 2, 46 - f.Height / 2));
    }
}
