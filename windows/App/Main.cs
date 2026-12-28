using System.Diagnostics;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;
using System.Windows.Shapes;
using System.Windows.Threading;

namespace Raqib;

class MainWindow : Window {
    readonly Store store; readonly ContentControl body = new(), cover = new(); readonly StackPanel nav = new(); ScrollViewer scroll = null!; Look L = null!; Palette p = null!; bool? forced;
    public int Tab { get; private set; }
    /// <summary>What covers the window, one thing at a time: help, party, welcome, guard, stop.</summary>
    public string Over { get; private set; } = "";
    int step; string line = ""; Stage? stage; What what; CancellationTokenSource? running; bool sky = true;
    /// <summary>A redraw while a box is being typed in would take the words away.</summary>
    static bool Typing => Keyboard.FocusedElement is TextBox;

    public MainWindow(Store s, bool? dark = null) {
        store = s; forced = dark; Title = "رقيب"; Width = 840; Height = 760; MinWidth = 720; MinHeight = 560; FlowDirection = FlowDirection.RightToLeft; WindowStartupLocation = WindowStartupLocation.CenterScreen; UseLayoutRounding = true;
        Icon = BitmapFrame.Create(new Uri("pack://application:,,,/Raqib;component/Raqib.ico"));
        store.Changed += () => Dispatcher.BeginInvoke(() => { if (IsVisible && !Typing) Draw(); });
        var t = new DispatcherTimer { Interval = TimeSpan.FromSeconds(20) }; t.Tick += (_, _) => { if (IsVisible && !Typing) Draw(); }; t.Start();
        Closing += (_, e) => { e.Cancel = !Program.Leaving; Cover(""); Hide(); }; KeyDown += (_, e) => { if (e.Key == Key.Escape && Over is not ("" or "welcome")) Cover(""); };
        Paint(); IsVisibleChanged += (_, _) => { if (IsVisible) Paint(); };
    }
    /// <summary>The first run says what stays private; a new stage is celebrated once.</summary>
    public void Arrive() { if (Over != "") return; if (!store.S.Welcomed) Cover("welcome"); else if (store.Cheer() is { } g) { stage = g; Cover("party"); } }
    internal void Party(Stage g) { stage = g; Cover("party"); }
    void Paint() {
        p = (forced ?? (store.S.Look == "system" ? Palette.Dark : store.S.Look == "dark")) ? Palette.Night : Palette.Day; L = new(p); Background = p.Bg; sky = true;
        if (nav.Parent is Border was) was.Child = null; if (body.Parent is ScrollViewer old) old.Content = null; if (cover.Parent is Grid g) g.Children.Clear();
        var side = new Border { Background = p.Card, Width = 170, Padding = new(16), BorderBrush = p.Line, BorderThickness = new(0, 0, 1, 0), Child = nav }; DockPanel.SetDock(side, Dock.Left);
        body.MaxWidth = 620; body.Margin = new(24); body.LayoutTransform = store.S.Large ? new ScaleTransform(1.13, 1.13) : Transform.Identity;
        var d = new DockPanel(); d.Children.Add(side); d.Children.Add(scroll = new ScrollViewer { Content = body, VerticalScrollBarVisibility = ScrollBarVisibility.Auto }); var all = new Grid(); all.Children.Add(d); all.Children.Add(cover); Content = all; Draw(); if (Over != "") Fill();
    }
    public void Go(int tab) { Cover(""); Tab = tab; sky = true; Draw(); scroll.ScrollToTop(); }
    void Cover(string o) { running?.Cancel(); Over = o; step = o == "stop" ? 1 : 0; if (o == "help") line = store.Messages.Now is { Length: > 0 } n ? n[Random.Shared.Next(n.Length)] : ""; Fill(); if (o == "") Draw(); }
    public void ShowHelp() { Tab = 0; Cover("help"); }
    internal void Ask(What w) { what = w; Cover("stop"); }
    void To(int s) { running?.Cancel(); step = s; Fill(); }
    void Draw() {
        nav.Children.Clear(); var name = L.Head("رقيب", 20); name.Foreground = p.Brand; name.Margin = new(12, 0, 0, 14); nav.Children.Add(name);
        foreach (var (t, i) in new[] { "اليوم", "رحلتي", "الإعدادات" }.Select((t, i) => (t, i))) {
            var b = L.Act(t, () => Go(i), fill: i == Tab ? p.Soft : Brushes.Transparent, ink: i == Tab ? p.Brand : p.Muted); b.HorizontalContentAlignment = HorizontalAlignment.Left; b.Padding = new(12, 8, 12, 8); b.Margin = new(0, 0, 0, 4); if (i != Tab) b.FontFamily = Look.BodyFont; nav.Children.Add(b);
        }
        body.Content = Tab == 0 ? Today() : Tab == 1 ? JourneyTab() : Settings(); sky = false;
    }
    Border Warm(string title, string text) => L.Panel(Palette.Tint(p.Saffron), L.Head(title), L.Text(text));

    // ---- today

