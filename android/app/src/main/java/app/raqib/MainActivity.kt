package app.raqib

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private var tab by mutableIntStateOf(0)
    /** What covers the screen, one thing at a time: help, party, welcome, stop:LOCK … */
    private var over by mutableStateOf("")
    private var stage by mutableStateOf<Texts.Stage?>(null)
    override fun onCreate(state: Bundle?) {
        super.onCreate(state); enableEdgeToEdge(); tab = state?.getInt("tab") ?: 0; over = state?.getString("over").orEmpty().takeIf { it != "party" }.orEmpty(); if (state == null) read(intent)
        setContent { Raqib(over.isNotEmpty()) { Home(tab, { tab = it }, { over = it }); if (over.isNotEmpty()) key(over) { Over(over, stage) { over = "" } } } }
    }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("tab", tab); out.putString("over", over) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); read(intent) }
    private fun read(i: Intent) { if (i.hasExtra("tab")) { tab = i.getIntExtra("tab", 0); over = "" }; i.getStringExtra("over")?.let { over = it } }
    /** The first run says what stays private; a new stage is celebrated once. */
    override fun onResume() {
        super.onResume(); Look.read(this); if (over.isNotEmpty()) return
        if (!Store.flag(this, "welcomed", false)) over = "welcome" else Journey.cheer(this)?.let { stage = it; over = "party" }
    }
    companion object {
        /** 0 today, 1 the journey, 2 settings. */
        fun open(c: Context, tab: Int) = go(c) { putExtra("tab", tab) }
        fun help(c: Context) = go(c) { putExtra("tab", 0).putExtra("over", "help") }
        private fun go(c: Context, with: Intent.() -> Unit) { runCatching { c.startActivity(Intent(c, MainActivity::class.java).apply(with).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        fun on(c: Context): Boolean { val own = ComponentName(c, WatchService::class.java); return Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().split(':').any { ComponentName.unflattenFromString(it) == own } }
    }
}

// ---- identity: the same colours as design/mockup-2.html

data class Palette(val bg: Color, val card: Color, val ink: Color, val muted: Color, val line: Color, val brand: Color, val on: Color, val soft: Color, val saffron: Color, val lock: Color)
private val Day = Palette(Color(0xFFEEF3F5), Color.White, Color(0xFF0C2A36), Color(0xFF5A717B), Color(0xFFD3DEE2), Color(0xFF0F4C5F), Color.White, Color(0xFFDCEBEF), Color(0xFFE09F1F), Color(0xFFB93C2A))
private val Night = Palette(Color(0xFF0A252F), Color(0xFF103441), Color(0xFFE9F2F4), Color(0xFF93ADB6), Color(0xFF1F4654), Color(0xFF7CC3D6), Color(0xFF06222C), Color(0xFF174452), Color(0xFFF2B845), Color(0xFFEE7D68))
private val Colors = staticCompositionLocalOf { Day }
private val Body = FontFamily(Font(R.font.plex_arabic), Font(R.font.plex_arabic_semibold, FontWeight.SemiBold))
@OptIn(ExperimentalTextApi::class) private val Display = FontFamily(Font(R.font.alexandria, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))))

/** How it looks, as chosen in settings. */
private object Look {
    var theme by mutableStateOf(""); var large by mutableStateOf(false); var motion by mutableStateOf(true)
    fun read(c: Context) { theme = Store.text(c, "look"); large = Store.flag(c, "large", false); motion = Store.flag(c, "motion", true) }
}

@Composable private fun Raqib(covered: Boolean, content: @Composable () -> Unit) {
    val c = LocalContext.current; Look.read(c)
    val p = if (when (Look.theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }) Night else Day
    val d = LocalDensity.current; val view = LocalView.current
    SideEffect { (c as? android.app.Activity)?.window?.let { WindowCompat.getInsetsController(it, view).apply { isAppearanceLightStatusBars = p == Day && !covered; isAppearanceLightNavigationBars = p == Day && !covered } } }
    CompositionLocalProvider(Colors provides p, LocalLayoutDirection provides LayoutDirection.Rtl, LocalDensity provides Density(d.density, d.fontScale * if (Look.large) 1.15f else 1f)) {
        MaterialTheme(lightColorScheme(primary = p.brand, onPrimary = p.on, surface = p.card, onSurface = p.ink, background = p.bg, outline = p.line, onSurfaceVariant = p.muted, surfaceContainerHigh = p.card, surfaceContainerHighest = p.soft), typography = Typography(labelLarge = TextStyle(fontFamily = Body, fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp, lineHeight = 24.sp), bodyLarge = TextStyle(fontFamily = Body, fontSize = 15.sp, lineHeight = 25.sp))) {
            CompositionLocalProvider(LocalContentColor provides p.ink, LocalTextStyle provides TextStyle(fontFamily = Body, fontSize = 15.sp, lineHeight = 25.sp), content = content)
        }
    }
}
@Composable private fun Head(text: String, size: Int = 17) = Text(text, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size * 1.45).sp)
@Composable private fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = Colors.current.muted, fontSize = 13.5.sp, lineHeight = 21.sp)
@Composable private fun Panel(color: Color = Colors.current.card, gap: Dp = 8.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(color).padding(16.dp), verticalArrangement = Arrangement.spacedBy(gap), content = content)
@Composable private fun Main(text: String, enabled: Boolean = true, run: () -> Unit) = Button(run, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled, RoundedCornerShape(12.dp)) { Text(text, fontWeight = FontWeight.SemiBold) }
@Composable private fun Second(text: String, modifier: Modifier = Modifier.fillMaxWidth(), run: () -> Unit) = OutlinedButton(run, modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.5.dp, Colors.current.muted.copy(alpha = .5f)), contentPadding = PaddingValues(horizontal = 12.dp)) { Text(text, color = Colors.current.ink, fontWeight = FontWeight.SemiBold, maxLines = 1) }

