namespace Raqib;

enum Kind { Seen, Warn, Lock }

/// <summary>One line of the log: when, in which app and how sure. Never a picture or a window title.</summary>
record Entry(DateTime At, string App, int Percent, bool Sensitive, Kind Kind);

/// <summary>The numbers are core/rules.json, the same in every version of Raqib.</summary>
record Rules(float Possible = .65f, float Strong = .75f, float Confirmed = .92f, int ConfirmWindowSec = 60, int WeakRepeats = 4, int WeakWindowMin = 10,
    int PossibleRepeats = 3, int PossibleWindowMin = 20, int SpacingSec = 75, float Gate = .35f, float Cover = .65f);

/// <summary>One frame's reading: the deciding score, whether it is exposed nudity, and whether it is strong at once.</summary>
record Reading(float Score, bool Sensitive, bool StrongNow);

/// <summary>
/// Graded detection. Weak and possible detections are only logged; strong and confirmed ones warn.
/// Repeats count across all apps.
/// </summary>
static class Grades {
    /// <summary>Below this the second layer found nothing worth recording.</summary>
    public const float Floor = .40f;
    /// <summary>Exposed parts from here make the frame sensitive, even when a belly or clothing scored higher.</summary>
    public const float Bare = .25f;
    /// <summary>Two of the swimwear parts from here in one frame warn at once.</summary>
    public const float Pair = .50f;
    /// <summary>Everything from the first warning to the end of a return window is one strong episode.</summary>
    public const double EpisodeJoin = 130;
    /// <summary>NudeNet's 18 classes.</summary>
    public const int GroinCovered = 0, SeatExposed = 2, ChestExposed = 3, FGenitalia = 4, Anus = 6, Belly = 13, MGenitalia = 14, ChestCovered = 16, SeatCovered = 17;

    public static Reading? Read(float[] p, float firstExplicit, Rules r) {
        var exposed = new[] { p[FGenitalia], p[MGenitalia], p[Anus], p[ChestExposed], p[SeatExposed] }.Max();
        var score = exposed; var strongNow = false;
        if (firstExplicit >= .50f) score = Math.Max(score, p[GroinCovered]);
        var covers = new[] { p[ChestCovered], p[SeatCovered], p[GroinCovered], p[Belly] };
        if (covers.Max() >= r.Cover || covers.Count(c => c >= Pair) >= 2) strongNow = true;
        score = Math.Max(score, covers.Max());
        if (score < Floor) return null;
        var sensitive = exposed >= score || exposed >= Bare;
        // A higher covered score still warns, but only exposed parts can confirm.
        if (sensitive && exposed < r.Confirmed && score >= r.Confirmed) { if (score >= r.Strong) strongNow = true; score = Math.Max(exposed, r.Confirmed - .01f); }
        return new(score, sensitive, strongNow);
    }
}

record struct Tally(int Weak, int Possible, int Episodes, int Locks, int Confirmed, bool Strong);

/// <summary>The running count of repeats. Times are in seconds.</summary>
class Tracker {
    List<double> weak = [], possible = [], sensitive = []; double episodeEnd = double.NegativeInfinity;
    public Tally Add(double at, float score, bool isSensitive, Kind kind, Rules r, bool strongNow = false) {
        var o = new Tally();
        void Strong() { if (at > episodeEnd) o.Episodes++; episodeEnd = Math.Max(episodeEnd, at + Grades.EpisodeJoin); o.Strong = true; }
        void Possible() {
            o.Possible++;
            if (possible.Count > 0 && at - possible[^1] < r.SpacingSec) return;
            possible = [.. possible.Where(t => at - t <= r.PossibleWindowMin * 60), at];
            if (possible.Count >= r.PossibleRepeats) { possible = []; Strong(); }
        }
        if (isSensitive && score >= r.Confirmed) {
            sensitive = [.. sensitive.Where(t => at - t <= r.ConfirmWindowSec), at];
            if (sensitive.Count >= 2) { o.Confirmed++; sensitive = []; }
        }
        if (kind == Kind.Lock) { o.Locks++; Strong(); }
        else if (kind == Kind.Warn || strongNow || score >= r.Strong) Strong();
        else if (score >= r.Possible) Possible();
        else {
            o.Weak++;
            if (weak.Count == 0 || at - weak[^1] >= r.SpacingSec) {
                weak = [.. weak.Where(t => at - t <= r.WeakWindowMin * 60), at];
                if (weak.Count >= r.WeakRepeats) { weak = []; Possible(); }
            }
        }
        return o;
    }
}

