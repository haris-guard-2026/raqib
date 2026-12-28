package app.raqib

import android.app.Activity
import android.content.Context
import android.content.Intent

/**
 * An empty screen under the verse's card. Android lets only the app in front take over the sound, and a
 * card drawn by a service does not count as being in front.
 */
class AyahActivity : Activity() {
    override fun onResume() { super.onResume(); if (!wanted) { finish(); return }; current = this; front = true }
    override fun onPause() { front = false; super.onPause() }
    override fun onDestroy() { if (current === this) current = null; super.onDestroy() }
    companion object {
        private var current: AyahActivity? = null
        private var wanted = false
        /** In front, so a recitation may start. */
        var front = false; private set
        fun open(c: Context) { wanted = true; runCatching { c.startActivity(Intent(c, AyahActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) } }
        fun close() { wanted = false; current?.finish(); current = null }
    }
}
