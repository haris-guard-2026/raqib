package app.raqib

/** Which windows of a desktop screen are checked, front to back. Pure logic, no Android types. */
internal object DeskPlan {
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
        fun covers(o: Box) = left <= o.left && top <= o.top && right >= o.right && bottom >= o.bottom
        fun within(w: Int, h: Int) = Box(left.coerceIn(0, w), top.coerceIn(0, h), right.coerceIn(0, w), bottom.coerceIn(0, h))
    }
    /** Smaller than this nothing can be judged. */
    const val MIN_SIDE = 100
    const val MAX_WINDOWS = 5
    /** The strip left open at the top of a covered window, so it can still be moved or closed. */
    const val CAPTION_DP = 48

    /** [boxes] come front first; the result keeps their indexes. Windows hidden behind another one are skipped. */
    fun visible(boxes: List<Box>, width: Int, height: Int): List<Pair<Int, Box>> {
        val out = ArrayList<Pair<Int, Box>>()
        boxes.forEachIndexed { i, raw ->
            val b = raw.within(width, height)
            if (out.size < MAX_WINDOWS && b.width >= MIN_SIDE && b.height >= MIN_SIDE && out.none { it.second.covers(b) }) out += i to b
        }
        return out
    }

    /** The part of a locked window that is covered: all of it but the caption. */
    fun cover(b: Box, caption: Int): Box? = b.copy(top = b.top + caption).takeIf { it.width > 0 && it.height > 0 }
}
