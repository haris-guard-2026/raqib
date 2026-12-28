import Foundation

/// Class probabilities from the NSFW model, in its label order.
struct Scores: Equatable {
    var drawings: Float = 0
    var hentai: Float = 0
    var neutral: Float = 0
    var porn: Float = 0
    var sexy: Float = 0
    /// The graded reading; nil when the second layer found nothing reaching Grades.floor.
    var reading: Grades.Reading? = nil

    init(drawings: Float = 0, hentai: Float = 0, neutral: Float = 0, porn: Float = 0, sexy: Float = 0) {
        self.drawings = drawings; self.hentai = hentai; self.neutral = neutral; self.porn = porn; self.sexy = sexy
    }

    init(labels: [String: Float]) {
        self.init(drawings: labels["drawings"] ?? 0, hentai: labels["hentai"] ?? 0,
                  neutral: labels["neutral"] ?? 0, porn: labels["porn"] ?? 0, sexy: labels["sexy"] ?? 0)
    }

    /// The two clearly explicit classes.
    var explicit: Float { porn + hentai }
    /// What sends a frame to the second layer: "sexy" counts too, so swimwear reaches the judge.
    var suspicion: Float { porn + hentai + sexy }

}

/// How often the screen is checked, and which parts of it.
enum ScanPolicy {
    static let minInterval: TimeInterval = 20
    static let maxInterval: TimeInterval = 90
    static let fastMin: TimeInterval = 2
    static let fastMax: TimeInterval = 4

    /// Browsers, chat, social, photo and video apps get scan-only frames every 5 to 10 seconds.
    static let fastApps: Set<String> = [
        "com.apple.Safari", "com.apple.SafariTechnologyPreview", "com.google.Chrome", "com.google.Chrome.canary",
        "org.mozilla.firefox", "com.brave.Browser", "com.microsoft.edgemac", "com.operasoftware.Opera",
        "com.operasoftware.OperaGX", "company.thebrowser.Browser", "com.vivaldi.Vivaldi", "org.torproject.torbrowser",
        "app.zen-browser.zen", "com.kagi.kagimacOS", "ru.keepcoder.Telegram", "org.telegram.desktop",
        "net.whatsapp.WhatsApp", "com.hnc.Discord", "com.tinyspeck.slackmacgap", "com.apple.Photos",
        "com.apple.QuickTimePlayerX", "org.videolan.vlc", "com.colliderli.iina", "com.apple.Preview",
        "com.apple.finder", "com.apple.MobileSMS",
    ]

    /// Regions checked besides the whole frame, as (x, y, side) squares: three full-height squares
    /// across a wide screen, then a grid of half-height squares, so a photo in a browser window is
    /// judged at a useful size instead of shrunk with the whole display.
    static func tiles(width: Int, height: Int) -> [(x: Int, y: Int, side: Int)] {
        guard width > 0, height > 0 else { return [] }
        func row(_ side: Int, _ y: Int) -> [(x: Int, y: Int, side: Int)] {
            let span = width - side
            guard span >= 0 else { return [] }
            let count = max(1, Int((Double(width) / Double(side)).rounded(.up)))
            let xs = count == 1 ? [span / 2] : (0..<count).map { span * $0 / (count - 1) }
            return Array(Set(xs)).sorted().map { (x: $0, y: y, side: side) }
        }
        let big = min(width, height), small = big / 2
        var out = width > height ? row(big, 0) : []
        if small >= 224 { for y in [0, height - small] { out += row(small, y) } }
        let third = big / 3
        if third >= 224 { for y in [0, (height - third) / 2, height - third] { out += row(third, y) } }
        return out
    }

    /// A square crop around a found region (x, y, w, h in pixels, top-left origin), at least 224 px,
    /// kept inside the frame. Nil when the region is too small to judge.
    static func square(around r: (x: Int, y: Int, w: Int, h: Int), width: Int, height: Int) -> (x: Int, y: Int, side: Int)? {
        guard r.w >= 120, r.h >= 120 else { return nil }
        let side = min(max(max(r.w, r.h), 224), min(width, height))
        let cx = r.x + r.w / 2, cy = r.y + r.h / 2
        let x = max(0, min(width - side, cx - side / 2)), y = max(0, min(height - side, cy - side / 2))
        return (x: x, y: y, side: side)
    }

