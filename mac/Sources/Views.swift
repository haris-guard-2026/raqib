import AppKit
import SwiftUI

// The identity, the same colours as design/mockup-2.html.
struct Palette {
    let bg, card, ink, muted, line, brand, on, soft, saffron, lock: Color
    static let day = Palette(bg: .init(hex: 0xEEF3F5), card: .white, ink: .init(hex: 0x0C2A36), muted: .init(hex: 0x5A717B), line: .init(hex: 0xD3DEE2), brand: .init(hex: 0x0F4C5F), on: .white, soft: .init(hex: 0xDCEBEF), saffron: .init(hex: 0xE09F1F), lock: .init(hex: 0xB93C2A))
    static let night = Palette(bg: .init(hex: 0x0A252F), card: .init(hex: 0x103441), ink: .init(hex: 0xE9F2F4), muted: .init(hex: 0x93ADB6), line: .init(hex: 0x1F4654), brand: .init(hex: 0x7CC3D6), on: .init(hex: 0x06222C), soft: .init(hex: 0x174452), saffron: .init(hex: 0xF2B845), lock: .init(hex: 0xEE7D68))
}
extension Color { init(hex: UInt32) { self.init(.sRGB, red: Double(hex >> 16 & 255) / 255, green: Double(hex >> 8 & 255) / 255, blue: Double(hex & 255) / 255) } }
extension Font {
    /// Everything grows together when larger text is chosen.
    @MainActor static var grow: CGFloat { Store.shared.prefs.large ? 1.16 : 1 }
    @MainActor static func head(_ s: CGFloat) -> Font { .custom("Alexandria", size: s * grow).weight(.bold) }
    @MainActor static func body(_ s: CGFloat = 14.5) -> Font { .custom("IBMPlexSansArabic-Regular", size: s * grow) }
    @MainActor static func strong(_ s: CGFloat = 14.5) -> Font { .custom("IBMPlexSansArabic-SemiBold", size: s * grow) }
}
private struct PaletteKey: EnvironmentKey { static let defaultValue = Palette.day }
extension EnvironmentValues { var palette: Palette { get { self[PaletteKey.self] } set { self[PaletteKey.self] = newValue } } }

enum Tab: String, CaseIterable { case today = "اليوم", journey = "رحلتي", settings = "الإعدادات" }
/// Where the window is. What covers it is one thing at a time.
@MainActor final class Nav: ObservableObject {
    enum Over: Equatable { case help, party(Stage), stop(Delay.What), welcome }
    static let shared = Nav(); @Published var tab = Tab.today; @Published var over: Over?
    /// Set by the app: brings the window to the front.
    var show: () -> Void = {}
    func open(_ t: Tab) { over = nil; tab = t; show() }
    func help() { over = .help; show() }
}

struct Main: View {
    @Environment(\.colorScheme) private var scheme
    @ObservedObject private var nav = Nav.shared
    @ObservedObject private var s = Store.shared
    var body: some View {
        let p = (s.prefs.look == .system ? scheme == .dark : s.prefs.look == .dark) ? Palette.night : .day
        ZStack {
            HStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("رقيب").font(.head(20)).foregroundStyle(p.brand).padding(.horizontal, 12).padding(.bottom, 10)
                    ForEach(Tab.allCases, id: \.self) { t in
                        Button { nav.tab = t } label: {
                            Text(t.rawValue).font(t == nav.tab ? .strong() : .body()).foregroundStyle(t == nav.tab ? p.brand : p.muted).frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.horizontal, 12).padding(.vertical, 9).background(t == nav.tab ? p.soft : .clear, in: RoundedRectangle(cornerRadius: 10)).contentShape(Rectangle())
                        }.buttonStyle(.plain)
                    }
                    Spacer()
                }.padding(16).padding(.top, 14).frame(width: 170).background(p.card)
                Rectangle().fill(p.line).frame(width: 1)
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        switch nav.tab { case .today: Today(); case .journey: JourneyView(); case .settings: SettingsView() }
                    }.padding(24).frame(maxWidth: 620).frame(maxWidth: .infinity)
                }.id(nav.tab)
            }.accessibilityHidden(nav.over != nil).disabled(nav.over != nil)
            if let over = nav.over {
                Group {
                    switch over {
                    case .help: Help()
                    case .party(let g): Party(stage: g)
                    case .stop(let what): Stopping(what: what)
                    case .welcome: Welcome()
                    }
                }.frame(maxWidth: .infinity, maxHeight: .infinity).environment(\.palette, .night).foregroundStyle(.white).transition(.opacity)
            }
        }
        .animation(s.prefs.motion ? .easeInOut(duration: 0.3) : nil, value: nav.over)
        .id(s.prefs.large)
        .frame(minWidth: 720, minHeight: 580).background(p.bg).foregroundStyle(p.ink).font(.body())
        .environment(\.palette, p).environment(\.layoutDirection, .rightToLeft).environment(\.locale, Locale(identifier: "ar@numbers=latn"))
    }
}

