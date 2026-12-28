package app.raqib

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo

/** Reading and pressing what is on screen. */
internal object Nodes {
    private val CANCEL = setOf("إلغاء", "الغاء", "إلغاء الأمر", "cancel")

    internal fun isSettings(pkg: String, own: String): Boolean {
        if (pkg == own) return false
        return pkg == "com.android.settings" || pkg == "com.samsung.accessibility" ||
            pkg.endsWith(".settings") || pkg.contains("accessibility") || pkg.contains("securitycenter")
    }

    internal fun roots(service: AccessibilityService, wanted: (String) -> Boolean): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        val windows = try { Screens.allWindows(service) } catch (_: RuntimeException) { null }
        windows?.forEach { window ->
            try {
                val root = window.root
                if (root != null) {
                    if (wanted(root.packageName?.toString().orEmpty())) out.add(root) else root.recycle()
                }
            } catch (_: RuntimeException) {
            }
        }
        if (out.isEmpty()) {
            try { service.rootInActiveWindow?.let { out.add(it) } } catch (_: RuntimeException) {}
        }
        return out
    }

    internal fun collect(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int, budget: IntArray) {
        if (node == null || depth > 30 || budget[0] > 500) return
        budget[0]++
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            val child = try { node.getChild(i) } catch (_: RuntimeException) { null } ?: continue
            collect(child, out, depth + 1, budget)
            if (child !== node) runCatching { child.recycle() }
        }
    }

    internal fun clickCancel(root: AccessibilityNodeInfo) = tap(root, listOf("android:id/button2"), CANCEL)

    /** Presses the first button with one of these ids, or with exactly one of these words. */
    internal fun tap(root: AccessibilityNodeInfo, ids: List<String>, words: Set<String>): Boolean {
        val byId = ids.flatMap { runCatching { root.findAccessibilityNodeInfosByViewId(it) }.getOrNull().orEmpty() }
        val candidates = byId + words.flatMap { word ->
            runCatching { root.findAccessibilityNodeInfosByText(word) }.getOrNull().orEmpty()
                .filter { it.text?.toString()?.trim()?.lowercase() == word || it.contentDescription?.toString()?.trim()?.lowercase() == word }
        }
        for (node in candidates) {
            var target: AccessibilityNodeInfo? = node
            var hops = 0
            while (target != null && !target.isClickable && hops < 4) {
                target = target.parent
                hops++
            }
            if (target != null && target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        return false
    }
}