@Composable private fun Home(tab: Int, go: (Int) -> Unit, cover: (String) -> Unit) {
    val p = Colors.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2_000); tick++ } }
    Column(Modifier.fillMaxSize().background(p.bg), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).statusBarsPadding().imePadding().verticalScroll(key(tab) { rememberScrollState() }).padding(horizontal = 18.dp, vertical = 14.dp).widthIn(max = 620.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tab) { 0 -> Today(tick) { cover("help") }; 1 -> JourneyTab(tick) { go(0) }; else -> SettingsTab(tick, cover) }
        }
        HorizontalDivider(color = p.line)
        Row(Modifier.fillMaxWidth().background(p.card).navigationBarsPadding()) {
            listOf("اليوم", "رحلتي", "الإعدادات").forEachIndexed { i, name ->
                Column(Modifier.weight(1f).clickable { go(i) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(3.dp).background(if (i == tab) p.brand else Color.Transparent))
                    Text(name, Modifier.padding(vertical = 13.dp), color = if (i == tab) p.brand else p.muted, fontWeight = if (i == tab) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

// ---- today

/** The eyelid as a horizon: the sun rises behind it with the streak, and the seven lashes are the last seven days. */
@Composable private fun Sky(streak: Int, week: List<Journey.Kind>) {
    val all = Texts.stages(LocalContext.current); val i = Texts.stage(all, streak); val next = all.getOrNull(i + 1)
    val part = next?.let { (streak - all[i].day).toFloat() / (it.day - all[i].day) } ?: 1f; val sky = SkyLook.COLORS[i.coerceAtMost(7)]
    val goal = SkyLook.rise(streak, i, part); var up by remember { mutableStateOf(!Look.motion) }; LaunchedEffect(Unit) { up = true }
    val rise by animateFloatAsState(if (up) goal else 110f, if (Look.motion) spring(.8f, 40f) else snap(), label = "sun")
    CompositionLocalProvider(LocalContentColor provides Color.White) { Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.verticalGradient(listOf(Color(sky.first), Color(sky.second)))).padding(18.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(SimpleDateFormat("EEEE d MMMM", Locale.forLanguageTag("ar-u-nu-latn")).format(Date()), fontSize = 13.5.sp); Text(all[i].name, Modifier.clip(CircleShape).background(Color(0x38000000)).padding(horizontal = 12.dp, vertical = 2.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { BoxWithConstraints(Modifier.widthIn(max = 330.dp).fillMaxWidth().aspectRatio(330f / 172f).semantics { contentDescription = "$streak ${Words.unit(streak)}" }) {
            val unit = maxWidth / 330
            Canvas(Modifier.fillMaxSize()) {
                val k = size.width / 330f; fun o(x: Float, y: Float) = Offset(x * k, y * k)
                val gold = Color(0xFFF2B845)
                val above = Path().apply { moveTo(-60 * k, -60 * k); lineTo(390 * k, -60 * k); lineTo(390 * k, 92 * k); lineTo(300 * k, 92 * k); quadraticTo(165 * k, 176 * k, 30 * k, 92 * k); lineTo(-60 * k, 92 * k); close() }
                clipPath(above) { val sun = o(165f, 82 + rise); drawCircle(Brush.radialGradient(listOf(Color(0xFFFFD987), gold.copy(alpha = .5f), gold.copy(alpha = 0f)), sun, 92 * k), 92 * k, sun); drawCircle(gold, 47 * k, sun) }
                drawPath(Path().apply { moveTo(300 * k, 92 * k); quadraticTo(165 * k, 176 * k, 30 * k, 92 * k) }, Color.White, style = Stroke(7 * k, cap = StrokeCap.Round))
                week.forEachIndexed { n, kind -> SkyLook.lash(n).let { drawLine(when (kind) { Journey.Kind.KEPT -> gold; Journey.Kind.SLIP -> Color.White.copy(alpha = .75f); else -> Color.White.copy(alpha = .28f) }, o(it[0], it[1]), o(it[2], it[3]), 7 * k, StrokeCap.Round) } }
            }
            val y = if (streak > 0) minOf(100f, 82 + goal) else 88f; val size = with(LocalDensity.current) { (unit * 54).toSp() }
            Box(Modifier.fillMaxWidth().offset(y = unit * (y - 45)).height(unit * 90), Alignment.Center) { Text("$streak", color = if (streak > 0) Color(0xFF0C2A36) else Color.White, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size) }
        } }
        Text(Words.unit(streak), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        if (next == null) Text("كمّلت التسعين بفضل الله. خلّك ثابت.", fontSize = 14.sp)
        else { Text("${Words.left(next.day - streak)} وتوصل ${next.name}", fontSize = 14.sp); Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(7.dp).clip(CircleShape).background(Color.White.copy(alpha = .2f))) { Box(Modifier.fillMaxWidth(part.coerceAtLeast(.04f)).fillMaxHeight().clip(CircleShape).background(Color(0xFFF2B845))) } }
    } }
}

private fun ago(at: Long): String { val m = (System.currentTimeMillis() - at) / 60_000; return when { at == 0L -> "ما بدأ الفحص للحين"; m < 1 -> "آخر فحص قبل لحظات"; m < 60 -> "آخر فحص قبل $m د"; else -> "آخر فحص ${Cards.clock(at)}" } }

@Composable private fun Today(tick: Int, help: () -> Unit) {
    val c = LocalContext.current; val p = Colors.current; var mine by remember { mutableIntStateOf(0) }
    val on = remember(tick) { MainActivity.on(c) }; val scanning = remember(tick) { Store.scanning(c) }
    val log = remember(tick / 5, Store.version) { Store.log(c) }
    val start = Store.dayStart(); val day = log.filter { it.at >= start }; val hits = day.filter { it.kind != Entry.Kind.SEEN }; val weak = day.size - hits.size
    val s = remember(tick, mine) { Journey.stats(c) }; val week = remember(tick, mine) { SkyLook.week(c) }; val kind = remember(tick, mine) { Journey.with(c) { it.kind(Journey.today()) } }
    fun color(e: Entry) = if (e.kind == Entry.Kind.LOCK) p.lock else if (e.sensitive) p.saffron else p.brand
    Sky(s.streak, week)
    if (!on) Setup(c) else if (!scanning) Panel(p.saffron.copy(alpha = .22f)) { Head("الرصد موقف"); Text("اليوم ما ينحسب إلا ورقيب شغّال. رجّعه من الإعدادات.") }
    else if (kind == Journey.Kind.PARTIAL) Panel(p.saffron.copy(alpha = .22f)) { Head("يوم ناقص"); Text("اشتغل الجوال اليوم أكثر من ربع ساعة بدون رقيب، فما ينحسب. ستريكك باقي مثل ما هو.") }
    if (kind == Journey.Kind.SLIP) Panel {
        Head("باب التوبة مفتوح"); Text("استغفر وابدأ من الآن. أيام ثباتك السابقة (${s.total}) باقية في رحلتك.")
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { Text("«احْرِصْ عَلَى مَا يَنْفَعُكَ، وَاسْتَعِنْ بِاللهِ وَلَا تَعْجِزْ»", fontSize = 18.sp, lineHeight = 32.sp, textAlign = TextAlign.Center); Quiet("رواه مسلم 2664") }
    } else if (s.streak > 1 && s.streak == s.best) Panel(gap = 2.dp) { Head("هذا أطول ستريك لك"); Text("الحمد لله اللي أعانك. خلّك ثابت.") }
    val set = remember(tick, mine) { Store.int(c, "planDay", -1) == Journey.today() }
    Panel(if (set) p.soft else p.card) {
        Head(if (set) "خطتك جاهزة" else "خطة اليوم"); Text("إذا جتني الرغبة، ${remember(mine) { Recovery.plan(c) }}.")
        if (!set) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button({ Store.put(c, "planDay", Journey.today()); mine++ }, Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) { Text("اعتمدها", fontWeight = FontWeight.SemiBold) }; Second("غيّرها", Modifier.weight(1f)) { Store.put(c, "plan", (Store.int(c, "plan", 0) + 1) % Texts.list(c, "plans").size); mine++ } }
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.brand).clickable(onClick = help).padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFFF2B845))); Column { Text("ساعدني الآن", color = p.on, fontWeight = FontWeight.SemiBold, fontSize = 16.sp); Text("دقيقة تنفّس، وبعدها خطوة وحدة", color = p.on.copy(alpha = .85f), fontSize = 13.5.sp) }
    }
    Panel { Row(Modifier.height(IntrinsicSize.Min)) { listOf(s.best to "أطول ستريك", s.total to "كل أيام ثباتك", remember(tick) { Recovery.load(c).waves } to "مرات ثبتّ فيها").forEachIndexed { i, (n, t) -> if (i > 0) VerticalDivider(color = p.line); Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Head("$n", 22); Quiet(t) } } } }
    Panel(gap = 4.dp) {
        Head(Words.hits(hits.size)); Quiet(if (on && scanning) ago(Store.long(c, "lastScan")) else "الفحص متوقف")
        hits.asReversed().take(30).forEach { e ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Quiet(Cards.clock(e.at)); Text(e.app, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1); Quiet("${e.percent}%")
                Text(if (e.kind == Entry.Kind.LOCK) "قفل" else if (e.sensitive) "حساسة" else "لباس", Modifier.clip(RoundedCornerShape(9.dp)).background(color(e).copy(alpha = .2f)).widthIn(min = 62.dp).padding(horizontal = 8.dp, vertical = 2.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }
        }
        if (weak > 0) Quiet("ومعها $weak إشارة ضعيفة ما وصلت للتنبيه")
    }
}

