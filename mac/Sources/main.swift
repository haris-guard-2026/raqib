import AppKit
import SwiftUI

@MainActor
final class AppDelegate: NSObject, NSApplicationDelegate, NSMenuDelegate {
    private var item: NSStatusItem!, window: NSWindow?, engine: Engine!

    func applicationDidFinishLaunching(_ note: Notification) {
        // One copy only: the one launchd runs, which opens with the Mac.
        let others = NSRunningApplication.runningApplications(withBundleIdentifier: Bundle.main.bundleIdentifier ?? "").filter { $0.processIdentifier != ProcessInfo.processInfo.processIdentifier }
        if Login.underLaunchd { others.forEach { $0.forceTerminate() } }
        else if !others.isEmpty { DistributedNotificationCenter.default().postNotificationName(Self.show, object: nil, deliverImmediately: true); exit(0) }
        else if Login.write(keepAlive: Store.shared.guarded, start: true) { DispatchQueue.main.asyncAfter(deadline: .now() + 8) { self.begin(window: true) }; return }
        begin(window: !Login.underLaunchd || Login.openNow)
    }
    private func begin(window: Bool) {
        DistributedNotificationCenter.default().addObserver(forName: Self.show, object: nil, queue: .main) { [weak self] _ in MainActor.assumeIsolated { self?.open() } }
        item = NSStatusBar.system.statusItem(withLength: NSStatusItem.squareLength)
        item.button?.image = Self.lid(18); item.button?.image?.isTemplate = true; item.button?.setAccessibilityLabel("رقيب")
        let menu = NSMenu(); menu.delegate = self; item.menu = menu
        Nav.shared.show = { [weak self] in self?.raise() }
        engine = Engine(); engine.start()
        if window { open() }
    }
    private static let show = Notification.Name("app.raqib.mac.show")
    func applicationShouldHandleReopen(_ a: NSApplication, hasVisibleWindows: Bool) -> Bool { open(); return true }
    /// Cmd-Q closes the window; with the guard on, quitting is a request that waits.
    func applicationShouldTerminate(_ sender: NSApplication) -> NSApplication.TerminateReply {
        let why = NSAppleEventManager.shared().currentAppleEvent?.attributeDescriptor(forKeyword: kAEQuitReason)?.enumCodeValue
        if let why, [OSType(kAEShutDown), OSType(kAERestart), OSType(kAEReallyLogOut), OSType(kAELogOut)].contains(why) { return .terminateNow }
        guard Store.shared.guarded else { return .terminateNow }
        window?.orderOut(nil); return .terminateCancel
    }

