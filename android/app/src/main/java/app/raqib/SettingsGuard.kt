package app.raqib

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** Which system pages can switch Raqib off or remove it, read from their text alone. */
internal object SettingsPages {
    /** The name on its own: «الرقيب» is another app. */
    private val NAME = Regex("(?<![\\p{L}\\p{M}])[لبو]?رقيب(?![\\p{L}\\p{M}])|(?<![a-z])raqib(?![a-z])", RegexOption.IGNORE_CASE)
    private val OFF = listOf("إيقاف", "ايقاف", "تعطيل", "turn off", "stop ", "disable")
    private val REMOVE = listOf("إلغاء التثبيت", "إلغاء تثبيت", "إزالة التثبيت", "إزالة تثبيت", "uninstall")
    /** Buttons that appear on an app's own page, not on lists of apps. */
    private val APP_PAGE = listOf("فرض الإيقاف", "فرض إيقاف", "إيقاف إجباري", "force stop", "مسح البيانات", "محو البيانات", "clear data") + REMOVE
    /** One UI's own titles: both put accessibility services back to off. Their menu lists them with the factory reset. */
    private val RESET = setOf("إعادة ضبط إمكانية الوصول", "إعادة ضبط كل الإعدادات", "reset accessibility settings", "reset all settings")
    private val RESET_BUTTON = setOf("إعادة الضبط", "إعادة ضبط", "reset", "reset settings")
    private val RESET_MENU = listOf("المصنع", "factory")

    /** Raqib's own page in accessibility settings, the one he is switched on from. */
    const val OWN_PAGE = "صفحة رقيب في إمكانية الوصول"

    /** A tap on Raqib's row in accessibility settings: its page is about to open, so it is closed before it does. */
    fun entering(pkg: String, clicked: List<String>) = pkg.contains("accessibility") && clicked.any { it.length <= 140 && named(it) }

    fun named(text: String) = NAME.containsMatchIn(text)
    private fun String.any(words: List<String>) = lowercase().let { t -> words.any { it in t } }

    fun installer(pkg: String) = pkg.endsWith("packageinstaller")
    /** Pages worth reading: settings, the uninstall dialog, and the launcher's own uninstall question. */
    fun watched(pkg: String, own: String) = Nodes.isSettings(pkg, own) || installer(pkg) || Locks.isHome(pkg)

    /** What the page would do to Raqib, or null for a harmless page. */
    fun danger(pkg: String, texts: List<String>, known: Boolean = true): String? {
        val short = texts.filter { it.length <= 140 }
        val mine = short.filter { named(it) }
        if (Locks.isHome(pkg)) return if (mine.any { it.any(REMOVE) }) "طلب حذف رقيب" else null
        if (installer(pkg)) return if (mine.isNotEmpty() && (!known || short.any { it.any(REMOVE) })) "طلب حذف رقيب" else null
        // The words below are Arabic and English. In any other language every settings page naming Raqib is closed.
        if (!known) return if (mine.isNotEmpty()) "صفحة فيها رقيب، ولغة الجوال غير العربية والإنجليزية" else null
        val exact = short.map { it.trim().lowercase() }.toSet()
        if (exact.any { it in RESET } && exact.any { it in RESET_BUTTON } && short.none { it.any(RESET_MENU) }) return "إعادة ضبط إعدادات الجوال"
        if (mine.isEmpty()) return null
        if (mine.any { t -> !t.contains("السماح") && !t.lowercase().contains("allow") && t.any(OFF) && (t.contains("؟") || t.contains("?") || t.startsWith("هل")) }) return "إيقاف خدمة رقيب"
        if (mine.any { t -> t.contains("اختصار") || t.lowercase().contains("shortcut") || t.startsWith("استخدام") || t.lowercase().startsWith("use ") }) return OWN_PAGE
        if (mine.any { it.trim().length <= 12 } && short.any { it.length <= 30 && it.any(APP_PAGE) }) return "صفحة تطبيق رقيب في الإعدادات"
        return null
    }
}

/**
 * How hard repeated tries are answered. Each one within ten minutes of the last keeps the screen
 * covered longer, and from the second one the whole settings app stays closed until those minutes end.
 */
internal data class Tries(val count: Int, val last: Long) {
    fun next(now: Long) = Tries(if (now - last in 0 until WINDOW_MS) count + 1 else 1, now)
    val holdSeconds get() = (count * 5).coerceIn(5, 15)
    /** When the settings app opens again, or null while it is not closed. */
    fun shutUntil(now: Long): Long? = (last + WINDOW_MS).takeIf { count >= 2 && now - last in 0 until WINDOW_MS }
    companion object { const val WINDOW_MS = 10 * 60_000L }
}

/**
 * Closes the system pages that could switch Raqib off. It is the person's own choice, off until they
 * turn it on, and they can always turn it off again: that takes 24 hours (see [Delay]).
 *
 * Tapping fast must not get through, so the screen is covered in the same instant a page is found,
 * and while a settings page is in view it is read again and again.
 */
internal object SettingsGuard {
    private const val PREFS = "guard"
    private const val TRIES = "tries"
    private const val TRIED = "triedAt"
    private const val FAST_MS = 100L
    private const val SLOW_MS = 600L
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var graceUntil = 0L
    private var lastScan = 0L
    private var lastAction = 0L
    private var fastUntil = 0L
    /** The page was already open while it was allowed, so closing it afterwards is not an attempt. */
    private var allowedPage = false
    private var loop: Runnable? = null
    /** Settings windows on a desktop screen (Samsung DeX) that stay covered until they are closed. */
    @Volatile var deskWindows: Set<Int> = emptySet()
        private set

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun locked(c: Context) = Store.guard(c)
    /** Raqib is switched on from the very page this closes, so that page stays open for a moment. */
    fun connected() { graceUntil = SystemClock.uptimeMillis() + 20_000L }

