package app.raqib

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Runs the bundled NSFW model on the phone. Null when a model is missing or fails.
 */
internal object Classifier {
    const val ASSET = "nsfw_mobilenet_v2.tflite"
    private const val SIZE = 224
    @Volatile private var interpreter: Interpreter? = null
    @Volatile private var unavailable = false

    fun available(c: Context) = load(c) != null

    @Synchronized private fun load(c: Context): Interpreter? {
        interpreter?.let { return it }
        if (unavailable) return null
        return runCatching {
            Interpreter(map(c), Interpreter.Options().setNumThreads(2)).also { interpreter = it }
        }.getOrElse { unavailable = true; null }
    }

    private fun map(c: Context): MappedByteBuffer = c.assets.openFd(ASSET).use { fd ->
        FileInputStream(fd.fileDescriptor).channel.use { it.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength) }
    }

    /**
     * Two layers. The first models read the whole screen and square regions; only a suspicious frame
     * goes to NudeNet, which must find a specific body part for the frame to count.
     */
    fun classify(c: Context, bitmap: Bitmap, wide: Boolean = false): Scan.Scores? {
        val model = load(c) ?: return null
        val tiles = Scan.tiles(bitmap.width, bitmap.height, wide)
        fun <T> regions(use: (Bitmap) -> T): List<T> = listOf(use(bitmap)) + tiles.mapNotNull { (left, top, size) ->
            val crop = runCatching { Bitmap.createBitmap(bitmap, left, top, size, size) }.getOrNull() ?: return@mapNotNull null
            try { use(crop) } finally { if (crop !== bitmap) crop.recycle() }
        }
        val rules = Grades.Rules()
        val first = regions { run(model, it) }.filterNotNull().maxByOrNull { it.suspicion } ?: return null
        if (first.suspicion < rules.gate && (MarqoFilter.score(c, bitmap) ?: 0f) < rules.gate) return first
        val found = regions { NudeDetector.detect(c, it) }.filterNotNull()
        if (found.isEmpty()) return first
        val best = FloatArray(Scan.NUDE_CLASSES) { k -> found.maxOf { it[k] } }
        return first.copy(reading = Grades.read(best, first, rules))
    }

    private fun run(model: Interpreter, bitmap: Bitmap): Scan.Scores? {
        val scaled = Bitmap.createScaledBitmap(bitmap, SIZE, SIZE, true)
        return try {
            val pixels = IntArray(SIZE * SIZE).also { scaled.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
            val input = ByteBuffer.allocateDirect(4 * 3 * SIZE * SIZE).order(ByteOrder.nativeOrder())
            for (p in pixels) {
                input.putFloat(((p shr 16) and 0xFF) / 255f)
                input.putFloat(((p shr 8) and 0xFF) / 255f)
                input.putFloat((p and 0xFF) / 255f)
            }
            input.rewind()
            val output = Array(1) { FloatArray(5) }
            synchronized(this) { model.run(input, output) }
            output[0].let { Scan.Scores(it[0], it[1], it[2], it[3], it[4]) }
        } catch (_: Exception) {
            null
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }
}