/** Before the service is on: what it does, in plain words, and how to switch it on. */
@Composable private fun Setup(c: Context) = Panel(Colors.current.saffron.copy(alpha = .22f)) {
    Head("باقي خطوة ويشتغل رقيب")
    Text("رقيب يحتاج «إمكانية الوصول» عشان يصور الشاشة ويفحصها داخل جوالك، ويعرف أي تطبيق قدامك، ويقفله إذا تكرر الرصد. الصور تنمسح بعد الفحص مباشرة، والتطبيق ما عنده صلاحية إنترنت أصلًا.")
    Main("موافق، افتح الإعدادات") { runCatching { c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    Quiet("إذا قال لك الجوال «إعداد مقيّد»: افتح معلومات تطبيق رقيب، ثم النقاط الثلاث، ثم «السماح بالإعدادات المقيدة»، وارجع جرّب.")
}

// ---- the journey

@Composable private fun JourneyTab(tick: Int, home: () -> Unit) {
    val c = LocalContext.current; val p = Colors.current; val gold = Color(0xFFF2B845)
    var r by remember { mutableStateOf(Recovery.load(c)) }; var mine by remember { mutableIntStateOf(0) }
    fun set(n: Recovery) { r = Recovery.save(c, n) }
    val n = remember(tick, mine) { Journey.stats(c).streak }; val slipped = remember(tick, mine) { Journey.with(c) { it.kind(Journey.today()) } == Journey.Kind.SLIP }; val all = Texts.stages(c); val now = Texts.stage(all, n)
    Head("رحلتي", 23)
    Panel(gap = 12.dp) { all.forEachIndexed { i, g -> if (i > 0) Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).then(if (i == now) Modifier.border(2.dp, gold, CircleShape) else Modifier).padding(4.dp).clip(CircleShape).background(if (n >= g.day) gold else p.soft), Alignment.Center) { Text("${g.day}", color = if (n >= g.day) Color(0xFF06222C) else p.muted, fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
        Column { Text(g.name, fontWeight = FontWeight.SemiBold); Quiet(if (n >= g.day) "وصلتها" else "باقي ${Words.left(g.day - n)}") }
    } } }
    Panel(gap = 10.dp) {
        Head("تحدي التسعين"); Quiet("هدف تمشي له يوم بيوم، مو رقم سحري. ينحسب اليوم إذا خلص ورقيب شغّال فيه.")
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { for (row in 0 until 6) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { for (i in 0 until 15) { val k = row * 15 + i
            Box(Modifier.weight(1f).aspectRatio(1f).then(if (k == n) Modifier.border(2.dp, p.brand, CircleShape) else Modifier).clip(CircleShape).background(if (k < n) p.brand else p.line)) } } }
        var sure by remember { mutableStateOf(false) }
        Second(if (slipped) "إلغاء التسجيل" else if (sure) "أكيد؟" else "تعثرت اليوم") { if (slipped || sure) { Journey.slip(c); mine++; if (!slipped) home() }; sure = !slipped && !sure }
        Quiet("هذا بينك وبين ربك، وما يطلع من جهازك.")
    }
    Panel {
        val bars = remember(tick / 5, Store.version) { HardHour.bars(Store.log(c)) }; val hard = HardHour.start(bars); val top = bars.max().coerceAtLeast(1)
        Head("وقتك الصعب"); Quiet(hard?.let { "أكثر الرصد عندك بين ${Words.hour(it)} و${Words.hour(it + 2)}." } ?: "إذا تجمّع رصد كافي، يطلع لك هنا الوقت اللي يتكرر فيه.")
        Row(Modifier.fillMaxWidth().height(58.dp), Arrangement.spacedBy(4.dp), Alignment.Bottom) { bars.forEachIndexed { k, b -> Box(Modifier.weight(1f).height((5 + 50f * b / top).dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(if (hard == k * 2) gold else p.soft)) } }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Quiet("12 ص"); Quiet("12 م"); Quiet("12 ص") }
    }
    Panel {
        Head("ليش بدأت"); var text by rememberSaveable { mutableStateOf("") }
        r.reasons.forEach { reason -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(reason, Modifier.weight(1f)); TextButton({ set(r.copy(reasons = r.reasons - reason)) }) { Text("حذف", color = p.muted) } } }
        if (r.reasons.size < 5) { Field(text, "أبي أنام مرتاح البال") { text = it.take(80) }; Second("أضف السبب") { set(r.withReason(text)); text = "" } }
    }
    Quiet("كل اللي تكتبه يبقى في جوالك. وإذا حسّيت إن الموضوع أكبر منك، الكلام مع مختص نفسي يفرق كثير.")
}
@Composable private fun Field(value: String, hint: String, modifier: Modifier = Modifier.fillMaxWidth(), number: Boolean = false, set: (String) -> Unit) = OutlinedTextField(value, set, modifier, placeholder = { Text(hint, color = Colors.current.muted) }, singleLine = true, shape = RoundedCornerShape(12.dp),
    keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Phone) else KeyboardOptions.Default, colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LocalContentColor.current, unfocusedTextColor = LocalContentColor.current, unfocusedBorderColor = Colors.current.muted.copy(alpha = .5f)))