    UIElement SkyCard(Stats j) {
        var w = new Look(Palette.Night); var all = store.Messages.Stages; var i = store.Messages.StageOf(j.Streak); var next = i + 1 < all.Length ? all[i + 1] : null; var part = next == null ? 1 : (double)(j.Streak - all[i].Day) / (next.Day - all[i].Day);
        TextBlock White(string s, double size = 13.5, bool strong = false) => w.Text(s, size, Brushes.White, strong); var today = Journey.Today;
        var week = Enumerable.Range(0, 7).Select(k => { var x = store.S.Journey.Kind(today - 6 + k); return k == 6 && x != DayKind.Slip ? DayKind.Off : x; }).ToArray();
        UIElement foot; if (next == null) foot = Look.Mid(White("كمّلت التسعين بفضل الله. خلّك ثابت."));
        else { var bar = new Grid { Height = 7, Margin = new(0, 3, 0, 0) }; var done = Math.Max(.04, part); bar.ColumnDefinitions.Add(new() { Width = new(done, GridUnitType.Star) }); bar.ColumnDefinitions.Add(new() { Width = new(1 - done, GridUnitType.Star) }); var back = new Border { Background = Palette.B(0xFFFFFF, .2), CornerRadius = new(3.5) }; Grid.SetColumnSpan(back, 2); bar.Children.Add(back); bar.Children.Add(new Border { Background = Palette.B(0xF2B845), CornerRadius = new(3.5) }); foot = Look.Column(4, Look.Mid(White($"{Words.Left(next.Day - j.Streak)} وتوصل {next.Name}")), bar); }
        return new Border { Background = Sky.Back(i), CornerRadius = new(22), Padding = new(20), Child = Look.Column(5, Look.Ends(White(DateTime.Now.ToString("dddd d MMMM", Look.Ar)), new Border { Background = Palette.B(0, .22), CornerRadius = new(13), Padding = new(12, 3, 12, 4), Child = White(all.Length > 0 ? all[i].Name : "", 13, true) }),
            new Sky(j.Streak, Sky.RiseOf(j.Streak, i, part), week, sky && store.S.Motion && IsVisible), Look.Mid(White(Words.Unit(j.Streak), 16, true)), foot) };
    }
    UIElement Today() {
        var now = DateTime.Now; var s = store.S; var j = store.Stats; var today = Journey.Today; var day = store.Log.Where(e => e.At.Date == now.Date).ToList(); var hits = day.Where(e => e.Kind != Kind.Seen).ToList(); var weak = day.Count - hits.Count;
        Brush Color(Entry e) => e.Kind == Kind.Lock ? p.Lock : e.Sensitive ? p.Saffron : p.Brand;
        var m = store.LastScan is { } l ? (int)(now - l).TotalMinutes : -1; var when = !s.Scan ? "الفحص متوقف" : m < 0 ? "ما بدأ الفحص للحين" : m < 1 ? "آخر فحص قبل لحظات" : $"آخر فحص قبل {m} د";
        var rows = new List<UIElement?> { Look.Ends(L.Head(Words.Hits(hits.Count)), L.Quiet(when)) };
        foreach (var e in Enumerable.Reverse(hits).Take(30)) {
            var tag = new Border { Background = Palette.Tint(Color(e)), CornerRadius = new(9), Width = 66, Padding = new(0, 3, 0, 3), Margin = new(12, 0, 0, 0), Child = Look.Mid(L.Text(e.Kind == Kind.Lock ? "قفل" : e.Sensitive ? "حساسة" : "لباس", 12.5, strong: true)) };
            var start = new StackPanel { Orientation = Orientation.Horizontal }; var app = L.Text(e.App, strong: true); app.Margin = new(12, 0, 0, 0); start.Children.Add(L.Quiet(Look.Clock(e.At))); start.Children.Add(app);
            var end = new StackPanel { Orientation = Orientation.Horizontal }; var sure = L.Quiet($"{e.Percent}%"); sure.FlowDirection = FlowDirection.LeftToRight; end.Children.Add(sure); end.Children.Add(tag); rows.Add(Look.Ends(start, end));
        }
        if (weak > 0) rows.Add(L.Quiet($"ومعها {weak} إشارة ضعيفة ما وصلت للتنبيه"));
        var set = s.PlanDay == today; var plan = Look.Column(2, L.Head(set ? "خطتك جاهزة" : "خطة اليوم"), L.Quiet($"إذا جتني الرغبة، {store.Plan}."));
        var keys = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center }; var other = L.Act("غيّرها", () => { s.Plan = (s.Plan + 1) % Math.Max(1, store.Messages.Plans.Length); store.Save(); }); other.Margin = new(0, 0, 8, 0); keys.Children.Add(other); keys.Children.Add(L.Act("اعتمدها", () => { s.PlanDay = today; store.Save(); }, true));
        var row = new StackPanel { Orientation = Orientation.Horizontal }; row.Children.Add(new Ellipse { Width = 36, Height = 36, Fill = Palette.B(0xF2B845), Margin = new(0, 0, 14, 0) }); row.Children.Add(Look.Column(0, L.Text("ساعدني الآن", 15.5, p.On, true), L.Text("دقيقة تنفّس، وبعدها خطوة وحدة", 13, p.On)));
        var help = L.Act("", ShowHelp, true); help.Content = row; help.HorizontalContentAlignment = HorizontalAlignment.Left; help.Padding = new(15); help.Template = Look.Round(18); System.Windows.Automation.AutomationProperties.SetName(help, "ساعدني الآن");
        FrameworkElement Fact(int n, string t) => Look.Column(0, Look.Mid(L.Head($"{n}", 22)), Look.Mid(L.Quiet(t)));
        return Look.Column(12, SkyCard(j), !s.Scan ? Warm("الرصد موقف", "اليوم ما ينحسب إلا ورقيب شغّال. رجّعه من الإعدادات.") : s.Journey.Kind(today) == DayKind.Partial ? Warm("يوم ناقص", "اشتغل الجهاز اليوم أكثر من ربع ساعة بدون رقيب، فما ينحسب. ستريكك باقي مثل ما هو.") : null,
            Program.Problem is { } bad ? Warm("الفحص ما اشتغل", bad) : null,
            store.Slipped ? L.Panel(null, L.Head("باب التوبة مفتوح"), L.Text($"استغفر وابدأ من الآن. أيام ثباتك السابقة ({j.Total}) باقية في رحلتك."), Look.Mid(L.Text("«احْرِصْ عَلَى مَا يَنْفَعُكَ، وَاسْتَعِنْ بِاللهِ وَلَا تَعْجِزْ»", 18)), Look.Mid(L.Quiet("رواه مسلم 2664")))
                : j.Streak > 1 && j.Streak == j.Best ? L.Panel(null, L.Head("هذا أطول ستريك لك"), L.Text("الحمد لله اللي أعانك. خلّك ثابت.")) : null,
            L.Panel(set ? p.Soft : null, set ? plan : Look.Ends(plan, keys)), help, L.Panel(null, Look.Row(8, Fact(j.Best, "أطول ستريك"), Fact(j.Total, "كل أيام ثباتك"), Fact(s.Recovery.Waves, "مرات ثبتّ فيها"))), L.Panel(null, [.. rows]));
    }

    // ---- the journey

    TextBox Box(string value, string hint, Look k, Action<string> set) { var b = new TextBox { Text = value, FontFamily = Look.BodyFont, FontSize = 14.5, Padding = new(9, 7, 9, 7), Background = k.P.Bg, Foreground = k.P.Ink, CaretBrush = k.P.Ink, BorderBrush = k.P.Line, MaxLength = 80, ToolTip = hint }; System.Windows.Automation.AutomationProperties.SetName(b, hint); b.TextChanged += (_, _) => set(b.Text); return b; }
    UIElement JourneyTab() {
        var r = store.S.Recovery; var n = store.Stats.Streak; var all = store.Messages.Stages; var at = store.Messages.StageOf(n); var gold = Palette.B(0xF2B845); void Save() { store.Save(); Draw(); }
        var road = all.Select((g, i) => (g, i)).Skip(1).Select(x => {
            var got = n >= x.g.Day; var dot = new Grid { Width = 48, Height = 48, Margin = new(0, 0, 12, 0) }; if (x.i == at) dot.Children.Add(new Ellipse { Stroke = gold, StrokeThickness = 2 }); dot.Children.Add(new Ellipse { Margin = new(4), Fill = got ? gold : p.Soft }); var d = L.Head($"{x.g.Day}", 13); d.Foreground = got ? Palette.B(0x06222C) : p.Muted; d.VerticalAlignment = VerticalAlignment.Center; dot.Children.Add(Look.Mid(d));
            var line = new StackPanel { Orientation = Orientation.Horizontal }; line.Children.Add(dot); var words = Look.Column(0, L.Text(x.g.Name, strong: true), L.Quiet(got ? "وصلتها" : $"باقي {Words.Left(x.g.Day - n)}")); words.VerticalAlignment = VerticalAlignment.Center; line.Children.Add(words); return (UIElement?)line; });
        var dots = new UniformGrid { Columns = 18 }; for (int k = 0; k < 90; k++) dots.Children.Add(new Ellipse { Margin = new(3), Height = 20, Width = 20, Fill = k < n ? p.Brand : p.Line, Stroke = k == n ? p.Brand : null, StrokeThickness = k == n ? 2 : 0 });
        var bars = HardHour.Bars(store.Log, DateTime.Now); var hard = HardHour.Start(bars); double top = Math.Max(1, bars.Max()); var chart = new UniformGrid { Rows = 1, Height = 56 };
        for (int k = 0; k < 12; k++) chart.Children.Add(new Border { Height = 5 + 50 * bars[k] / top, VerticalAlignment = VerticalAlignment.Bottom, Margin = new(2, 0, 2, 0), CornerRadius = new(4, 4, 0, 0), Background = hard == k * 2 ? gold : p.Soft });
        var why = new List<UIElement?> { L.Head("ليش بدأت") };
        foreach (var x in r.Reasons.ToList()) { var del = L.Act("حذف", () => { r.Reasons.Remove(x); Save(); }, fill: Brushes.Transparent, ink: p.Muted); del.Padding = new(8, 2, 8, 2); why.Add(Look.Ends(L.Text(x), del)); }
        if (r.Reasons.Count < 5) { var text = ""; void Add() { Keyboard.ClearFocus(); r.Add(text); Save(); } var box = Box("", "أبي أنام مرتاح البال", L, v => text = v); box.KeyDown += (_, e) => { if (e.Key == Key.Enter) Add(); }; var add = L.Act("أضف", Add); add.Margin = new(8, 0, 0, 0); why.Add(L.Quiet("مثل: أبي أنام مرتاح البال")); why.Add(Look.Ends(box, add)); }
        return Look.Column(12, L.Head("رحلتي", 23), L.Panel(null, [.. road]),
            L.Panel(null, L.Head("تحدي التسعين"), L.Quiet("هدف تمشي له يوم بيوم، مو رقم سحري. ينحسب اليوم إذا خلص ورقيب شغّال فيه."), dots, store.Slipped ? L.Act("إلغاء التسجيل", store.Slip) : L.Sure("تعثرت اليوم", () => { store.Slip(); Go(0); }), Look.Mid(L.Quiet("هذا بينك وبين ربك، وما يطلع من جهازك."))),
            L.Panel(null, L.Head("وقتك الصعب"), L.Quiet(hard is { } h ? $"أكثر الرصد عندك بين {Words.Hour(h)} و{Words.Hour(h + 2)}." : "إذا تجمّع رصد كافي، يطلع لك هنا الوقت اللي يتكرر فيه."), chart, Hours()),
            L.Panel(null, [.. why]), L.Quiet("كل اللي تكتبه يبقى في جهازك. وإذا حسّيت إن الموضوع أكبر منك، الكلام مع مختص نفسي يفرق كثير."));
    }

    FrameworkElement Hours() { var g = new Grid(); foreach (var (s, at) in new[] { ("12 ص", HorizontalAlignment.Left), ("12 م", HorizontalAlignment.Center), ("12 ص", HorizontalAlignment.Right) }) { var x = L.Quiet(s); x.HorizontalAlignment = at; g.Children.Add(x); } return g; }

    // ---- what covers the window

    void Fill() {
        if (Over == "") { cover.Content = null; return; }
        var N = new Look(Palette.Night); var gold = N.P.Saffron; running = new(); var stop = running.Token; var m = store.Messages; var r = store.S.Recovery;
        TextBlock Head(string t, double s = 25) { var h = Look.Mid(N.Head(t, s)); h.Foreground = Brushes.White; return h; } TextBlock Soft(string t, double s = 14.5) => Look.Mid(N.Text(t, s, Palette.B(0xB4C9D1))); TextBlock White(string t, double s = 15) => Look.Mid(N.Text(t, s, Brushes.White));
        Button Gold(string t, Action run) { var b = N.Act(t, run, fill: gold, ink: Palette.B(0x06222C)); b.Padding = new(16, 11, 16, 11); return b; } Button Plain(string t, Action run) { var b = N.Act(t, run, fill: Palette.B(0xFFFFFF, .02), ink: Brushes.White); b.BorderBrush = Palette.B(0xFFFFFF, .3); b.Padding = new(16, 11, 16, 11); return b; }
        Border Pane(params UIElement?[] x) => new() { Background = Palette.B(0xFFFFFF, .08), CornerRadius = new(16), Padding = new(16), Child = Look.Column(8, x) }; void Close() => Cover(""); var back = Look.Mid(N.Act("رجوع", Close, fill: Brushes.Transparent, ink: N.P.Muted));
        UIElement?[] all = Over switch {
            "welcome" => [Look.Mid(new System.Windows.Shapes.Path { Data = Geometry.Parse("M6,8 Q45,58 84,8 M22,34 L15,46 M45,40 L45,54 M68,34 L75,46"), Stroke = gold, StrokeThickness = 8, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round, Margin = new(0, 0, 0, 6) }), Head("أهلًا بك في رقيب", 26), Soft("يفحص شاشتك ويعينك تغض بصرك. وهذا اللي يهمك تعرفه أول:"), Pane(Privacy(N)), Gold("بسم الله، نبدأ", () => { store.S.Welcomed = true; store.Save(); Close(); })],
            "guard" => [Head("تشغّل تصعيب الإيقاف؟"), Pane(N.Text("بعدها أي إيقاف أو تخفيف أو إغلاق يمر بأربع خطوات وينتظر 24 ساعة."), N.Text("ويرجع رقيب يشتغل لو أُغلق بالقوة."), N.Text("تقدر تلغيه متى ما بغيت، بس بالخطوات نفسها.")), Gold("شغّله", () => { store.Change(What.Guard, "true"); Close(); }), Plain("مو الحين", Close)],
            "party" => [White("وصلت مرحلة", 17), Head(stage!.Name, 38), Head($"{stage.Day}", 100), White($"{Words.Unit(stage.Day)} ورا بعض", 16), Verse("﴿وَمَا تَوْفِيقِي إِلَّا بِاللَّهِ ۚ عَلَيْهِ تَوَكَّلْتُ وَإِلَيْهِ أُنِيبُ﴾"), White("هود 88", 13), N.Act("الحمد لله، نكمل", Close, fill: Palette.B(0x06222C), ink: Brushes.White)],
            "help" when step == 0 => [Head("خذ نفس معي"), Soft("الرغبة تعلى ثم تهدأ."), Breathing(stop, () => To(1)), Verse("«وَمَنْ يَتَصَبَّرْ يُصَبِّرْهُ اللهُ»"), Soft("متفق عليه", 13), Gold("هدأت، الحمد لله", () => To(2)), Plain("كمّل للخطوة", () => To(1)), back],
            "help" when step == 1 => [Head("الحين خطوة وحدة"), Look.Mid(N.Text(line, 17, gold, true)), Pane([N.Text($"خطتك: {store.Plan}", strong: true), r.Reasons.Count > 0 ? N.Text($"تذكّر: {r.Reasons[0]}") : null, .. m.Steps.Select(s => N.Text("• " + s))]),
                Number() is { Length: > 2 } tel ? Plain($"اتصل على {(store.S.Name == "" ? tel : store.S.Name)}", () => { try { Process.Start(new ProcessStartInfo("tel:" + tel) { UseShellExecute = true }); } catch { } }) : null, Gold("هدأت، الحمد لله", () => To(2)), Plain("باقي، أعيد التنفس", () => To(0)), back],
            "help" => [Head("الحمد لله اللي أعانك"), Soft("وش كان السبب؟"), .. m.Causes.Chunk(2).Select(c => Look.Row(8, [.. c.Select(x => Plain(x, () => { r.Waves++; r.Causes[x] = r.Causes.GetValueOrDefault(x) + 1; store.Save(); Close(); }))]))],
            _ => Stop(),
        };
        UIElement?[] Stop() {
            var dash = Look.Row(6, [.. Enumerable.Range(1, 4).Select(i => new Border { Height = 5, CornerRadius = new(2.5), Background = i <= step ? gold : Palette.B(0xFFFFFF, .18) })]); System.Windows.Automation.AutomationProperties.SetName(dash, $"الخطوة {step} من 4"); const string phrase = "أوقف رقيب وأنا هادي ومقتنع"; var j = store.Stats;
            if (step == 1) { var on = Plain("كمّل بعد 60 ث", () => To(2)); on.IsEnabled = false; on.Opacity = .5; _ = Wait(); async Task Wait() { try { for (int i = 60; i > 0; i--) { on.Content = $"كمّل بعد {i} ث"; await Task.Delay(1000, stop); } on.Content = "كمّل"; on.IsEnabled = true; on.Opacity = 1; } catch (OperationCanceledException) { } } return [dash, Head("قبل ما توقفه، دقيقة"), Soft("لا تقرر وأنت في لحظة رغبة. استعن بالله وخذ دقيقة."), Breathing(stop, () => { }), on, Gold("غيّرت رأيي", Close)]; }
            if (step == 2) { var big = Head($"{j.Streak}", 58); big.Foreground = gold; return [dash, Head("هذا اللي وفقك الله له"), big, White($"{Words.Unit(j.Streak)}، و{j.Total} بالمجموع"), r.Reasons.Count > 0 ? Soft("وهذي أسبابك أنت:") : null, .. r.Reasons.Select(x => Pane(N.Text(x))), Plain("لسا أبي أكمّل", () => To(3)), Gold("خلّه شغّال", Close)]; }
            if (step == 3) { var on = Plain("كمّل", () => { store.Change(what, what == What.Quit ? "true" : "false"); To(4); }); on.IsEnabled = false; on.Opacity = .5; return [dash, Head("اكتبها بيدك"), Soft($"اكتب: {phrase}"), Box("", "الجملة هنا", N, v => { on.IsEnabled = string.Join(' ', v.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries)) == phrase; on.Opacity = on.IsEnabled ? 1 : .5; }), on, Gold("خلّه شغّال", Close)]; }
            return [dash, Head("باقي 24 ساعة"), White("رقيب يبقى شغّال لين تخلص، والوقت ينحسب والجهاز شغّال. بعدها نسألك مرة أخيرة، وإذا ما رديت خلال ساعتين ينلغي الطلب ويكمل رقيب."), Gold("ألغِ الطلب وكمّل", () => { store.Cancel(what); Close(); }), Plain("تمام", Close)];
        }
        TextBlock Verse(string t) { var v = White(t, 20); v.LineHeight = 38; return v; }
        var inside = Look.Column(14, all); inside.MaxWidth = 480; inside.Margin = new(30); inside.VerticalAlignment = VerticalAlignment.Center;
        System.Windows.Media.Color C(uint c) => Palette.B(c).Color; var fill = new LinearGradientBrush { StartPoint = new(0, 0), EndPoint = new(0, 1) }; var tones = Over == "party" ? new uint[] { 0x0F4C5F, 0xC98A2B, 0xF2B845 } : [0x061A22, 0x0F3A49]; for (int i = 0; i < tones.Length; i++) fill.GradientStops.Add(new(C(tones[i]), i / (tones.Length - 1.0)));
        cover.Content = new Border { Background = fill, Child = new ScrollViewer { VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Content = inside } };
    }
    string Number() => new([.. store.S.Phone.Where(c => char.IsDigit(c) || c == '+').Select(c => char.IsDigit(c) ? (char)('0' + (int)char.GetNumericValue(c)) : c)]);
    UIElement?[] Privacy(Look k) => [.. store.Messages.Privacy.Prepend("ما فيه أي كود يتصل بالإنترنت، فما يطلع من جهازك شي.").Select(t => { var tick = k.Text("✓", c: Palette.B(0xE09F1F), strong: true); tick.Margin = new(0, 0, 9, 0); tick.VerticalAlignment = VerticalAlignment.Top; var d = new DockPanel(); DockPanel.SetDock(tick, Dock.Left); d.Children.Add(tick); d.Children.Add(k.Text(t)); return (UIElement?)d; })];
    Grid Breathing(CancellationToken stop, Action done) {
        var move = store.S.Motion; var word = new Look(Palette.Night).Head("استعد", 21); word.VerticalAlignment = VerticalAlignment.Center; Look.Mid(word); var scale = new ScaleTransform(move ? .55 : .8, move ? .55 : .8); var disc = new RadialGradientBrush(Palette.B(0xF2B845).Color, Palette.B(0xF2B845, .13).Color);
        var g = new Grid { Height = 200 }; g.Children.Add(new Ellipse { Width = 200, Height = 200, Fill = disc, RenderTransform = scale, RenderTransformOrigin = new(.5, .5) }); g.Children.Add(word); _ = Breathe(); return g;
        async Task Breathe() {
            try {
                await Task.Delay(600, stop);
                for (int n = 1; n <= 4; n++) foreach (var (w, s, z) in new[] { ("شهيق", 4, 1.0), ("احبس نفسك", 4, 1), ("زفير", 6, .55) }) { word.Text = w; if (move) { var a = new DoubleAnimation(z, TimeSpan.FromSeconds(s)) { EasingFunction = new SineEase { EasingMode = EasingMode.EaseInOut } }; scale.BeginAnimation(ScaleTransform.ScaleXProperty, a); scale.BeginAnimation(ScaleTransform.ScaleYProperty, a); } await Task.Delay(s * 1000, stop); }
                done();
            } catch (OperationCanceledException) { }
        }
    }

    // ---- settings

    void Change(What w, bool on) { if (store.Waits(w, on ? "true" : "false")) { if (store.S.Delay.Requests.All(q => q.What != w)) Ask(w); else Draw(); } else store.Change(w, on ? "true" : "false"); }
    UIElement Settings() {
        var s = store.S; void Set(Action run) { run(); store.Save(); } static T Next<T>(T v, params T[] all) => all[(Array.IndexOf(all, v) + 1) % all.Length]; string Hour(int h) => h < 0 ? "موقف" : Words.Hour(h);
        var all = new List<UIElement?> { L.Head("الإعدادات", 23) };
        foreach (var q in s.Delay.Requests) all.Add(L.Panel(Palette.Tint(p.Saffron), [L.Text(q.What switch { What.Scan => "طلبت إيقاف الرصد", What.Lock => "طلبت إيقاف القفل", What.Guard => "طلبت إلغاء تصعيب الإيقاف", _ => "طلبت إغلاق رقيب" }, strong: true),
            .. q.Ready ? new UIElement?[] { L.Text("خلصت المدة. إذا ما أكدت خلال ساعتين ينلغي الطلب."), Look.Row(8, L.Act("ألغِ الطلب وكمّل", () => store.Cancel(q.What), true), L.Sure("أكّد الطلب", () => store.Confirm(q.What))) }
                : [L.Text($"ينفتح لك التأكيد بعد {(int)q.Left / 3600} ساعة و{(int)q.Left / 60 % 60} دقيقة من تشغيل الجهاز"), L.Act("ألغِ الطلب وكمّل", () => store.Cancel(q.What))]]));
        all.Add(L.Panel(null, L.Head("الحماية"), L.Toggle("الرصد", "صارم دايم: العري واللباس المكشوف", s.Scan, v => Change(What.Scan, v)), L.Divider(), L.Toggle("قفل التطبيق", "ربع ساعة إذا تكرر الرصد", s.Lock, v => Change(What.Lock, v)), L.Divider(),
            L.Toggle("تصعيب الإيقاف", "أربع خطوات و24 ساعة قبل أي إيقاف", s.Guard, v => { if (v) Cover("guard"); else Change(What.Guard, false); })));
        all.Add(L.Panel(null, L.Head("التحفيز"), L.Pick("خطة الصباح", "إذا جتني الرغبة، وش أسوي", Hour(s.Morning), () => Set(() => s.Morning = Next(s.Morning, -1, 5, 6, 7, 8, 9))), L.Divider(), L.Pick("سؤال الليل", "كيف كان يومك؟", Hour(s.Night), () => Set(() => s.Night = Next(s.Night, -1, 20, 21, 22, 23))), L.Divider(),
            L.Toggle("تنبيه الوقت الصعب", "قبله بربع ساعة", s.Hard, v => Set(() => s.Hard = v)), L.Divider(), L.Toggle("احتفال المراحل", "إذا وصلت مرحلة جديدة", s.Cheer, v => Set(() => s.Cheer = v))));
        all.Add(L.Panel(null, L.Head("وقت التنبيه"), L.Toggle("ستريكك وسببك على التنبيه", "يذكّرك ليش بدأت", s.Stake, v => Set(() => s.Stake = v)), L.Divider(), L.Pick("الآيات", "بعد 3 لقطات حساسة، والشاشة مغطاة", s.Verses == "all" ? "تذكير ورجاء" : s.Verses == "hope" ? "رجاء فقط" : "موقفة", () => Set(() => s.Verses = Next(s.Verses, "all", "hope", "off"))),
            s.Verses == "off" ? null : L.Divider(), s.Verses == "off" ? null : L.Toggle("تلاوة الآية", "بصوت ياسر الدوسري. وقت المكالمة تبقى مكتوبة", s.Sound, v => Set(() => s.Sound = v)), L.Divider(),
            L.Text("شخص ترتاح له"), L.Quiet("الاسم ثم رقم الجوال. يطلع زر الاتصال وقت الحاجة، ويبقى في جهازك."), Look.Row(8, Box(s.Name, "الاسم", L, v => Set(() => s.Name = v)), Box(s.Phone, "رقم الجوال", L, v => Set(() => s.Phone = v)))));
        all.Add(L.Panel(null, L.Head("الشكل"), L.Pick("المظهر", null, s.Look == "light" ? "فاتح" : s.Look == "dark" ? "داكن" : "مع الجهاز", () => { Set(() => s.Look = Next(s.Look, "system", "light", "dark")); Paint(); }), L.Divider(), L.Pick("حجم الخط", null, s.Large ? "كبير" : "عادي", () => { Set(() => s.Large = !s.Large); Paint(); }), L.Divider(), L.Toggle("الحركة", "الشمس والتنفس", s.Motion, v => Set(() => s.Motion = v))));
        all.Add(L.Panel(null, [L.Head("خصوصيتك"), .. Privacy(L)]));
        all.Add(L.Panel(null, L.Head("بياناتي"), L.Quiet("السجل محفوظ في جهازك 90 يوم، بدون صور."), Look.Row(8, L.Act("تصدير السجل", Export), L.Sure("مسح السجل", store.ClearLog))));
        var report = Report.Text(store); Button copy = null!; copy = L.Act("انسخ النص", () => { try { Clipboard.SetText(report); copy.Content = "انتسخ النص"; } catch (System.Runtime.InteropServices.COMException) { copy.Content = "ما انتسخ، جرّب مرة ثانية"; } });
        all.Add(L.Panel(null, L.Head("بلّغ عن مشكلة"), L.Quiet("انسخه والصقه في نموذج البلاغ. ما فيه سجلك ولا صور ولا أسماء تطبيقات، ورقيب ما يرسل شي من نفسه."), new Border { Background = p.Soft, CornerRadius = new(12), Padding = new(12), Child = L.Text(report, 13.5) },
            Look.Row(8, copy, L.Act("افتح صفحة البلاغ", () => { try { System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(Report.Page) { UseShellExecute = true }); } catch (System.ComponentModel.Win32Exception) { } }))));
        all.Add(L.Panel(null, L.Text($"عن رقيب {typeof(Program).Assembly.GetName().Version!.ToString(3)}", strong: true), L.Quiet("مفتوح المصدر برخصة AGPL-3.0، وبدون إنترنت. الرصد يخطئ أحيانًا: ينبه على صورة عادية أو يفوّت غيرها. هو أداة تساعدك، ومو علاج."), s.Guard ? L.Act("إغلاق رقيب", () => Change(What.Quit, true)) : L.Sure("إغلاق رقيب", () => store.Change(What.Quit, "true"))));
        return Look.Column(12, [.. all]);
    }
    void Export() { var d = new Microsoft.Win32.SaveFileDialog { FileName = "raqib-log.csv", Filter = "CSV|*.csv" }; if (d.ShowDialog(this) == true) System.IO.File.WriteAllText(d.FileName, store.Csv()); }
}

