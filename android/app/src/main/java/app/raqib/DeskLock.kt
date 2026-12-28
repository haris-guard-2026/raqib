package app.raqib

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A locked app on a desktop screen. There is no "go home" there, so its window is covered until it
 * is closed or the lock ends. The caption stays free, so the window can always be closed.
 */
internal class DeskLock(private val service: AccessibilityService) {
    private class Shown(val view: View, val manager: WindowManager, var box: DeskPlan.Box, val pkg: String)
    private val handler = Handler(Looper.getMainLooper())
    private val shown = HashMap<Int, Shown>()
    private val loop = Runnable { update() }

    fun check() { handler.removeCallbacks(loop); handler.post(loop) }
    fun clear() { handler.removeCallbacks(loop); shown.keys.toList().forEach { remove(it) } }

    private fun update() {
        handler.removeCallbacks(loop)
        if (Build.VERSION.SDK_INT < 30) return
        val locked = Screens.desk(service).values.flatten().filter { Locks.until(service, it.pkg) != null || it.id in SettingsGuard.deskWindows }.associateBy { it.id }
        (shown.keys - locked.keys).toList().forEach { remove(it) }
        locked.values.forEach { win -> runCatching { place(win) } }
        if (locked.isNotEmpty()) handler.postDelayed(loop, 400L)
    }

    @androidx.annotation.RequiresApi(30)
    private fun place(win: Screens.Win) {
        val context = Screens.context(service, win.display)
        val density = context.resources.displayMetrics.density
        val box = DeskPlan.cover(win.box, (DeskPlan.CAPTION_DP * density).toInt()) ?: return remove(win.id)
        val old = shown[win.id]
        if (old != null) {
            if (old.box != box) { old.manager.updateViewLayout(old.view, params(box)); old.box = box }
            return
        }
        val until = Locks.until(service, win.pkg)
        if (until == null && win.id !in SettingsGuard.deskWindows) return
        val clock = java.text.SimpleDateFormat("h:mm a", java.util.Locale.forLanguageTag("ar-u-nu-latn")).format(java.util.Date(until ?: 0L))
        fun line(value: String, size: Float, color: Int) = TextView(context).apply {
            text = value; textSize = size; setTextColor(color); gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_RTL; setPadding(24, 12, 24, 12)
        }
        val view = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.parseColor("#0A252F")); isClickable = true
            addView(line(if (until != null) "التطبيق مقفل" else "هذه الصفحة مقفولة", 24f, Color.parseColor("#EE7D68")))
            addView(line(if (until != null) "يُفتح عند $clock.\nتقدر تغلق النافذة من أعلاها." else "منها يتوقف رقيب. تنفتح بعد انتهاء انتظارك.\nأغلق النافذة من أعلاها.", 16f, Color.WHITE))
        }
        val manager = context.getSystemService(WindowManager::class.java)
        manager.addView(view, params(box))
        shown[win.id] = Shown(view, manager, box, win.pkg)
    }

    @androidx.annotation.RequiresApi(30)
    private fun params(box: DeskPlan.Box) = at(box)

    private fun remove(id: Int) { shown.remove(id)?.let { runCatching { it.manager.removeView(it.view) } } }

    companion object {
        /** An overlay exactly over [box], in the screen's own pixels. */
        @androidx.annotation.RequiresApi(30)
        fun at(box: DeskPlan.Box) = WindowManager.LayoutParams(
            box.width, box.height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.LEFT; x = box.left; y = box.top; fitInsetsTypes = 0 }
    }
}