// ---- what covers the screen

@Composable private fun Over(what: String, stage: Texts.Stage?, close: () -> Unit) {
    val party = what == "party" && stage != null
    BackHandler { if (what != "welcome") close() }
    CompositionLocalProvider(Colors provides Night, LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(if (party) listOf(Color(0xFF0F4C5F), Color(0xFFC98A2B), Color(0xFFF2B845)) else listOf(Color(0xFF061A22), Color(0xFF0F3A49)))).clickable(remember { MutableInteractionSource() }, null) {}.systemBarsPadding().imePadding(), Alignment.TopCenter) {
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).widthIn(max = 480.dp).fillMaxWidth().padding(24.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                when { party -> Party(stage!!, close); what == "help" -> Help(close); what == "guard" -> GuardAsk(close); what.startsWith("stop:") -> Stopping(Delay.What.valueOf(what.drop(5)), close); else -> Welcome(close) }
            }
        }
    }
}
@Composable private fun Gold(text: String, run: () -> Unit) = Button(run, Modifier.fillMaxWidth().heightIn(min = 50.dp), shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(Color(0xFFF2B845), Color(0xFF06222C))) { Text(text, fontWeight = FontWeight.SemiBold) }
@Composable private fun Mid(text: String, size: Int = 15, color: Color = Color(0xFFB4C9D1)) = Text(text, color = color, fontSize = size.sp, lineHeight = (size * 1.75).sp, textAlign = TextAlign.Center)
@Composable private fun Box2(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .08f)).padding(16.dp), Arrangement.spacedBy(8.dp), content = content)

