package app.raqib

import android.app.UiAutomation
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runners.MethodSorters

/** The real service and cards on a real Android, over the real settings app. */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class PhoneTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ui = inst.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private val app = inst.targetContext
    private val target = "com.android.settings"
    private fun sh(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).bufferedReader().readText()
    private fun until(seconds: Int, done: () -> Boolean): Boolean { val end = System.currentTimeMillis() + seconds * 1000; while (System.currentTimeMillis() < end) { if (done()) return true; Thread.sleep(50) }; return false }
    private fun service() = WatchService.current()
    private fun windows() = service()?.windows.orEmpty()
    private fun card() = windows().firstOrNull { it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
    private fun front(pkg: String) = windows().any { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root?.packageName == pkg }
    private fun save(name: String) { Thread.sleep(900); val f = File(app.getExternalFilesDir(null), "$name.png"); ui.takeScreenshot().let { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }; sh("mkdir -p /sdcard/Download/raqib"); sh("cp ${f.path} /sdcard/Download/raqib/$name.png") }
    private val sensitive = Grades.Reading(.84f, true, true, "exposed")

    @Before fun on() {
        app.getSharedPreferences("raqib", 0).edit().clear().commit(); app.getSharedPreferences("guard", 0).edit().clear().commit(); app.getSharedPreferences("held", 0).edit().clear().commit(); Store.clearLog(app); Journey.replace(app, Journey()); Store.put(app, "welcomed", true)
        // No reminder of its own while a test runs, whatever the time is.
        Store.put(app, "morning", -1); Store.put(app, "night", -1); Store.put(app, "hard", false)
        sh("settings put secure enabled_accessibility_services ${app.packageName}/app.raqib.WatchService"); sh("settings put secure accessibility_enabled 1")
        assertTrue("service", until(30) { service() != null }); Thread.sleep(1000)
    }
    @After fun off() { sh("settings delete secure enabled_accessibility_services"); sh("am force-stop $target"); until(5) { service() == null } }

    @Test fun a_itHasNoInternet() {
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toList()
        assertTrue("$asked", asked.none { "INTERNET" in it || "NETWORK" in it })
    }
    @Test fun b_theModelsRunAndAPlainScreenIsClean() {
        val page = Bitmap.createBitmap(1080, 2200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF88AACC.toInt()) }
        assertNotNull("first model", Classifier.classify(app, page)); assertTrue("NudeNet", NudeDetector.available(app)); assertNotNull(NudeDetector.detect(app, page)); assertNotNull("Marqo", MarqoFilter.score(app, page)); assertNull(Classifier.classify(app, page)!!.reading)
    }
    private fun cards() = windows().count { it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
    private fun words() = windows().filter { it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }.mapNotNull { it.root }.flatMap { r -> ArrayList<String>().also { Nodes.collect(r, it, 0, intArrayOf(0)) } }
    private fun says(text: String, seconds: Int = 8) = until(seconds) { words().any { text in it } }
    private fun press(label: String) { val r = Rect(); assertTrue("$label in ${words()}", until(5) { windows().filter { it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }.mapNotNull { it.root }.flatMap { it.findAccessibilityNodeInfosByText(label) }.firstOrNull { it.isClickable }?.also { it.getBoundsInScreen(r) } != null }); sh("input tap ${r.centerX()} ${r.centerY()}") }
    private fun hit(pkg: String) = inst.runOnMainSync { service()!!.hit(sensitive, pkg) }
    /** An app that can be locked: settings never can. */
    private fun launch(): String {
        val pkg = listOf("com.android.chrome", "com.android.deskclock", "com.google.android.deskclock", "com.android.contacts", "com.google.android.contacts").first { app.packageManager.getLaunchIntentForPackage(it) != null }
        sh("monkey -p $pkg -c android.intent.category.LAUNCHER 1"); assertTrue("app open", until(20) { front(pkg) }); return pkg
    }
    @Test fun c_aDetectionWarnsThenLocksWithAVerse() {
        val pkg = launch(); hit(pkg)
        assertTrue("warning", until(8) { card() != null }); val r = Rect().also { card()!!.getBoundsInScreen(it) }; assertTrue("compact $r", r.height() < 1500); assertEquals("one card", 1, cards()); Thread.sleep(Scan.GRACE_MS)
        hit(pkg); hit(pkg)
        assertTrue("locked", until(5) { Locks.until(app, pkg) != null }); assertTrue("left", until(8) { !front(pkg) })
        assertNotNull("a clock set forward does not open it", Locks.until(app, pkg, System.currentTimeMillis() + 86_400_000L))
        assertTrue("the lock card covers the screen and says so: ${words()}", says("وقفناها هنا") && until(5) { card()?.let { c -> Rect().also(c::getBoundsInScreen).height() > 1500 } == true }); assertEquals("one card", 1, cards())
        Store.put(app, "morning", 7); inst.runOnMainSync { service()!!.remind(Journey.today() * Journey.DAY + 7 * 3600 + 60) }; Store.put(app, "morning", -1); Thread.sleep(300); assertTrue("a reminder waits", says("وقفناها هنا", 1)); assertEquals(-1, Store.int(app, "nudged_MORNING", -1)); assertEquals(1, cards())
        assertTrue("recited", until(8) { service()!!.reciting }); save("locked"); assertEquals("still one card", 1, cards())
        assertEquals(listOf(Entry.Kind.WARN, Entry.Kind.LOCK), Store.log(app).map { it.kind })
        press("تمام"); assertTrue("the first press closes it", until(4) { card() == null }); assertTrue("and stops the recitation", until(3) { !service()!!.reciting })
        sh("monkey -p $pkg -c android.intent.category.LAUNCHER 1"); assertTrue("closed again", says("التطبيق مقفول", 10)); assertTrue(until(8) { !front(pkg) }); assertEquals(1, cards()); assertTrue("goes by itself", until(12) { card() == null })
    }
    /** The app is already open when the lock is there, so no event tells the service about it. */
    @Test fun c1_aLockedAppIsClosedWithoutAnEvent() {
        val pkg = launch(); Thread.sleep(2500); assertNull(card()); Locks.lock(app, pkg)
        assertTrue("closed by looking: ${words()}", says("التطبيق مقفول", 25)); assertTrue(until(8) { !front(pkg) }); assertEquals(1, cards()); assertTrue("goes by itself", until(12) { card() == null })
    }
    @Test fun c2_closingTheWarnedAppNeverLocks() {
        val pkg = launch(); hit(pkg); assertTrue("warning", says("غُض بصرك")); save("warning")
        assertTrue("it ends by itself", until(15) { card() == null }); assertNull("not locked", Locks.until(app, pkg))
        // Back in the same app: a shorter warning, and the first press leaves the app at once.
        hit(pkg); assertTrue("short warning", says("غُض بصرك")); press("أغلق التطبيق"); assertTrue("closed at the first press", until(4) { card() == null }); assertTrue(until(8) { !front(pkg) }); assertNull("not locked", Locks.until(app, pkg))
    }
    @Test fun c3_remindersComeOnceAndOneAtATime() {
        Store.put(app, "night", 22); Store.put(app, "morning", 7); val day = Journey.today() * Journey.DAY; sh("input keyevent HOME"); Thread.sleep(1500)
        inst.runOnMainSync { service()!!.remind(day + 7 * 3600 + 60) }; assertTrue(says("خطة اليوم")); save("reminder"); inst.runOnMainSync { service()!!.remind(day + 22 * 3600 + 60) }; Thread.sleep(500); assertEquals(1, cards()); assertTrue("the second waits", says("خطة اليوم"))
        press("اعتمدها"); assertTrue(until(4) { card() == null }); assertEquals(Journey.today(), Store.int(app, "planDay", -1))
        inst.runOnMainSync { service()!!.remind(day + 7 * 3600 + 120) }; Thread.sleep(500); assertNull("once a day", card())
        inst.runOnMainSync { service()!!.remind(day + 22 * 3600 + 60) }; assertTrue(says("كيف كان يومك؟")); val pkg = launch(); hit(pkg); assertTrue("a warning takes its place", says("غُض بصرك")); assertEquals(1, cards())
        // Many in a row: never more than one, and none left behind.
        repeat(20) { inst.runOnMainSync { service()!!.hit(sensitive, pkg) }; assertTrue("${cards()} cards", until(2) { cards() <= 1 }) }
    }
    @Test fun d_looseningWaitsWithTheGuardOn() {
        assertTrue(Delay.change(app, Delay.What.LOCK, "false")); assertTrue(Delay.change(app, Delay.What.LOCK, "true")); assertTrue(Delay.change(app, Delay.What.GUARD, "true"))
        assertFalse(Delay.change(app, Delay.What.SCAN, "false")); assertTrue(Store.scanning(app)); assertEquals(1, Delay.pending(app).size); assertFalse("not yet", Delay.confirm(app, Delay.What.SCAN)); Delay.cancel(app, Delay.What.SCAN); assertTrue(Delay.pending(app).isEmpty())
        assertFalse(Delay.change(app, Delay.What.GUARD, "false")); Store.put(app, "requests", Store.text(app, "requests").replace("\"waited\":0", "\"waited\":${Delay.WAIT_MS - 1}")); Thread.sleep(50); Delay.tick(app); assertTrue("a day later it still asks", Store.guard(app)); assertTrue(Delay.confirm(app, Delay.What.GUARD)); assertFalse("and a yes switches it off", Store.guard(app))
    }
    @Test fun e_thePageThatSwitchesItOffIsClosedOnlyWithTheGuard() {
        val page = "am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:${app.packageName} -f 0x10008000"
        sh(page); assertTrue(until(10) { front(target) }); Thread.sleep(2500); assertNull("open without the guard", card()); sh("am force-stop $target")
        Store.put(app, "guard", true); sh(page); assertTrue("covered", until(20) { card() != null }); save("page-closed"); assertTrue(until(10) { !front(target) })
    }
    @Test fun f_theScreens() {
        val now = System.currentTimeMillis(); val d = Store.dayStart(); val span = (now - d).coerceAtLeast(3_000)
        Store.add(app, Entry(d + span / 3, "كروم", 68, false, Entry.Kind.WARN)); Store.add(app, Entry(d + span * 2 / 3, "إكس", 84, true, Entry.Kind.WARN)); Store.add(app, Entry(now - 1000, "إكس", 91, true, Entry.Kind.LOCK))
        for (k in 1..9) Store.add(app, Entry(d - k * 86_400_000L - 5_400_000, "إكس", 80, true, Entry.Kind.WARN))
        Recovery.save(app, Recovery(listOf("أبي أنام مرتاح البال", "أبي أكون قدوة لعيالي"), 8))
        val today = Journey.today(); fun days(n: Int) = Journey.replace(app, Journey((1..n).associateTo(HashMap()) { today - it to Journey.Day(9000.0) }, Journey.boot(app), android.os.SystemClock.uptimeMillis() / 1000.0, Journey.local(), 7))
        fun shot(name: String, extra: String) { sh("am start -W -n ${app.packageName}/app.raqib.MainActivity $extra"); assertTrue(until(10) { front(app.packageName) }); Thread.sleep(2200); save(name) }
        fun down(n: Int) { repeat(n) { sh("input swipe 540 1700 540 500 250") }; Thread.sleep(600) }
        days(12); shot("today", "--ei tab 0"); down(2); save("today-2"); shot("journey", "--ei tab 1"); down(2); save("journey-2"); shot("settings", "--ei tab 2"); down(1); save("settings-2"); down(4); save("settings-3"); sh("input swipe 540 700 540 1300 300"); Thread.sleep(600); save("settings-4"); Report.text(app, "جوال", true).let { t -> assertTrue(t, t.contains("النظام: أندرويد")); Store.log(app).forEach { e -> assertTrue("no app names in a report", !t.contains(e.app)) } }
        shot("help", "--es over help"); shot("welcome", "--es over welcome"); shot("stop", "--es over stop:SCAN"); shot("guard", "--es over guard")
        Store.put(app, "guard", true); Delay.change(app, Delay.What.SCAN, "false"); days(90); shot("today-90", "--ei tab 0"); days(0); shot("today-0", "--ei tab 0"); days(12); Journey.slip(app); shot("today-slip", "--ei tab 0"); shot("settings-wait", "--ei tab 2")
        days(14); Journey.with(app, true) { it.cheered = 3 }; sh("input keyevent HOME"); Thread.sleep(1500); shot("party", ""); sh("input keyevent BACK"); Thread.sleep(800)
        Store.put(app, "look", "dark"); Store.put(app, "large", true); sh("am force-stop $target"); days(12); shot("today-dark", "--ei tab 0"); sh("input keyevent HOME")
    }
}
