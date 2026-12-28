package app.raqib

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityWindowInfo

/**
 * The screens besides the phone's own: Samsung DeX, or any monitor with its own desktop. Android
 * reports the phone's screen by default, so without this a desktop screen would never be checked.
 */
internal object Screens {
    /** One app window on an external screen. [pkg] is empty when Android does not say whose it is. */
    data class Win(val id: Int, val display: Int, val pkg: String, val box: DeskPlan.Box)

    private fun manager(c: Context) = c.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

    fun externalIds(c: Context): List<Int> = if (Build.VERSION.SDK_INT < 30) emptyList() else runCatching {
        manager(c).displays.filter { it.displayId != Display.DEFAULT_DISPLAY && it.state != Display.STATE_OFF && it.flags and Display.FLAG_PRIVATE == 0 }.map { it.displayId }
    }.getOrDefault(emptyList())

    fun phoneOn(c: Context): Boolean = runCatching { manager(c).getDisplay(Display.DEFAULT_DISPLAY).state != Display.STATE_OFF }.getOrDefault(true)

    /** A context whose windows open on [display]; the service itself for the phone's screen. */
    fun context(service: AccessibilityService, display: Int): Context =
        if (display == Display.DEFAULT_DISPLAY) service
        else manager(service).getDisplay(display)?.let { service.createDisplayContext(it) } ?: service

    /** App windows on each external screen, front first. A screen that only mirrors the phone has none and is left out. */
    fun desk(service: AccessibilityService): Map<Int, List<Win>> {
        val ids = externalIds(service)
        if (ids.isEmpty() || Build.VERSION.SDK_INT < 30) return emptyMap()
        val all = runCatching { service.windowsOnAllDisplays }.getOrNull() ?: return emptyMap()
        return ids.mapNotNull { id ->
            val wins = all.get(id).orEmpty().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.sortedByDescending { it.layer }.map { w ->
                val r = Rect().also { w.getBoundsInScreen(it) }
                Win(w.id, id, runCatching { w.root?.packageName?.toString() }.getOrNull().orEmpty(), DeskPlan.Box(r.left, r.top, r.right, r.bottom))
            }.filter { it.pkg != service.packageName }
            if (wins.isEmpty()) null else id to wins
        }.toMap()
    }

    fun onDesk(service: AccessibilityService, pkg: String): Win? = desk(service).values.flatten().firstOrNull { it.pkg == pkg }

    /** Windows of every screen, for checks that read text rather than pixels. */
    fun allWindows(service: AccessibilityService): List<AccessibilityWindowInfo> {
        val phone = service.windows.orEmpty()
        if (Build.VERSION.SDK_INT < 30) return phone
        val ids = externalIds(service)
        if (ids.isEmpty()) return phone
        val all = runCatching { service.windowsOnAllDisplays }.getOrNull() ?: return phone
        return phone + ids.flatMap { all.get(it).orEmpty() }
    }

    private fun launcher(service: AccessibilityService) = Nodes.roots(service) { Locks.isHome(it) }
    private val RECENTS = listOf("recents_activity_root_view", "clear_all", "task_scene", "overview_panel")
    private val CLOSE_ALL = setOf("إغلاق الكل", "مسح الكل", "close all", "clear all")

    /** The open-windows screen is in view. It belongs to the launcher, so its parts tell it from the home screen. */
    fun recentsOpen(service: AccessibilityService): Boolean = runCatching {
        launcher(service).any { root ->
            val pkg = root.packageName?.toString().orEmpty()
            RECENTS.any { id -> root.findAccessibilityNodeInfosByViewId("$pkg:id/$id").orEmpty().any { it.isVisibleToUser } }
        }
    }.getOrDefault(false)

    /** Presses "close all" on the open-windows screen. */
    fun closeAll(service: AccessibilityService): Boolean = runCatching {
        launcher(service).any { root -> val pkg = root.packageName?.toString().orEmpty(); Nodes.tap(root, listOf("$pkg:id/clear_all_button", "$pkg:id/clear_all"), CLOSE_ALL) }
    }.getOrDefault(false)

    /** Another app in view beside the one in front, as in a split screen, that [wanted] picks. */
    fun beside(service: AccessibilityService, wanted: (String) -> Boolean): String? = runCatching {
        service.windows.orEmpty().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.mapNotNull { it.root?.packageName?.toString() }.firstOrNull(wanted)
    }.getOrNull()

    /** The app in front on the phone's own screen. With a desktop attached the active window may be over there. */
    fun phoneFront(service: AccessibilityService): String? {
        if (externalIds(service).isEmpty()) return runCatching { service.rootInActiveWindow?.packageName?.toString() }.getOrNull()
        val wins = runCatching { service.windows }.getOrNull().orEmpty().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val front = wins.firstOrNull { it.isActive || it.isFocused } ?: wins.maxByOrNull { it.layer }
        return runCatching { front?.root?.packageName?.toString() }.getOrNull()
    }
}