@Composable private fun Help(close: () -> Unit) {
    val c = LocalContext.current; var step by rememberSaveable { mutableIntStateOf(0) }; val r = remember { Recovery.load(c) }
    when (step) {
        0 -> { Head("خذ نفس معي", 25); Mid("الرغبة تعلى ثم تهدأ."); Breathing { step = 1 }; Mid("«وَمَنْ يَتَصَبَّرْ يُصَبِّرْهُ اللهُ»", 20, Color.White); Mid("متفق عليه", 14); Gold("هدأت، الحمد لله") { step = 2 }; Second("كمّل للخطوة") { step = 1 } }
        1 -> {
            Head("الحين خطوة وحدة", 25); Mid(remember { Texts.list(c, "now").random() }, 17, Color(0xFFF2B845))
            Box2 { Text("خطتك: ${Recovery.plan(c)}", fontWeight = FontWeight.SemiBold); r.reasons.firstOrNull()?.let { Text("تذكّر: $it") }; Texts.list(c, "steps").forEach { Text("• $it") } }
            val phone = Store.text(c, "phone").filter { it.isDigit() || it == '+' }
            if (phone.length > 2) Second("اتصل على ${Store.text(c, "name").ifBlank { phone }}") { runCatching { c.startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", phone, null))) } }
            Gold("هدأت، الحمد لله") { step = 2 }; Second("باقي، أعيد التنفس") { step = 0 }
        }
        else -> { Head("الحمد لله اللي أعانك", 25); Mid("وش كان السبب؟"); Texts.list(c, "causes").chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { cause -> Second(cause, Modifier.weight(1f)) { Recovery.save(c, Recovery.load(c).withWave(cause)); close() } } } } }
    }
    if (step < 2) TextButton(close) { Text("رجوع", color = Night.muted) }
}
@Composable private fun Breathing(done: () -> Unit) {
    val phases = listOf(Triple("شهيق", 4, 1f), Triple("احبس نفسك", 4, 1f), Triple("زفير", 6, .55f)); var phase by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) { delay(600); repeat(4) { phases.forEachIndexed { i, x -> phase = i; delay(x.second * 1_000L) } }; done() }
    val now = phases.getOrNull(phase); val size by animateFloatAsState(if (Look.motion) now?.third ?: .55f else .8f, tween((now?.second ?: 1) * 1_000), label = "breath")
    Box(Modifier.size(220.dp), Alignment.Center) { Canvas(Modifier.fillMaxSize()) { val r = this.size.minDimension / 2 * size; drawCircle(Brush.radialGradient(listOf(Color(0xFFF2B845), Color(0x22F2B845)), radius = r), r) }; Head(now?.first ?: "استعد", 21) }
}
@Composable private fun Party(stage: Texts.Stage, close: () -> Unit) {
    var on by remember { mutableStateOf(!Look.motion) }; LaunchedEffect(Unit) { on = true }; val size by animateFloatAsState(if (on) 1f else .4f, spring(.5f, 120f), label = "number")
    Mid("وصلت مرحلة", 17, Color.White); Head(stage.name, 38)
    Box(Modifier.fillMaxWidth().height(170.dp), Alignment.Center) {
        if (Look.motion) { val t by rememberInfiniteTransition(label = "sparks").animateFloat(0f, 1f, infiniteRepeatable(tween(2_600, easing = LinearEasing)), label = "sparks"); Canvas(Modifier.fillMaxSize()) { repeat(14) { k -> val f = (t + k * .37f) % 1f; drawCircle(Color(0xFFFFE3A1).copy(alpha = 1 - f), 3.5.dp.toPx(), Offset(this.size.width * (k + .5f) / 14, this.size.height * (1 - f))) } } }
        Text("${stage.day}", Modifier.scale(size), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 100.sp, lineHeight = 120.sp)
    }
    Mid("${Words.unit(stage.day)} ورا بعض", 16, Color.White); Spacer(Modifier.height(20.dp)); Mid("﴿وَمَا تَوْفِيقِي إِلَّا بِاللَّهِ ۚ عَلَيْهِ تَوَكَّلْتُ وَإِلَيْهِ أُنِيبُ﴾", 21, Color.White); Mid("هود 88", 14, Color.White)
    Button(close, Modifier.fillMaxWidth().heightIn(min = 50.dp), shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(Color(0xFF06222C), Color.White)) { Text("الحمد لله، نكمل", fontWeight = FontWeight.SemiBold) }
}
/** The four steps before anything is loosened while the guard is on. */
@Composable private fun Stopping(what: Delay.What, close: () -> Unit) {
    val c = LocalContext.current; var step by rememberSaveable { mutableIntStateOf(1) }; var left by rememberSaveable { mutableIntStateOf(60) }; var typed by rememberSaveable { mutableStateOf("") }; val phrase = "أوقف رقيب وأنا هادي ومقتنع"
    Row(Modifier.semantics { contentDescription = "الخطوة $step من 4" }, Arrangement.spacedBy(6.dp)) { for (i in 1..4) Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(if (i <= step) Color(0xFFF2B845) else Color.White.copy(alpha = .18f))) }
    when (step) {
        1 -> { LaunchedEffect(Unit) { while (left > 0) { delay(1_000); left-- } }; Head("قبل ما توقفه، دقيقة", 25); Mid("لا تقرر وأنت في لحظة رغبة. استعن بالله وخذ دقيقة."); Breathing {}; Second(if (left > 0) "كمّل بعد $left ث" else "كمّل") { if (left <= 0) step = 2 }; Gold("غيّرت رأيي", close) }
        2 -> { val s = Journey.stats(c); Head("هذا اللي وفقك الله له", 25); Text("${s.streak}", color = Color(0xFFF2B845), fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 58.sp, lineHeight = 74.sp); Mid("${Words.unit(s.streak)}، و${s.total} بالمجموع", 15, Color.White)
            val why = Recovery.load(c).reasons; if (why.isNotEmpty()) { Mid("وهذي أسبابك أنت:"); why.forEach { Box2 { Text(it) } } }; Second("لسا أبي أكمّل") { step = 3 }; Gold("خلّه شغّال", close) }
        3 -> { Head("اكتبها بيدك", 25); Mid("اكتب: $phrase"); Field(typed, "الجملة هنا") { typed = it }; val ok = typed.trim().replace(Regex("\\s+"), " ") == phrase; if (ok) Second("كمّل") { Delay.change(c, what, "false"); step = 4 }; Gold("خلّه شغّال", close) }
        else -> { Head("باقي 24 ساعة", 25); Mid("رقيب يبقى شغّال لين تخلص، والوقت ينحسب والجوال شغّال. بعدها نسألك مرة أخيرة، وإذا ما رديت خلال ساعتين ينلغي الطلب ويكمل رقيب.", 15, Color.White); Gold("ألغِ الطلب وكمّل") { Delay.cancel(c, what); close() }; Second("تمام", run = close) }
    }
}
/** The first screen: what Raqib does, and what it never does with what it sees. */
@Composable private fun Welcome(close: () -> Unit) {
    val c = LocalContext.current
    Canvas(Modifier.size(96.dp, 56.dp)) { val k = size.width / 330f; drawPath(Path().apply { moveTo(300 * k, 20 * k); quadraticTo(165 * k, 160 * k, 30 * k, 20 * k) }, Color(0xFFF2B845), style = Stroke(24 * k, cap = StrokeCap.Round)); for (x in listOf(-1, 0, 1)) drawLine(Color(0xFFF2B845), Offset((165 + x * 70) * k, (if (x == 0) 118 else 104) * k), Offset((165 + x * 92) * k, (if (x == 0) 165 else 146) * k), 24 * k, StrokeCap.Round) }
    Head("أهلًا بك في رقيب", 26); Mid("يفحص شاشتك ويعينك تغض بصرك. وهذا اللي يهمك تعرفه أول:"); Box2 { PrivacyLines(c) }; Gold("بسم الله، نبدأ") { Store.put(c, "welcomed", true); close() }
}
@Composable private fun PrivacyLines(c: Context) = (listOf("التطبيق ما عنده صلاحية إنترنت أصلًا، فما يطلع من جوالك شي.") + Texts.list(c, "privacy")).forEach { Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) { Text("✓", color = Color(0xFFE09F1F), fontWeight = FontWeight.SemiBold); Text(it) } }