enum Step { Warn, WarnShort, Lock, Wait }
/// <summary>The countdown in progress or just ended.</summary>
record Warning(string? App = null, DateTime EndsAt = default, int Hits = 0, int Needed = Locking.HitsToLock, DateTime CountsFrom = default) {
    public bool Active(DateTime now) => App != null && now < EndsAt;
    public Warning Ended(DateTime now) => Active(now) ? this with { EndsAt = now } : this;
}

/// <summary>Warn first, then lock. One false hit never locks: the content must come back during the countdown.</summary>
static class Locking {
    public const int WarnSeconds = 10, ShortWarnSeconds = 8, GraceSeconds = 4, HitsToLock = 2, LockMinutes = 15, ReturnSeconds = 120;
    /// <summary>Windows itself, which is never closed or locked.</summary>
    static readonly HashSet<string> Never = new(StringComparer.OrdinalIgnoreCase) { "Raqib", "explorer", "ApplicationFrameHost", "ShellExperienceHost", "StartMenuExperienceHost", "SearchHost", "SearchApp",
        "LockApp", "LogonUI", "winlogon", "dwm", "csrss", "Taskmgr", "SystemSettings", "TextInputHost", "ShellHost", "Idle", "System" };
    public static bool Lockable(string? app) => !string.IsNullOrEmpty(app) && !Never.Contains(app);

    /// <summary>Whether a window fills enough of a screen to be the owner of what is on it.</summary>
    public static bool Fills(System.Drawing.Rectangle window, System.Drawing.Rectangle screen) { var x = System.Drawing.Rectangle.Intersect(window, screen); return (double)x.Width * x.Height >= .2 * screen.Width * screen.Height; }

    public static (Step, Warning) Next(string app, DateTime now, Warning w) {
        if (w.App == app && w.Active(now)) return now < w.CountsFrom ? (Step.Wait, w) : w.Hits + 1 >= w.Needed ? (Step.Lock, new()) : (Step.Wait, w with { Hits = w.Hits + 1 });
        if (w.App == app && (now - w.EndsAt).TotalSeconds <= ReturnSeconds) return (Step.WarnShort, new(app, now.AddSeconds(ShortWarnSeconds), 0, 1, now.AddSeconds(GraceSeconds)));
        return (Step.Warn, new(app, now.AddSeconds(WarnSeconds), CountsFrom: now.AddSeconds(GraceSeconds)));
    }
    /// <summary>The seconds left of a stored lock, or null once it has passed. Within one run of the PC only the running time counts, so changing the clock does not move it.</summary>
    public static double? Left(Held h, DateTime now, string boot, double running) { var left = h.Boot == boot ? h.Ends - running : (h.Until - now).TotalSeconds; return left <= 0 ? null : Math.Min(left, LockMinutes * 60); }
}
/// <summary>A lock as it is stored: when it ends by the clock, and by the time the PC has been on.</summary>
record Held(DateTime Until, string Boot, double Ends);

/// <summary>A verse after three sensitive detections in ten minutes, and at most one in ten minutes.</summary>
class VersePlan {
    public const int Needed = 3; public const double Window = 600;
    List<double> hits = []; double last = double.NegativeInfinity;
    public void Hit(double at, bool sensitive) { hits = [.. hits.Where(t => at - t is >= 0 and <= Window)]; if (sensitive) hits.Add(at); }
    public bool Due(double at) => hits.Count(t => at - t is >= 0 and <= Window) >= Needed && at - last is not (>= 0 and < Window);
    public void Shown(double at) { last = at; hits = []; }
}

enum What { Lock, Scan, Guard, Quit }
class Request { public What What { get; set; } public string To { get; set; } = ""; public double Waited { get; set; } public double Left => Math.Max(0, Delay.Wait - Waited); public bool Ready => Waited >= Delay.Wait; }

