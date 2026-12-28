package app.raqib

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/**
 * Looks at the screen every few seconds, on the phone itself. A frame lives in memory for the moment
 * it takes to check it and is never written anywhere.
 */
class WatchService : AccessibilityService() {
    private class ShotFailure(val code: Int) : Exception("screenshot failed ($code)")
    private class Front(val pkg: String?, val display: Int = Display.DEFAULT_DISPLAY)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val cards by lazy { Cards(this) }
    private val deskLock by lazy { DeskLock(this) }
    private val tracker = Grades.Tracker(); private val homeTracker = Grades.Tracker()
    private val silent = Grades.SilentLimit(); private val unlockable = Grades.SilentLimit()
    private val verses = VersePlan()
    private var warn = Scan.Warn()
    private var homeWatch = HomeWatch()
    private var browsers = emptySet<String>()
    private var nextScan = 0L; private var nextDesk = 0L; private var lastScan = 0L; private var homeSince = 0L; private var nextTick = 0L; private var nextLock = 0L; private var failures = 0
    internal val reciting get() = cards.reciting
    private var screen: BroadcastReceiver? = null

    val pageHeld get() = cards.holding
    internal fun pageClosed(seconds: Int, shut: Long?, display: Int) = cards.pageClosed(seconds, shut, display)
    internal fun settingsShut(until: Long, display: Int) = cards.settingsShut(until, display)
    fun checkDesk() = deskLock.check()