private struct Panel<C: View>: View {
    var tint: Color? = nil; @ViewBuilder var content: C
    @Environment(\.palette) private var p
    var body: some View { VStack(alignment: .leading, spacing: 9) { content }.padding(16).frame(maxWidth: .infinity, alignment: .leading).background(tint ?? p.card, in: RoundedRectangle(cornerRadius: 18)) }
}
private struct Quiet: View { let t: String; init(_ t: String) { self.t = t }; @Environment(\.palette) private var p; var body: some View { Text(t).font(.body(13)).foregroundStyle(p.muted).fixedSize(horizontal: false, vertical: true) } }
private struct Act: View {
    let t: String, main: Bool, run: () -> Void
    init(_ t: String, main: Bool = false, _ run: @escaping () -> Void) { self.t = t; self.main = main; self.run = run }
    @Environment(\.palette) private var p
    var body: some View {
        Button(action: run) {
            Text(t).font(.strong()).foregroundStyle(main ? p.on : p.ink).frame(maxWidth: .infinity).padding(.vertical, 9)
                .background(main ? p.brand : .clear, in: RoundedRectangle(cornerRadius: 11)).overlay(RoundedRectangle(cornerRadius: 11).stroke(main ? .clear : p.muted.opacity(0.5), lineWidth: 1.5)).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }
}
/// A destructive button that asks once more in place.
private struct Sure: View { let t: String; let run: () -> Void; @State private var sure = false; var body: some View { Act(sure ? "أكيد؟" : t) { if sure { run() }; sure.toggle() } } }


/// The eyelid as a horizon: the sun rises behind it with the streak, and the seven lashes are the last seven days.
struct Sky: View {
    let streak: Int, kinds: [Journey.Kind], stages: [Stage], date: String
    @ObservedObject private var s = Store.shared
    @State private var up = false
    private static let skies: [(UInt32, UInt32)] = [(0x061A22, 0x0C2A36), (0x071E2A, 0x14404F), (0x0A2738, 0x2B5566), (0x0F3247, 0x6B5A63), (0x12425A, 0xA8693F), (0x12526A, 0xB9792F), (0x0F5F7A, 0xA97C2C), (0x0F6785, 0xB88A2C)]
    private static func at(_ t: Double) -> CGPoint { let a = (1 - t) * (1 - t), b = 2 * t * (1 - t), c = t * t; return CGPoint(x: a * 300 + b * 165 + c * 30, y: a * 92 + b * 176 + c * 92) }
    static func lid() -> Path { Path { $0.move(to: CGPoint(x: 300, y: 92)); $0.addQuadCurve(to: CGPoint(x: 30, y: 92), control: CGPoint(x: 165, y: 176)) } }
    private struct Above: Shape { func path(in r: CGRect) -> Path { var p = Path(CGRect(x: -60, y: -60, width: 450, height: 152)); p.addPath(Sky.lid()); return p } }
    var body: some View {
        let i = max(0, min(stages.count - 1, stages.lastIndex { streak >= $0.day } ?? 0)), next = i + 1 < stages.count ? stages[i + 1] : nil
        let part = next.map { Double(streak - stages[i].day) / Double($0.day - stages[i].day) } ?? 1
        let rise = streak == 0 ? 98 : max(-8, 40 - Double(i) * 6.5 - part * 5), sky = Self.skies[min(i, 7)]
        VStack(spacing: 4) {
            HStack { Text(date); Spacer(); Text(stages.isEmpty ? "" : stages[i].name).font(.strong(13)).padding(.horizontal, 12).padding(.vertical, 4).background(.black.opacity(0.22), in: Capsule()) }.font(.body(13))
            ZStack(alignment: .topLeading) {
                ZStack {
                    Circle().fill(RadialGradient(colors: [Color(hex: 0xFFD987), Color(hex: 0xF2B845).opacity(0.5), Color(hex: 0xF2B845).opacity(0)], center: .center, startRadius: 0, endRadius: 92)).frame(width: 184, height: 184)
                    Circle().fill(Color(hex: 0xF2B845)).frame(width: 94, height: 94)
                }.position(x: 165, y: 82 + (up || !s.prefs.motion ? rise : 110)).clipShape(Above())
                Self.lid().stroke(.white, style: StrokeStyle(lineWidth: 7, lineCap: .round))
                ForEach(0..<7, id: \.self) { k in
                    let t = 0.14 + Double(k) * 0.12, o = Self.at(t), dx = -270.0, dy = 168 * (1 - 2 * t), l = hypot(dx, dy), kind = k < kinds.count ? kinds[k] : .off
                    Path { $0.move(to: CGPoint(x: o.x + dy / l * 11, y: o.y - dx / l * 11)); $0.addLine(to: CGPoint(x: o.x + dy / l * 27, y: o.y - dx / l * 27)) }
                        .stroke(kind == .kept ? Color(hex: 0xF2B845) : .white.opacity(kind == .slip ? 0.75 : 0.28), style: StrokeStyle(lineWidth: 7, lineCap: .round))
                }
                Text("\(streak)").font(.custom("Alexandria", size: 54).weight(.bold)).foregroundStyle(streak > 0 ? Color(hex: 0x0C2A36) : .white).position(x: 165, y: streak > 0 ? min(100, 82 + rise) : 88)
            }.frame(width: 330, height: 172).environment(\.layoutDirection, .leftToRight)
            Text(Words.unit(streak)).font(.strong(16))
            if let next {
                Text("\(Words.left(next.day - streak)) وتوصل \(next.name)").font(.body(13.5)).padding(.top, 6)
                GeometryReader { g in Capsule().fill(.white.opacity(0.2)).overlay(alignment: .leading) { Capsule().fill(Color(hex: 0xF2B845)).frame(width: g.size.width * max(0.04, part)) } }.frame(height: 7)
            } else { Text("كمّلت التسعين بفضل الله. خلّك ثابت.").font(.body(13.5)).padding(.top, 6) }
        }.padding(20).frame(maxWidth: .infinity).foregroundStyle(.white)
            .background(LinearGradient(colors: [Color(hex: sky.0), Color(hex: sky.1)], startPoint: .top, endPoint: .bottom), in: RoundedRectangle(cornerRadius: 22))
            .accessibilityElement(children: .ignore).accessibilityLabel("\(streak) \(Words.unit(streak))")
            .onAppear { withAnimation(.spring(duration: 1.2)) { up = true } }
    }
}

private struct Today: View {
    @ObservedObject private var s = Store.shared
    @ObservedObject private var nav = Nav.shared
    @Environment(\.palette) private var p
    var body: some View {
        TimelineView(.periodic(from: .now, by: 5)) { _ in
            let now = Date(), start = Calendar.current.startOfDay(for: now), day = s.log.filter { $0.at >= start }, hits = day.filter { $0.kind != .seen }, weak = day.count - hits.count
            let j = s.stats, today = s.today
            VStack(spacing: 12) {
                Sky(streak: j.streak, kinds: (0..<7).map { k in let d = today - 6 + k; let x = s.journey.kind(d); return d == today && x != .slip ? .off : x }, stages: s.messages.stages, date: gregorianDay(now)).padding(.top, 10)
                if !Screen.permitted {
                    Panel(tint: p.saffron.opacity(0.22)) {
                        Text("باقي خطوة ويشتغل رقيب").font(.head(17))
                        Text("رقيب يحتاج صلاحية «تسجيل الشاشة» عشان يفحصها داخل جهازك. كل لقطة تنمسح بعد فحصها، ولا ينحفظ ولا يطلع شي. بعد ما تفعّلها أعد تشغيل رقيب.").fixedSize(horizontal: false, vertical: true)
                        Act("افتح الصلاحية", main: true) { if !CGRequestScreenCaptureAccess() { NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_ScreenCapture")!) } }
                    }
                } else if !s.scanning { Panel(tint: p.saffron.opacity(0.22)) { Text("الرصد موقف").font(.head(17)); Text("اليوم ما ينحسب إلا ورقيب شغّال. رجّعه من الإعدادات.") } }
                else if s.journey.kind(today) == .partial { Panel(tint: p.saffron.opacity(0.22)) { Text("يوم ناقص").font(.head(17)); Text("اشتغل الجهاز اليوم أكثر من ربع ساعة بدون رقيب، فما ينحسب. ستريكك باقي مثل ما هو.") } }
                if s.slipped {
                    Panel {
                        Text("باب التوبة مفتوح").font(.head(17)); Text("استغفر وابدأ من الآن. أيام ثباتك السابقة (\(j.total)) باقية في رحلتك.")
                        VStack(spacing: 2) { Text("«احْرِصْ عَلَى مَا يَنْفَعُكَ، وَاسْتَعِنْ بِاللهِ وَلَا تَعْجِزْ»").font(.body(18)); Quiet("رواه مسلم 2664") }.frame(maxWidth: .infinity)
                    }
                } else if j.streak > 1 && j.streak == j.best { Panel { Text("هذا أطول ستريك لك").font(.head(17)); Text("الحمد لله اللي أعانك. خلّك ثابت.") } }
                let set = s.prefs.planDay == today
                Panel(tint: set ? p.soft : nil) {
                    HStack(spacing: 12) {
                        VStack(alignment: .leading, spacing: 2) { Text(set ? "خطتك جاهزة" : "خطة اليوم").font(.head(17)); Quiet("إذا جتني الرغبة، \(s.plan).") }
                        Spacer()
                        if !set { Act("غيّرها") { s.prefs.plan = (s.prefs.plan + 1) % max(1, s.messages.plans.count) }.frame(width: 84); Act("اعتمدها", main: true) { s.prefs.planDay = today }.frame(width: 96) }
                    }
                }
                Button { nav.help() } label: {
                    HStack(spacing: 14) { Circle().fill(Palette.night.saffron).frame(width: 36, height: 36); VStack(alignment: .leading, spacing: 0) { Text("ساعدني الآن").font(.strong(15.5)); Text("دقيقة تنفّس، وبعدها خطوة وحدة").font(.body(13)).opacity(0.85) }; Spacer() }
                        .foregroundStyle(p.on).padding(15).background(p.brand, in: RoundedRectangle(cornerRadius: 18)).contentShape(Rectangle())
                }.buttonStyle(.plain)
                Panel { HStack { fact(j.best, "أطول ستريك"); Rectangle().fill(p.line).frame(width: 1, height: 38); fact(j.total, "كل أيام ثباتك"); Rectangle().fill(p.line).frame(width: 1, height: 38); fact(s.recovery.waves, "مرات ثبتّ فيها") } }
                Panel {
                    HStack { Text(hits.isEmpty ? "ما فيه رصد اليوم" : count(hits.count)).font(.head(17)); Spacer(); Quiet(!Screen.permitted || !s.scanning ? "الفحص متوقف" : ago(s.lastScan)) }
                    ForEach(Array(hits.reversed().prefix(30).enumerated()), id: \.offset) { _, e in
                        HStack(spacing: 12) {
                            Quiet(Blocker.clock(e.at)); Text(e.app).font(.strong()).lineLimit(1); Spacer(); Quiet("\(e.percent)%")
                            Text(e.kind == .lock ? "قفل" : e.sensitive ? "حساسة" : "لباس").font(.strong(12.5)).frame(width: 62).padding(.vertical, 3).background(color(e).opacity(0.2), in: RoundedRectangle(cornerRadius: 9))
                        }
                    }
                    if weak > 0 { Quiet("ومعها \(weak) إشارة ضعيفة ما وصلت للتنبيه") }
                }
            }
        }
    }
    private func fact(_ n: Int, _ t: String) -> some View { VStack(spacing: 0) { Text("\(n)").font(.head(22)); Quiet(t) }.frame(maxWidth: .infinity) }
    private func color(_ e: Entry) -> Color { e.kind == .lock ? p.lock : e.sensitive ? p.saffron : p.brand }
    private func count(_ n: Int) -> String { n == 1 ? "رصد واحد اليوم" : n == 2 ? "رصدين اليوم" : n <= 10 ? "\(n) رصودات اليوم" : "\(n) رصد اليوم" }
    private func ago(_ d: Date?) -> String { guard let d else { return "ما بدأ الفحص للحين" }; let m = Int(Date().timeIntervalSince(d) / 60); return m < 1 ? "آخر فحص قبل لحظات" : "آخر فحص قبل \(m) د" }
}

private struct JourneyView: View {
    @ObservedObject private var s = Store.shared
    @Environment(\.palette) private var p
    @State private var text = ""
    var body: some View {
        let n = s.stats.streak, now = s.messages.stage(n), bars = HardHour.bars(s.log), hard = HardHour.start(bars), top = max(1, bars.max() ?? 1)
        Text("رحلتي").font(.head(23))
        Panel {
            ForEach(Array(s.messages.stages.enumerated().dropFirst()), id: \.offset) { i, g in
                HStack(spacing: 14) {
                    Text("\(g.day)").font(.head(13)).foregroundStyle(n >= g.day ? Color(hex: 0x06222C) : p.muted).frame(width: 40, height: 40).background(n >= g.day ? Palette.night.saffron : p.soft, in: Circle())
                        .overlay { if i == now { Circle().stroke(Palette.night.saffron, lineWidth: 2).padding(-4) } }
                    VStack(alignment: .leading, spacing: 0) { Text(g.name).font(.strong()); Quiet(n >= g.day ? "وصلتها" : "باقي \(Words.left(g.day - n))") }
                }.padding(.vertical, 3)
            }
        }
        Panel {
            Text("تحدي التسعين").font(.head(17)); Quiet("هدف تمشي له يوم بيوم، مو رقم سحري. ينحسب اليوم إذا خلص ورقيب شغّال فيه.")
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 18), spacing: 6) {
                ForEach(0..<90, id: \.self) { k in Circle().fill(k < n ? p.brand : p.line).overlay { if k == n { Circle().stroke(p.brand, lineWidth: 2) } }.aspectRatio(1, contentMode: .fit) }
            }
            if s.slipped { Act("إلغاء التسجيل") { s.slip() } } else { Sure(t: "تعثرت اليوم") { s.slip(); Nav.shared.tab = .today } }
            Quiet("هذا بينك وبين ربك، وما يطلع من جهازك.").frame(maxWidth: .infinity)
        }
        Panel {
            Text("وقتك الصعب").font(.head(17)); Quiet(hard.map { "أكثر الرصد عندك بين \(Words.hour($0)) و\(Words.hour($0 + 2))." } ?? "إذا تجمّع رصد كافي، يطلع لك هنا الوقت اللي يتكرر فيه.")
            HStack(alignment: .bottom, spacing: 4) { ForEach(0..<12, id: \.self) { k in UnevenRoundedRectangle(topLeadingRadius: 4, topTrailingRadius: 4).fill(hard == k * 2 ? Palette.night.saffron : p.soft).frame(height: 5 + 50 * CGFloat(bars[k]) / CGFloat(top)) } }.frame(height: 56, alignment: .bottom).accessibilityHidden(true)
            HStack { Quiet("12 ص"); Spacer(); Quiet("12 م"); Spacer(); Quiet("12 ص") }
        }
        Panel {
            Text("ليش بدأت").font(.head(17))
            ForEach(s.recovery.reasons, id: \.self) { r in HStack { Text(r); Spacer(); Button("حذف") { s.recovery.reasons.removeAll { $0 == r } }.buttonStyle(.plain).foregroundStyle(p.muted) } }
            if s.recovery.reasons.count < 5 { HStack { Field(hint: "أبي أنام مرتاح البال", text: $text, done: add); Act("أضف", add).frame(width: 90) } }
        }
        Quiet("كل اللي تكتبه يبقى في جهازك. وإذا حسّيت إن الموضوع أكبر منك، الكلام مع مختص نفسي يفرق كثير.")
    }
    private func add() { s.recovery.add(reason: text); text = "" }
}
private struct Field: View {
    let hint: String; @Binding var text: String; var done: () -> Void = {}
    @Environment(\.palette) private var p
    var body: some View { TextField(hint, text: $text).textFieldStyle(.plain).padding(9).background(p.bg, in: RoundedRectangle(cornerRadius: 11)).onSubmit(done) }
}

// MARK: what covers the window

private struct Full<C: View>: View {
    var colors: [Color] = [Color(hex: 0x061A22), Color(hex: 0x0F3A49)]; @ViewBuilder var content: C
    var body: some View { ScrollView { VStack(spacing: 14) { content }.multilineTextAlignment(.center).padding(30).frame(maxWidth: 480).frame(maxWidth: .infinity, minHeight: 560) }.background(LinearGradient(colors: colors, startPoint: .top, endPoint: .bottom)) }
}
private struct Gold: View {
    let t: String, run: () -> Void; init(_ t: String, _ run: @escaping () -> Void) { self.t = t; self.run = run }
    var body: some View { Button(action: run) { Text(t).font(.strong()).foregroundStyle(Color(hex: 0x06222C)).frame(maxWidth: .infinity).padding(.vertical, 11).background(Palette.night.saffron, in: RoundedRectangle(cornerRadius: 12)).contentShape(Rectangle()) }.buttonStyle(.plain) }
}
private struct Soft: View { let t: String; init(_ t: String) { self.t = t }; var body: some View { Text(t).font(.body(14.5)).foregroundStyle(Color(hex: 0xB4C9D1)).fixedSize(horizontal: false, vertical: true) } }

private struct Help: View {
    @ObservedObject private var s = Store.shared
    @State private var step = 0
    @State private var line = ""
    var body: some View {
        Full {
            switch step {
            case 0:
                Text("خذ نفس معي").font(.head(25)); Soft("الرغبة تعلى ثم تهدأ.")
                Breathing(motion: s.prefs.motion) { step = 1 }.padding(.vertical, 14)
                VStack(spacing: 2) { Text("«وَمَنْ يَتَصَبَّرْ يُصَبِّرْهُ اللهُ»").font(.body(19)); Soft("متفق عليه") }
                Gold("هدأت، الحمد لله") { step = 2 }; Act("كمّل للخطوة") { step = 1 }
            case 1:
                Text("الحين خطوة وحدة").font(.head(25)); Text(line).font(.strong(17)).foregroundStyle(Palette.night.saffron).onAppear { line = s.messages.now.randomElement() ?? "" }
                VStack(alignment: .leading, spacing: 8) {
                    if !s.plan.isEmpty { Text("خطتك: \(s.plan)").font(.strong()) }
                    if let r = s.recovery.reasons.first { Text("تذكّر: \(r)") }
                    ForEach(s.messages.steps, id: \.self) { Text("• \($0)") }
                }.multilineTextAlignment(.leading).padding(16).frame(maxWidth: .infinity, alignment: .leading).background(.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 16))
                if let url = s.prefs.call { Act("اتصل على \(s.prefs.name.isEmpty ? s.prefs.phone : s.prefs.name)") { NSWorkspace.shared.open(url) } }
                Gold("هدأت، الحمد لله") { step = 2 }; Act("باقي، أعيد التنفس") { step = 0 }
            default:
                Spacer(); Text("الحمد لله اللي أعانك").font(.head(25)); Soft("وش كان السبب؟")
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())]) { ForEach(s.messages.causes, id: \.self) { c in Act(c) { s.recovery.waves += 1; s.recovery.causes[c, default: 0] += 1; Nav.shared.over = nil } } }
                Spacer()
            }
            if step < 2 { Button("رجوع") { Nav.shared.over = nil }.buttonStyle(.plain).foregroundStyle(Palette.night.muted).padding(.top, 4) }
        }
    }
}
private struct Breathing: View {
    var motion = true; let done: () -> Void
    @State private var word = "استعد"
    @State private var size = 0.55
    var body: some View {
        ZStack { Circle().fill(RadialGradient(colors: [Palette.night.saffron, Palette.night.saffron.opacity(0.13)], center: .center, startRadius: 0, endRadius: 100)).scaleEffect(size); Text(word).font(.head(21)).foregroundStyle(.white) }.frame(width: 200, height: 200)
            .task {
                func wait(_ s: Double) async -> Bool { (try? await Task.sleep(nanoseconds: UInt64(s * 1e9))) != nil }
                guard await wait(0.6) else { return }
                for _ in 1...4 { for (w, s, z) in [("شهيق", 4.0, 1.0), ("احبس نفسك", 4, 1), ("زفير", 6, 0.55)] { word = w; if motion { withAnimation(.easeInOut(duration: s)) { size = z } } else { size = 0.8 }; guard await wait(s) else { return } } }
                done()
            }
    }
}
private struct Party: View {
    let stage: Stage
    @ObservedObject private var s = Store.shared
    @State private var on = false
    var body: some View {
        Full(colors: [Color(hex: 0x0F4C5F), Color(hex: 0xC98A2B), Color(hex: 0xF2B845)]) {
            Spacer(); Text("وصلت مرحلة").font(.body(17)); Text(stage.name).font(.head(38))
            ZStack {
                ForEach(0..<14, id: \.self) { k in Circle().fill(Color(hex: 0xFFE3A1)).frame(width: 7, height: 7).offset(x: CGFloat(k * 27 - 176), y: on ? -150 : 60).opacity(on ? 0 : 1).animation(s.prefs.motion ? .easeOut(duration: 2.6).repeatForever(autoreverses: false).delay(Double(k % 7) * 0.3) : nil, value: on) }.opacity(s.prefs.motion ? 1 : 0)
                Text("\(stage.day)").font(.head(100)).scaleEffect(on || !s.prefs.motion ? 1 : 0.4).animation(.spring(duration: 0.7, bounce: 0.4), value: on)
            }
            Text("\(Words.unit(stage.day)) ورا بعض"); Spacer()
            VStack(spacing: 6) { Text("﴿وَمَا تَوْفِيقِي إِلَّا بِاللَّهِ ۚ عَلَيْهِ تَوَكَّلْتُ وَإِلَيْهِ أُنِيبُ﴾").font(.body(21)).lineSpacing(8); Text("هود 88").font(.body(13)) }
            Button { Nav.shared.over = nil } label: { Text("الحمد لله، نكمل").font(.strong()).frame(maxWidth: .infinity).padding(.vertical, 12).background(Color(hex: 0x06222C), in: RoundedRectangle(cornerRadius: 12)).contentShape(Rectangle()) }.buttonStyle(.plain)
        }.onAppear { on = true }
    }
}
/// The four steps before anything is loosened while the guard is on.
private struct Stopping: View {
    let what: Delay.What
    @ObservedObject private var s = Store.shared
    @State private var step = 1
    @State private var left = 60
    @State private var typed = ""
    static let phrase = "أوقف رقيب وأنا هادي ومقتنع"
    var body: some View {
        Full {
            HStack(spacing: 6) { ForEach(1...4, id: \.self) { i in Capsule().fill(i <= step ? Palette.night.saffron : .white.opacity(0.18)).frame(height: 5) } }.accessibilityLabel("الخطوة \(step) من 4")
            switch step {
            case 1:
                Text("قبل ما توقفه، دقيقة").font(.head(25)); Soft("لا تقرر وأنت في لحظة رغبة. استعن بالله وخذ دقيقة.")
                Breathing(motion: s.prefs.motion) {}.padding(.vertical, 20)
                Act(left > 0 ? "كمّل بعد \(left) ث" : "كمّل") { step = 2 }.disabled(left > 0).opacity(left > 0 ? 0.5 : 1)
                    .task { while left > 0 { guard (try? await Task.sleep(nanoseconds: 1_000_000_000)) != nil else { return }; left -= 1 } }
                Gold("غيّرت رأيي", close)
            case 2:
                let j = s.stats
                Text("هذا اللي وفقك الله له").font(.head(25)); Text("\(j.streak)").font(.head(58)).foregroundStyle(Palette.night.saffron); Text("\(Words.unit(j.streak))، و\(j.total) بالمجموع")
                if !s.recovery.reasons.isEmpty { VStack(alignment: .leading, spacing: 8) { Soft("وهذي أسبابك أنت:"); ForEach(s.recovery.reasons, id: \.self) { Text($0).padding(12).frame(maxWidth: .infinity, alignment: .leading).background(.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 14)) } }.multilineTextAlignment(.leading) }
                Spacer(); Act("لسا أبي أكمّل") { step = 3 }; Gold("خلّه شغّال", close)
            case 3:
                Text("اكتبها بيدك").font(.head(25)); Soft("اكتب: \(Self.phrase)"); Field(hint: "الجملة هنا", text: $typed).foregroundStyle(.white); Spacer()
                let ok = typed.split(whereSeparator: \.isWhitespace).joined(separator: " ") == Self.phrase
                Act("كمّل") { s.change(what, what == .quit ? "true" : "false"); step = 4 }.disabled(!ok).opacity(ok ? 1 : 0.5); Gold("خلّه شغّال", close)
            default:
                Spacer(); Text("باقي 24 ساعة").font(.head(25)); Text("رقيب يبقى شغّال لين تخلص، والوقت ينحسب والجهاز شغّال. بعدها نسألك مرة أخيرة، وإذا ما رديت خلال ساعتين ينلغي الطلب ويكمل رقيب."); Spacer()
                Gold("ألغِ الطلب وكمّل") { s.cancel(what); close() }; Act("تمام", close)
            }
        }
    }
    private func close() { Nav.shared.over = nil }
}
/// The first screen: what Raqib does, and what it never does with what it sees.
private struct Welcome: View {
    @ObservedObject private var s = Store.shared
    var body: some View {
        Full {
            Image(nsImage: AppDelegate.lid(74)).renderingMode(.template).foregroundStyle(Palette.night.saffron).padding(.top, 10)
            Text("أهلًا بك في رقيب").font(.head(26)); Soft("يفحص شاشتك ويعينك تغض بصرك. وهذا اللي يهمك تعرفه أول:")
            PrivacyLines().padding(16).background(.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 16)); Spacer()
            Gold("بسم الله، نبدأ") { s.prefs.welcomed = true; Nav.shared.over = nil }
        }
    }
}
private struct PrivacyLines: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 9) { ForEach(["ما فيه أي كود يتصل بالإنترنت، فما يطلع من جهازك شي."] + Store.shared.messages.privacy, id: \.self) { t in HStack(alignment: .firstTextBaseline, spacing: 9) { Text("✓").font(.strong()).foregroundStyle(Color(hex: 0xE09F1F)); Text(t).fixedSize(horizontal: false, vertical: true) } } }.multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Drawn here because the system's switch turns grey in a window that is not in front.
private struct Switch: ToggleStyle {
    @Environment(\.palette) private var p
    func makeBody(configuration c: Configuration) -> some View {
        Button { c.isOn.toggle() } label: {
            Capsule().fill(c.isOn ? p.brand : p.line).frame(width: 40, height: 23).overlay(alignment: c.isOn ? .trailing : .leading) { Circle().fill(p.card).padding(3) }.animation(.easeOut(duration: 0.15), value: c.isOn)
        }.buttonStyle(.plain).accessibilityRepresentation { Toggle(isOn: c.$isOn) { c.label } }
    }
}

