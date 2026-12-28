import AppKit

/// Looks at the screen every few seconds, on this Mac. A frame is dropped as soon as it is checked.
@MainActor
final class Engine {
    private let store = Store.shared
    private var classifier: Classifier?
    private(set) var modelError: String?
    private var sleeping = false, busy = false
    private var warn = LockPolicy.Warn()
    private var tracker = Grades.Tracker(), silent = Grades.SilentLimit(), verses = Grades.VersePlan()
    private var nextScan = Date(), nextTick = Date(), failures = 0

    init() {
        do { classifier = try Classifier() } catch { modelError = error.localizedDescription }
        let ws = NSWorkspace.shared.notificationCenter
        ws.addObserver(forName: NSWorkspace.willSleepNotification, object: nil, queue: .main) { [weak self] _ in MainActor.assumeIsolated { self?.sleeping = true } }
        ws.addObserver(forName: NSWorkspace.didWakeNotification, object: nil, queue: .main) { [weak self] _ in MainActor.assumeIsolated { self?.sleeping = false } }
        for name in [NSWorkspace.didActivateApplicationNotification, NSWorkspace.didLaunchApplicationNotification] {
            ws.addObserver(forName: name, object: nil, queue: .main) { [weak self] note in
                let app = note.userInfo?[NSWorkspace.applicationUserInfoKey] as? NSRunningApplication
                MainActor.assumeIsolated {
                    if let app, Blocker.enforce(app) { return }
                    guard let self, ScanPolicy.isFast(app?.bundleIdentifier) else { return }
                    self.nextScan = min(self.nextScan, Date().addingTimeInterval(1.5))
                }
            }
        }
    }
    func start() { Task { @MainActor in while true { await step(); try? await Task.sleep(nanoseconds: 1_000_000_000) } } }

    private func step() async {
        let now = Date()
        if now >= nextTick || nextTick.timeIntervalSince(now) > 60 { nextTick = now.addingTimeInterval(60); store.tick(state); if store.guarded { Login.heal() }; if !sleeping, Screen.onConsole, !Screen.locked { remind() } }
        // A locked app that refused to close, or came to the front unnoticed.
        if !sleeping, Screen.onConsole, !Screen.locked, !Blocker.showing, let app = NSWorkspace.shared.frontmostApplication, Blocker.enforce(app) { return }
        guard store.scanning, !busy, !sleeping, now >= nextScan || nextScan.timeIntervalSince(now) > 120, Screen.permitted, Screen.onConsole, !Screen.locked, let classifier else { return }
        busy = true; defer { busy = false }
        let front = NSWorkspace.shared.frontmostApplication
        nextScan = now.addingTimeInterval(ScanPolicy.isFast(front?.bundleIdentifier) ? ScanPolicy.fastInterval() : ScanPolicy.nextInterval())
        do {
            let frames = try await Screen.capture()
            // Off the main thread, so the window and the countdown stay smooth.
            let readings = try await Task.detached(priority: .utility) { try frames.compactMap { f in try classifier.classifyRegions(f.image).reading.map { (reading: $0, frame: f.frame) } } }.value
            store.lastScan = now; failures = 0
            if let worst = readings.max(by: { ($0.reading.strongNow ? 1 : 0, $0.reading.score) < ($1.reading.strongNow ? 1 : 0, $1.reading.score) }) { found(worst.reading, Screen.owner(worst.frame) ?? front, now) }
        } catch { failures += 1; nextScan = now.addingTimeInterval(30) }
        if warn.active(Date()) { nextScan = min(nextScan, Date().addingTimeInterval(LockPolicy.warnScanInterval)) }
    }

