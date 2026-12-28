import AppKit
import SwiftUI

/// Everything Raqib remembers, on this Mac only. There is no networking code anywhere in the app.
@MainActor
final class Store: ObservableObject {
    static let shared = Store()
    private let d = UserDefaults.standard
    @Published private(set) var lock: Bool
    @Published private(set) var scanning: Bool
    /// Loosening and quitting wait a day, and the app comes back if it is forced to quit. Off until chosen.
    @Published private(set) var guarded: Bool
    /// What the person chose; nothing here loosens the detection.
    @Published var prefs: Prefs { didSet { save(prefs, "prefs") } }
    @Published private(set) var journey: Journey
    @Published private(set) var delay: Delay
    @Published var recovery: Recovery { didSet { save(recovery, "recovery") } }
    @Published private(set) var log: [Entry] = []
    @Published var lastScan: Date?
    let verses: [Verse], messages: Messages
    private let file: URL

    init() {
        func flag(_ k: String, _ v: Bool) -> Bool { UserDefaults.standard.object(forKey: k) as? Bool ?? v }
        func load<T: Decodable>(_ k: String, _ v: T) -> T { UserDefaults.standard.data(forKey: k).flatMap { try? JSONDecoder().decode(T.self, from: $0) } ?? v }
        func core<T: Decodable>(_ name: String) -> T? { Bundle.main.url(forResource: name, withExtension: "json").flatMap { try? Data(contentsOf: $0) }.flatMap { try? JSONDecoder().decode(T.self, from: $0) } }
        lock = flag("lock", true); scanning = flag("scan", true); guarded = flag("guard", false); prefs = load("prefs", Prefs())
        delay = load("delay", Delay()); recovery = load("recovery", Recovery()); journey = load("journey", Journey())
        verses = core("ayat") ?? []; messages = core("messages") ?? Messages()
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Raqib")
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        file = base.appendingPathComponent("log.jsonl")
        let all = ((try? String(contentsOf: file, encoding: .utf8)) ?? "").split(separator: "\n").compactMap { try? JSONDecoder().decode(Entry.self, from: Data($0.utf8)) }
        log = all.filter { $0.at > Date().addingTimeInterval(-90 * 86_400) }
        if log.count < all.count { rewrite() }
    }
    private func save<T: Encodable>(_ v: T, _ k: String) { d.set(try? JSONEncoder().encode(v), forKey: k) }
    private func rewrite() { try? (log.compactMap { try? JSONEncoder().encode($0) }.map { String(decoding: $0, as: UTF8.self) + "\n" }.joined()).write(to: file, atomically: true, encoding: .utf8) }

    func add(_ e: Entry) {
        log.append(e)
        guard let line = try? JSONEncoder().encode(e) + Data("\n".utf8) else { return }
        if let h = try? FileHandle(forWritingTo: file) { h.seekToEndOfFile(); h.write(line); try? h.close() } else { try? line.write(to: file) }
    }
    /// For drawing the screens only; nothing is written.
    func preview(_ e: [Entry], _ j: Journey) { log = e; journey = j; lastScan = Date() }
    func clearLog() { log = []; try? FileManager.default.removeItem(at: file) }
    var csv: String {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd HH:mm"
        return "\u{FEFF}الوقت,التطبيق,النسبة,النوع,النتيجة\n" + log.map { e in
            "\(f.string(from: e.at)),\"\(e.app.replacingOccurrences(of: "\"", with: "\"\""))\",\(e.percent)%,\(e.sensitive ? "حساسة" : "لباس"),\(["seen": "بدون تنبيه", "warn": "تنبيه", "lock": "قفل"][e.kind.rawValue]!)"
        }.joined(separator: "\n")
    }

    // MARK: settings

    /// Tightening at once; loosening waits a day and one last yes when the guard is on.
    func change(_ what: Delay.What, _ to: String) {
        count()
        if waits(what, to) { delay.ask(what, to) } else { apply(what, to); delay.cancel(what) }
        save(delay, "delay")
    }
    func waits(_ what: Delay.What, _ to: String) -> Bool { guarded && (to == "false" || what == .quit) }
    func cancel(_ what: Delay.What) { delay.cancel(what); save(delay, "delay") }
    /// The last yes, after the wait.
    func confirm(_ what: Delay.What) { count(); if let q = delay.take(what) { save(delay, "delay"); apply(q.what, q.to) } }
    static let boot: String = {
        var id = [CChar](repeating: 0, count: 64), n = 64
        return sysctlbyname("kern.bootsessionuuid", &id, &n, nil, 0) == 0 ? String(cString: id) : "?"
    }()
    /// Seconds since the Mac started, with the time asleep; the wait and the days count only the time awake.
    static var running: TimeInterval { Double(clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW)) / 1e9 }
    /// A Mac waiting at the sign-in screen is not in use, so after a restart the time is counted from signing in.
    private static var sinceLogin: TimeInterval {
        setutxent(); defer { endutxent() }; var at: TimeInterval?
        while let u = getutxent()?.pointee {
            let line = withUnsafeBytes(of: u.ut_line) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }, user = withUnsafeBytes(of: u.ut_user) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
            if Int32(u.ut_type) == USER_PROCESS, line == "console", user == NSUserName() { at = TimeInterval(u.ut_tv.tv_sec) }
        }
        return at.map { max(0, Date().timeIntervalSince1970 - $0) } ?? .infinity
    }
    private func count() { delay.tick(boot: Self.boot, uptime: ProcessInfo.processInfo.systemUptime) }
    func tick(_ s: Journey.State) {
        count(); save(delay, "delay")
        journey.tick(local: Journey.local(), boot: Self.boot, uptime: ProcessInfo.processInfo.systemUptime, s, open: Self.sinceLogin); save(journey, "journey")
    }

    // MARK: the journey

    var today: Int { Journey.day(Journey.local()) }
    var stats: (streak: Int, best: Int, total: Int) { journey.stats(today: today) }
    var slipped: Bool { journey.kind(today) == .slip }
    func slip() { journey.slip(local: Journey.local()); if slipped { journey.cheered = 0 }; save(journey, "journey") }
    /// The stage to celebrate now, once per streak.
    func cheer() -> Stage? {
        let i = messages.stage(stats.streak); guard i > journey.cheered, messages.stages.indices.contains(i) else { return nil }
        journey.cheered = i; save(journey, "journey"); return prefs.cheer ? messages.stages[i] : nil
    }
    var hard: Int? { HardHour.start(HardHour.bars(log)) }
    var plan: String { messages.plans.isEmpty ? "" : messages.plans[prefs.plan % messages.plans.count] }
    /// The streak and one of his own reasons, for the warning.
    var stake: String { ([Words.streak(stats.streak)] + (recovery.reasons.randomElement().map { ["وأنت قلت: \($0)"] } ?? [])).joined(separator: " ") }

    private func apply(_ what: Delay.What, _ to: String) {
        switch what {
        case .lock: lock = to == "true"; d.set(lock, forKey: "lock")
        case .scan: scanning = to == "true"; d.set(scanning, forKey: "scan")
        case .guarded: guarded = to == "true"; d.set(guarded, forKey: "guard"); Login.write(keepAlive: guarded)
        case .quit: delay.cancel(.quit); save(delay, "delay"); d.synchronize(); exit(0)
        }
    }
    func nextVerse() -> Verse? {
        let hope = prefs.verses == .hope || d.bool(forKey: "hope"), recent = d.stringArray(forKey: "versesRecent") ?? []
        guard prefs.verses != .off, let v = verses.filter({ $0.hope == hope && !recent.contains($0.ref) }).randomElement() ?? verses.randomElement() else { return nil }
        d.set(!hope, forKey: "hope"); d.set(Array((recent + [v.ref]).suffix(10)), forKey: "versesRecent"); return v
    }
}