    static func isFast(_ bundleId: String?) -> Bool { bundleId.map { fastApps.contains($0) } ?? false }

    static func fastInterval(_ unit: Double = Double.random(in: 0..<1)) -> TimeInterval {
        fastMin + max(0, min(1, unit)) * (fastMax - fastMin)
    }

    /// A random gap so the next scan cannot be predicted.
    static func nextInterval(_ unit: Double = Double.random(in: 0..<1)) -> TimeInterval {
        minInterval + max(0, min(1, unit)) * (maxInterval - minInterval)
    }

}

/// NudeNet's 18 classes.
enum NudeRule {
    static let fGenitaliaCovered = 0, buttocksExposed = 2, fBreastExposed = 3, fGenitaliaExposed = 4, anusExposed = 6,
               bellyExposed = 13, mGenitaliaExposed = 14, fBreastCovered = 16, buttocksCovered = 17
}

/// Warn first, then lock: the same rules in every version.
enum LockPolicy {
    static let lockSeconds: TimeInterval = 15 * 60
    static let warnSeconds = 10
    /// Countdown when the user comes back to the same app soon after a warning.
    static let shortWarnSeconds = 8
    /// What is seen this soon after the warning appears does not count: time to close the app.
    static let graceSeconds: TimeInterval = 4
    /// Detections during the countdown that lock the app; one during the short countdown.
    static let hitsToLock = 2
    /// Coming back within this time after a countdown ends gets the short countdown.
    static let returnWindow: TimeInterval = 120
    /// Scans run this often while a countdown is on, so a repeat is seen in time.
    static let warnScanInterval: TimeInterval = 2

    /// The countdown in progress or just ended.
    struct Warn: Equatable {
        var app: String? = nil
        var endsAt = Date.distantPast
        var hits = 0
        var needed = LockPolicy.hitsToLock
        var countsFrom = Date.distantPast
        func active(_ now: Date) -> Bool { app != nil && now < endsAt }
        /// The user left the app: the countdown ends now, and the return window starts.
        func ended(_ now: Date) -> Warn { var w = self; if active(now) { w.endsAt = now }; return w }
    }
    /// Apps that are never quit or locked.
    static let never: Set<String> = ["com.apple.finder", "com.apple.dock", "com.apple.loginwindow", "com.apple.systempreferences", "app.raqib.mac"]
    static func lockable(_ bundle: String?) -> Bool { bundle.map { !$0.isEmpty && !never.contains($0) } ?? false }

    enum Step: Equatable { case warn, warnShort, lock, wait }
    /// A single false hit never locks: the app locks only when the content comes back during the
    /// countdown (twice, or once in the short countdown after a return within two minutes).
    /// Staying in the app with nothing detected does not lock.
    static func step(app: String, now: Date, _ w: Warn) -> (Step, Warn) {
        if w.app == app && w.active(now) {
            if now < w.countsFrom { return (.wait, w) }
            if w.hits + 1 >= w.needed { return (.lock, Warn()) }
            var n = w; n.hits += 1; return (.wait, n)
        }
        if w.app == app && now.timeIntervalSince(w.endsAt) <= returnWindow {
            return (.warnShort, Warn(app: app, endsAt: now.addingTimeInterval(TimeInterval(shortWarnSeconds)), hits: 0, needed: 1, countsFrom: now.addingTimeInterval(graceSeconds)))
        }
        return (.warn, Warn(app: app, endsAt: now.addingTimeInterval(TimeInterval(warnSeconds)), hits: 0, needed: hitsToLock, countsFrom: now.addingTimeInterval(graceSeconds)))
    }
    /// A lock as it is stored: when it ends by the clock, and by the time the Mac has been on.
    struct Held: Codable, Equatable { var until: Date, boot: String, ends: TimeInterval }
    /// When a stored lock ends, or nil once it has passed. Within one run of the Mac only the running time
    /// counts, so changing the clock neither shortens nor stretches it.
    static func end(_ h: Held, now: Date, boot: String, running: TimeInterval) -> Date? {
        let left = h.boot == boot ? h.ends - running : h.until.timeIntervalSince(now)
        return left <= 0 ? nil : now.addingTimeInterval(min(left, lockSeconds))
    }
}