    override fun onServiceConnected() {
        running = WeakReference(this)
        Locks.learn(this); SettingsGuard.connected()
        browsers = runCatching { packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), android.content.pm.PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet() }.getOrDefault(emptySet())
        screen = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_USER_PRESENT) SettingsGuard.check(this@WatchService); wake.trySend(Unit) } }
        registerReceiver(screen, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) })
        scope.launch { while (isActive) {
            runCatching { step() }.onFailure { if (it is CancellationException) throw it; SystemClock.elapsedRealtime().let { t -> nextScan = maxOf(nextScan, t + 3_000L); nextDesk = maxOf(nextDesk, t + 3_000L) }; android.util.Log.w("Raqib", "scan", it) }
            val now = SystemClock.elapsedRealtime()
            withTimeoutOrNull((minOf(minOf(nextScan, nextDesk), minOf(nextTick, nextLock)) - now).coerceIn(200L, 30_000L)) { wake.receive() }
        } }
    }
    /** Switched off by hand: the time until it is on again counts against the day. */
    override fun onUnbind(intent: Intent?): Boolean { Store.put(this, "wentOff", true); return super.onUnbind(intent) }
    override fun onDestroy() { running = null; SettingsGuard.stop(); cards.dismiss(); deskLock.clear(); screen?.let { runCatching { unregisterReceiver(it) } }; scope.cancel(); super.onDestroy() }
    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString()
        runCatching { if (Store.guard(this)) SettingsGuard.observe(this, event) }.onFailure { android.util.Log.w("Raqib", "guard", it) }
        val now = SystemClock.elapsedRealtime()
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                cards.left(pkg) { warn = warn.ended(SystemClock.elapsedRealtime()) }
                if (!enforce(pkg)) { if (Locks.isHome(pkg)) homeSince = now; if (Locks.isHome(pkg) || Scan.fastScan(pkg, browsers)) soon(now + 1_200L) }
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED, AccessibilityEvent.TYPE_VIEW_SCROLLED -> if (event.eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED || Scan.fastScan(pkg, browsers)) soon(Scan.afterScroll(now, lastScan, nextScan))
        }
    }
    private fun soon(at: Long) { if (at < nextScan) { nextScan = at; wake.trySend(Unit) } }
    private fun enforce(pkg: String?): Boolean {
        val until = Locks.until(this, pkg) ?: return false
        if (Screens.externalIds(this).isNotEmpty()) { deskLock.check(); if (Screens.phoneFront(this) != pkg) return true }
        cards.stillLocked(until); return true
    }

    private fun open() = getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked && Screens.phoneOn(this)
    private suspend fun step() {
        val now = SystemClock.elapsedRealtime()
        if (now >= nextTick) { nextTick = now + 60_000L; Delay.tick(this); val seen = open(); Journey.count(this, if (!seen) Journey.State.IDLE else if (Store.scanning(this) && failures < 5) Journey.State.WATCH else Journey.State.BLIND); if (seen) remind() }
        // Android may merge the event of an app that opens with the next one, so a lock is also checked by looking.
        if (now >= nextLock) { val any = Locks.any(this); nextLock = now + if (any) 1_000L else 15_000L; if (any && open() && !cards.covering && !cards.holding && enforce(Screens.phoneFront(this))) return }
        if (!Store.scanning(this)) { nextScan = now + 5_000L; nextDesk = now + 5_000L; return }
        if (now >= nextDesk) desk(now)
        if (now < nextScan) return
        if (!open()) { nextScan = now + 5_000L; return }
        val front = Screens.phoneFront(this)
        val pkg = if (Locks.isHome(front) || Scan.fastScan(front, browsers)) front else Screens.beside(this) { Scan.fastScan(it, browsers) } ?: front
        if (cards.covering) { nextScan = now + 1_000L; return }
        nextScan = now + when {
            warn.active(now) -> Scan.WARN_SCAN_MS
            Locks.isHome(pkg) -> HomeWatch.nextMs(Screens.recentsOpen(this), now - homeSince)
            Scan.fastScan(pkg, browsers) -> Scan.fastScanMillis(Math.random())
            else -> 20_000L + (Math.random() * 40_000).toLong()
        }
        lastScan = now
        try {
            val shot = take(Display.DEFAULT_DISPLAY)
            val scores = try { withContext(Dispatchers.Default) { Classifier.classify(this@WatchService, shot) } } finally { shot.recycle() }
            Store.put(this, "lastScan", System.currentTimeMillis()); failures = 0
            frame(scores, Front(pkg))
        } catch (e: ShotFailure) {
            // A page protected from capture, such as a bank's, is not Raqib being off.
            if (e.code != ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) failures++; nextScan = now + 2_000L }
    }

    /** At most one reminder, and only on an empty screen outside a call; it is asked again the next minute. */
    internal fun remind(local: Double = Journey.local()) {
        if (cards.showing || getSystemService(android.media.AudioManager::class.java).mode != android.media.AudioManager.MODE_NORMAL) return
        val day = Journey.day(local); fun done(n: String) = Store.int(this, "nudged_$n", -1).takeIf { it == day }
        Delay.pending(this).firstOrNull { it.ready }?.let { q ->
            if (done("READY") == null && cards.remind("خلصت الـ24 ساعة", "طلبك جاهز. تبي تكمّله أو يبقى رقيب شغّال؟ إذا ما رديت خلال ساعتين ينلغي.", "خلّه شغّال", "افتح رقيب", { Delay.cancel(this, q.what) }) { MainActivity.open(this, 2) }) Store.put(this, "nudged_READY", day)
            return
        }
        val n = Nudge.due(local, Store.int(this, "morning", 7), Store.int(this, "night", 22), if (Store.flag(this, "hard", true)) HardHour.start(HardHour.bars(Store.log(this))) else null) { done(it.name) } ?: return
        val plan = Recovery.plan(this)
        val shown = when (n) {
            Nudge.MORNING -> cards.remind("خطة اليوم", "إذا جتني الرغبة، $plan.", "اعتمدها", "غيّرها", { Store.put(this, "planDay", day) }) { MainActivity.open(this, 0) }
            Nudge.NIGHT -> cards.remind("كيف كان يومك؟", Words.streak(Journey.stats(this).streak), "الحمد لله، ثبتّ", "تعثرت") { MainActivity.open(this, 1) }
            Nudge.HARD -> cards.remind("وقتك الصعب قرّب", "استعن بالله. خطتك: $plan.", "تم", "ساعدني الآن") { MainActivity.help(this) }
        }
        if (shown) Store.put(this, "nudged_${n.name}", day)
    }

    /** External screens such as Samsung DeX: each window is checked on its own, front first. */
    private suspend fun desk(now: Long) {
        val desk = Screens.desk(this)
        if (desk.isEmpty()) { nextDesk = now + Scan.DESK_IDLE_MS; return }
        deskLock.check()
        nextDesk = now + if (warn.active(now)) Scan.WARN_SCAN_MS else if (desk.values.flatten().any { Scan.fastScan(it.pkg, browsers) }) Scan.fastScanMillis(Math.random()) else Scan.DESK_SCAN_MS
        for ((id, wins) in desk) try {
            val shot = take(id)
            val found = try { withContext(Dispatchers.Default) {
                val canvas = Canvas(shot); val black = Paint()
                DeskPlan.visible(wins.map { it.box }, shot.width, shot.height).map { (i, b) ->
                    val crop = Bitmap.createBitmap(shot, b.left, b.top, b.width, b.height)
                    val s = try { Classifier.classify(this@WatchService, crop, wide = true) } finally { if (crop !== shot) crop.recycle() }
                    // What this window shows is not counted again for the ones behind it.
                    canvas.drawRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), black)
                    wins[i] to s
                }
            } } finally { shot.recycle() }
            found.forEach { (win, s) -> frame(s, Front(win.pkg.ifBlank { null }, id)) }
        } catch (e: ShotFailure) { nextDesk = now + 2_000L }
    }

    internal suspend fun take(display: Int): Bitmap = suspendCancellableCoroutine { go ->
        takeScreenshot(display, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val buffer = result.hardwareBuffer
                try { val hard = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace) ?: throw ShotFailure(-1); val soft = try { hard.copy(Bitmap.Config.ARGB_8888, true) } finally { hard.recycle() }; if (go.isActive) go.resume(soft) }
                catch (e: Exception) { if (go.isActive) go.resumeWithException(e) } finally { buffer.close() }
            }
            override fun onFailure(code: Int) { if (go.isActive) go.resumeWithException(ShotFailure(code)) }
        })
    }

    private fun name(f: Front): String { val pkg = f.pkg ?: return "تطبيق غير معروف"; val n = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg); return if (f.display == 0) n else "$n (شاشة خارجية)" }
    private fun log(f: Front, r: Grades.Reading, kind: Entry.Kind) = Store.add(this, Entry(System.currentTimeMillis(), name(f), (r.score * 100).toInt(), r.explicit, kind))

    private fun frame(scores: Scan.Scores?, f: Front) {
        val r = scores?.reading; val now = SystemClock.elapsedRealtime(); val rules = Grades.Rules()
        val home = Locks.isHome(f.pkg) && f.display == 0
        if (r == null) { if (home) homeWatch.clean(); return }
        if (warn.active(now) && warn.pkg == f.pkg && (r.score >= rules.possible || r.strongNow)) return hit(r, f)
        val out = (if (home) homeTracker else tracker).add(System.currentTimeMillis(), r.score, r.explicit, Grades.Kind.SEEN, rules, r.strongNow)
        // Right after a warning the thumbnail is of what was warned about, so a possible reading is enough.
        val warned = home && warn.pkg != null && now - warn.endsAt <= Scan.RETURN_WINDOW_MS && r.score >= rules.possible
        if (!out.strong && out.confirmed == 0 && !warned) { if (silent.allow(name(f), now)) log(f, r, Entry.Kind.SEEN); return }
        if (home && homeWatch.hit(Screens.recentsOpen(this), now)) cards.recents { homeWatch.closed(SystemClock.elapsedRealtime()); soon(SystemClock.elapsedRealtime() + 700L) }
        hit(r, f)
    }
    internal fun hit(r: Grades.Reading, pkg: String) = hit(r, Front(pkg))
    private fun hit(r: Grades.Reading, f: Front) {
        val now = SystemClock.elapsedRealtime(); val pkg = f.pkg
        if (pkg == null || !Locks.lockable(pkg, packageName)) { if (unlockable.allow(pkg ?: "?", now)) log(f, r, Entry.Kind.SEEN); return }
        val (step, next) = Scan.step(pkg, now, warn)
        warn = next
        verses.hit(System.currentTimeMillis(), r.explicit)
        val locks = Store.lock(this)
        when (step) {
            Scan.Step.WAIT -> Unit
            Scan.Step.LOCK -> { log(f, r, Entry.Kind.LOCK); tracker.add(System.currentTimeMillis(), 0f, false, Grades.Kind.LOCK, Grades.Rules())
                if (!locks) { cards.dismiss(); dueVerse()?.let { cards.verse(it) } ?: performGlobalAction(GLOBAL_ACTION_HOME) }
                else { val until = Locks.lock(this, pkg); nextLock = now + 1_000L; wake.trySend(Unit); if (f.display != 0) { cards.dismiss(); deskLock.check() } else cards.locked(name(f), until, dueVerse()) } }
            Scan.Step.WARN, Scan.Step.WARN_SHORT -> { log(f, r, Entry.Kind.WARN)
                cards.warn(pkg, if (step == Scan.Step.WARN) Scan.WARN_SECONDS else Scan.SHORT_WARN_SECONDS, locks, f.display, Recovery.stake(this), { warn = warn.ended(SystemClock.elapsedRealtime()) }) { dueVerse()?.let { cards.verse(it) } } }
        }
        if (warn.active(now)) { if (f.display == 0) soon(now + Scan.WARN_SCAN_MS) else { nextDesk = minOf(nextDesk, now + Scan.WARN_SCAN_MS); wake.trySend(Unit) } }
    }
    private fun dueVerse(): Texts.Verse? { val now = System.currentTimeMillis(); return if (verses.due(now)) Texts.next(this)?.also { verses.shown(now) } else null }

    companion object {
        private var running: WeakReference<WatchService>? = null
        fun current(): WatchService? = running?.get()
    }
}
