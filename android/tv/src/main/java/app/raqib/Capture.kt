package app.raqib

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import app.raqib.tv.R
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import org.tensorflow.lite.Interpreter

/** Two layers on the TV itself, over three square parts of the wide screen. */
internal class TvClassifier(private val c: Context) {
    private val model = c.assets.openFd("nsfw_mobilenet_v2.tflite").use { fd -> Interpreter(FileInputStream(fd.fileDescriptor).channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength), Interpreter.Options().setNumThreads(1)) }
    private fun score(b: Bitmap): Scan.Scores {
        val s = Bitmap.createScaledBitmap(b, 224, 224, true); val px = IntArray(224 * 224).also { s.getPixels(it, 0, 224, 0, 0, 224, 224) }; if (s !== b) s.recycle()
        val input = ByteBuffer.allocateDirect(4 * 3 * 224 * 224).order(ByteOrder.nativeOrder())
        for (p in px) { input.putFloat(((p shr 16) and 255) / 255f); input.putFloat(((p shr 8) and 255) / 255f); input.putFloat((p and 255) / 255f) }
        input.rewind(); val out = Array(1) { FloatArray(5) }; model.run(input, out); return out[0].let { Scan.Scores(it[0], it[1], it[2], it[3], it[4]) }
    }
    fun check(frame: Bitmap): Grades.Reading? {
        val side = minOf(frame.width, frame.height); val top = (frame.height - side) / 2; val step = (frame.width - side) / 2
        val first = (0..2).map { i -> Bitmap.createBitmap(frame, i * step, top, side, side).let { crop -> try { score(crop) } finally { if (crop !== frame) crop.recycle() } } }.maxByOrNull { it.suspicion }!!
        val rules = Grades.Rules(); if (first.suspicion < rules.gate) return null
        return NudeDetector.detect(c, frame)?.let { Grades.read(it, first, rules) }
    }
}

/** Looks at the screen every few seconds while the TV is on. Frames stay in memory and are dropped at once. */
class CaptureService : Service() {
    private var mp: MediaProjection? = null; private var vd: VirtualDisplay? = null; private var reader: ImageReader? = null; private var thread: HandlerThread? = null; private var h: Handler? = null
    private var classifier: TvClassifier? = null; private var w = 0; private var ht = 0; private var on = true; private var stopping = false
    private val main = Handler(Looper.getMainLooper())
    private val ended = object : MediaProjection.Callback() { override fun onStop() = shutdown() }
    private val screen = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { on = i.action == Intent.ACTION_SCREEN_ON } }
    override fun onBind(i: Intent?) = null

    @Suppress("DEPRECATION") override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("watch", "رقيب", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "watch").setSmallIcon(R.drawable.lid).setContentTitle("رقيب يفحص الشاشة").build())
        if (active) return START_NOT_STICKY
        val data = i?.getParcelableExtra<Intent>("data") ?: return START_NOT_STICKY.also { stopSelf() }
        val p = getSystemService(MediaProjectionManager::class.java).getMediaProjection(i.getIntExtra("code", 0), data) ?: return START_NOT_STICKY.also { stopSelf() }
        mp = p; val dm = DisplayMetrics().also { getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(it) }; w = dm.widthPixels / 2; ht = dm.heightPixels / 2
        val hh = Handler(HandlerThread("scan").also { it.start(); thread = it }.looper); h = hh
        reader = ImageReader.newInstance(w, ht, PixelFormat.RGBA_8888, 2); p.registerCallback(ended, hh)
        vd = p.createVirtualDisplay("raqib", w, ht, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, hh)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) })
        active = true; hh.postDelayed(::tick, 2_000); return START_NOT_STICKY
    }
    private fun tick() {
        if (stopping) return
        var next = 4_000L; var img: Image? = null
        try {
            img = reader?.acquireLatestImage(); val pkg = WatchService.front
            if (img != null && on && Store.scanning(this) && Locks.lockable(pkg, packageName)) {
                val frame = bitmap(img); img.close(); img = null
                val r = try { (classifier ?: TvClassifier(this).also { classifier = it }).check(frame) } finally { frame.recycle() }
                Store.put(this, "lastScan", System.currentTimeMillis())
                if (r != null) main.post { WatchService.current?.found(pkg!!, r) }
            }
            if (WatchService.current?.warning == true) next = 900L
        } catch (e: Throwable) { Log.w("Raqib", "scan", e) } finally { img?.close() }
        h?.postDelayed(::tick, next)
    }
    private fun bitmap(img: Image): Bitmap {
        val p = img.planes[0]; val wide = Bitmap.createBitmap(p.rowStride / p.pixelStride, ht, Bitmap.Config.ARGB_8888); wide.copyPixelsFromBuffer(p.buffer)
        return if (wide.width == w) wide else Bitmap.createBitmap(wide, 0, 0, w, ht).also { wide.recycle() }
    }
    private fun shutdown() { if (stopping) return; stopping = true; active = false; main.post { runCatching { unregisterReceiver(screen) }; reader?.close(); vd?.release(); mp?.unregisterCallback(ended); mp?.stop(); stopForeground(true); stopSelf(); thread?.quitSafely() } }
    override fun onDestroy() { shutdown(); super.onDestroy() }
    companion object { @Volatile var active = false }
}

/** Android's own question about capturing the screen. With "don't show again" ticked it answers at once. */
class AskActivity : Activity() {
    override fun onCreate(b: Bundle?) { super.onCreate(b); if (CaptureService.active) finish() else if (b == null) startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 1) }
    @Deprecated("The plain way is enough here") override fun onActivityResult(req: Int, code: Int, data: Intent?) { if (code == RESULT_OK && data != null) { Store.put(this, "agreed", true); startForegroundService(Intent(this, CaptureService::class.java).putExtra("code", code).putExtra("data", data)) }; finish() }
    companion object {
        /** [byUser] or not: before the first yes, only the person starts it. */
        fun ensure(c: Context, byUser: Boolean = false) { if (!CaptureService.active && Store.scanning(c) && (byUser || Store.agreed(c))) runCatching { c.startActivity(Intent(c, AskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) } }
    }
}
class BootReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = AskActivity.ensure(c) }
