using System.Diagnostics;
using System.Text.Json;
using System.Text.Json.Serialization;
using Microsoft.Win32;

namespace Raqib;

record Verse(string Ref, string Text, bool Hope, string Audio = "");
record Stage(int Day, string Name);
record Messages(string[] Now, string[] Steps, string[] Causes, string[] Plans, string[] Privacy, Stage[] Stages) {
    /// <summary>Which stage a streak is in.</summary>
    public int StageOf(int streak) => Math.Max(0, Array.FindLastIndex(Stages, s => streak >= s.Day));
}
class State {
    public bool Lock { get; set; } = true;
    public bool Scan { get; set; } = true;
    /// <summary>Loosening and quitting wait a day, and Raqib comes back if it is forced to close. Off until chosen.</summary>
    public bool Guard { get; set; }
    public bool Hope { get; set; }
    public List<string> Recent { get; set; } = [];
    // What the person chose; nothing here loosens the detection.
    public string Verses { get; set; } = "all"; public bool Sound { get; set; } = true;
    /// <summary>Hours of the day; -1 is off.</summary>
    public int Morning { get; set; } = 7; public int Night { get; set; } = 22;
    public bool Hard { get; set; } = true; public bool Cheer { get; set; } = true; public bool Stake { get; set; } = true;
    public int Plan { get; set; } public int PlanDay { get; set; } public string Name { get; set; } = ""; public string Phone { get; set; } = "";
    public string Look { get; set; } = "system"; public bool Large { get; set; } public bool Motion { get; set; } = true; public bool Welcomed { get; set; }
    /// <summary>The day each reminder last showed.</summary>
    public Dictionary<string, int> Nudged { get; set; } = [];
    public Journey Journey { get; set; } = new();
    public Delay Delay { get; set; } = new();
    public Recovery Recovery { get; set; } = new();
    public Dictionary<string, Held> Held { get; set; } = [];
}

/// <summary>Everything Raqib remembers, on this PC only. There is no networking code anywhere in the app.</summary>
class Store {
    static readonly JsonSerializerOptions Json = new() { PropertyNameCaseInsensitive = true, Converters = { new JsonStringEnumConverter() }, Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping };
    public static string Core => Path.Combine(AppContext.BaseDirectory, "core");
    readonly string folder;
    public State S { get; }
    public List<Entry> Log { get; private set; }
    public DateTime? LastScan;
    public readonly Verse[] Verses; public readonly Messages Messages;
    public event Action? Changed; public event Action? QuitDue;

