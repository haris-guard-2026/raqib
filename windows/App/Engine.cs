using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Threading;

namespace Raqib;

/// <summary>The app in front: the name of its program, its shown name and its process.</summary>
record Front(string? App, string Name, int Pid, nint Window) {
    [DllImport("user32.dll")] static extern nint GetForegroundWindow();
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(nint h, out int pid);
    delegate bool Each(nint h, nint p);
    [DllImport("user32.dll")] static extern bool EnumChildWindows(nint h, Each f, nint p);
    [DllImport("user32.dll")] static extern bool ShowWindow(nint h, int how);

    [DllImport("user32.dll")] static extern bool EnumWindows(Each f, nint p);
    [DllImport("user32.dll")] static extern bool IsWindowVisible(nint h);
    [DllImport("user32.dll")] static extern bool IsIconic(nint h);
    [DllImport("dwmapi.dll")] static extern int DwmGetWindowAttribute(nint h, int what, out int value, int size);
    [DllImport("dwmapi.dll")] static extern int DwmGetWindowAttribute(nint h, int what, out Box value, int size);
    [StructLayout(LayoutKind.Sequential)] struct Box { public int L, T, R, B; }

    static Front? last; static int lastPid;
    /// <summary>Asked for twice a second, so the answer is kept while the same window stays in front.</summary>
    public static Front Now() {
        var h = GetForegroundWindow(); GetWindowThreadProcessId(h, out var pid); if (last is { App: not null } && last.Window == h && lastPid == pid) return last;
        lastPid = pid; return last = Resolve(h, pid);
    }
    /// <summary>
    /// Whose content this screen shows: the first lockable window, front first, that fills enough of it. The app in
    /// front may be on another screen, or be one that is never locked with the content behind it.
    /// </summary>
    public static Front? Owner(System.Drawing.Rectangle screen) {
        Front? found = null;
        EnumWindows((h, _) => {
            if (!IsWindowVisible(h) || IsIconic(h) || DwmGetWindowAttribute(h, 14, out int hidden, 4) == 0 && hidden != 0 || DwmGetWindowAttribute(h, 9, out Box b, 16) != 0) return true;
            if (!Locking.Fills(System.Drawing.Rectangle.FromLTRB(b.L, b.T, b.R, b.B), screen)) return true;
            GetWindowThreadProcessId(h, out var pid); var f = Resolve(h, pid); if (!Locking.Lockable(f.App)) return true;
            found = f; return false;
        }, 0);
        return found;
    }
    static Front Resolve(nint h, int pid) {
        var f = Of(pid, h);
        // Store apps are drawn inside a shared frame; the app itself is a child window of another process.
        if (f.App == "ApplicationFrameHost") EnumChildWindows(h, (c, _) => { GetWindowThreadProcessId(c, out var p); if (p == pid) return true; f = Of(p, h); return false; }, 0);
        return f;
    }
    static Front Of(int pid, nint h) {
        try {
            using var p = Process.GetProcessById(pid); var name = p.ProcessName;
            try { if (p.MainModule?.FileVersionInfo.FileDescription is { Length: > 1 } d) name = d.Trim(); } catch { /* another user's process */ }
            return new(p.ProcessName, name, pid, h);
        } catch { return new(null, "تطبيق غير معروف", pid, h); }
    }
    public void Hide() => ShowWindow(Window, 6);
    /// <summary>Asks every window of the app to close, then ends what is left five seconds later, so it can save its work.</summary>
    public async Task Quit() {
        if (!Locking.Lockable(App)) return;
        foreach (var p in Process.GetProcessesByName(App)) try { p.CloseMainWindow(); } catch { }
        await Task.Delay(5000);
        foreach (var p in Process.GetProcessesByName(App)) try { p.Kill(true); } catch { }
    }
}

/// <summary>Looks at the screen every few seconds, on this PC. A frame is dropped as soon as it is checked.</summary>
sealed class Engine(Store store, Cards cards) {
    readonly Tracker tracker = new(); readonly VersePlan verses = new(); readonly Dictionary<string, DateTime> silent = [];
    readonly Rules rules = new(); readonly Stopwatch clock = Stopwatch.StartNew();
    Detector? detector; Warning warn = new(); double nextScan, nextTick; double seconds => clock.Elapsed.TotalSeconds; bool busy, away; string? last; int failures;
    readonly DispatcherTimer timer = new() { Interval = TimeSpan.FromMilliseconds(500) };
    public string? Error { get; private set; }

