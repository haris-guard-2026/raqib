import Foundation

var failed = 0
func check(_ ok: Bool, _ what: String) { if !ok { failed += 1; print("FAILED:", what) } }
let core = URL(fileURLWithPath: CommandLine.arguments[1])
func json(_ n: String) -> [String: Any] { try! JSONSerialization.jsonObject(with: Data(contentsOf: core.appendingPathComponent(n))) as! [String: Any] }
let shared = json("rules.json")
func n(_ k: String) -> Double { (shared[k] as! NSNumber).doubleValue }
check(try! JSONDecoder().decode(Grades.Rules.self, from: Data(contentsOf: core.appendingPathComponent("rules.json"))) == Grades.Rules(), "shared numbers")
check(abs(n("floor") - Double(Grades.floor)) < 1e-6 && abs(n("bare") - Double(Grades.bare)) < 1e-6 && abs(n("pair") - Double(Grades.pair)) < 1e-6, "floors")
check(Int(n("warnSeconds")) == LockPolicy.warnSeconds && Int(n("shortWarnSeconds")) == LockPolicy.shortWarnSeconds && Int(n("hitsToLock")) == LockPolicy.hitsToLock && n("returnWindowSec") == LockPolicy.returnWindow && n("graceSeconds") == LockPolicy.graceSeconds && n("lockMin") * 60 == LockPolicy.lockSeconds && n("delayHours") * 3600 == Delay.wait && n("confirmHours") * 3600 == Delay.confirm && n("dayMissMin") * 60 == Journey.allowed, "times")
check(Int(n("verseHits")) == Grades.VersePlan.needed && n("verseWindowMin") * 60 == Grades.VersePlan.window, "verse")