/// Whose content a screen shows. The app in front may be on another screen, or be one that is never
/// locked (Finder, Raqib's own window) with the content behind it.
enum Owner {
    struct Win: Equatable { var pid: Int32, x, y, w, h: Double }
    /// A smaller window is not taken for the owner of what is on the screen.
    static let share = 0.2
    /// [wins] come front first. The first lockable one that fills enough of the screen, or nil.
    static func pick(_ wins: [Win], screen s: (x: Double, y: Double, w: Double, h: Double), lockable: (Int32) -> Bool) -> Int32? {
        wins.first { v in
            let w = min(v.x + v.w, s.x + s.w) - max(v.x, s.x), h = min(v.y + v.h, s.y + s.h) - max(v.y, s.y)
            return w > 0 && h > 0 && w * h >= share * s.w * s.h && lockable(v.pid)
        }?.pid
    }
}

/// Graded detection; the numbers are core/rules.json, the same in every version. Weak and possible
/// detections are only logged; strong and confirmed ones warn. Repeats count across all apps.
enum Grades {
    /// Below this the second layer found nothing worth recording.
    static let floor: Float = 0.40
    /// Exposed parts at or above this make the frame sensitive, even when a belly or clothing scored higher.
    static let bare: Float = 0.25
    /// Everything from the first warning to the end of a return window is one strong episode.
    static let episodeJoin: TimeInterval = 10 + 120

    struct Rules: Equatable, Decodable {
        var possible: Float = 0.65, strong: Float = 0.75, confirmed: Float = 0.92
        var confirmWindowSec = 60, weakRepeats = 4, weakWindowMin = 10, possibleRepeats = 3, possibleWindowMin = 20, spacingSec = 75
        /// Frames at or above this suspicion go to the second layer.
        var gate: Float = 0.35
        /// Swimwear-level cover from here warns at once; below it, it is graded like the rest.
        var cover: Float = 0.65
    }

    enum Grade { case weak, possible, strong }
    static func grade(_ score: Float, _ r: Rules) -> Grade { score >= r.strong ? .strong : score >= r.possible ? .possible : .weak }

    /// One frame's reading: the deciding score, whether it is exposed nudity, and whether it is strong at once.
    struct Reading: Equatable { var score: Float; var explicit: Bool; var strongNow = false; var part = "" }

    /// What decided the reading, for the log only; it changes nothing about the decision.
    /// "belly" is a bare belly alone; "belly_more" is one with covered parts also found.
    static func part(_ p: [Float], score: Float, explicit: Bool) -> String {
        if explicit { return "exposed" }
        let covers: [(String, Float)] = [("chest", p[NudeRule.fBreastCovered]), ("seat", p[NudeRule.buttocksCovered]), ("groin", p[NudeRule.fGenitaliaCovered])]
        if let c = covers.first(where: { $0.1 >= score }) { return c.0 }
        return covers.contains { $0.1 >= floor } ? "belly_more" : "belly"
    }

    /// Two of the swimwear parts (chest, seat, groin, belly) at or above this in one frame warn at once.
    static let pair: Float = 0.50

    /// The deciding score; nil when nothing reaches [floor].
    static func read(_ p: [Float], explicit firstExplicit: Float, rules: Rules = Rules()) -> Reading? {
        guard p.count >= 18 else { return nil }
        let hard = max(p[NudeRule.fGenitaliaExposed], p[NudeRule.mGenitaliaExposed], p[NudeRule.anusExposed])
        let soft = max(p[NudeRule.fBreastExposed], p[NudeRule.buttocksExposed])
        let exposed = max(hard, soft)
        var score = exposed, strongNow = false
        if firstExplicit >= 0.50 { score = max(score, p[NudeRule.fGenitaliaCovered]) }
        let covers = [p[NudeRule.fBreastCovered], p[NudeRule.buttocksCovered], p[NudeRule.fGenitaliaCovered], p[NudeRule.bellyExposed]]
        let cover = covers.max()!
        // One part alone needs the full bar; two together read as swimwear, so a lower one is enough.
        if cover >= rules.cover || covers.filter({ $0 >= pair }).count >= 2 { strongNow = true }
        score = max(score, cover)
        guard score >= floor else { return nil }
        let explicit = exposed >= score || exposed >= bare
        // The higher covered score still warns as before, but only exposed parts can confirm.
        if explicit && exposed < rules.confirmed && score >= rules.confirmed { if score >= rules.strong { strongNow = true }; score = max(exposed, rules.confirmed - 0.01) }
        return Reading(score: score, explicit: explicit, strongNow: strongNow, part: part(p, score: score, explicit: explicit))
    }