// ---- settings

@Composable private fun SettingsTab(tick: Int, cover: (String) -> Unit) {
    val c = LocalContext.current; val p = Colors.current
    var mine by remember { mutableIntStateOf(0) }
    val pending = remember(tick, mine) { Delay.pending(c) }
    fun flag(k: String, or: Boolean = true) = Store.flag(c, k, or)
    fun put(k: String, v: Any) { Store.put(c, k, v); Look.read(c); mine++ }
    fun change(w: Delay.What, on: Boolean) { if (Delay.waits(c, "$on")) { if (pending.none { it.what == w }) cover("stop:$w") } else { Delay.change(c, w, "$on"); mine++ } }
    fun <T> next(v: T, all: List<T>) = all[(all.indexOf(v) + 1) % all.size]
    fun hour(h: Int) = if (h < 0) "موقف" else Words.hour(h)
    Head("الإعدادات", 23)
    pending.forEach { q -> Panel(p.saffron.copy(alpha = .22f)) {
        Text(when (q.what) { Delay.What.SCAN -> "طلبت إيقاف الرصد"; Delay.What.LOCK -> "طلبت إيقاف القفل"; Delay.What.GUARD -> "طلبت إلغاء تصعيب الإيقاف" }, fontWeight = FontWeight.SemiBold)
        if (q.ready) { var sure by remember { mutableStateOf(false) }; Text("خلصت المدة. إذا ما أكدت خلال ساعتين ينلغي الطلب."); Main("ألغِ الطلب وكمّل") { Delay.cancel(c, q.what); mine++ }; Second(if (sure) "أكيد؟" else "أكّد الطلب") { if (sure) Delay.confirm(c, q.what); sure = !sure; mine++ } }
        else { Text("ينفتح لك التأكيد بعد ${q.left / 3_600_000L} ساعة و${q.left / 60_000L % 60} دقيقة من تشغيل الجوال"); Second("ألغِ الطلب وكمّل") { Delay.cancel(c, q.what); mine++ } }
    } }
    key(mine, tick) {
        Panel(gap = 4.dp) {
            Head("الحماية"); Toggle("الرصد", "صارم دايم: العري واللباس المكشوف", Store.scanning(c)) { change(Delay.What.SCAN, it) }
            HorizontalDivider(color = p.line); Toggle("قفل التطبيق", "ربع ساعة إذا تكرر الرصد", Store.lock(c)) { change(Delay.What.LOCK, it) }
            HorizontalDivider(color = p.line); Toggle("تصعيب الإيقاف", "أربع خطوات و24 ساعة، وصفحات إيقافه تنقفل", Store.guard(c)) { if (it) cover("guard") else change(Delay.What.GUARD, false) }
        }
        Panel(gap = 4.dp) {
            Head("التحفيز"); val m = Store.int(c, "morning", 7); val n = Store.int(c, "night", 22)
            Pick("خطة الصباح", "إذا جتني الرغبة، وش أسوي", hour(m)) { put("morning", next(m, listOf(-1, 5, 6, 7, 8, 9))) }
            HorizontalDivider(color = p.line); Pick("سؤال الليل", "كيف كان يومك؟", hour(n)) { put("night", next(n, listOf(-1, 20, 21, 22, 23))) }
            HorizontalDivider(color = p.line); Toggle("تنبيه الوقت الصعب", "قبله بربع ساعة", flag("hard")) { put("hard", it) }
            HorizontalDivider(color = p.line); Toggle("احتفال المراحل", "إذا وصلت مرحلة جديدة", flag("cheer")) { put("cheer", it) }
        }
        Panel(gap = 4.dp) {
            Head("وقت التنبيه"); Toggle("ستريكك وسببك على التنبيه", "يذكّرك ليش بدأت", flag("stake")) { put("stake", it) }
            val v = Store.text(c, "verses").ifEmpty { "all" }; HorizontalDivider(color = p.line); Pick("الآيات", "بعد 3 لقطات حساسة، والشاشة مغطاة", mapOf("all" to "تذكير ورجاء", "hope" to "رجاء فقط", "off" to "موقفة")[v].orEmpty()) { put("verses", next(v, listOf("all", "hope", "off"))) }
            if (v != "off") { HorizontalDivider(color = p.line); Toggle("تلاوة الآية", "بصوت ياسر الدوسري. على الصامت أو المكالمة تبقى مكتوبة", flag("sound")) { put("sound", it) } }
        }
    }
    Panel {
        Text("شخص ترتاح له", fontWeight = FontWeight.SemiBold); Quiet("يطلع زر الاتصال وقت الحاجة. يبقى في جوالك.")
        var name by remember { mutableStateOf(Store.text(c, "name")) }; var phone by remember { mutableStateOf(Store.text(c, "phone")) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Field(name, "الاسم", Modifier.weight(1f)) { name = it.take(40); Store.put(c, "name", name) }; Field(phone, "رقم الجوال", Modifier.weight(1f), true) { phone = it.take(20); Store.put(c, "phone", phone) } }
    }
    key(mine) { Panel(gap = 4.dp) {
        Head("الشكل"); Pick("المظهر", null, when (Look.theme) { "light" -> "فاتح"; "dark" -> "داكن"; else -> "مع الجوال" }) { put("look", next(Look.theme.ifEmpty { "system" }, listOf("system", "light", "dark"))) }
        HorizontalDivider(color = p.line); Pick("حجم الخط", null, if (Look.large) "كبير" else "عادي") { put("large", !Look.large) }
        HorizontalDivider(color = p.line); Toggle("الحركة", "الشمس والتنفس والاحتفال", Look.motion) { put("motion", it) }
    } }
    Panel { Head("خصوصيتك"); PrivacyLines(c) }
    Panel(gap = 10.dp) {
        Head("بياناتي"); Quiet("السجل محفوظ في جوالك 90 يوم، بدون صور.")
        var sure by remember { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Second("تصدير السجل", Modifier.weight(1f)) { export(c) }; Second(if (sure) "أكيد؟" else "مسح السجل", Modifier.weight(1f)) { if (sure) Store.clearLog(c); sure = !sure } }
    }
    Panel(gap = 10.dp) {
        Head("بلّغ عن مشكلة"); Quiet("انسخه والصقه في نموذج البلاغ. ما فيه سجلك ولا صور ولا أسماء تطبيقات، ورقيب ما يرسل شي من نفسه.")
        var copied by remember { mutableStateOf(false) }
        val saver = c.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
        val text = remember(tick, mine) { Report.text(c, "جوال", MainActivity.on(c), listOf("البطارية: ${if (saver) "غير مقيّدة" else "ممكن يوقفه توفير البطارية"}")) }
        Text(text, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.soft).padding(12.dp), fontSize = 13.5.sp, lineHeight = 22.sp)
        Second(if (copied) "انتسخ النص" else "انسخ النص") { c.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("رقيب", text)); copied = true }
        Second("افتح صفحة البلاغ") { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Report.PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }
    Panel { Text("عن رقيب ${c.packageManager.getPackageInfo(c.packageName, 0).versionName}", fontWeight = FontWeight.SemiBold); Quiet("مفتوح المصدر برخصة AGPL-3.0، وبدون إنترنت. الرصد يخطئ أحيانًا: ينبه على صورة عادية أو يفوّت غيرها. هو أداة تساعدك، ومو علاج.") }
}
@Composable private fun GuardAsk(close: () -> Unit) {
    val c = LocalContext.current; Head("تشغّل تصعيب الإيقاف؟", 25)
    Box2 { Text("بعدها أي إيقاف أو تخفيف يمر بأربع خطوات وينتظر 24 ساعة."); Text("وصفحات الإعدادات اللي توقف رقيب أو تحذفه تنقفل من نفسها."); Text("تقدر تلغيه متى ما بغيت، بس بالخطوات نفسها. ولو علقت، شغّل الجوال في الوضع الآمن واحذف التطبيق.") }
    Gold("شغّله") { Delay.change(c, Delay.What.GUARD, "true"); close() }; Second("مو الحين", run = close)
}
@Composable private fun Pick(name: String, hint: String?, value: String, run: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = run).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(name); hint?.let { Quiet(it) } }
    Text(value, Modifier.clip(CircleShape).background(Colors.current.soft).padding(horizontal = 12.dp, vertical = 4.dp), color = Colors.current.brand, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
}
@Composable private fun Toggle(name: String, hint: String, on: Boolean, set: (Boolean) -> Unit) {
    val p = Colors.current
    Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(name); Quiet(hint) }
        Switch(on, set, colors = SwitchDefaults.colors(checkedTrackColor = p.brand, checkedThumbColor = p.card, uncheckedTrackColor = p.soft, uncheckedBorderColor = p.muted, uncheckedThumbColor = p.muted))
    }
}
private fun export(c: Context) = runCatching {
    val file = File(c.cacheDir, "export").apply { mkdirs() }.resolve("raqib-log.csv"); val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    file.writeText("\uFEFFالوقت,التطبيق,النسبة,النوع,النتيجة\n" + Store.log(c).joinToString("\n") { "${f.format(Date(it.at))},\"${it.app.replace("\"", "\"\"")}\",${it.percent}%,${if (it.sensitive) "حساسة" else "لباس"},${when (it.kind) { Entry.Kind.SEEN -> "بدون تنبيه"; Entry.Kind.WARN -> "تنبيه"; Entry.Kind.LOCK -> "قفل" }}" })
    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(c, "${c.packageName}.files", file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "تصدير السجل").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