/// <summary>
/// The wait before anything is loosened: 24 hours of the PC being on, then one last yes. Without that yes
/// within two hours it is dropped. Counted from the running time, so changing the clock does not shorten it.
/// </summary>
class Delay {
    public const double Wait = 24 * 3600, Confirm = 2 * 3600;
    public List<Request> Requests { get; set; } = [];
    public double At { get; set; } public string Boot { get; set; } = "";
    public void Ask(What what, string to) { if (Requests.Any(q => q.What == what && q.To == to)) return; Cancel(what); Requests.Add(new() { What = what, To = to }); }
    public void Cancel(What what) => Requests.RemoveAll(q => q.What == what);
    /// <summary>Takes the last yes: the request, if its wait is over.</summary>
    public Request? Take(What what) { var q = Requests.FirstOrDefault(q => q.What == what && q.Ready); if (q != null) Cancel(what); return q; }
    /// <summary>Adds the time that passed, and drops what was left without an answer.</summary>
    public void Tick(string boot, double uptime) {
        var passed = boot == Boot ? Math.Max(0, uptime - At) : Boot == "" ? 0 : uptime; At = uptime; Boot = boot;
        foreach (var q in Requests) q.Waited = q.Ready ? q.Waited + passed : Math.Min(Wait, q.Waited + passed);
        Requests.RemoveAll(q => q.Waited >= Wait + Confirm);
    }
}

enum Seen { Watch, Blind, Idle }
enum DayKind { Kept, Partial, Slip, Off }
class Day { public double Ok { get; set; } public double Miss { get; set; } public bool Slip { get; set; } }
record Stats(int Streak, int Best, int Total);

/// <summary>
/// Which days count. A day counts when it is over, Raqib was watching in it, and the PC was not used for more
/// than fifteen minutes without it. Only a slip starts the streak over. The same rules in every version.
/// </summary>
class Journey {
    public const double Allowed = 15 * 60, Whole = 86400;
    public Dictionary<int, Day> Days { get; set; } = []; public string Boot { get; set; } = ""; public double At { get; set; } public double Wall { get; set; }
    /// <summary>The highest stage celebrated in this streak.</summary>
    public int Cheered { get; set; }
    public static int DayOf(double local) => (int)Math.Floor(local / Whole);
    public static double Local(DateTime? now = null) => ((now ?? DateTime.Now) - new DateTime(1970, 1, 1)).TotalSeconds;
    public static int Today => DayOf(Local());
    Day On(int d) => Days.TryGetValue(d, out var x) ? x : Days[d] = new();

    /// <summary>Called every minute; local is the clock on the wall in seconds, uptime the time awake since the start, open the part of it since signing in.</summary>
    public void Tick(double local, string boot, double uptime, Seen s, double? open = null) {
        var today = DayOf(local); On(today);
        if (Boot != "") {
            var same = boot == Boot; var passed = same ? Math.Max(0, uptime - At) : Math.Min(uptime, open ?? uptime);
            if (same && passed <= 300) { if (s == Seen.Watch) On(today).Ok += passed; else if (s == Seen.Blind) On(today).Miss += passed; }
            else if (same || passed > 600) {
                // In use without Raqib: spread over the days it may have been in.
                var from = same ? Wall : Math.Max(Wall, local - passed);
                if (from >= local || local - from >= 400 * Whole) On(today).Miss += passed;
                else for (var d = DayOf(from); d <= today; d++) { var part = Math.Min(local, (d + 1) * Whole) - Math.Max(from, d * Whole); if (part > 0) On(d).Miss += passed * part / (local - from); }
            }
        }
        Boot = boot; At = uptime; Wall = local;
    }
    /// <summary>Marks today as a slip, or takes the mark back.</summary>
    public void Slip(double local) { var d = On(DayOf(local)); d.Slip = !d.Slip; }
    public DayKind Kind(int d) => !Days.TryGetValue(d, out var x) ? DayKind.Off : x.Slip ? DayKind.Slip : x.Ok > 0 && x.Miss <= Allowed ? DayKind.Kept : x.Ok + x.Miss > 0 ? DayKind.Partial : DayKind.Off;
    /// <summary>The days up to yesterday; a slip today already starts over.</summary>
    public Stats Count(int today) {
        int run = 0, best = 0, total = 0;
        foreach (var d in Days.Keys.Where(d => d < today).Order()) switch (Kind(d)) { case DayKind.Kept: run++; total++; best = Math.Max(best, run); break; case DayKind.Slip: run = 0; break; }
        return new(Kind(today) == DayKind.Slip ? 0 : run, best, total);
    }
}

/// <summary>The hours most detections fall in, over the last thirty days.</summary>
static class HardHour {
    /// <summary>Twelve counts, two hours each, from midnight.</summary>
    public static int[] Bars(IEnumerable<Entry> log, DateTime now) { var b = new int[12]; foreach (var e in log) if (e.Kind != Raqib.Kind.Seen && (now - e.At).TotalDays < 30) b[e.At.Hour / 2]++; return b; }
    /// <summary>The hour the hard time starts, once there is enough to tell.</summary>
    public static int? Start(int[] bars) { int all = bars.Sum(), top = bars.Max(); return all < 5 || top < .3 * all ? null : Array.IndexOf(bars, top) * 2; }
}

