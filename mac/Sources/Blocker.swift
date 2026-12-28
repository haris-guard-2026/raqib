import AppKit
import AVFoundation
import CoreAudio
import SwiftUI

/// Raqib's warning and lock cards over every screen, and the 15-minute app lock. No image is kept.
@MainActor
enum Blocker {
    private static var windows: [NSWindow] = []
    static var showing: Bool { !windows.isEmpty }
    private static var ticker: Timer?
    private static let count = Count()
    private(set) static var warnedBundle: String?
    private static let defaultsKey = "held"

    // MARK: locks

    private static func held() -> [String: LockPolicy.Held] { UserDefaults.standard.data(forKey: defaultsKey).flatMap { try? JSONDecoder().decode([String: LockPolicy.Held].self, from: $0) } ?? [:] }
    private static func hold(_ all: [String: LockPolicy.Held]) { UserDefaults.standard.set(try? JSONEncoder().encode(all), forKey: defaultsKey) }
    static func lockedUntil(_ bundle: String?, now: Date = Date()) -> Date? {
        guard let bundle else { return nil }
        var all = held(); guard let h = all[bundle] else { return nil }
        let end = LockPolicy.end(h, now: now, boot: Store.boot, running: Store.running)
        // Counted by this run of the Mac from here on, so the clock is asked only once after a restart.
        if let end, h.boot != Store.boot { all[bundle] = .init(until: end, boot: Store.boot, ends: Store.running + end.timeIntervalSince(now)); hold(all) }
        if end == nil { all[bundle] = nil; hold(all) }
        return end
    }
    static func lock(_ bundle: String) -> Date {
        let until = Date().addingTimeInterval(LockPolicy.lockSeconds); var all = held()
        all[bundle] = .init(until: until, boot: Store.boot, ends: Store.running + LockPolicy.lockSeconds); hold(all)
        return until
    }

    /// Hidden at once, then asked to quit. It has five seconds to save its work before it is forced.
    static func quit(_ app: NSRunningApplication) {
        guard app.processIdentifier != ProcessInfo.processInfo.processIdentifier else { return }
        app.hide(); app.terminate()
        DispatchQueue.main.asyncAfter(deadline: .now() + 5) { if !app.isTerminated { app.forceTerminate() } }
    }

    // MARK: cards. One at a time, always: showing a card takes the last one away, and a reminder waits for an empty screen.