/// <summary>What a problem report says about this PC. The person sees all of it, and sends it by hand: nothing from the log, no app names, no paths.</summary>
static class Report {
    public const string Page = "https://github.com/haris-guard-2026/raqib/blob/main/docs/report.md";
    public static string Text(Store store) {
        var m = store.LastScan is { } l ? (int)(DateTime.Now - l).TotalMinutes : -1; var v = Environment.OSVersion.Version;
        return string.Join("\n", $"رقيب {typeof(Program).Assembly.GetName().Version!.ToString(3)} (ويندوز)", $"النظام: ويندوز {(v.Build >= 22000 ? 11 : 10)}، إصدار {v.Build}", $"الشاشات: {System.Windows.Forms.Screen.AllScreens.Length}", $"الرصد: {(store.S.Scan ? "شغّال" : "موقف")}",
            $"آخر فحص: {(m < 0 ? "ما بدأ للحين" : m < 1 ? "قبل لحظات" : $"قبل {m} دقيقة")}", $"خطأ في الفحص: {(Program.Problem == null ? "لا" : "نعم")}", $"تصعيب الإيقاف: {(store.S.Guard ? "شغّال" : "موقف")}");
    }
}

static class Program {
    public static bool Leaving; static Engine? engine; public static string? Problem => engine?.Error;
    static Action<Action<MainWindow>?> open = _ => { };
    public static void Go(int tab) => open(w => w.Go(tab));
    public static void Help() => open(w => w.ShowHelp());