/// <summary>The three reminders of a day. Each shows once, within an hour of its time, and only when nothing else is on the screen.</summary>
enum Nudge { Morning, Night, Hard }
static class Nudges {
    public static Nudge? Due(double local, int morning, int night, int? hard, Func<Nudge, int?> done) {
        var day = Journey.DayOf(local); var minute = (int)((local - day * Journey.Whole) / 60); bool Open(Nudge n, int at) => done(n) != day && minute >= at && minute < at + 60;
        return hard is { } h && Open(Nudge.Hard, (h * 60 + 1425) % 1440) ? Nudge.Hard : morning >= 0 && Open(Nudge.Morning, morning * 60) ? Nudge.Morning : night >= 0 && Open(Nudge.Night, night * 60) ? Nudge.Night : null;
    }
}

/// <summary>Help for the moment itself: the reasons, and the urges that passed.</summary>
class Recovery {
    public List<string> Reasons { get; set; } = [];
    public int Waves { get; set; }
    public Dictionary<string, int> Causes { get; set; } = [];
    public void Add(string text) { var t = string.Join(' ', text.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries)); t = t[..Math.Min(80, t.Length)]; if (t.Length > 1 && !Reasons.Contains(t) && Reasons.Count < 5) Reasons.Add(t); }
}

/// <summary>Counted words the way they are said.</summary>
static class Words {
    public static string Left(int n) => n == 1 ? "يوم واحد" : n == 2 ? "يومين" : n <= 10 ? $"{n} أيام" : $"{n} يوم";
    public static string Unit(int n) => n == 0 ? "يبدأ من اليوم" : n == 1 ? "يوم ثبات" : n == 2 ? "يومين ثبات" : n <= 10 ? "أيام ثبات" : "يوم ثبات";
    public static string Streak(int n) => n == 0 ? "يومك الأول." : $"ستريكك: {(n == 1 ? "يوم" : Left(n))}.";
    public static string Hour(int h) => $"{(h % 12 == 0 ? 12 : h % 12)}:00 {(h % 24 < 12 ? "ص" : "م")}";
    public static string Hits(int n) => n == 0 ? "ما فيه رصد اليوم" : n == 1 ? "رصد واحد اليوم" : n == 2 ? "رصدين اليوم" : n <= 10 ? $"{n} رصودات اليوم" : $"{n} رصد اليوم";
}

/// <summary>How often the screen is checked, and which parts of it.</summary>
static class Scan {
    static readonly HashSet<string> Fast = new(StringComparer.OrdinalIgnoreCase) { "chrome", "msedge", "firefox", "brave", "opera", "opera_gx", "vivaldi", "arc", "tor", "librewolf", "waterfox", "zen", "DuckDuckGo", "iexplore",
        "Telegram", "WhatsApp", "WhatsApp.Root", "Discord", "Slack", "Teams", "ms-teams", "Signal", "vlc", "mpc-hc64", "mpv", "PotPlayerMini64", "wmplayer", "Microsoft.Media.Player", "Photos", "Video.UI", "Snapchat", "TikTok", "Instagram", "explorer" };
    public static bool IsFast(string? app) => app != null && Fast.Contains(app);
    public static double Gap(string? app) => IsFast(app) ? 2 + Random.Shared.NextDouble() * 2 : 20 + Random.Shared.NextDouble() * 70;

    /// <summary>Squares checked besides the whole frame: full height across a wide screen, then half and third height.</summary>
    public static List<(int X, int Y, int Side)> Tiles(int w, int h) {
        var o = new List<(int, int, int)>(); if (w <= 0 || h <= 0) return o;
        void Row(int side, int y) {
            var span = w - side; if (span < 0) return;
            var n = Math.Max(1, (int)Math.Ceiling(w / (double)side));
            foreach (var x in n == 1 ? [span / 2] : Enumerable.Range(0, n).Select(i => span * i / (n - 1)).Distinct()) o.Add((x, y, side));
        }
        int big = Math.Min(w, h), half = big / 2, third = big / 3;
        if (w > h) Row(big, 0);
        if (half >= 224) foreach (var y in new[] { 0, h - half }) Row(half, y);
        if (third >= 224) foreach (var y in new[] { 0, (h - third) / 2, h - third }) Row(third, y);
        return o;
    }
}