    /// A detection: a countdown across the top of each screen, leaving the app usable so the scanner
    /// keeps seeing it. [expired] runs at zero; the app is not locked then.
    static func warn(app: NSRunningApplication, seconds: Int, locks: Bool, stake: String?, closed: @escaping (_ help: Bool) -> Void, expired: @escaping () -> Void) {
        dismiss(); warnedBundle = app.bundleIdentifier; count.value = seconds; count.of = seconds
        let leave = { (help: Bool) in dismiss(); quit(app); closed(help) }
        show(Card(title: "غُض بصرك", text: locks ? "إذا تكرر، ينقفل التطبيق ربع ساعة." : "", stake: stake, count: count, button: "أغلق التطبيق", action: { leave(false) }, second: "تنفّس معي", other: { leave(true) }), compact: true)
        ticker = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { timer in
            MainActor.assumeIsolated {
                guard warnedBundle == app.bundleIdentifier else { timer.invalidate(); return }
                count.value -= 1
                if count.value <= 0 { dismiss(); expired() }
            }
        }
    }
    static func locked(_ name: String, until: Date, verse: Verse?, help: @escaping () -> Void) {
        dismiss()
        show(Card(title: "وقفناها هنا", text: "انقفل \(name)، وينفتح \(clock(until))", verse: verse, stake: "ستريكك ما انكسر. القفل يبعدك عن المحتوى، وما يحكم عليك.", button: "دقيقة تنفّس", action: { dismiss(); help() }, second: "تمام", other: dismiss), compact: false)
        finish(verse, silent: 10)
    }
    static func verse(_ v: Verse) {
        guard warnedBundle == nil else { return }
        dismiss(); show(Card(title: "سورة \(v.ref)", text: "", verse: v, named: true, button: "تمام", action: dismiss), compact: false); finish(v, silent: 30)
    }
    /// A small card for the reminders. False when something else is on the screen; it is asked again later.
    static func remind(_ title: String, _ text: String, _ button: String, _ action: @escaping () -> Void = {}, second: String? = nil, other: @escaping () -> Void = {}) -> Bool {
        guard !showing else { return false }
        show(Card(title: title, text: text, button: button, action: { dismiss(); action() }, second: second, other: { dismiss(); other() }), compact: true); close(after: 45); return true
    }
    /// A locked app was opened again: it is closed, with the time it opens.
    static func enforce(_ app: NSRunningApplication) -> Bool {
        guard let until = lockedUntil(app.bundleIdentifier) else { return false }
        quit(app)
        if !showing { show(Card(title: "التطبيق مقفول", text: "ينفتح \(clock(until))", button: "تمام", action: dismiss), compact: false); close(after: 5) }
        return true
    }
    static func dismiss() {
        ticker?.invalidate(); ticker = nil; warnedBundle = nil; Reciter.stop()
        windows.forEach { $0.orderOut(nil) }; windows.removeAll()
    }
    /// Recites once the app has had a moment to go away, and keeps the card up until the end.
    private static func finish(_ v: Verse?, silent: Double) {
        guard let v else { return close(after: silent) }
        let mine = windows.first
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) {
            guard let mine, windows.first === mine else { return }
            close(after: max(20, (Store.shared.prefs.sound ? Reciter.play(v) : nil).map { $0 + 3 } ?? 30))
        }
    }
    private static func close(after seconds: Double) {
        let mine = windows.first
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds) { if let mine, windows.first === mine { dismiss() } }
    }
    static func clock(_ date: Date) -> String {
        let f = DateFormatter(); f.locale = Locale(identifier: "ar@numbers=latn"); f.dateFormat = "h:mm a"; return f.string(from: date)
    }
    private static func show(_ card: Card, compact: Bool) {
        for screen in NSScreen.screens {
            // A compact card is no larger than what it shows; the rest of the screen stays usable.
            let v = screen.visibleFrame, width = min(520, v.width - 40)
            let root = Hosting(rootView: Group { if compact { card.frame(width: width) } else { ZStack { LinearGradient(colors: [Color(hex: 0x061A22), Color(hex: 0x0F3A49)], startPoint: .top, endPoint: .bottom).onTapGesture(perform: dismiss); card.frame(maxWidth: 640) } } }.environment(\.layoutDirection, .rightToLeft).environment(\.colorScheme, .dark))
            let height = compact ? min(root.fittingSize.height, v.height - 40) : 0
            let frame = compact ? NSRect(x: v.midX - width / 2, y: v.maxY - height - 12, width: width, height: height) : screen.frame
            let w = NSPanel(contentRect: frame, styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: false)
            w.level = .screenSaver; w.isOpaque = false; w.backgroundColor = .clear; w.hidesOnDeactivate = false; w.isReleasedWhenClosed = false
            w.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary, .stationary]
            w.contentView = root; w.setFrame(frame, display: true); w.orderFrontRegardless(); windows.append(w)
        }
    }
    /// How many cards are up on each screen; the tests check it is never more than one.
    static var perScreen: Int { NSScreen.screens.isEmpty ? 0 : NSApp.windows.filter { $0 is NSPanel && $0.level == .screenSaver && $0.isVisible }.count / NSScreen.screens.count }
}

