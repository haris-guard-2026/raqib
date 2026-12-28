package app.raqib

import android.content.Context
import android.os.SystemClock

/**
 * After a detection the app it happened in stays locked for [Scan.LOCK_MS]. The end is kept on disk, so
 * a restart does not lift it, and is counted by the running time, so changing the clock does not move it.
 */
internal object Locks {
    private const val PREFS = "held"
    @Volatile private var homes = setOf("com.sec.android.app.launcher", "com.google.android.apps.nexuslauncher", "com.sec.android.app.desktoplauncher")
    /** Never locked: the phone must stay usable, calls above all. */
    @Volatile private var never = setOf("com.android.systemui", "android", "com.android.settings", "com.android.phone", "com.android.server.telecom", "com.android.tv.settings")

    /** Asks the phone which apps are its launchers and its dialer. */
    fun learn(c: Context) {
        val pm = c.packageManager
        fun of(i: android.content.Intent) = runCatching { pm.queryIntentActivities(i, android.content.pm.PackageManager.MATCH_ALL).map { it.activityInfo.packageName } }.getOrDefault(emptyList())
        homes = homes + of(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME)).filter { !it.endsWith("settings") }
        never = never + of(android.content.Intent(android.content.Intent.ACTION_DIAL))
    }

    /** The launcher, whose app-switch thumbnails repeat what an app already showed. */
    fun isHome(pkg: String?) = pkg in homes

    fun lockable(pkg: String?, own: String) = pkg != null && pkg.isNotBlank() && pkg != own && pkg !in never && pkg !in homes

    /** When a lock ends: by the clock, and by the time the device has been on in this run of it. */
    internal data class Held(val until: Long, val boot: String, val ends: Long) {
        /** The time left, or null once it has passed. The clock decides only after a restart, for [Scan.LOCK_MS] at most. */
        fun left(now: Long, boot: String, running: Long): Long? = (if (boot == this.boot) ends - running else until - now).takeIf { it > 0 }?.coerceAtMost(Scan.LOCK_MS)
        fun text() = "$until;$boot;$ends"
        companion object { fun parse(s: String?) = runCatching { s!!.split(';').let { Held(it[0].toLong(), it[1], it[2].toLong()) } }.getOrNull() }
    }
    fun lock(c: Context, pkg: String): Long {
        val until = System.currentTimeMillis() + Scan.LOCK_MS
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(pkg, Held(until, Journey.boot(c), SystemClock.elapsedRealtime() + Scan.LOCK_MS).text()).apply()
        return until
    }

    /** Whether any app is locked now. */
    fun any(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.keys.toList().any { until(c, it) != null }

    /** End of the lock for this app, or null when it is open. */
    fun until(c: Context, pkg: String?, now: Long = System.currentTimeMillis()): Long? {
        if (pkg == null) return null
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); val h = Held.parse(prefs.getString(pkg, null) ?: return null); val boot = Journey.boot(c); val running = SystemClock.elapsedRealtime()
        val left = h?.left(now, boot, running)
        if (left == null) { prefs.edit().remove(pkg).apply(); return null }
        // Counted by this run of the device from here on, so the clock is asked only once after a restart.
        if (h.boot != boot) prefs.edit().putString(pkg, Held(now + left, boot, running + left).text()).apply()
        return now + left
    }
}