    public void Start() {
        Microsoft.Win32.SystemEvents.SessionSwitch += (_, e) => away = e.Reason is Microsoft.Win32.SessionSwitchReason.SessionLock or Microsoft.Win32.SessionSwitchReason.ConsoleDisconnect;
        timer.Tick += async (_, _) => { try { await Step(); } catch (Exception e) { Error = e.Message; } }; timer.Start();
    }
    async Task Step() {
        if (seconds >= nextTick) { nextTick = seconds + 60; store.Minute(away ? Seen.Idle : store.S.Scan && failures < 3 ? Seen.Watch : Seen.Blind); if (store.S.Guard) Startup.Watch(); if (!away) Remind(); }
        if (away) return;
        var f = Front.Now();
        if (store.LockedUntil(f.App) is { } until) { _ = f.Quit(); cards.StillLocked(until); return; }
        if (f.App != last) { last = f.App; if (Scan.IsFast(f.App)) nextScan = Math.Min(nextScan, seconds + 1.5); }
        if (!store.S.Scan || busy || seconds < nextScan) return;
        busy = true; nextScan = seconds + Scan.Gap(f.App);
        try {
            var found = await Task.Run(() => {
                detector ??= new(Store.Core); (Reading Reading, System.Drawing.Rectangle Screen)? worst = null;
                foreach (var (b, at) in Detector.Screens()) using (b) { var r = detector.Check(b).Reading; if (r != null && (worst is not { } w || (r.StrongNow, r.Score).CompareTo((w.Reading.StrongNow, w.Reading.Score)) > 0)) worst = (r, at); }
                return worst;
            });
            store.LastScan = DateTime.Now; Error = null; failures = 0; if (found is { } x) Found(x.Reading, Front.Owner(x.Screen) ?? f);
        } catch (Exception e) { Error = e.Message; failures++; nextScan = seconds + 30; }
        finally { busy = false; }
        if (warn.Active(DateTime.Now)) nextScan = Math.Min(nextScan, seconds + 2);
    }

    /// <summary>At most one reminder, and only on an empty screen; it is asked again the next minute.</summary>
    internal void Remind(double? at = null) {
        var local = at ?? Journey.Local(); var day = Journey.DayOf(local); var s = store.S; int? Done(string n) => s.Nudged.TryGetValue(n, out var d) ? d : null;
        if (s.Delay.Requests.FirstOrDefault(q => q.Ready) is { } q) {
            if (Done("Ready") != day && cards.Remind("خلصت الـ24 ساعة", "طلبك جاهز. تبي تكمّله أو يبقى رقيب شغّال؟ إذا ما رديت خلال ساعتين ينلغي.", ("خلّه شغّال", () => store.Cancel(q.What)), ("افتح رقيب", () => Program.Go(2)))) { s.Nudged["Ready"] = day; store.Save(); }
            return;
        }
        if (Nudges.Due(local, s.Morning, s.Night, s.Hard ? store.Hard : null, n => Done($"{n}")) is not { } due) return;
        var shown = due switch {
            Nudge.Morning => cards.Remind("خطة اليوم", $"إذا جتني الرغبة، {store.Plan}.", ("اعتمدها", () => { s.PlanDay = Journey.Today; store.Save(); }), ("غيّرها", () => Program.Go(0))),
            Nudge.Night => cards.Remind("كيف كان يومك؟", Words.Streak(store.Stats.Streak), ("الحمد لله، ثبتّ", () => { }), ("تعثرت", () => Program.Go(1))),
            _ => cards.Remind("وقتك الصعب قرّب", $"استعن بالله. خطتك: {store.Plan}.", ("تم", () => { }), ("ساعدني الآن", Program.Help)),
        };
        if (shown) { s.Nudged[$"{due}"] = day; store.Save(); }
    }

    internal void Found(Reading r, Front f) {
        var now = DateTime.Now; var app = f.App;
        void Log(Kind k) => store.Add(new(now, f.Name, (int)(r.Score * 100), r.Sensitive, k));
        void Seen() { if (silent.TryGetValue(f.Name, out var t) && (now - t).TotalSeconds < 60) return; silent[f.Name] = now; Log(Kind.Seen); }
        // During a countdown any possible-or-stronger repeat counts.
        if (!(warn.Active(now) && warn.App == app && (r.Score >= rules.Possible || r.StrongNow))) {
            var o = tracker.Add(seconds, r.Score, r.Sensitive, Kind.Seen, rules, r.StrongNow);
            if (!o.Strong && o.Confirmed == 0) { Seen(); return; }
        }
        if (app == null || !Locking.Lockable(app)) { Seen(); return; }
        if (warn.Active(now) && cards.Warned != warn.App) warn = warn.Ended(now);
        (var step, warn) = Locking.Next(app, now, warn); verses.Hit(seconds, r.Sensitive);
        switch (step) {
            case Raqib.Step.Lock:
                Log(Kind.Lock); tracker.Add(seconds, 0, false, Kind.Lock, rules);
                if (store.S.Lock) { var until = store.LockApp(app); _ = f.Quit(); cards.Locked(f.Name, until, Due(), store.S.Sound); }
                else { cards.Dismiss(); f.Hide(); if (Due() is { } v) cards.ShowVerse(v, store.S.Sound); }
                break;
            case Raqib.Step.Warn or Raqib.Step.WarnShort:
                Log(Kind.Warn);
                void Over() { warn = warn.Ended(DateTime.Now); if (Due() is { } v) { f.Hide(); cards.ShowVerse(v, store.S.Sound); } }
                cards.Warn(app, step == Raqib.Step.Warn ? Locking.WarnSeconds : Locking.ShortWarnSeconds, store.S.Lock, store.Stake, help => { _ = f.Quit(); if (help) { warn = warn.Ended(DateTime.Now); Program.Help(); } else Over(); }, Over);
                nextScan = Math.Min(nextScan, seconds + 2); break;
        }
    }
    Verse? Due() { if (!verses.Due(seconds) || store.NextVerse() is not { } v) return null; verses.Shown(seconds); return v; }
}