    enum Kind { case seen, warn, lock }
    /// What one detection added; `strong` means it started or joined a strong episode, so the device warns.
    struct Out: Equatable { var weak = 0, possible = 0, episodes = 0, locks = 0, confirmed = 0; var strong = false }

    /// One device's running count.
    struct Tracker {
        private var weak: [TimeInterval] = [], possible: [TimeInterval] = [], explicitAt: [TimeInterval] = []
        private var episodeEnd = -TimeInterval.infinity

        /// `at` in seconds.
        mutating func add(at: TimeInterval, score: Float, explicit: Bool, kind: Kind, _ r: Rules, strongNow: Bool = false) -> Out {
            var o = Out()
            let spacing = TimeInterval(r.spacingSec)
            func strongAt() {
                if at > episodeEnd { o.episodes += 1 }
                episodeEnd = max(episodeEnd, at + Grades.episodeJoin)
                o.strong = true
            }
            func addPossible() {
                o.possible += 1
                if let last = possible.last, at - last < spacing { return }
                possible = possible.filter { at - $0 <= TimeInterval(r.possibleWindowMin * 60) } + [at]
                if possible.count >= r.possibleRepeats { possible = []; strongAt() }
            }
            if explicit && score >= r.confirmed {
                explicitAt = explicitAt.filter { at - $0 <= TimeInterval(r.confirmWindowSec) } + [at]
                if explicitAt.count >= 2 { o.confirmed += 1; explicitAt = [] }
            }
            switch kind {
            case .lock: o.locks += 1; strongAt()
            case .warn: strongAt()
            case .seen:
                if strongNow { strongAt(); break }
                switch Grades.grade(score, r) {
                case .strong: strongAt()
                case .possible: addPossible()
                case .weak:
                    o.weak += 1
                    if let last = weak.last, at - last < spacing { break }
                    weak = weak.filter { at - $0 <= TimeInterval(r.weakWindowMin * 60) } + [at]
                    if weak.count >= r.weakRepeats { weak = []; addPossible() }
                }
            }
            return o
        }
    }

    /// When a verse is due: three sensitive detections within ten minutes, and at most one verse in ten minutes.
    struct VersePlan {
        static let needed = 3, window: TimeInterval = 600
        var lastPlayed: TimeInterval = -.infinity
        private var hits: [TimeInterval] = []
        init(lastPlayed: TimeInterval = -.infinity) { self.lastPlayed = lastPlayed }
        mutating func hit(_ at: TimeInterval, sensitive: Bool) {
            hits = hits.filter { (0...Self.window).contains(at - $0) } + (sensitive ? [at] : [])
        }
        func due(_ at: TimeInterval) -> Bool {
            hits.filter { (0...Self.window).contains(at - $0) }.count >= Self.needed && !(0..<Self.window).contains(at - lastPlayed)
        }
        mutating func played(_ at: TimeInterval) { lastPlayed = at; hits = [] }
    }

    /// Weak and possible detections are logged at most once a minute per app.
    struct SilentLimit {
        private var last: [String: Date] = [:]
        mutating func allow(_ app: String, _ now: Date) -> Bool {
            if let prev = last[app], now.timeIntervalSince(prev) < 60 { return false }
            last[app] = now; return true
        }
    }
}

/// One line of the log: when, in which app and how sure. Never a picture or a window title.
struct Entry: Codable, Equatable {
    enum Kind: String, Codable { case seen, warn, lock }
    var at: Date, app: String, percent: Int, sensitive: Bool, kind: Kind
}

