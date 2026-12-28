package app.raqib

import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class TvTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ui = inst.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private val app = inst.targetContext
    private fun sh(c: String) = ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(c)).bufferedReader().readText()
    private fun until(s: Int, ok: () -> Boolean): Boolean { val end = System.currentTimeMillis() + s * 1000; while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(80) }; return false }
    private fun save(n: String) { Thread.sleep(900); val f = File(app.getExternalFilesDir(null), "$n.png"); ui.takeScreenshot().let { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }; sh("mkdir -p /sdcard/Download/raqib"); sh("cp ${f.path} /sdcard/Download/raqib/$n.png") }

    @Test fun modelsRunAndAPlainPictureIsClean() { val b = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3377AA.toInt()) }; assertNull(TvClassifier(app).check(b)); assertNotNull(NudeDetector.detect(app, b)) }
    @Test fun itScansWarnsAndLocks() {
        app.getSharedPreferences("raqib", 0).edit().clear().commit(); app.getSharedPreferences("held", 0).edit().clear().commit(); Store.clearLog(app); Store.put(app, "welcomed", true); Store.put(app, "hard", false); val today = Journey.today(); Journey.replace(app, Journey((1..12).associateTo(HashMap()) { today - it to Journey.Day(9000.0) }, Journey.boot(app), android.os.SystemClock.uptimeMillis() / 1000.0, Journey.local(), 7))
        sh("settings put secure enabled_accessibility_services ${app.packageName}/app.raqib.WatchService"); sh("settings put secure accessibility_enabled 1"); assertTrue("service", until(30) { WatchService.current != null })
        sh("appops set ${app.packageName} PROJECT_MEDIA allow"); sh("am start -W -n ${app.packageName}/app.raqib.MainActivity"); inst.runOnMainSync { AskActivity.ensure(app, true) }
        assertTrue("capture", until(20) { CaptureService.active }); Thread.sleep(1500); save("tv-home")
        val apps = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).flatMap { app.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(it), 0) }.map { it.activityInfo }
        println("apps: " + apps.map { it.packageName })
        // Whichever app this TV has that opens and stays in front.
        val pkg = apps.filter { Locks.lockable(it.packageName, app.packageName) && "setting" !in it.packageName }.distinctBy { it.packageName }.first { a -> sh("am start -W -n ${a.packageName}/${a.name}"); until(10) { WatchService.front == a.packageName } && !until(3) { WatchService.front != a.packageName } }.packageName
        println("using $pkg")
        assertTrue("a real frame was checked", until(30) { Store.long(app, "lastScan") > 0 })
        val r = Grades.Reading(.84f, true, true, "exposed"); fun hit() = inst.runOnMainSync { WatchService.current!!.found(pkg, r) }
        ui.serviceInfo = ui.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        fun cards() = ui.windows.count { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
        fun watch() = WatchService.current!!
        hit(); assertTrue(watch().warning); save("tv-warning"); assertTrue("ends by itself", until(15) { !watch().showing }); assertNull(Locks.until(app, pkg)); Thread.sleep(1000)
        hit(); assertTrue("a shorter warning", watch().warning); assertTrue("one card", until(3) { cards() == 1 }); Thread.sleep(Scan.GRACE_MS); hit(); assertNotNull("a clock set forward does not open it", Locks.until(app, pkg, System.currentTimeMillis() + 86_400_000L)); assertNotNull(Locks.until(app, pkg)); assertTrue("left", until(10) { WatchService.front != pkg }); assertTrue("one card, not ${cards()}", until(3) { cards() == 1 }); assertTrue("recited", until(6) { watch().reciting }); save("tv-locked"); sh("input keyevent DPAD_CENTER"); assertTrue("the first press closes it", until(4) { !watch().showing && cards() == 0 }); assertFalse(watch().reciting)
        assertEquals(listOf(Entry.Kind.WARN, Entry.Kind.WARN, Entry.Kind.LOCK), Store.log(app).map { it.kind }); sh("am start -W -n ${app.packageName}/app.raqib.MainActivity"); Thread.sleep(3000); save("tv-after")
        // Many in a row: never more than one card.
        repeat(20) { inst.runOnMainSync { watch().found(WatchService.front ?: pkg, r); watch().remind() }; assertTrue(until(2) { cards() <= 1 }) }; Thread.sleep(500); sh("input keyevent DPAD_CENTER")
        Report.text(app, "تلفاز", true).let { t -> assertTrue(t, t.contains("آخر فحص: قبل") || t.contains("ما بدأ")); Store.log(app).forEach { e -> assertTrue("no app names in a report", !t.contains(e.app)) } }
        for (n in listOf("JOURNEY", "SETTINGS", "PRIVACY", "REPORT", "WELCOME", "HELP", "STEP", "CAUSE", "PARTY", "GUARD", "STOP", "HOME")) { sh("am start -W -n ${app.packageName}/app.raqib.MainActivity -f 0x24000000 --es page $n"); Thread.sleep(1200); save("tv-${n.lowercase()}") }
    }
}
