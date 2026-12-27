package app.railwaytime.core

/**
 * What a widget [of] a given height can show. The wanted text size is kept as long as possible:
 * the second train after yours goes first, then the picture, the train before, and the next one
 * after. Only then does the text shrink.
 */
data class WidgetFit(val scale: Float, val before: Boolean, val after: Int, val strip: Boolean) {
    /** Height in dp: the fixed parts plus everything that grows with the text (see widget.xml). */
    fun height() = FIXED + TEXT * scale + (if (strip) STRIP else 2f) + ((if (before) 1 else 0) + after) * (LINE * scale + 2)

    companion object {
        private const val FIXED = 66f
        private const val TEXT = 197f
        private const val STRIP = 17f
        private const val LINE = 15f
        private const val MIN_SCALE = 0.55f

        fun of(heightDp: Int, wanted: Float): WidgetFit {
            val options = listOf(
                WidgetFit(wanted, before = true, after = 2, strip = true),
                WidgetFit(wanted, before = true, after = 1, strip = true),
                WidgetFit(wanted, before = true, after = 1, strip = false),
                WidgetFit(wanted, before = false, after = 1, strip = false),
                WidgetFit(wanted, before = false, after = 0, strip = false),
            )
            options.firstOrNull { it.height() <= heightDp }?.let { return it }
            val last = options.last()
            return last.copy(scale = ((heightDp - FIXED - 2) / TEXT).coerceIn(MIN_SCALE, wanted.coerceAtLeast(MIN_SCALE)))
        }
    }
}