/// Plays the recitation of a verse from the app itself. The Mac's volume is never touched, and nothing plays during a call.
@MainActor
enum Reciter {
    private static var player: AVAudioPlayer?
    static func file(_ v: Verse) -> AVAudioPlayer? {
        v.audio.isEmpty ? nil : Bundle.main.url(forResource: v.audio, withExtension: "mp3", subdirectory: "ayat").flatMap { try? AVAudioPlayer(contentsOf: $0) }
    }
    /// The length in seconds when it started; nil when it stays silent.
    static func play(_ v: Verse) -> TimeInterval? {
        stop()
        guard !inCall, let p = file(v) else { return nil }
        player = p; return p.play() ? p.duration : nil
    }
    static func stop() { player?.stop(); player = nil }
    /// The microphone is in use, as in a call.
    private static var inCall: Bool {
        func read<T>(_ object: AudioObjectID, _ selector: AudioObjectPropertySelector, _ value: T) -> T? {
            var address = AudioObjectPropertyAddress(mSelector: selector, mScope: kAudioObjectPropertyScopeGlobal, mElement: kAudioObjectPropertyElementMain)
            var out = value, size = UInt32(MemoryLayout<T>.size)
            return AudioObjectGetPropertyData(object, &address, 0, nil, &size, &out) == noErr ? out : nil
        }
        guard let mic = read(AudioObjectID(kAudioObjectSystemObject), kAudioHardwarePropertyDefaultInputDevice, AudioObjectID(0)), mic != 0 else { return false }
        return (read(mic, kAudioDevicePropertyDeviceIsRunningSomewhere, UInt32(0)) ?? 0) != 0
    }
}

/// These cards never take the keyboard, and macOS drops the first click on such a window unless the view asks for it.
private final class Hosting<V: View>: NSHostingView<V> { override func acceptsFirstMouse(for event: NSEvent?) -> Bool { true } }

final class Count: ObservableObject { @Published var value = 0; var of = 10 }

/// The one look of every card.
struct Card: View {
    var title: String, text: String, verse: Verse? = nil, named = false, stake: String? = nil, count: Count? = nil, button: String, action: () -> Void, second: String? = nil, other: () -> Void = {}
    var body: some View {
        let p = Palette.night
        VStack(spacing: 14) {
            Text(title).font(.head(24)).foregroundStyle(.white)
            if let count { Ring(count: count) }
            if !text.isEmpty { Text(text).font(.body(16)).foregroundStyle(Color(hex: 0xC5D6DC)) }
            if let verse {
                Text("﴿\(verse.text)﴾").font(.body(verse.text.count > 200 ? 20 : 25)).lineSpacing(10).foregroundStyle(.white)
                if !named { Text(verse.ref).font(.body(14)).foregroundStyle(p.muted) }
            }
            if let stake { Text(stake).font(.body(15)).foregroundStyle(.white).padding(.horizontal, 16).padding(.vertical, 10).frame(maxWidth: .infinity).background(.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 14)) }
            HStack(spacing: 10) {
                key(button, fill: true, action)
                if let second { key(second, fill: false, other) }
            }.fixedSize(horizontal: second == nil, vertical: true)
        }
        .fixedSize(horizontal: false, vertical: true).multilineTextAlignment(.center).padding(22).frame(maxWidth: .infinity)
        .background(Color(hex: 0x0C2A36), in: RoundedRectangle(cornerRadius: 26))
    }
    private func key(_ t: String, fill: Bool, _ run: @escaping () -> Void) -> some View {
        Button(action: run) { Text(t).font(.strong(15)).foregroundStyle(fill ? Color(hex: 0x061A22) : .white).padding(.horizontal, 26).padding(.vertical, 10).frame(maxWidth: .infinity)
            .background(fill ? Palette.night.saffron : .clear, in: RoundedRectangle(cornerRadius: 12)).overlay(RoundedRectangle(cornerRadius: 12).stroke(.white.opacity(fill ? 0 : 0.3), lineWidth: 1.5)).contentShape(Rectangle()) }.buttonStyle(.plain)
    }
    private struct Ring: View {
        @ObservedObject var count: Count
        var body: some View {
            ZStack {
                Circle().stroke(.white.opacity(0.14), lineWidth: 7)
                Circle().trim(from: 0, to: CGFloat(count.value) / CGFloat(max(1, count.of))).stroke(Palette.night.saffron, style: StrokeStyle(lineWidth: 7, lineCap: .round)).rotationEffect(.degrees(-90)).animation(.linear(duration: 1), value: count.value)
                Text("\(count.value)").font(.head(36)).foregroundStyle(Palette.night.saffron).monospacedDigit()
            }.frame(width: 92, height: 92)
        }
    }
}
