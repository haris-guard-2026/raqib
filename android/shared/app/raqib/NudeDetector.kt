package app.raqib

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.nio.FloatBuffer

/**
 * Second layer: NudeNet v3 (AGPL-3.0, notAI-tech/NudeNet), an object detector that looks for
 * specific exposed or covered body parts instead of judging the overall look of a picture. Runs
 * only on frames the first layer finds suspicious. Returns, per NudeNet class, the highest score
 * anywhere in the image; null when the model is not bundled or fails.
 *
 * The larger 640m model (compressed) is more accurate on small pictures but slower. On first use
 * it times itself on this phone and is kept only when a full check (the screen plus three regions)
 * stays under [BUDGET_MS]; otherwise the small 320n model is used, as before.
 */
internal object NudeDetector {
    const val SMALL = "nudenet_320n.onnx"
    const val LARGE = "nudenet_640m_int8.onnx"
    /** Longest acceptable time for one full check on the phone. */
    const val BUDGET_MS = 500L
    private class Model(val session: OrtSession, val size: Int, val asset: String)
    @Volatile private var model: Model? = null
    @Volatile private var unavailable = false

    fun available(c: Context) = load(c) != null
    /** Which model is in use, for the device status: "640m", "320n" or null. */
    fun active(c: Context): String? = load(c)?.let { if (it.asset == LARGE) "640m" else "320n" }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("models", Context.MODE_PRIVATE)

    @Synchronized private fun load(c: Context): Model? {
        model?.let { return it }
        if (unavailable) return null
        val version = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode }.getOrDefault(0L)
        val p = prefs(c)
        // Measured once per app version, so an update re-checks on the new build.
        val decided = p.getLong("nude_version", -1L) == version
        val wantLarge = if (decided) p.getBoolean("nude_large", false) else true
        if (wantLarge) open(c, LARGE, 640)?.let { large ->
            if (decided) { model = large; return large }
            val ms = time(large)
            val ok = ms != null && ms * 4 <= BUDGET_MS
            p.edit().putLong("nude_version", version).putBoolean("nude_large", ok).putLong("nude_ms", ms ?: -1).apply()
            if (ok) { model = large; return large }
            runCatching { large.session.close() }
        }
        if (!decided) p.edit().putLong("nude_version", version).putBoolean("nude_large", false).apply()
        return open(c, SMALL, 320)?.also { model = it } ?: run { unavailable = true; null }
    }

    private fun open(c: Context, asset: String, size: Int): Model? = runCatching {
        val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
        val env = OrtEnvironment.getEnvironment()
        if (Process.is64Bit()) return@runCatching Model(env.createSession(c.assets.open(asset).use { it.readBytes() }, options), size, asset)
        // On 32-bit ARM, ONNX Runtime faults on an unaligned model in memory, so it reads a file, as is.
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT)
        val file = File(c.filesDir, asset)
        if (file.length() != c.assets.openFd(asset).use { it.length }) c.assets.open(asset).use { i -> file.outputStream().use { i.copyTo(it) } }
        Model(env.createSession(file.absolutePath, options), size, asset)
    }.getOrNull()

    /** Median of three timed runs on a blank frame, after one warm-up run. */
    private fun time(m: Model): Long? {
        val blank = Bitmap.createBitmap(m.size, m.size, Bitmap.Config.ARGB_8888)
        return try {
            run(m, blank) ?: return null
            val times = (1..3).map { val t = SystemClock.elapsedRealtime(); run(m, blank) ?: return null; SystemClock.elapsedRealtime() - t }
            times.sorted()[1]
        } finally { blank.recycle() }
    }

    fun detect(c: Context, bitmap: Bitmap): FloatArray? = load(c)?.let { run(it, bitmap) }

    /** Strongest score per class over the whole image, padded (not stretched) to a square. */
    private fun run(m: Model, bitmap: Bitmap): FloatArray? {
        val size = m.size
        val square = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        return try {
            val scale = size.toFloat() / maxOf(bitmap.width, bitmap.height)
            Canvas(square).apply {
                drawColor(Color.BLACK)
                drawBitmap(bitmap, null, Rect(0, 0, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt()), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            val px = IntArray(size * size).also { square.getPixels(it, 0, size, 0, 0, size, size) }
            val plane = size * size
            val data = FloatBuffer.allocate(3 * plane)
            for (i in 0 until plane) {
                val p = px[i]
                data.put(i, ((p shr 16) and 0xFF) / 255f)
                data.put(plane + i, ((p shr 8) and 0xFF) / 255f)
                data.put(2 * plane + i, (p and 0xFF) / 255f)
            }
            val env = OrtEnvironment.getEnvironment()
            OnnxTensor.createTensor(env, data, longArrayOf(1, 3, size.toLong(), size.toLong())).use { input ->
                synchronized(this) {
                    m.session.run(mapOf(m.session.inputNames.first() to input)).use { result ->
                        @Suppress("UNCHECKED_CAST")
                        val rows = (result[0].value as Array<Array<FloatArray>>)[0]
                        FloatArray(Scan.NUDE_CLASSES) { k -> rows[4 + k].max() }
                    }
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            square.recycle()
        }
    }
}