struct Prefs: Codable, Equatable {
    enum Verses: String, Codable, CaseIterable { case all, hope, off }
    enum Look: String, Codable, CaseIterable { case system, light, dark }
    var verses = Verses.all, sound = true
    /// Hours of the day; -1 is off.
    var morning = 7, night = 22, hard = true, cheer = true, stake = true
    var plan = 0, planDay = 0, name = "", phone = "", look = Look.system, large = false, motion = true, welcomed = false
    /// The day each reminder last showed.
    var nudged: [String: Int] = [:]
}

/// Opens Raqib with the Mac, and again after a forced quit while the guard is on.
enum Login {
    static let label = "app.raqib.mac.agent"
    static var file: URL { FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent("Library/LaunchAgents/\(label).plist") }
    static var installed: Bool { Bundle.main.bundlePath.hasPrefix("/Applications/") }
    static var underLaunchd: Bool { ProcessInfo.processInfo.environment["XPC_SERVICE_NAME"] == label }
    /// Hands over to the copy that launchd runs, which opens the window in its place. False when that is not possible.
    @discardableResult
    static func write(keepAlive: Bool, start: Bool = false) -> Bool {
        guard installed, let exe = Bundle.main.executablePath else { return false }
        let plist = plist(exe, keepAlive: keepAlive)
        let same = NSDictionary(contentsOf: file) == plist
        guard start || !same else { return true }
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        if !same { plist.write(to: file, atomically: true) }
        UserDefaults.standard.set(Date().timeIntervalSince1970, forKey: "openAt")
        // launchd reads the file only when it loads it, and unloading ends the copy it runs, so a
        // helper that outlives this one does the work.
        let sh = Process(); sh.executableURL = URL(fileURLWithPath: "/bin/sh")
        sh.arguments = ["-c", "launchctl bootout gui/$(id -u)/\(label) 2>/dev/null; sleep 1; launchctl bootstrap gui/$(id -u) \"$0\" || (sleep 2; launchctl bootstrap gui/$(id -u) \"$0\")", file.path]
        return (try? sh.run()) != nil
    }
    /// With the guard on, a removed start file is put back; the copy that is running is left alone.
    static func heal() {
        guard installed, underLaunchd, !FileManager.default.fileExists(atPath: file.path), let exe = Bundle.main.executablePath else { return }
        plist(exe, keepAlive: true).write(to: file, atomically: true)
    }
    private static func plist(_ exe: String, keepAlive: Bool) -> NSDictionary {
        ["Label": label, "ProgramArguments": [exe, "--login"], "RunAtLoad": true, "LimitLoadToSessionType": "Aqua", "ProcessType": "Interactive", "KeepAlive": keepAlive ? ["SuccessfulExit": false] as Any : false]
    }
    /// Whether the window was open, or asked for, just before this copy took over.
    static var openNow: Bool { Date().timeIntervalSince1970 - UserDefaults.standard.double(forKey: "openAt") < 15 }
}
