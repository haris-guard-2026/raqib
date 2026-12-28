package app.raqib

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.nio.FloatBuffer
import kotlin.math.exp

/**
 * A second first-layer model next to the old one: Marqo nsfw-image-detection-384 (Apache-2.0,
 * compressed). It only opens the gate to NudeNet; it never decides on its own. It reads swimwear
 * as safe, so the old model stays for that. Null when the model is not bundled or fails.
 */
internal object MarqoFilter {
    const val ASSET = "marqo384_int8.onnx"
    private const val SIZE = 384
    @Volatile private var session: OrtSession? = null
    @Volatile private var unavailable = false

    @Synchronized private fun load(c: Context): OrtSession? {
        session?.let { return it }
        if (unavailable) return null
        return runCatching {
            val bytes = c.assets.open(ASSET).use { it.readBytes() }
            OrtEnvironment.getEnvironment().createSession(bytes, OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }).also { session = it }
        }.getOrElse { unavailable = true; null }
    }

    /** The NSFW probability for the frame, 0 to 1. */
    fun score(c: Context, bitmap: Bitmap): Float? {
        val model = load(c) ?: return null
        val scaled = Bitmap.createScaledBitmap(bitmap, SIZE, SIZE, true)
        return try {
            val px = IntArray(SIZE * SIZE).also { scaled.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
            val plane = SIZE * SIZE
            val data = FloatBuffer.allocate(3 * plane)
            for (i in 0 until plane) {
                val p = px[i]
                data.put(i, (((p shr 16) and 0xFF) / 255f - 0.5f) / 0.5f)
                data.put(plane + i, (((p shr 8) and 0xFF) / 255f - 0.5f) / 0.5f)
                data.put(2 * plane + i, ((p and 0xFF) / 255f - 0.5f) / 0.5f)
            }
            OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), data, longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { input ->
                synchronized(this) {
                    model.run(mapOf(model.inputNames.first() to input)).use { result ->
                        @Suppress("UNCHECKED_CAST")
                        val logits = (result[0].value as Array<FloatArray>)[0]
                        val m = logits.max()
                        val e = logits.map { exp((it - m).toDouble()) }
                        (e[0] / e.sum()).toFloat()
                    }
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }
}