    [STAThread] static int Main(string[] a) {
        if (a is ["--watch", var pid]) { Startup.RunWatch(int.Parse(pid)); return 0; }
        // Raqib --render <folder> draws every screen to files, with made-up data in a temporary folder.
        if (a is ["--render", var dir]) { Render(dir); return 0; }
        using var one = new Mutex(true, "Local\\app.raqib.windows", out var first); using var show = new EventWaitHandle(false, EventResetMode.AutoReset, "Local\\app.raqib.windows.show");
        if (!first) { show.Set(); return 0; }
        var app = new Application { ShutdownMode = ShutdownMode.OnExplicitShutdown }; var store = new Store(); var cards = new Cards(); MainWindow? window = null;
        void Open(Action<MainWindow>? to = null) { window ??= new(store); if (to != null) to(window); else window.Arrive(); window.Show(); window.WindowState = WindowState.Normal; window.Activate(); }
        open = Open;
        void Leave() { Leaving = true; app.Shutdown(0); }
        store.QuitDue += Leave; app.SessionEnding += (_, _) => Leave();
        app.DispatcherUnhandledException += (_, e) => { e.Handled = true; cards.Dismiss(); };
        using var tray = new System.Windows.Forms.NotifyIcon { Text = "رقيب", Visible = true, Icon = new(Application.GetResourceStream(new Uri("pack://application:,,,/Raqib;component/Raqib.ico")).Stream), ContextMenuStrip = new() { RightToLeft = System.Windows.Forms.RightToLeft.Yes } };
        tray.DoubleClick += (_, _) => Open(); var menu = tray.ContextMenuStrip.Items; menu.Add("افتح رقيب", null, (_, _) => Open()); menu.Add("ساعدني الآن", null, (_, _) => Help()); var quit = menu.Add("إغلاق رقيب", null, (_, _) => store.Change(What.Quit, "true"));
        tray.ContextMenuStrip.Opening += (_, _) => quit.Visible = !store.S.Guard;
        ThreadPool.RegisterWaitForSingleObject(show, (_, _) => app.Dispatcher.BeginInvoke(() => Open()), null, -1, false);
        engine = new(store, cards); engine.Start(); Startup.Register(); if (store.S.Guard) Startup.Watch();
        if (!a.Contains("--login")) Open();
        app.Run(); return 0;
    }

