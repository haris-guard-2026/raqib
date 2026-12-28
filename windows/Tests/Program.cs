using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Text.Json;
using System.Windows.Threading;
using Raqib;

/// <summary>The rules against core/, the models on plain pictures, and the real cards and lock over a real app.</summary>
static class Program {
    static int failed; static void Check(bool ok, string what) { Console.WriteLine((ok ? "ok    " : "FAILED ") + what); if (!ok) failed++; }
    static JsonElement Json(string n) => JsonDocument.Parse(File.ReadAllText(Path.Combine(Store.Core, n))).RootElement;

    [STAThread] static int Main(string[] a) {
        if (a.Length == 0 || a[0] == "rules") Rules();
        if (a.Length == 0 || a[0] == "models") Models();
        if (a.Length == 0 || a[0] == "live") Live();
        Console.WriteLine(failed == 0 ? "all passed" : $"{failed} failed"); return failed;
    }
    static Rules Read(JsonElement j) { float F(string k, float d) => j.TryGetProperty(k, out var v) ? v.GetSingle() : d; int I(string k) => j.GetProperty(k).GetInt32(); return new(F("possible", 0), F("strong", 0), F("confirmed", 0), I("confirmWindowSec"), I("weakRepeats"), I("weakWindowMin"), I("possibleRepeats"), I("possibleWindowMin"), I("spacingSec"), F("gate", .35f), F("cover", .65f)); }
    static void Rules() {
        var j = Json("rules.json"); double N(string k) => j.GetProperty(k).GetDouble(); bool Same(string k, double v) => Math.Abs(N(k) - v) < 1e-6;
        Check(Read(j) == new Rules(), "shared numbers"); Check(Same("floor", Grades.Floor) && Same("bare", Grades.Bare) && Same("pair", Grades.Pair), "floors");
        Check(Same("warnSeconds", Locking.WarnSeconds) && Same("shortWarnSeconds", Locking.ShortWarnSeconds) && Same("graceSeconds", Locking.GraceSeconds) && Same("hitsToLock", Locking.HitsToLock) && Same("returnWindowSec", Locking.ReturnSeconds) && Same("lockMin", Locking.LockMinutes) && Same("delayHours", Delay.Wait / 3600) && Same("confirmHours", Delay.Confirm / 3600) && Same("dayMissMin", Journey.Allowed / 60) && Same("verseHits", VersePlan.Needed) && Same("verseWindowMin", VersePlan.Window / 60), "times");
        var v = Json("rule-vectors.json"); var r = Read(v.GetProperty("rules"));
        foreach (var c in v.GetProperty("cases").EnumerateArray()) {
            var t = new Tracker(); int w = 0, p = 0, e = 0, l = 0, x = 0;
            foreach (var h in c.GetProperty("hits").EnumerateArray()) { var k = h.TryGetProperty("k", out var kk) ? Enum.Parse<Kind>(kk.GetString()!, true) : Kind.Seen; var o = t.Add(h.GetProperty("t").GetDouble(), h.GetProperty("s").GetSingle(), h.TryGetProperty("x", out var xx) && xx.GetBoolean(), k, r); w += o.Weak; p += o.Possible; e += o.Episodes; l += o.Locks; x += o.Confirmed; }
            var q = c.GetProperty("expect"); int E(string k) => q.GetProperty(k).GetInt32(); Check((w, p, e, l, x) == (E("weak"), E("possible"), E("episodes"), E("locks"), E("confirmed")), c.GetProperty("name").GetString()!);
        }
        Reading? G(params (int, float)[] s) { var f = new float[18]; foreach (var (i, y) in s) f[i] = y; return Grades.Read(f, 0, new()); }
        Check(G((Grades.ChestExposed, .8f))!.Sensitive && G((Grades.Belly, .3f)) == null, "nudity"); Check(G((Grades.ChestCovered, .52f), (Grades.Belly, .55f))!.StrongNow && !G((Grades.Belly, .6f))!.StrongNow, "swimwear pair"); Check(G((Grades.Belly, .8f), (Grades.ChestExposed, .3f))!.Sensitive, "nudity behind a belly");
        var t0 = DateTime.Now; var (s1, w1) = Locking.Next("x", t0, new()); var (s2, w2) = Locking.Next("x", t0.AddSeconds(5), w1); Check(Locking.Next("x", t0.AddSeconds(2), w1) == (Step.Wait, w1), "the first seconds do not count"); var sh = Locking.Next("x", t0.AddSeconds(60), w1).Item2; Check(Locking.Next("x", t0.AddSeconds(62.5), sh).Item1 == Step.Wait && Locking.Next("x", t0.AddSeconds(65), sh).Item1 == Step.Lock, "nor in the short warning"); Check(s1 == Step.Warn && s2 == Step.Wait && Locking.Next("x", t0.AddSeconds(7), w2).Item1 == Step.Lock && Locking.Next("x", t0.AddSeconds(60), w1).Item1 == Step.WarnShort, "warn then lock");
        Check(!Locking.Lockable("explorer") && Locking.Lockable("chrome"), "Windows is never locked");
        var full = new Rectangle(0, 0, 1000, 600); Check(Locking.Fills(new(0, 0, 900, 600), full) && !Locking.Fills(new(0, 0, 200, 200), full) && !Locking.Fills(new(1000, 0, 1000, 600), full), "whose content a screen shows");
        var d = new Delay(); d.Tick("a", 100); d.Ask(What.Scan, "false"); d.Tick("a", 100 + 3600 * 23); Check(d.Take(What.Scan) == null, "23 hours"); d.Tick("b", 1800); Check(d.Take(What.Scan) == null, "a restart does not finish it"); d.Tick("b", 3601); d.Tick("b", 3601 + 7000); Check(d.Requests.Count == 1 && d.Requests[0].Ready, "24 running hours, then it asks"); d.Tick("b", 3601 + 7300); Check(d.Requests.Count == 0, "no answer in two hours drops it"); d.Ask(What.Lock, "false"); d.Tick("b", 90 * 3600); Check(d.Take(What.Lock)?.To == "false" && d.Requests.Count == 0, "a last yes takes it");
        var held = new Held(t0.AddMinutes(15), "a", 1900); Check(Locking.Left(held, t0.AddDays(1), "a", 1300) == 600 && Locking.Left(held, t0.AddDays(-1), "a", 1901) == null, "changing the clock does not move the lock"); Check(Locking.Left(held, t0.AddMinutes(5), "b", 5) == 600 && Locking.Left(held, t0.AddMinutes(16), "b", 5) == null && Locking.Left(held, t0.AddDays(-9), "b", 5) == 900, "after a restart the clock decides, for 15 minutes at most");
        foreach (var c in Json("journey-vectors.json").GetProperty("cases").EnumerateArray()) {
            var g = new Journey(); var name = c.GetProperty("name").GetString()!; var e = c.GetProperty("expect");
            foreach (var k in c.GetProperty("ticks").EnumerateArray()) if (k[0].ValueKind == JsonValueKind.String) g.Slip(k[1].GetDouble()); else g.Tick(k[0].GetDouble(), k[1].GetString()!, k[2].GetDouble(), Enum.Parse<Seen>(k[3].GetString()!, true));
            Check(g.Count(c.GetProperty("today").GetInt32()) == new Stats(e.GetProperty("streak").GetInt32(), e.GetProperty("best").GetInt32(), e.GetProperty("total").GetInt32()) && e.GetProperty("kinds").EnumerateObject().All(k => g.Kind(int.Parse(k.Name)) == Enum.Parse<DayKind>(k.Value.GetString()!, true)), name);
        }
        double At(int h, int m) => 200 * Journey.Whole + h * 3600 + m * 60; Nudge? Due(double at, int m, int n, int? h, params Nudge[] done) => Nudges.Due(at, m, n, h, x => done.Contains(x) ? 200 : null);
        Check(Due(At(7, 5), 7, 22, null) == Nudge.Morning && Due(At(7, 5), 7, 22, null, Nudge.Morning) == null && Due(At(8, 1), 7, 22, null) == null && Due(At(21, 46), 7, 22, 22) == Nudge.Hard && Due(At(22, 1), 7, 22, 22, Nudge.Hard) == Nudge.Night && Due(At(23, 50), -1, -1, 0) == Nudge.Hard, "reminders");
        Check(HardHour.Start([0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 5]) == 22 && HardHour.Start([0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 4]) == null && HardHour.Start([1, 1, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0]) == null, "the hard hour");
        var y = new VersePlan(); y.Hit(0, true); y.Hit(1, true); y.Hit(2, false); Check(!y.Due(2), "two are not enough"); y.Hit(3, true); Check(y.Due(3), "three are"); y.Shown(3); for (int i = 4; i < 8; i++) y.Hit(i, true); Check(!y.Due(8), "one verse in ten minutes");
        var tmp = Directory.CreateTempSubdirectory().FullName; var st = new Store(tmp); Check(st.Verses.Length == 40 && st.Messages.Steps.Length > 0 && st.Messages.Stages.Select(x => x.Day).SequenceEqual([0, 1, 3, 7, 14, 30, 60, 90]) && st.Messages.StageOf(13) == 3 && st.Messages.Privacy.Length > 3, "texts"); Check(st.Verses.All(x => x.Audio == "" || File.Exists(Reciter.File(x))), "every recitation is there"); st.Add(new(DateTime.Now, "a\"b", 80, true, Kind.Warn)); st.Change(What.Lock, "false"); Check(!st.S.Lock, "loosened at once without the guard"); st.S.Guard = true; st.Change(What.Lock, "true"); st.Change(What.Scan, "false"); Check(st.S.Lock && st.S.Scan && st.S.Delay.Requests.Count == 1, "the guard waits");
        var again = new Store(tmp); Check(again.Log.Count == 1 && again.S.Guard && again.S.Delay.Requests.Count == 1, "remembered"); st.LockApp("x"); Check(new Store(tmp).LockedUntil("x", DateTime.Now.AddDays(1)) != null, "a clock set forward does not open a lock"); st.Minute(Seen.Watch); st.Slip(); Check(new Store(tmp).Slipped, "a slip is remembered"); Directory.Delete(tmp, true);
    }
    static void Models() {
        using var m = new Detector(Store.Core); using var plain = new Bitmap(672, 420); using (var g = Graphics.FromImage(plain)) g.Clear(Color.SteelBlue);
        var first = m.First(plain); Console.WriteLine($"plain: suspicion {first.Suspicion:0.000}, marqo {m.Marqo(plain):0.000}, parts {m.Parts(plain, true).Max():0.000} / {m.Parts(plain, false).Max():0.000}");
        Check(m.Check(plain).Reading == null, "a plain picture is clean");
        using var face = new Bitmap(Path.Combine(AppContext.BaseDirectory, "portrait.png")); var w = m.First(face); float q = m.Marqo(face), small = m.Parts(face, false)[1], large = m.Parts(face, true)[1];
        Console.WriteLine($"portrait: suspicion {w.Suspicion:0.000}, marqo {q:0.000}, face {small:0.000} / {large:0.000}"); Check(small > .6f && large > .6f, "both NudeNet models find the face"); Check(m.Check(face).Reading == null, "a portrait is clean");
        var t = Stopwatch.StartNew(); var frames = Detector.Screens(); Check(frames.Count > 0, $"captured {frames.Count} screen(s)"); foreach (var (f, _) in frames) { var r = m.Check(f); Console.WriteLine($"screen {f.Width}x{f.Height}: suspicion {r.Suspicion:0.00}, {r.Reading}"); f.Dispose(); } Console.WriteLine($"one look: {t.ElapsedMilliseconds} ms");
    }
    static void Live() {
        var app = new System.Windows.Application { ShutdownMode = System.Windows.ShutdownMode.OnExplicitShutdown };
        app.Dispatcher.BeginInvoke(async () => { try { await LiveSteps(); } catch (Exception e) { Check(false, e.ToString()); } app.Shutdown(); }); app.Run();
    }
    static async Task LiveSteps() {
        const string App = "charmap"; Cards.InPictures = true; var tmp = Directory.CreateTempSubdirectory().FullName; var store = new Store(tmp); store.S.Scan = false; var cards = new Cards(); var engine = new Engine(store, cards);
        async Task<bool> Until(double s, Func<bool> ok) { var end = DateTime.Now.AddSeconds(s); while (DateTime.Now < end) { if (ok()) return true; await Task.Delay(100); } return false; }
        bool Running() => Process.GetProcessesByName(App).Length > 0;
        Process.Start(App + ".exe"); Check(await Until(10, Running), "the app is open"); await Task.Delay(1500); var f = Front.Now(); Console.WriteLine("in front: " + f); if (f.App != App) f = new(App, "Character Map", Process.GetProcessesByName(App)[0].Id, Process.GetProcessesByName(App)[0].MainWindowHandle);
        var hit = new Reading(.84f, true, true); var own = Front.Owner(System.Windows.Forms.Screen.PrimaryScreen!.Bounds); Console.WriteLine("fills the screen: " + own); engine.Found(hit, f); Check(cards.Warned == App && cards.Showing, "the warning is up"); store.S.Morning = 7; engine.Remind(Journey.Today * Journey.Whole + 7 * 3600 + 60); cards.ShowVerse(store.Verses[0], false); cards.StillLocked(DateTime.Now); Check(cards.PerScreen == 1 && cards.Warned == App, "a reminder, a verse and a lock notice wait for the warning"); await Task.Delay(700); Shot("warning"); Check(Running(), "the app is still open under it"); await Task.Delay(Locking.GraceSeconds * 1000);
        engine.Found(hit, f); engine.Found(hit, f); Check(store.LockedUntil(App) != null, "locked"); Check(cards.PerScreen == 1 && cards.Warned == null, "the lock card took the warning's place"); Check(store.LockedUntil(App, DateTime.Now.AddDays(1)) != null, "a clock set forward does not open it"); Check(await Until(8, () => !Running()), "the app was closed"); await Task.Delay(300); Shot("locked"); Check(store.Log.Select(e => e.Kind).SequenceEqual([Kind.Warn, Kind.Lock]), "the log says so");
        cards.Dismiss(); engine.Start(); Process.Start(App + ".exe"); Check(await Until(12, () => cards.Showing), "opening it again shows the time"); Check(await Until(12, () => !Running()), "and closes it"); Check(await Until(8, () => !cards.Showing), "the notice goes by itself"); cards.Dismiss();
        engine.Remind(Journey.Today * Journey.Whole + 7 * 3600 + 60); Check(cards.Showing && cards.PerScreen == 1 && store.S.Nudged["Morning"] == Journey.Today, "a reminder on an empty screen"); await Task.Delay(500); Shot("reminder"); Press("اعتمدها"); Check(!cards.Showing && store.S.PlanDay == Journey.Today, "the first press closes it"); engine.Remind(Journey.Today * Journey.Whole + 7 * 3600 + 120); Check(!cards.Showing, "once a day");
        for (int i = 0; i < 30; i++) { cards.Warn(App, 10, true, "", _ => { }, () => { }); cards.Locked("x", DateTime.Now, store.Verses[i], true); cards.Remind("x", "x", ("x", () => { })); } Check(cards.PerScreen == 1, "thirty quick rounds leave one card"); Press("تمام"); Check(!cards.Showing && cards.PerScreen == 0, "and the first press leaves none");
        bool? heard = null; Reciter.Play(store.Verses.First(v => v.Audio != ""), h => heard = h); await Until(25, () => heard != null); Console.WriteLine($"recited: {heard}"); Reciter.Stop(); Directory.Delete(tmp, true);
    }
    /// <summary>Presses a button on the card, as a click does.</summary>
    static void Press(string label) {
        System.Windows.Controls.Button? Find(System.Windows.DependencyObject o) { if (o is System.Windows.Controls.Button b && b.Content as string == label) return b; for (int i = 0; i < System.Windows.Media.VisualTreeHelper.GetChildrenCount(o); i++) if (Find(System.Windows.Media.VisualTreeHelper.GetChild(o, i)) is { } x) return x; return null; }
        foreach (System.Windows.Window w in System.Windows.Application.Current.Windows) { w.UpdateLayout(); if (Find(w) is { } b) { b.RaiseEvent(new System.Windows.RoutedEventArgs(System.Windows.Controls.Primitives.ButtonBase.ClickEvent)); return; } }
        Check(false, "no button " + label);
    }
    static void Shot(string name) { var r = System.Windows.Forms.Screen.PrimaryScreen!.Bounds; Directory.CreateDirectory("shots"); using var b = new Bitmap(r.Width, r.Height); using (var g = Graphics.FromImage(b)) g.CopyFromScreen(r.Location, Point.Empty, r.Size); b.Save($"shots/live-{name}.png"); }
}
