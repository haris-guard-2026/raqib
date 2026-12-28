using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Threading;
using Screen = System.Windows.Forms.Screen;

namespace Raqib;

/// <summary>
/// Raqib's cards over every screen: the countdown, the lock, the verse and the reminders.
/// One at a time, always: showing a card takes the last one away, and a reminder waits for an empty screen.
/// </summary>
class Cards {
    readonly List<Window> windows = []; readonly List<Ring> counts = []; DispatcherTimer? ticker;
    static readonly Look L = new(Palette.Night);
    public string? Warned { get; private set; }
    /// <summary>For the tests only, so their pictures show the cards.</summary>
    internal static bool InPictures;
    internal bool Showing => windows.Count > 0;

    /// <summary>How many cards are up on each screen; the tests check it is never more than one.</summary>
    internal double PerScreen => (double)Application.Current.Windows.OfType<Window>().Count(w => w.Topmost && w.IsVisible) / Screen.AllScreens.Length;

    /// <summary>A small card at the top, so the app stays usable and the scanner keeps seeing it.</summary>
    public void Warn(string app, int seconds, bool locks, string? stake, Action<bool> close, Action expired) {
        void Leave(bool help) { Dismiss(); close(help); }
        Show(() => WarnCard(seconds, seconds, locks, stake, () => Leave(false), () => Leave(true), counts), true); Warned = app; var left = seconds;
        ticker = Every(1, () => { left--; foreach (var c in counts) c.Rest = left; if (left <= 0) { Dismiss(); expired(); } });
    }
    public void Locked(string name, DateTime until, Verse? v, bool sound) { Show(() => LockCard(name, Look.Clock(until), v, () => { Dismiss(); Program.Help(); }, Dismiss)); Finish(v, sound, 10); }
    public void ShowVerse(Verse v, bool sound) { if (Warned != null) return; Show(() => Card($"سورة {v.Ref}", null, v, true, null, null, ("تمام", Dismiss))); Finish(v, sound, 30); }
    public void StillLocked(DateTime until) { if (Showing) return; Show(() => Card("التطبيق مقفول", $"ينفتح {Look.Clock(until)}", null, false, null, null, ("تمام", Dismiss))); CloseAfter(5); }
    /// <summary>A small card for the reminders. False when something else is on the screen; it is asked again later.</summary>
    public bool Remind(string title, string text, (string, Action) yes, (string, Action)? no = null) {
        if (Showing) return false; (string, Action) Then((string, Action) k) => (k.Item1, () => { Dismiss(); k.Item2(); });
        Show(() => Card(title, text, null, false, null, null, Then(yes), no is { } n ? Then(n) : null), true); CloseAfter(45); return true;
    }
    public void Dismiss() { ticker?.Stop(); ticker = null; Warned = null; counts.Clear(); Reciter.Stop(); foreach (var w in windows.ToArray()) w.Close(); windows.Clear(); }
    /// <summary>Recites once the app has had a moment to go away, and keeps the card up until the end.</summary>
    void Finish(Verse? v, bool sound, double silent) {
        if (v == null || !sound || v.Audio == "") { CloseAfter(v == null ? silent : 30); return; }
        var mine = windows.FirstOrDefault(); DispatcherTimer t = null!; bool Still() => mine != null && windows.FirstOrDefault() == mine;
        t = Every(1, () => { t.Stop(); if (Still()) Reciter.Play(v, heard => { if (Still()) CloseAfter(heard ? 3 : 30); }); }); CloseAfter(180);
    }

    static DispatcherTimer Every(double s, Action run) { var t = new DispatcherTimer { Interval = TimeSpan.FromSeconds(s) }; t.Tick += (_, _) => run(); t.Start(); return t; }
    void CloseAfter(double s) { var mine = windows.FirstOrDefault(); DispatcherTimer t = null!; t = Every(s, () => { t.Stop(); if (mine != null && windows.FirstOrDefault() == mine) Dismiss(); }); }