    static void Render(string dir) {
        var app = new Application { ShutdownMode = ShutdownMode.OnExplicitShutdown }; System.IO.Directory.CreateDirectory(dir); var tmp = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "raqib-" + Guid.NewGuid()); var s = new Store(tmp);
        var d = DateTime.Today; var span = DateTime.Now - d; s.Add(new(d + span / 3, "Google Chrome", 68, false, Kind.Warn)); s.Add(new(d + span * .66, "إكس", 84, true, Kind.Warn)); s.Add(new(d + span * .95, "إكس", 91, true, Kind.Lock));
        for (int k = 1; k <= 9; k++) s.Add(new(d.AddDays(-k).AddHours(22.5), "إكس", 80, true, Kind.Warn));
        void Days(int n, bool slip = false) { var today = Journey.Today; s.S.Journey = new() { Cheered = 9 }; for (int k = 1; k <= n; k++) s.S.Journey.Days[today - k] = new() { Ok = 9000 }; s.S.Journey.Days[today] = new() { Ok = 600, Slip = slip }; }
        s.S.Welcomed = true; s.S.Motion = false; s.S.Recovery.Reasons = ["أبي أنام مرتاح البال", "أبي أكون قدوة لعيالي"]; s.S.Recovery.Waves = 8; Days(12);
        void Save(FrameworkElement e, string name, double w, double h) { e.Measure(new(w, h)); e.Arrange(new(0, 0, w, h)); e.UpdateLayout(); var b = new RenderTargetBitmap((int)(w * 1.5), (int)(h * 1.5), 144, 144, PixelFormats.Pbgra32); b.Render(e); var png = new PngBitmapEncoder(); png.Frames.Add(BitmapFrame.Create(b)); using var f = System.IO.File.Create(System.IO.Path.Combine(dir, name + ".png")); png.Save(f); }
        void Shot(string name, double h, Action<MainWindow>? to = null, bool dark = false) { var w = new MainWindow(s, dark); to?.Invoke(w); var c = (Grid)w.Content; w.Content = null; c.Background = w.Background; c.FlowDirection = FlowDirection.RightToLeft; Save(new Border { Child = c, FlowDirection = FlowDirection.LeftToRight }, name, 840, h); }
        Shot("today", 1000); Shot("journey", 1260, w => w.Go(1)); Shot("settings", 2000, w => w.Go(2)); Shot("today-dark", 1000, dark: true);
        s.S.Large = true; Shot("today-large", 1000); s.S.Large = false; s.S.Delay.Requests = [new() { What = What.Scan, To = "false", Waited = 5000 }, new() { What = What.Lock, To = "false", Waited = Delay.Wait }]; Shot("settings-wait", 700, w => w.Go(2)); s.S.Delay.Requests = [];
        foreach (var n in new[] { 0, 1, 90 }) { Days(n); Shot($"today-{n}", 700); } Days(12, true); Shot("today-slip", 900); Days(12);
        Shot("help", 760, w => w.ShowHelp()); Shot("party", 760, w => w.Party(s.Messages.Stages[4])); Shot("stop", 760, w => w.Ask(What.Scan)); s.S.Welcomed = false; Shot("welcome", 760, w => w.Arrive());
        Save(Cards.WarnCard(10, 8, true, s.Stake, () => { }, () => { }, []), "card-warn", 520, 330); Save(Cards.LockCard("إكس", "9:56 م", s.Verses[0], () => { }, () => { }), "card-lock", 620, 420);
        System.IO.Directory.Delete(tmp, true); app.Shutdown();
    }
}