let v = json("rule-vectors.json"), rules = try! JSONDecoder().decode(Grades.Rules.self, from: JSONSerialization.data(withJSONObject: (v["rules"] as! [String: Any]).merging(["gate": 0.35, "cover": 0.65]) { a, _ in a }))
for c in v["cases"] as! [[String: Any]] {
    var t = Grades.Tracker(), sum = [0, 0, 0, 0, 0]
    for h in c["hits"] as! [[String: Any]] {
        let k: Grades.Kind = ["warn": .warn, "lock": .lock][h["k"] as? String ?? ""] ?? .seen
        let o = t.add(at: (h["t"] as! NSNumber).doubleValue, score: (h["s"] as! NSNumber).floatValue, explicit: h["x"] as? Bool ?? false, kind: k, rules)
        sum = zip(sum, [o.weak, o.possible, o.episodes, o.locks, o.confirmed]).map(+)
    }
    let e = c["expect"] as! [String: Int]; check(sum == ["weak", "possible", "episodes", "locks", "confirmed"].map { e[$0]! }, c["name"] as! String)
}
func read(_ p: [Int: Float]) -> Grades.Reading? { var a = [Float](repeating: 0, count: 18); p.forEach { a[$0] = $1 }; return Grades.read(a, explicit: 0) }
check(read([NudeRule.fBreastExposed: 0.8])?.explicit == true && read([NudeRule.bellyExposed: 0.3]) == nil, "nudity")
check(read([NudeRule.fBreastCovered: 0.52, NudeRule.bellyExposed: 0.55])?.strongNow == true && read([NudeRule.bellyExposed: 0.6])?.strongNow == false, "swimwear pair")
check(read([NudeRule.bellyExposed: 0.8, NudeRule.fBreastExposed: 0.3])?.explicit == true, "nudity behind a belly")
let t0 = Date(); let (a, w) = LockPolicy.step(app: "x", now: t0, .init()), (b, w2) = LockPolicy.step(app: "x", now: t0 + 5, w)
let early = LockPolicy.step(app: "x", now: t0 + 2, w)
check(early.0 == .wait && early.1 == w, "the first seconds do not count")
let (_, short) = LockPolicy.step(app: "x", now: t0 + 60, w); check(LockPolicy.step(app: "x", now: t0 + 62.5, short).0 == .wait && LockPolicy.step(app: "x", now: t0 + 65, short).0 == .lock, "nor in the short warning")
check(a == .warn && b == .wait && LockPolicy.step(app: "x", now: t0 + 7, w2).0 == .lock && LockPolicy.step(app: "x", now: t0 + 60, w).0 == .warnShort, "warn then lock")
check(!LockPolicy.lockable("com.apple.finder") && !LockPolicy.lockable("app.raqib.mac") && LockPolicy.lockable("com.apple.Safari"), "never locked")
let own = { (all: [Owner.Win], x: Double) in Owner.pick(all, screen: (x, 0, 1000, 600), lockable: { $0 != 1 }) }
check(own([.init(pid: 1, x: 0, y: 0, w: 1000, h: 600), .init(pid: 2, x: 0, y: 0, w: 900, h: 600)], 0) == 2, "behind a window that is never locked")
check(own([.init(pid: 3, x: 0, y: 0, w: 1000, h: 600), .init(pid: 4, x: 1000, y: 0, w: 1000, h: 600)], 1000) == 4, "the app on the other screen")
check(own([.init(pid: 5, x: 0, y: 0, w: 200, h: 200), .init(pid: 6, x: 0, y: 0, w: 900, h: 600)], 0) == 6 && own([], 0) == nil, "a small window is not the owner")
var d = Delay(); d.tick(boot: "a", uptime: 100); d.ask(.scan, "false"); d.tick(boot: "a", uptime: 100 + 3600 * 23); check(d.take(.scan) == nil, "23 hours"); d.tick(boot: "b", uptime: 1800); check(d.take(.scan) == nil, "a restart does not finish it")
d.tick(boot: "b", uptime: 1800 * 2 + 1); var late = d; check(d.take(.scan)?.to == "false" && d.requests.isEmpty, "24 running hours, then a yes"); late.tick(boot: "b", uptime: 3601 + 7000); check(late.requests.count == 1, "it still asks"); late.tick(boot: "b", uptime: 3601 + 7300); check(late.requests.isEmpty, "no answer in two hours drops it")
var gap = Delay(); gap.tick(boot: "a", uptime: 0); gap.ask(.quit, "true"); gap.tick(boot: "a", uptime: 90 * 3600); check(gap.requests.first?.ready == true, "a long gap still leaves the two hours to answer")
let held = LockPolicy.Held(until: t0 + 900, boot: "a", ends: 1900)
check(LockPolicy.end(held, now: t0 + 86_400, boot: "a", running: 1300) == t0 + 86_400 + 600 && LockPolicy.end(held, now: t0 - 86_400, boot: "a", running: 1901) == nil, "changing the clock does not move the lock")
check(LockPolicy.end(held, now: t0 + 300, boot: "b", running: 5) == t0 + 900 && LockPolicy.end(held, now: t0 + 901, boot: "b", running: 5) == nil && LockPolicy.end(held, now: t0 - 9999, boot: "b", running: 5) == t0 - 9999 + 900, "after a restart the clock decides, for 15 minutes at most")
for c in json("journey-vectors.json")["cases"] as! [[String: Any]] {
    var j = Journey(); let name = c["name"] as! String, today = c["today"] as! Int, e = c["expect"] as! [String: Any]
    for t in c["ticks"] as! [[Any]] {
        if t[0] is String { j.slip(local: (t[1] as! NSNumber).doubleValue); continue }
        j.tick(local: (t[0] as! NSNumber).doubleValue, boot: t[1] as! String, uptime: (t[2] as! NSNumber).doubleValue, ["watch": .watch, "blind": .blind][t[3] as! String] ?? .idle)
    }
    let s = j.stats(today: today); check(s.streak == e["streak"] as! Int && s.best == e["best"] as! Int && s.total == e["total"] as! Int, "\(name): \(s)")
    for (d, k) in e["kinds"] as! [String: String] { check(j.kind(Int(d)!).rawValue == k, "\(name): day \(d) is \(j.kind(Int(d)!))") }
    check(try! JSONDecoder().decode(Journey.self, from: JSONEncoder().encode(j)) == j, "\(name): remembered")
}
let at = { (h: Int, m: Int) in Double(200 * 86_400 + h * 3600 + m * 60) }
check(Nudge.due(local: at(7, 5), morning: 7, night: 22, hard: nil, done: [:]) == .morning && Nudge.due(local: at(7, 5), morning: 7, night: 22, hard: nil, done: ["morning": 200]) == nil && Nudge.due(local: at(8, 1), morning: 7, night: 22, hard: nil, done: [:]) == nil, "the morning, once")
check(Nudge.due(local: at(21, 46), morning: 7, night: 22, hard: 22, done: [:]) == .hard && Nudge.due(local: at(22, 1), morning: 7, night: 22, hard: 22, done: ["hard": 200]) == .night && Nudge.due(local: at(23, 50), morning: -1, night: -1, hard: 0, done: [:]) == .hard && Nudge.due(local: at(22, 5), morning: -1, night: -1, hard: nil, done: [:]) == nil, "the hard hour, a quarter before")
check(HardHour.start([0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 5]) == 22 && HardHour.start([0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 4]) == nil && HardHour.start([1, 1, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0]) == nil, "enough to tell")
var r = Recovery(); r.add(reason: "  أهلي "); r.add(reason: "أهلي"); check(r.reasons == ["أهلي"], "reasons")
let texts = try! JSONDecoder().decode(Messages.self, from: Data(contentsOf: core.appendingPathComponent("messages.json")))
check(texts.stages.map(\.day) == [0, 1, 3, 7, 14, 30, 60, 90] && texts.stage(0) == 0 && texts.stage(13) == 3 && texts.stage(400) == 7 && texts.plans.count > 1 && texts.privacy.count > 3, "stages and texts")
var p = Grades.VersePlan(); p.hit(0, sensitive: true); p.hit(1, sensitive: true); p.hit(2, sensitive: false); check(!p.due(2), "two are not enough"); p.hit(3, sensitive: true); check(p.due(3), "three are"); p.played(3); for i in 4...7 { p.hit(Double(i), sensitive: true) }; check(!p.due(8), "one verse in ten minutes")
let ayat = try! JSONDecoder().decode([Verse].self, from: Data(contentsOf: core.appendingPathComponent("ayat.json"))); check(ayat.count == 40, "verses")
check(ayat.allSatisfy { $0.audio.isEmpty || FileManager.default.fileExists(atPath: core.appendingPathComponent("ayat/\($0.audio).mp3").path) }, "every recitation is there")
let shown = gregorianDay(ISO8601DateFormatter().date(from: "2026-12-27T09:00:00Z")!); check(shown.contains("27") && shown.contains("ديسمبر"), "the date is Gregorian on any Mac: " + shown)
print(failed == 0 ? "all passed" : "\(failed) failed"); exit(failed == 0 ? 0 : 1)