    public Store(string? at = null) {
        folder = at ?? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Raqib"); Directory.CreateDirectory(folder);
        S = Read<State>(StateFile) ?? new();
        var all = File.Exists(LogFile) ? File.ReadAllLines(LogFile).Select(l => Parse<Entry>(l)).OfType<Entry>().ToList() : [];
        Log = [.. all.Where(e => e.At > DateTime.Now.AddDays(-90))];
        if (Log.Count < all.Count) File.WriteAllLines(LogFile, Log.Select(e => JsonSerializer.Serialize(e, Json)));
        Verses = Read<Verse[]>(Path.Combine(Core, "ayat.json")) ?? []; Messages = Read<Messages>(Path.Combine(Core, "messages.json")) ?? new([], [], [], [], [], []);
    }
    string StateFile => Path.Combine(folder, "state.json"); string LogFile => Path.Combine(folder, "log.jsonl");
    static T? Parse<T>(string s) { try { return JsonSerializer.Deserialize<T>(s, Json); } catch { return default; } }
    static T? Read<T>(string f) => File.Exists(f) ? Parse<T>(File.ReadAllText(f)) : default;
    public void Save() { Disk(() => { var t = StateFile + ".new"; File.WriteAllText(t, JsonSerializer.Serialize(S, Json)); File.Move(t, StateFile, true); }); Changed?.Invoke(); }
    /// <summary>Another program may hold the file for a moment; the next save, within a minute, writes the same state.</summary>
    static void Disk(Action write) { try { write(); } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { } }
    public void Add(Entry e) { Log.Add(e); Disk(() => File.AppendAllText(LogFile, JsonSerializer.Serialize(e, Json) + "\n")); Changed?.Invoke(); }
    public void ClearLog() { Log = []; Disk(() => File.Delete(LogFile)); Changed?.Invoke(); }
    public string Csv() => "\uFEFFالوقت,التطبيق,النسبة,النوع,النتيجة\n" + string.Join("\n", Log.Select(e => FormattableString.Invariant($"{e.At:yyyy-MM-dd HH:mm},\"{e.App.Replace("\"", "\"\"")}\",{e.Percent}%,{(e.Sensitive ? "حساسة" : "لباس")},{(e.Kind == Kind.Seen ? "بدون تنبيه" : e.Kind == Kind.Warn ? "تنبيه" : "قفل")}")));

    /// <summary>Tightening at once; loosening waits a day and one last yes when the guard is on.</summary>
    public void Change(What what, string to) {
        Tick();
        if (Waits(what, to)) S.Delay.Ask(what, to); else { S.Delay.Cancel(what); Apply(what, to); }
        Save();
    }
    public bool Waits(What what, string to) => S.Guard && (what == What.Quit || to == "false");
    /// <summary>The last yes, after the wait.</summary>
    public void Confirm(What what) { Tick(); if (S.Delay.Take(what) is { } q) Apply(q.What, q.To); Save(); }
    public void Cancel(What what) { S.Delay.Cancel(what); Save(); }
    void Tick() => S.Delay.Tick(Boot, Uptime());
    /// <summary>Every minute: the waits, and whether this minute counts for the day.</summary>
    public void Minute(Seen seen) { Tick(); S.Journey.Tick(Journey.Local(), Boot, Uptime(), seen, SinceLogin()); Save(); }
    /// <summary>Goes up with every start of Windows.</summary>
    static readonly string Boot = Registry.GetValue(@"HKEY_LOCAL_MACHINE\SYSTEM\CurrentControlSet\Control\Session Manager\Memory Management\PrefetchParameters", "BootId", null)?.ToString() ?? "?";
    /// <summary>Seconds since Windows started, with the time asleep.</summary>
    static double Running => Environment.TickCount64 / 1000.0;
    /// <summary>A PC waiting at the sign-in screen is not in use, so after a restart the time is counted from signing in.</summary>
    static double SinceLogin() { try { var me = Process.GetCurrentProcess().SessionId; return Process.GetProcessesByName("explorer").Where(p => p.SessionId == me).Select(p => (DateTime.Now - p.StartTime).TotalSeconds).DefaultIfEmpty(0).Max(); } catch { return 0; } }

    public Stats Stats => S.Journey.Count(Journey.Today);
    public bool Slipped => S.Journey.Kind(Journey.Today) == DayKind.Slip;
    public void Slip() { S.Journey.Slip(Journey.Local()); if (Slipped) S.Journey.Cheered = 0; Save(); }
    /// <summary>The stage to celebrate now, once per streak.</summary>
    public Stage? Cheer() { var i = Messages.StageOf(Stats.Streak); if (i <= S.Journey.Cheered || i >= Messages.Stages.Length) return null; S.Journey.Cheered = i; Save(); return S.Cheer ? Messages.Stages[i] : null; }
    public int? Hard => HardHour.Start(HardHour.Bars(Log, DateTime.Now));
    public string Plan => Messages.Plans.Length == 0 ? "" : Messages.Plans[S.Plan % Messages.Plans.Length];
    /// <summary>The streak and one of the person's own reasons, for the warning.</summary>
    public string? Stake => !S.Stake ? null : Words.Streak(Stats.Streak) + (S.Recovery.Reasons.Count == 0 ? "" : $" وأنت قلت: {S.Recovery.Reasons[Random.Shared.Next(S.Recovery.Reasons.Count)]}");
    /// <summary>Seconds since Windows started, without the time asleep.</summary>
    static double Uptime() => QueryUnbiasedInterruptTime(out var t) ? t / 1e7 : Environment.TickCount64 / 1000.0;
    [System.Runtime.InteropServices.DllImport("kernel32.dll")] static extern bool QueryUnbiasedInterruptTime(out ulong t);
    void Apply(What what, string to) {
        switch (what) {
            case What.Lock: S.Lock = to == "true"; break;
            case What.Scan: S.Scan = to == "true"; break;
            case What.Guard: S.Guard = to == "true"; if (S.Guard) Startup.Watch(); break;
            case What.Quit: S.Delay.Cancel(What.Quit); Save(); QuitDue?.Invoke(); break;
        }
    }
    public DateTime? LockedUntil(string? app, DateTime? now = null) {
        if (app == null || !S.Held.TryGetValue(app, out var h)) return null;
        if (Locking.Left(h, now ?? DateTime.Now, Boot, Running) is not { } left) { S.Held.Remove(app); Save(); return null; }
        var end = (now ?? DateTime.Now).AddSeconds(left);
        // Counted by this run of the PC from here on, so the clock is asked only once after a restart.
        if (h.Boot != Boot) { S.Held[app] = new(end, Boot, Running + left); Save(); }
        return end;
    }
    public DateTime LockApp(string app) { var until = DateTime.Now.AddMinutes(Locking.LockMinutes); S.Held[app] = new(until, Boot, Running + Locking.LockMinutes * 60); Save(); return until; }
    /// <summary>A reminder, then one of hope, in turn, or hope alone; never one of the last ten.</summary>
    public Verse? NextVerse() {
        if (S.Verses == "off") return null; var hope = S.Hope || S.Verses == "hope";
        var pick = Verses.Where(v => v.Hope == hope && !S.Recent.Contains(v.Ref)).OrderBy(_ => Random.Shared.Next()).FirstOrDefault() ?? Verses.FirstOrDefault(); if (pick == null) return null;
        S.Hope = !hope; S.Recent = [.. S.Recent.Append(pick.Ref).TakeLast(10)]; Save(); return pick;
    }
}

/// <summary>Opens Raqib with Windows, and again after a forced close while the guard is on.</summary>
static class Startup {
    const string Key = @"Software\Microsoft\Windows\CurrentVersion\Run";
    public static void Register() { using var k = Registry.CurrentUser.CreateSubKey(Key); k.SetValue("Raqib", $"\"{Environment.ProcessPath}\" --login"); }
    public static void Remove() { using var k = Registry.CurrentUser.CreateSubKey(Key); k.DeleteValue("Raqib", false); }
    static Process? watcher;
    public static void Watch() { if (watcher is { HasExited: false } || Environment.ProcessPath is not { } exe) return; watcher = Process.Start(new ProcessStartInfo(exe, $"--watch {Environment.ProcessId}") { UseShellExecute = false }); }
    /// <summary>Waits for the app to end. Its own exit (code 0) and signing out are respected; a forced one opens it again.</summary>
    public static void RunWatch(int pid) {
        try { using var p = Process.GetProcessById(pid); _ = p.SafeHandle; // held open, or the exit code cannot be read
              p.WaitForExit(); if (p.ExitCode == 0) return; } catch { return; }
        Thread.Sleep(1500); if (Environment.HasShutdownStarted || !new Store().S.Guard) return;
        Process.Start(new ProcessStartInfo(Environment.ProcessPath!, "--login") { UseShellExecute = false });
    }
}