    fun observe(service: WatchService, event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (!SettingsPages.watched(pkg, service.packageName)) return
        val now = SystemClock.uptimeMillis()
        val window = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        // The home screen changes all the time; only a dialog opening over it matters.
        if (Locks.isHome(pkg)) { if (window) scan(service); return }
        val click = event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        if (window || click) fastUntil = now + 3_000L
        // While all settings are closed there is nothing to read first: a page that is slow to answer is closed too.
        val until = if (window && pkg.endsWith(".settings") && now >= graceUntil && locked(service)) tries(service).shutUntil(System.currentTimeMillis()) else null
        if (until != null && !service.pageHeld) shut(service, until, 0)
        if (click && now >= graceUntil && locked(service) &&
            SettingsPages.entering(pkg, event.text.map { it.toString() } + listOfNotNull(event.contentDescription?.toString()))) {
            close(service, null, 0)
        } else if (window || now - lastScan >= FAST_MS) scan(service)
        follow(service)
    }

    /** Also asked for when the phone is unlocked: a settings page may have been left in view. */
    fun check(service: WatchService) { scan(service); follow(service) }
    fun stop() { loop?.let { handler.removeCallbacks(it) }; loop = null; deskWindows = emptySet() }

    /** Keeps reading while a settings page is in view. */
    private fun follow(service: WatchService) {
        if (loop != null) return
        val next = object : Runnable {
            override fun run() {
                if (loop !== this) return
                val awake = service.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false
                val inView = awake && locked(service) && scan(service)
                if (!inView && SystemClock.uptimeMillis() >= fastUntil) { loop = null; return }
                handler.postDelayed(this, if (SystemClock.uptimeMillis() < fastUntil) FAST_MS else SLOW_MS)
            }
        }
        loop = next
        handler.postDelayed(next, FAST_MS)
    }

    private class Page(val root: AccessibilityNodeInfo, val pkg: String, val display: Int, val window: Int, val app: Boolean)

    private fun pages(service: WatchService): List<Page> {
        val windows = runCatching { Screens.allWindows(service) }.getOrNull().orEmpty()
        return windows.mapNotNull { w ->
            val root = runCatching { w.root }.getOrNull() ?: return@mapNotNull null
            val pkg = root.packageName?.toString().orEmpty()
            if (!SettingsPages.watched(pkg, service.packageName)) return@mapNotNull null
            Page(root, pkg, if (Build.VERSION.SDK_INT >= 30) w.displayId else 0, w.id, w.type == AccessibilityWindowInfo.TYPE_APPLICATION)
        }
    }

    /** Reads every settings page in view and closes a dangerous one. True while one is in view. */
    private fun scan(service: WatchService): Boolean {
        val now = SystemClock.uptimeMillis()
        lastScan = now
        var inView = false
        try {
            val locked = locked(service)
            val known = android.content.res.Resources.getSystem().configuration.locales[0].language in setOf("ar", "en")
            var own = false
            val desk = HashSet<Int>()
            for (page in pages(service)) {
                val home = Locks.isHome(page.pkg)
                if (!home && page.app) inView = true
                val texts = ArrayList<String>()
                Nodes.collect(page.root, texts, 0, intArrayOf(0))
                val what = SettingsPages.danger(page.pkg, texts, known)
                if (what != null) {
                    // Only the page he is switched on from is spared for a moment, never the question that stops him.
                    if (!locked || (what == SettingsPages.OWN_PAGE && now < graceUntil)) { own = true; continue }
                    inView = true
                    if (page.display != 0) desk += page.window
                    // Already covered where it is: nothing more to do until it is closed.
                    if (page.window in deskWindows && !service.pageHeld) continue
                    close(service, page.root, page.display, quiet = allowedPage)
                }
                if (locked && now >= graceUntil && !home && page.app && !SettingsPages.installer(page.pkg)) {
                    val until = tries(service).shutUntil(System.currentTimeMillis()) ?: continue
                    if (page.display != 0) desk += page.window
                    if (page.window in deskWindows && !service.pageHeld) continue
                    shut(service, until, page.display)
                }
            }
            allowedPage = own
            if (desk != deskWindows) { deskWindows = desk; service.checkDesk() }
        } catch (error: Throwable) {
            android.util.Log.w("Raqib", "guard", error)
        }
        return inView
    }

    private fun tries(c: Context) = prefs(c).let { Tries(it.getInt(TRIES, 0), it.getLong(TRIED, 0L)) }

    private fun close(service: WatchService, root: AccessibilityNodeInfo?, display: Int, quiet: Boolean = false) {
        // Covered first: nothing under the card can be pressed while the page goes away.
        if (!service.pageHeld) {
            if (quiet) service.pageClosed(0, null, display)
            else {
                val tries = tries(service).next(System.currentTimeMillis())
                prefs(service).edit().putInt(TRIES, tries.count).putLong(TRIED, tries.last).apply()
                service.pageClosed(tries.holdSeconds, tries.shutUntil(tries.last), display)
            }
        }
        leave(service, display) { root != null && Nodes.clickCancel(root) }
    }

    private fun shut(service: WatchService, until: Long, display: Int) {
        if (!service.pageHeld) service.settingsShut(until, display)
        leave(service, display) { false }
    }

    private fun leave(service: WatchService, display: Int, cancel: () -> Boolean) {
        val now = SystemClock.uptimeMillis()
        if (now - lastAction < 400L) return
        lastAction = now
        if (!cancel()) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        // There is no home screen to go to on a desktop.
        if (display == 0) handler.postDelayed({ service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }, 250L)
    }
}