private struct SettingsView: View {
    @ObservedObject private var s = Store.shared
    @Environment(\.palette) private var p
    @State private var ask = false
    @State private var copied = false
    var body: some View {
        Text("الإعدادات").font(.head(23))
        ForEach(s.delay.requests, id: \.what) { q in
            Panel(tint: p.saffron.opacity(0.22)) {
                Text([.scan: "طلبت إيقاف الرصد", .lock: "طلبت إيقاف القفل", .guarded: "طلبت إلغاء تصعيب الإيقاف", .quit: "طلبت إغلاق رقيب"][q.what]!).font(.strong())
                if q.ready { Text("خلصت المدة. إذا ما أكدت خلال ساعتين ينلغي الطلب."); HStack { Act("ألغِ الطلب وكمّل", main: true) { s.cancel(q.what) }; Sure(t: "أكّد الطلب") { s.confirm(q.what) } } }
                else { Text("ينفتح لك التأكيد بعد \(Int(q.left) / 3600) ساعة و\(Int(q.left) / 60 % 60) دقيقة من تشغيل الجهاز"); Act("ألغِ الطلب وكمّل") { s.cancel(q.what) } }
            }
        }
        Panel {
            Text("الحماية").font(.head(17))
            row("الرصد", "صارم دايم: العري واللباس المكشوف", s.scanning) { change(.scan, $0) }
            Divider(); row("قفل التطبيق", "ربع ساعة إذا تكرر الرصد", s.lock) { change(.lock, $0) }
            Divider(); row("تصعيب الإيقاف", "أربع خطوات و24 ساعة قبل أي إيقاف", s.guarded) { if $0 { ask = true } else { change(.guarded, false) } }
        }.alert("تشغّل تصعيب الإيقاف؟", isPresented: $ask) { Button("شغّله") { s.change(.guarded, "true") }; Button("مو الحين", role: .cancel) {} } message: { Text("بعدها أي إيقاف أو تخفيف أو إغلاق يمر بأربع خطوات وينتظر 24 ساعة، ويرجع رقيب يشتغل لو أُغلق بالقوة. تقدر تلغيه متى ما بغيت، بس بالخطوات نفسها.") }
        Panel {
            Text("التحفيز").font(.head(17))
            pick("خطة الصباح", "إذا جتني الرغبة، وش أسوي", hour(s.prefs.morning)) { s.prefs.morning = next(s.prefs.morning, [-1, 5, 6, 7, 8, 9]) }
            Divider(); pick("سؤال الليل", "كيف كان يومك؟", hour(s.prefs.night)) { s.prefs.night = next(s.prefs.night, [-1, 20, 21, 22, 23]) }
            Divider(); row("تنبيه الوقت الصعب", "قبله بربع ساعة", s.prefs.hard) { s.prefs.hard = $0 }
            Divider(); row("احتفال المراحل", "إذا وصلت مرحلة جديدة", s.prefs.cheer) { s.prefs.cheer = $0 }
        }
        Panel {
            Text("وقت التنبيه").font(.head(17))
            row("ستريكك وسببك على التنبيه", "يذكّرك ليش بدأت", s.prefs.stake) { s.prefs.stake = $0 }
            Divider(); pick("الآيات", "بعد 3 لقطات حساسة، والشاشة مغطاة", [.all: "تذكير ورجاء", .hope: "رجاء فقط", .off: "موقفة"][s.prefs.verses]!) { s.prefs.verses = next(s.prefs.verses, Prefs.Verses.allCases) }
            if s.prefs.verses != .off { Divider(); row("تلاوة الآية", "بصوت ياسر الدوسري. وقت المكالمة تبقى مكتوبة", s.prefs.sound) { s.prefs.sound = $0 } }
            Divider(); Text("شخص ترتاح له"); Quiet("يطلع زر الاتصال وقت الحاجة. يبقى في جهازك.")
            HStack { Field(hint: "الاسم", text: $s.prefs.name); Field(hint: "رقم الجوال", text: $s.prefs.phone) }
        }
        Panel {
            Text("الشكل").font(.head(17))
            pick("المظهر", nil, [.system: "مع الجهاز", .light: "فاتح", .dark: "داكن"][s.prefs.look]!) { s.prefs.look = next(s.prefs.look, Prefs.Look.allCases) }
            Divider(); pick("حجم الخط", nil, s.prefs.large ? "كبير" : "عادي") { s.prefs.large.toggle() }
            Divider(); row("الحركة", "الشمس والتنفس والاحتفال", s.prefs.motion) { s.prefs.motion = $0 }
        }
        Panel { Text("خصوصيتك").font(.head(17)); PrivacyLines() }
        Panel {
            Text("بياناتي").font(.head(17)); Quiet("السجل محفوظ في جهازك 90 يوم، بدون صور.")
            HStack { Act("تصدير السجل", export); Sure(t: "مسح السجل") { s.clearLog() } }
        }
        Panel {
            Text("بلّغ عن مشكلة").font(.head(17)); Quiet("انسخه والصقه في نموذج البلاغ. ما فيه سجلك ولا صور ولا أسماء تطبيقات، ورقيب ما يرسل شي من نفسه.")
            Text(Report.text(s)).font(.body(13)).lineSpacing(5).textSelection(.enabled).padding(12).frame(maxWidth: .infinity, alignment: .leading).background(p.soft, in: RoundedRectangle(cornerRadius: 12))
            HStack { Act(copied ? "انتسخ النص" : "انسخ النص") { NSPasteboard.general.clearContents(); NSPasteboard.general.setString(Report.text(s), forType: .string); copied = true }; Act("افتح صفحة البلاغ") { NSWorkspace.shared.open(Report.page) } }
        }
        Panel { Text("عن رقيب \(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "")").font(.strong()); Quiet("مفتوح المصدر برخصة AGPL-3.0. الرصد يخطئ أحيانًا: ينبه على صورة عادية أو يفوّت غيرها. هو أداة تساعدك، ومو علاج."); if s.guarded { Act("إغلاق رقيب") { Nav.shared.over = .stop(.quit) } } else { Sure(t: "إغلاق رقيب") { s.change(.quit, "true") } } }
    }
    private func change(_ w: Delay.What, _ on: Bool) { if s.waits(w, "\(on)") { if !s.delay.requests.contains(where: { $0.what == w }) { Nav.shared.over = .stop(w) } } else { s.change(w, "\(on)") } }
    private func next<T: Equatable>(_ v: T, _ all: [T]) -> T { all[((all.firstIndex(of: v) ?? -1) + 1) % all.count] }
    private func hour(_ h: Int) -> String { h < 0 ? "موقف" : Words.hour(h) }
    private func row(_ n: String, _ h: String, _ on: Bool, _ set: @escaping (Bool) -> Void) -> some View {
        HStack { VStack(alignment: .leading, spacing: 2) { Text(n); Quiet(h) }; Spacer(); Toggle(n, isOn: Binding(get: { on }, set: set)).labelsHidden().toggleStyle(Switch()) }
    }
    private func pick(_ n: String, _ h: String?, _ v: String, _ run: @escaping () -> Void) -> some View {
        HStack { VStack(alignment: .leading, spacing: 2) { Text(n); if let h { Quiet(h) } }; Spacer(); Button(action: run) { Text(v).font(.strong(13.5)).foregroundStyle(p.brand).padding(.horizontal, 12).padding(.vertical, 6).background(p.soft, in: Capsule()).contentShape(Capsule()) }.buttonStyle(.plain).accessibilityLabel("\(n): \(v)") }
    }
    private func export() {
        let panel = NSSavePanel(); panel.nameFieldStringValue = "raqib-log.csv"
        if panel.runModal() == .OK, let url = panel.url { try? s.csv.write(to: url, atomically: true, encoding: .utf8) }
    }
}
/// What a problem report says about this Mac. The person sees all of it, and sends it by hand: nothing from the log, no app names.
@MainActor enum Report {
    static let page = URL(string: "https://github.com/haris-guard-2026/raqib/blob/main/docs/report.md")!
    static func text(_ s: Store) -> String {
        var n = 0; sysctlbyname("hw.model", nil, &n, nil, 0); var b = [CChar](repeating: 0, count: max(n, 1)); sysctlbyname("hw.model", &b, &n, nil, 0)
        let v = ProcessInfo.processInfo.operatingSystemVersion, m = s.lastScan.map { Int(Date().timeIntervalSince($0) / 60) }
        return ["رقيب \(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "") (ماك)", "الجهاز: \(String(cString: b))", "النظام: macOS \(v.majorVersion).\(v.minorVersion).\(v.patchVersion)", "الرصد: \(s.scanning ? "شغّال" : "موقف")", "الصلاحية: \(Screen.permitted ? "معطاة" : "ناقصة")",
                "آخر فحص: \(m.map { $0 < 1 ? "قبل لحظات" : "قبل \($0) دقيقة" } ?? "ما بدأ للحين")", "تصعيب الإيقاف: \(s.guarded ? "شغّال" : "موقف")"].joined(separator: "\n")
    }
}
extension Prefs { var call: URL? { let n = phone.filter { $0.isNumber || $0 == "+" }; return n.count < 3 ? nil : URL(string: "tel:" + (n.applyingTransform(.toLatin, reverse: false) ?? n)) } }