/// The wait before anything is loosened. Tightening is immediate; loosening, with the guard on, takes
/// 24 hours of the Mac being on and then one last yes. Without that yes within two hours it is dropped.
struct Delay: Codable, Equatable {
    static let wait: TimeInterval = 24 * 3600, confirm: TimeInterval = 2 * 3600
    enum What: String, Codable { case lock, scan, guarded, quit }
    struct Request: Codable, Equatable { var what: What, to: String, waited: TimeInterval = 0; var left: TimeInterval { max(0, Delay.wait - waited) }; var ready: Bool { waited >= Delay.wait } }
    var requests: [Request] = []
    /// The running clock at the last count, and the start of that run; a changed clock does not shorten the wait.
    var boot = "", at: TimeInterval = 0

    mutating func ask(_ what: What, _ to: String) {
        guard !requests.contains(where: { $0.what == what && $0.to == to }) else { return }
        cancel(what); requests.append(Request(what: what, to: to))
    }
    mutating func cancel(_ what: What) { requests.removeAll { $0.what == what } }
    /// Takes the last yes: the request, if its wait is over.
    mutating func take(_ what: What) -> Request? { let q = requests.first { $0.what == what && $0.ready }; if q != nil { cancel(what) }; return q }
    /// Adds the time that passed, and drops what was left without an answer.
    mutating func tick(boot now: String, uptime: TimeInterval) {
        let passed = now == boot ? max(0, uptime - at) : (boot.isEmpty ? 0 : uptime)
        boot = now; at = uptime
        for i in requests.indices { requests[i].waited = min(requests[i].ready ? .infinity : Delay.wait, requests[i].waited + passed) }
        requests.removeAll { $0.waited >= Delay.wait + Delay.confirm }
    }
}

/// Which days count. A day counts when it is over, Raqib was watching in it, and the Mac was not used for
/// more than fifteen minutes without it. Only a slip starts the streak over. The same rules in every version.
struct Journey: Codable, Equatable {
    static let allowed: TimeInterval = 15 * 60
    enum State { case watch, blind, idle }
    enum Kind: String { case kept, partial, slip, off }
    struct Day: Codable, Equatable { var ok = 0.0, miss = 0.0, slip = false }
    var days: [Int: Day] = [:], boot = "", at: TimeInterval = 0, wall: TimeInterval = 0
    /// The highest stage celebrated in this streak.
    var cheered = 0

    static func day(_ local: TimeInterval) -> Int { Int((local / 86_400).rounded(.down)) }
    static func local(_ d: Date = Date()) -> TimeInterval { d.timeIntervalSince1970 + TimeInterval(TimeZone.current.secondsFromGMT(for: d)) }

    /// Called every minute; [local] is the clock on the wall in seconds, [uptime] the time awake since the start, [open] the time since signing in.
    mutating func tick(local: TimeInterval, boot now: String, uptime: TimeInterval, _ s: State, open: TimeInterval = .infinity) {
        defer { boot = now; at = uptime; wall = local }
        let today = Self.day(local); if days[today] == nil { days[today] = Day() }
        guard !boot.isEmpty else { return }
        let same = now == boot, passed = same ? max(0, uptime - at) : min(uptime, open)
        if same && passed <= 300 {
            if s == .watch { days[today]!.ok += passed } else if s == .blind { days[today]!.miss += passed }
        } else if same || passed > 600 {
            // In use without Raqib: spread over the days it may have been in.
            let from = same ? wall : max(wall, local - passed)
            guard from < local, local - from < 400 * 86_400 else { days[today]!.miss += passed; return }
            for d in Self.day(from)...today {
                let part = min(local, Double(d + 1) * 86_400) - max(from, Double(d) * 86_400)
                if part > 0 { days[d, default: Day()].miss += passed * part / (local - from) }
            }
        }
    }
    /// Marks today as a slip, or takes the mark back.
    mutating func slip(local: TimeInterval) { days[Self.day(local), default: Day()].slip.toggle() }
    func kind(_ d: Int) -> Kind {
        guard let x = days[d] else { return .off }
        return x.slip ? .slip : x.ok > 0 && x.miss <= Self.allowed ? .kept : x.ok + x.miss > 0 ? .partial : .off
    }
    /// The days up to yesterday; a slip today already starts over.
    func stats(today: Int) -> (streak: Int, best: Int, total: Int) {
        var run = 0, best = 0, total = 0
        for d in days.keys.sorted() where d < today { switch kind(d) { case .kept: run += 1; total += 1; best = max(best, run); case .slip: run = 0; default: break } }
        return (kind(today) == .slip ? 0 : run, best, total)
    }
}