    func menuNeedsUpdate(_ menu: NSMenu) {
        menu.removeAllItems(); menu.userInterfaceLayoutDirection = .rightToLeft
        let s = Store.shared
        let state = NSMenuItem(title: !Screen.permitted ? "رقيب يحتاج صلاحية الشاشة" : s.scanning ? "رقيب يفحص الشاشة" : "الرصد موقف", action: nil, keyEquivalent: ""); state.isEnabled = false; menu.addItem(state)
        if let e = engine.modelError { let m = NSMenuItem(title: e, action: nil, keyEquivalent: ""); m.isEnabled = false; menu.addItem(m) }
        menu.addItem(.separator())
        let n = s.stats.streak, days = NSMenuItem(title: Words.streak(n), action: nil, keyEquivalent: ""); days.isEnabled = false; menu.addItem(days)
        for (t, sel) in [("افتح رقيب", #selector(open)), ("ساعدني الآن", #selector(help))] { let m = NSMenuItem(title: t, action: sel, keyEquivalent: ""); m.target = self; menu.addItem(m) }
        if !s.guarded { menu.addItem(.separator()); let q = NSMenuItem(title: "إغلاق رقيب", action: #selector(quit), keyEquivalent: ""); q.target = self; menu.addItem(q) }
    }
    @objc func quit() { Store.shared.change(.quit, "true") }
    @objc func help() { Nav.shared.help() }
    /// The first run says what stays private; a new stage is celebrated once.
    @objc func open() {
        if Nav.shared.over == nil { if !Store.shared.prefs.welcomed { Nav.shared.over = .welcome } else if let g = Store.shared.cheer() { Nav.shared.over = .party(g) } }
        raise()
    }
    private func raise() {
        if window == nil {
            let w = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 820, height: 760), styleMask: [.titled, .closable, .miniaturizable, .resizable, .fullSizeContentView], backing: .buffered, defer: false)
            w.title = "رقيب"; w.titlebarAppearsTransparent = true; w.titleVisibility = .hidden; w.isReleasedWhenClosed = false; w.contentView = NSHostingView(rootView: Main()); w.center(); window = w
        }
        NSApp.activate(ignoringOtherApps: true); window?.makeKeyAndOrderFront(nil)
    }
    static func lid(_ side: CGFloat) -> NSImage {
        NSImage(size: NSSize(width: side, height: side), flipped: true) { _ in
            let k = side / 84; NSColor.black.setStroke()
            func line(_ pts: [(CGFloat, CGFloat)], _ w: CGFloat, curve: Bool = false) {
                let b = NSBezierPath(); b.lineWidth = w * k; b.lineCapStyle = .round; let q = pts.map { NSPoint(x: ($0.0 - 8) * k, y: ($0.1 - 14) * k) }
                b.move(to: q[0]); if curve { b.curve(to: q[2], controlPoint1: NSPoint(x: q[0].x + (q[1].x - q[0].x) * 2 / 3, y: q[0].y + (q[1].y - q[0].y) * 2 / 3), controlPoint2: NSPoint(x: q[2].x + (q[1].x - q[2].x) * 2 / 3, y: q[2].y + (q[1].y - q[2].y) * 2 / 3)) } else { b.line(to: q[1]) }; b.stroke()
            }
            line([(16, 38), (50, 76), (84, 38)], 9, curve: true); line([(28, 62), (22, 74)], 8); line([(50, 69), (50, 83)], 8); line([(72, 62), (78, 74)], 8); return true
        }
    }
}

// Developer checks; none of them touches settings or the log.
if CommandLine.arguments.count > 2, CommandLine.arguments[1] == "--classify" {
    do {
        let c = try Classifier(); print("models: small", Classifier.nudeSmall, "large", Classifier.nudeLarge, "marqo", Classifier.marqo)
        for path in CommandLine.arguments.dropFirst(2) {
            guard let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil), let img = CGImageSourceCreateImageAtIndex(src, 0, nil) else { print(path, "unreadable"); continue }
            let t = Date(), s = try c.classifyRegions(img)
            let face = [false, true].map { Classifier.detect(img, large: $0)?[1] ?? -1 }, whole = try c.classify(img)
            print(String(format: "whole picture: suspicion %.3f, marqo %.3f, face %.3f / %.3f", whole.suspicion, Classifier.marqoScore(img) ?? -1, face[0], face[1]))
            print((path as NSString).lastPathComponent, String(format: "suspicion %.2f, %.0f ms,", s.suspicion, Date().timeIntervalSince(t) * 1000), s.reading.map { "\(Int($0.score * 100))% sensitive=\($0.explicit)" } ?? "clean")
        }
    } catch { print("error", error.localizedDescription); exit(1) }
    exit(0)
}
MainActor.assumeIsolated {
    // Raqib --render <folder>: draws every screen and card to files, with made-up data in memory.
    if CommandLine.arguments.count == 3, CommandLine.arguments[1] == "--render" { render(to: URL(fileURLWithPath: CommandLine.arguments[2])); exit(0) }
    // Raqib --check-lock <app bundle id>: a pretend detection over that app, through the real cards and lock.
    if CommandLine.arguments.count == 3, CommandLine.arguments[1] == "--check-lock" { checkLock(CommandLine.arguments[2]) }
    let app = NSApplication.shared; app.setActivationPolicy(.accessory)
    let delegate = AppDelegate(); app.delegate = delegate; app.run()
}

@MainActor func render(to dir: URL) {
    _ = NSApplication.shared
    let s = Store.shared, start = Calendar.current.startOfDay(for: Date()), span = Date().timeIntervalSince(start), kept = s.prefs; defer { s.prefs = kept }
    func days(_ n: Int, slip: Bool = false) -> Journey { var j = Journey(); for d in (s.today - n)..<s.today where n > 0 { j.days[d] = .init(ok: 9000) }; j.days[s.today] = .init(ok: 600, slip: slip); return j }
    let night = (1...9).map { Entry(at: start - Double($0) * 86_400 - 5400, app: "إكس", percent: 80, sensitive: true, kind: .warn) }
    let today = [Entry(at: start + span / 3, app: "سفاري", percent: 68, sensitive: false, kind: .warn), Entry(at: start + span * 2 / 3, app: "إكس", percent: 84, sensitive: true, kind: .warn), Entry(at: start + span * 0.95, app: "إكس", percent: 91, sensitive: true, kind: .lock)]
    let mine = s.recovery; defer { s.recovery = mine }; s.recovery = Recovery(reasons: ["أبي أنام مرتاح البال", "أبي أكون قدوة لعيالي"], waves: 8)
    func save<V: View>(_ v: V, _ name: String, _ w: CGFloat, _ h: CGFloat, dark: Bool = false) {
        let host = NSHostingView(rootView: v.environment(\.layoutDirection, .rightToLeft)); host.appearance = NSAppearance(named: dark ? .darkAqua : .aqua); host.frame = NSRect(x: 0, y: 0, width: w, height: h)
        let win = NSWindow(contentRect: host.frame, styleMask: .borderless, backing: .buffered, defer: false); win.contentView = host; win.appearance = host.appearance; host.layoutSubtreeIfNeeded(); RunLoop.main.run(until: Date() + 0.4)
        guard let rep = host.bitmapImageRepForCachingDisplay(in: host.bounds) else { return }; host.cacheDisplay(in: host.bounds, to: rep)
        try? rep.representation(using: .png, properties: [:])?.write(to: dir.appendingPathComponent(name + ".png"))
    }
    s.prefs = Prefs(); s.prefs.motion = false; s.preview(night + today, days(12))
    for (t, n, h) in [(Tab.today, "today", 960), (.journey, "journey", 1240), (.settings, "settings", 1900)] { Nav.shared.tab = t; save(Main(), n, 820, CGFloat(h)) }
    Nav.shared.tab = .today; save(Main(), "today-dark", 820, 960, dark: true)
    for n in [0, 1, 3, 90] { s.preview([], days(n)); save(Main(), "today-\(n)", 820, 760) }
    s.preview([], days(12, slip: true)); save(Main(), "today-slip", 820, 900); s.preview([], days(12))
    s.prefs.large = true; save(Main(), "today-large", 820, 960); s.prefs.large = false
    for (o, n) in [(Nav.Over.help, "help"), (.party(s.messages.stages[4]), "party"), (.stop(.scan), "stop"), (.welcome, "welcome")] { Nav.shared.over = o; save(Main(), n, 820, 720) }
    let c = Count(); c.value = 8
    save(Card(title: "غُض بصرك", text: "إذا تكرر، ينقفل التطبيق ربع ساعة.", stake: s.stake, count: c, button: "أغلق التطبيق", action: {}, second: "تنفّس معي"), "card-warn", 520, 340)
    save(Card(title: "وقفناها هنا", text: "انقفل إكس، وينفتح 9:56 م", verse: s.verses.first, stake: "ستريكك ما انكسر. القفل يبعدك عن المحتوى، وما يحكم عليك.", button: "دقيقة تنفّس", action: {}, second: "تمام"), "card-lock", 640, 460)
}

@MainActor func checkLock(_ bundle: String) {
    NSApplication.shared.setActivationPolicy(.accessory); NSApp.finishLaunching()
    func wait(_ s: Double, _ ok: () -> Bool) -> Bool { let end = Date() + s; while Date() < end { if let e = NSApp.nextEvent(matching: .any, until: Date() + 0.1, inMode: .default, dequeue: true) { NSApp.sendEvent(e) }; if ok() { return true } }; return false }
    func running() -> NSRunningApplication? { NSRunningApplication.runningApplications(withBundleIdentifier: bundle).first { !$0.isTerminated } }
    func check(_ ok: Bool, _ what: String) { print(ok ? "ok    " + what : "FAILED " + what); if !ok { exit(1) } }
    func launch() { NSWorkspace.shared.openApplication(at: NSWorkspace.shared.urlForApplication(withBundleIdentifier: bundle)!, configuration: .init()) }
    let engine = Engine(), r = Grades.Reading(score: 0.84, explicit: true, strongNow: true, part: "exposed"); launch()
    check(wait(20) { running()?.isFinishedLaunching == true }, "the app is open"); let app = running()!
    engine.found(r, app, Date()); check(Blocker.warnedBundle == bundle, "the warning is up")
    check(!Blocker.remind("تذكير", "تجربة", "تم") && Blocker.perScreen == 1, "a reminder waits while a warning is up"); Blocker.verse(Store.shared.verses[0]); check(Blocker.perScreen == 1 && Blocker.warnedBundle == bundle, "a verse does not cover a warning"); _ = wait(LockPolicy.graceSeconds + 0.5) { false }
    let shot = Process(); shot.executableURL = URL(fileURLWithPath: "/usr/sbin/screencapture"); shot.arguments = ["-x", "live-warning.png"]; try? shot.run(); shot.waitUntilExit()
    engine.found(r, app, Date()); engine.found(r, app, Date()); check(Blocker.lockedUntil(bundle) != nil, "locked"); check(Blocker.perScreen == 1 && Blocker.warnedBundle == nil, "the lock card took the warning's place"); check(!Blocker.remind("تذكير", "تجربة", "تم"), "a reminder waits for the lock card");
    check(Blocker.lockedUntil(bundle, now: Date() + 86_400) != nil, "a clock set forward does not open it"); check(wait(10) { running() == nil }, "the app was closed"); _ = wait(1) { false }
    // A real click beside the card puts it away; the test machine must allow clicks.
    if AXIsProcessTrusted() {
        for t in [CGEventType.leftMouseDown, .leftMouseUp] { CGEvent(mouseEventSource: nil, mouseType: t, mouseCursorPosition: CGPoint(x: 60, y: 300), mouseButton: .left)?.post(tap: .cghidEventTap); _ = wait(0.1) { false } }
        check(wait(3) { !Blocker.showing }, "one click puts the card away")
    } else { print("skipped: clicks are not allowed here") }
    launch(); check(wait(10) { running() != nil }, "opened again"); check(wait(15) { running() == nil }, "and closed again"); Blocker.dismiss()
    for _ in 1...30 { for v in Store.shared.verses.prefix(3) { Blocker.verse(v); _ = Blocker.remind("تذكير", "تجربة", "تم") } }; check(Blocker.perScreen == 1, "thirty quick rounds leave one card"); Blocker.dismiss(); check(Blocker.perScreen == 0, "and none after")
    check(Store.shared.verses.filter { !$0.audio.isEmpty }.allSatisfy { Reciter.file($0).map { $0.duration > 1 } ?? false }, "every recitation opens")
    print("screen permission:", Screen.permitted)
    if Screen.permitted { engine.start(); check(wait(40) { Store.shared.lastScan != nil }, "a real frame was checked") }
    exit(0)
}