    internal static FrameworkElement WarnCard(int of, int rest, bool locks, string? stake, Action close, Action help, List<Ring> counts) {
        var n = new Ring(of, rest); counts.Add(n); return Card("غُض بصرك", locks ? "إذا تكرر، ينقفل التطبيق ربع ساعة." : null, null, false, n, stake, ("أغلق التطبيق", close), ("تنفّس معي", help));
    }
    internal static FrameworkElement LockCard(string name, string until, Verse? v, Action help, Action ok) => Card("وقفناها هنا", $"انقفل {name}، وينفتح {until}", v, false, null, "ستريكك ما انكسر. القفل يبعدك عن المحتوى، وما يحكم عليك.", ("دقيقة تنفّس", help), ("تمام", ok));
    /// <summary>The one look of every card.</summary>
    static FrameworkElement Card(string title, string? text, Verse? v, bool named, UIElement? big, string? stake, (string, Action) first, (string, Action)? second = null) {
        var h = Look.Mid(L.Head(title, 23)); h.Foreground = Brushes.White; TextBlock? verse = v == null ? null : Look.Mid(L.Text($"﴿{v.Text}﴾", v.Text.Length > 200 ? 20 : 25, Brushes.White)); if (verse != null) verse.LineHeight = verse.FontSize * 1.9;
        Button Key((string, Action) k, bool fill) { var b = L.Act(k.Item1, k.Item2, fill: fill ? L.P.Saffron : Palette.B(0xFFFFFF, .02), ink: fill ? Palette.B(0x061A22) : Brushes.White); if (!fill) b.BorderBrush = Palette.B(0xFFFFFF, .3); b.Padding = new(16, 10, 16, 10); return b; }
        var one = Key(first, true); FrameworkElement keys; if (second is { } s) keys = Look.Row(10, one, Key(s, false)); else { one.MinWidth = 150; keys = Look.Mid(one); }
        return new Border { Background = Palette.B(0x0C2A36), CornerRadius = new(26), Padding = new(24), FlowDirection = FlowDirection.RightToLeft, VerticalAlignment = VerticalAlignment.Center,
            Child = Look.Column(13, h, big, text == null ? null : Look.Mid(L.Text(text, 16, Palette.B(0xC5D6DC))), verse, v == null || named ? null : Look.Mid(L.Text(v.Ref, 14, L.P.Muted)),
                stake == null ? null : new Border { Background = Palette.B(0xFFFFFF, .08), CornerRadius = new(14), Padding = new(16, 10, 16, 10), Child = Look.Mid(L.Text(stake, 15, Brushes.White)) }, keys) };
    }

    [DllImport("user32.dll")] static extern bool SetWindowPos(nint h, nint after, int x, int y, int w, int ht, uint flags);
    [DllImport("user32.dll")] static extern int GetWindowLong(nint h, int i);
    [DllImport("user32.dll")] static extern int SetWindowLong(nint h, int i, int v);
    [DllImport("user32.dll")] static extern bool SetWindowDisplayAffinity(nint h, uint how);

    void Show(Func<FrameworkElement> card, bool compact = false) {
        Dismiss();
        foreach (var s in Screen.AllScreens) {
            var c = card(); if (!compact) c.MaxWidth = 620;
            var w = new Window { WindowStyle = WindowStyle.None, AllowsTransparency = true, Background = compact ? Brushes.Transparent : Palette.B(0x061A22, .97), Topmost = true, ShowInTaskbar = false, ShowActivated = false, ResizeMode = ResizeMode.NoResize, WindowStartupLocation = WindowStartupLocation.Manual, Content = c, Title = "رقيب" };
            var h = new WindowInteropHelper(w).EnsureHandle();
            // Never takes the keyboard, so the app in front stays the one being watched, and is left out of Raqib's own frames.
            SetWindowLong(h, -20, GetWindowLong(h, -20) | 0x08000000 | 0x80); if (!InPictures) SetWindowDisplayAffinity(h, 0x11);
            var a = compact ? s.WorkingArea : s.Bounds; w.Show();
            var k = PresentationSource.FromVisual(w)?.CompositionTarget?.TransformToDevice.M11 ?? 1;
            int width = compact ? Math.Min((int)(520 * k), a.Width - 40) : a.Width, height = a.Height; if (compact) { c.Measure(new(width / k, double.PositiveInfinity)); height = Math.Min((int)Math.Ceiling(c.DesiredSize.Height * k), a.Height - 40); }
            SetWindowPos(h, -1, a.Left + (a.Width - width) / 2, a.Top + (compact ? 12 : 0), width, height, 0x10); windows.Add(w);
        }
    }
}

/// <summary>Plays the recitation of a verse from the app's own files. The volume is never touched, and nothing plays during a call.</summary>
static class Reciter {
    static MediaPlayer? player;
    public static string File(Verse v) => Path.Combine(Store.Core, "ayat", v.Audio + ".mp3");
    /// <summary>Tells once, with true when it was heard to its end and false when it stays silent.</summary>
    public static void Play(Verse v, Action<bool> end) {
        Stop(); if (v.Audio == "" || !System.IO.File.Exists(File(v)) || InCall) { end(false); return; }
        var p = player = new MediaPlayer(); void Done(bool heard) { if (player != p) return; Stop(); end(heard); }
        p.MediaEnded += (_, _) => Done(true); p.MediaFailed += (_, _) => Done(false); p.Open(new Uri(File(v))); p.Play();
    }
    public static void Stop() { player?.Close(); player = null; }
    /// <summary>Windows keeps, for each app, when it last stopped using the microphone; zero while it is in use.</summary>
    static bool InCall {
        get {
            static bool Used(Microsoft.Win32.RegistryKey? k) { if (k == null) return false; if (k.GetValue("LastUsedTimeStart") is long s && s > 0 && k.GetValue("LastUsedTimeStop") is long e && e == 0) return true; foreach (var n in k.GetSubKeyNames()) { using var sub = k.OpenSubKey(n); if (Used(sub)) return true; } return false; }
            try { using var k = Microsoft.Win32.Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\CapabilityAccessManager\ConsentStore\microphone"); return Used(k); } catch { return false; }
        }
    }
}