    /// Whether this minute counts for the day: watching, in use without watching, or not in use.
    private var state: Journey.State {
        if sleeping || !Screen.onConsole || Screen.locked { return .idle }
        return store.scanning && Screen.permitted && classifier != nil && failures < 3 ? .watch : .blind
    }
    /// At most one reminder, and only on an empty screen; it is asked again the next minute.
    func remind(_ local: TimeInterval = Journey.local()) {
        if let q = store.delay.requests.first(where: \.ready) {
            if store.prefs.nudged["ready"] != store.today, Blocker.remind("خلصت الـ24 ساعة", "طلبك جاهز. تبي تكمّله أو يبقى رقيب شغّال؟ إذا ما رديت خلال ساعتين ينلغي.", "خلّه شغّال", { self.store.cancel(q.what) }, second: "افتح رقيب", other: { Nav.shared.open(.settings) }) { store.prefs.nudged["ready"] = store.today }
            return
        }
        let s = store.prefs, n = store.stats.streak
        guard let due = Nudge.due(local: local, morning: s.morning, night: s.night, hard: s.hard ? store.hard : nil, done: s.nudged) else { return }
        let shown = switch due {
        case .morning: Blocker.remind("خطة اليوم", "إذا جتني الرغبة، \(store.plan).", "اعتمدها", { self.store.prefs.planDay = self.store.today }, second: "غيّرها", other: { Nav.shared.open(.today) })
        case .night: Blocker.remind("كيف كان يومك؟", Words.streak(n), "الحمد لله، ثبتّ", second: "تعثرت", other: { Nav.shared.open(.journey) })
        case .hard: Blocker.remind("وقتك الصعب قرّب", "استعن بالله. خطتك: \(store.plan).", "تم", second: "ساعدني الآن", other: { Nav.shared.help() })
        }
        if shown { store.prefs.nudged[due.rawValue] = Journey.day(local) }
    }

    func found(_ r: Grades.Reading, _ app: NSRunningApplication?, _ now: Date) {
        let rules = Classifier.rules, name = app?.localizedName ?? "تطبيق غير معروف", t = now.timeIntervalSince1970
        func log(_ k: Entry.Kind) { store.add(Entry(at: now, app: name, percent: Int(r.score * 100), sensitive: r.explicit, kind: k)) }
        // During a countdown any possible-or-stronger repeat counts.
        if !(warn.active(now) && warn.app == app?.bundleIdentifier && (r.score >= rules.possible || r.strongNow)) {
            let out = tracker.add(at: t, score: r.score, explicit: r.explicit, kind: .seen, rules, strongNow: r.strongNow)
            guard out.strong || out.confirmed > 0 else { if silent.allow(name, now) { log(.seen) }; return }
        }
        guard let app, let bundle = app.bundleIdentifier, LockPolicy.lockable(bundle) else { if silent.allow(name, now) { log(.seen) }; return }
        if warn.active(now) && Blocker.warnedBundle != warn.app { warn = warn.ended(now) }
        let (step, next) = LockPolicy.step(app: bundle, now: now, warn)
        warn = next; verses.hit(t, sensitive: r.explicit)
        switch step {
        case .wait: break
        case .lock:
            log(.lock); _ = tracker.add(at: t, score: 0, explicit: false, kind: .lock, rules)
            if store.lock { let until = Blocker.lock(bundle); Blocker.quit(app); Blocker.locked(name, until: until, verse: due()) { Nav.shared.help() } }
            else { Blocker.dismiss(); app.hide(); if let v = due() { Blocker.verse(v) } }
        case .warn, .warnShort:
            log(.warn)
            let over: () -> Void = { [weak self] in guard let self else { return }; self.warn = self.warn.ended(Date()); if let v = self.due() { app.hide(); Blocker.verse(v) } }
            let closed: (Bool) -> Void = { [weak self] help in if help { if let self { self.warn = self.warn.ended(Date()) }; Nav.shared.help() } else { over() } }
            Blocker.warn(app: app, seconds: step == .warn ? LockPolicy.warnSeconds : LockPolicy.shortWarnSeconds, locks: store.lock, stake: store.prefs.stake ? store.stake : nil, closed: closed, expired: over)
        }
    }
    private func due() -> Verse? {
        let now = Date().timeIntervalSince1970
        guard verses.due(now), let v = store.nextVerse() else { return nil }
        verses.played(now); return v
    }
}
