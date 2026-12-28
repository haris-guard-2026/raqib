package app.raqib

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer

/**
 * Plays the recitation of a verse from the app itself, pausing whatever else is playing. Silent when the
 * device is on silent, in a call, or its volume is off: then the verse is only shown. The volume is never touched.
 */
internal class Reciter(context: Context) {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    val playing get() = player != null

    /** True when it is being heard; [onEnd] then runs once when it finishes by itself. */
    fun play(v: Texts.Verse, onEnd: () -> Unit): Boolean {
        stop()
        if (v.audio.isEmpty() || !Store.flag(app, "sound", true) || audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.mode != AudioManager.MODE_NORMAL || audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) return false
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).setOnAudioFocusChangeListener { if (it < 0 && playing) { stop(); onEnd() } }.build()
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        focus = request
        return runCatching {
            player = MediaPlayer().apply {
                setAudioAttributes(attributes)
                app.assets.openFd("ayat/${v.audio}.mp3").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                setOnCompletionListener { stop(); onEnd() }
                prepare(); start()
            }
        }.onFailure { stop() }.isSuccess
    }
    fun stop() { player?.let { runCatching { it.release() } }; player = null; focus?.let { audio.abandonAudioFocusRequest(it) }; focus = null }
}