/// The hours most detections fall in, over the last thirty days.
enum HardHour {
    /// Twelve counts, two hours each, from midnight.
    static func bars(_ log: [Entry], now: Date = Date(), _ cal: Calendar = .current) -> [Int] {
        var b = [Int](repeating: 0, count: 12)
        for e in log where e.kind != .seen && now.timeIntervalSince(e.at) < 30 * 86_400 { b[cal.component(.hour, from: e.at) / 2] += 1 }
        return b
    }
    /// The hour the hard time starts, once there is enough to tell.
    static func start(_ bars: [Int]) -> Int? {
        let all = bars.reduce(0, +); guard let top = bars.max(), all >= 5, Double(top) >= 0.3 * Double(all) else { return nil }
        return bars.firstIndex(of: top)! * 2
    }
}

/// The three reminders of a day. Each shows once, within an hour of its time, and only when nothing else is on the screen.
enum Nudge: String, CaseIterable {
    case morning, night, hard
    static func due(local: TimeInterval, morning: Int, night: Int, hard: Int?, done: [String: Int]) -> Nudge? {
        let day = Journey.day(local), minute = Int(local - Double(day) * 86_400) / 60
        func open(_ n: Nudge, _ at: Int) -> Bool { done[n.rawValue] != day && (at..<at + 60).contains(minute) }
        if let hard, open(.hard, (hard * 60 + 1425) % 1440) { return .hard }
        if morning >= 0, open(.morning, morning * 60) { return .morning }
        if night >= 0, open(.night, night * 60) { return .night }
        return nil
    }
}

/// Help for the moment itself: the reasons, the urges that passed, and someone to call.
struct Recovery: Codable, Equatable {
    var reasons: [String] = [], waves = 0, causes: [String: Int] = [:]
    var topCause: String? { causes.max { $0.value < $1.value }.flatMap { $0.value >= 2 ? $0.key : nil } }
    mutating func add(reason: String) {
        let t = String(reason.split(whereSeparator: \.isWhitespace).joined(separator: " ").prefix(80))
        if t.count > 1, !reasons.contains(t), reasons.count < 5 { reasons.append(t) }
    }
}

/// Counted words the way they are said.
enum Words {
    static func left(_ n: Int) -> String { n == 1 ? "يوم واحد" : n == 2 ? "يومين" : n <= 10 ? "\(n) أيام" : "\(n) يوم" }
    static func unit(_ n: Int) -> String { n == 0 ? "يبدأ من اليوم" : n == 1 ? "يوم ثبات" : n == 2 ? "يومين ثبات" : n <= 10 ? "أيام ثبات" : "يوم ثبات" }
    static func streak(_ n: Int) -> String { n == 0 ? "يومك الأول." : "ستريكك: \(n == 1 ? "يوم" : left(n))." }
    static func hour(_ h: Int) -> String { let x = h % 12 == 0 ? 12 : h % 12; return "\(x):00 " + (h % 24 < 12 ? "ص" : "م") }
}
struct Verse: Decodable { let ref, text: String; let hope: Bool; let audio: String }
struct Stage: Decodable, Equatable { let day: Int, name: String }
struct Messages: Decodable { var now: [String] = [], steps: [String] = [], causes: [String] = [], plans: [String] = [], privacy: [String] = [], stages: [Stage] = []
    func stage(_ d: Int) -> Int { max(0, stages.lastIndex { d >= $0.day } ?? 0) }
}

/// The locale alone is not enough: on a Mac set to Saudi Arabia the style keeps the Hijri calendar.
func gregorianDay(_ date: Date) -> String {
    var style = Date.FormatStyle.dateTime.weekday(.wide).day().month(.wide).locale(Locale(identifier: "ar@numbers=latn"))
    style.calendar = Calendar(identifier: .gregorian)
    return date.formatted(style)
}
