package app.raqib

import android.content.Context
import android.os.Build

/** What a problem report says about this device. The person sees all of it, and sends it by hand: nothing from the log, no app names. */
object Report {
    const val PAGE = "https://github.com/haris-guard-2026/raqib/blob/main/docs/report.md"
    fun text(c: Context, kind: String, ready: Boolean, more: List<String> = emptyList()): String {
        val at = Store.long(c, "lastScan"); val m = (System.currentTimeMillis() - at) / 60_000
        val last = when { at == 0L -> "ما بدأ للحين"; m < 1 -> "قبل لحظات"; m < 60 -> "قبل $m دقيقة"; m < 48 * 60 -> "قبل ${m / 60} ساعة"; else -> "قبل ${m / 1440} يوم" }
        return (listOf(
            "رقيب ${c.packageManager.getPackageInfo(c.packageName, 0).versionName} ($kind)",
            "الجهاز: ${Build.MANUFACTURER} ${Build.MODEL}",
            "النظام: أندرويد ${Build.VERSION.RELEASE}",
            "الرصد: ${if (Store.scanning(c)) "شغّال" else "موقف"}",
            "الصلاحية: ${if (ready) "معطاة" else "ناقصة"}",
            "آخر فحص: $last",
            "تصعيب الإيقاف: ${if (Store.guard(c)) "شغّال" else "موقف"}") + more).joinToString("\n")
    }
}
