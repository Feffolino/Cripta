package com.cripta.app.media

/**
 * The three levels of "Comprimi" (Leggera, Bilanciata, Piccola) as how much each one reduces a
 * video, in percent of its size. The user sets them in Settings; they always stay in that order,
 * at least [GAP] apart, between [MIN] and [MAX]. A level is a custom size like any other: the
 * slider in the dialog only marks where they sit.
 */
data class CompressLevels(val light: Int = 20, val balanced: Int = 40, val small: Int = 75) {
    val all: List<Int> get() = listOf(light, balanced, small)

    /**
     * The level at [index] (0 light, 1 balanced, 2 small) set to [value]; a neighbour in the way
     * moves along to keep the order. Null when that cannot fit between [MIN] and [MAX].
     */
    fun with(index: Int, value: Int): CompressLevels? {
        val v = all.toMutableList()
        v[index] = value
        for (i in index + 1 until v.size) v[i] = maxOf(v[i], v[i - 1] + GAP)
        for (i in index - 1 downTo 0) v[i] = minOf(v[i], v[i + 1] - GAP)
        if (v.first() < MIN || v.last() > MAX) return null
        return CompressLevels(v[0], v[1], v[2])
    }

    /** How much [choice] reduces: a custom size is its own; an old saved level reads the level's value. */
    fun reductionOf(choice: CompressChoice): Int = when (choice) {
        is CompressChoice.Custom -> 100 - choice.keepPercent
        is CompressChoice.Preset -> all[choice.level.ordinal]
    }.coerceIn(MIN, MAX)

    companion object {
        const val MIN = 100 - CompressChoice.MAX_PERCENT
        const val MAX = 100 - CompressChoice.MIN_PERCENT
        const val GAP = 5
        /** One press of the − or + buttons in Settings. */
        const val STEP = 5
        val DEFAULT = CompressLevels()

        /** Stored values as they were saved, or the defaults when they are out of order or range. */
        fun of(light: Int?, balanced: Int?, small: Int?): CompressLevels {
            val l = CompressLevels(light ?: DEFAULT.light, balanced ?: DEFAULT.balanced, small ?: DEFAULT.small)
            val ok = l.light >= MIN && l.small <= MAX && l.balanced - l.light >= GAP && l.small - l.balanced >= GAP
            return if (ok) l else DEFAULT
        }

        /** The choice that reduces a video by [reduction] percent. */
        fun choice(reduction: Int): CompressChoice = CompressChoice.Custom(100 - reduction.coerceIn(MIN, MAX))

        /**
         * Where labels of [widths] go along a bar [total] wide, each wanting to be centred on its
         * point in [centers] (in increasing order): a sweep from the start pushes a label past the
         * one before it, [gap] apart, and a sweep from the end pulls them back inside the bar. So
         * they never overlap while they fit, and each stays as close to its point as it can.
         * Returns each label's start.
         */
        fun placeLabels(centers: List<Float>, widths: List<Int>, total: Int, gap: Int): List<Int> {
            val start = IntArray(centers.size) { (centers[it] - widths[it] / 2f).toInt() }
            for (i in start.indices) {
                start[i] = maxOf(start[i], 0)
                if (i > 0) start[i] = maxOf(start[i], start[i - 1] + widths[i - 1] + gap)
            }
            for (i in start.indices.reversed()) {
                start[i] = minOf(start[i], total - widths[i])
                if (i < start.lastIndex) start[i] = minOf(start[i], start[i + 1] - gap - widths[i])
                start[i] = maxOf(start[i], 0)
            }
            return start.toList()
        }
    }
}
