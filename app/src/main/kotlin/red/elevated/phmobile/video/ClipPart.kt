package red.elevated.phmobile.video

import kotlin.math.ceil
import kotlin.math.floor

/**
 * The part of a video that becomes a clip or a GIF, and the stretch of the video the timeline shows around it. Times are
 * tenths of a second. It is always a part the site takes: every change is bent to the limits of [Rules], and moving one
 * end takes the other one along when the part would get too short or too long.
 */
data class ClipPart(val rules: Rules, val window: Int, val start: Int, val end: Int) {
    /** What may be chosen. [from] and [to]: what of the video can be used. [step]: the ends lie on multiples of it. */
    data class Rules(val from: Int, val to: Int, val shortest: Int, val longest: Int, val step: Int, private val view: Int) {
        /** How much of the video the timeline shows. */
        val span: Int get() = minOf(view, to - from)

        companion object {
            /** Times in seconds. [view]: how much the timeline shows of a longer video. */
            fun of(fromSeconds: Double, toSeconds: Double, seconds: IntRange, view: Int, step: Int): Rules {
                val from = ceil(fromSeconds * 10 / step - 1e-6).toInt() * step
                val to = (floor(toSeconds * 10 / step + 1e-6).toInt() * step).coerceAtLeast(from + step)
                return Rules(from, to, minOf(seconds.first * 10, to - from), seconds.last * 10, step, view * 10)
            }
        }
    }

    val length: Int get() = end - start
    val windowEnd: Int get() = window + rules.span
    val startSeconds: Double get() = start / 10.0
    val endSeconds: Double get() = end / 10.0
    /** Whether the timeline shows less than what can be used, so that it can be moved. */
    val canScroll: Boolean get() = rules.span < rules.to - rules.from

    fun startAt(time: Int): ClipPart = with(rules) {
        val s = snap(time).coerceIn(window, windowEnd - shortest)
        copy(start = s, end = end.coerceIn(s + shortest, minOf(s + longest, windowEnd)))
    }

    fun endAt(time: Int): ClipPart = with(rules) {
        val e = snap(time).coerceIn(window + shortest, windowEnd)
        copy(start = start.coerceIn(maxOf(e - longest, window), e - shortest), end = e)
    }

    /** The same length somewhere else in the window. */
    fun movedTo(time: Int): ClipPart {
        val s = snap(time).coerceIn(window, windowEnd - length)
        return copy(start = s, end = s + length)
    }

    /** Shows another stretch of the video; the part keeps its place on the timeline. */
    fun windowAt(time: Int): ClipPart {
        val w = snap(time).coerceIn(rules.from, rules.to - rules.span)
        return copy(window = w, start = start - window + w, end = end - window + w)
    }

    /** One of the ends moved by [steps], also past the edge of the window, which then moves along. */
    fun stepped(ofStart: Boolean, steps: Int, by: Int): ClipPart {
        val time = ((if (ofStart) start else end) + steps * by).coerceIn(rules.from, rules.to)
        val shown = when {
            time < window -> copy(window = time)
            time > windowEnd -> copy(window = time - rules.span)
            else -> this
        }
        return if (ofStart) shown.startAt(time) else shown.endAt(time)
    }

    private fun snap(time: Int): Int = rules.from + Math.round((time - rules.from).toFloat() / rules.step) * rules.step

    companion object {
        /** The [length] seconds before [position]; at the beginning of the video the first ones. */
        fun before(position: Double, length: Int, rules: Rules): ClipPart {
            val wanted = (length * 10).coerceIn(rules.shortest, minOf(rules.longest, rules.span))
            val whole = ClipPart(rules, rules.from, rules.from, rules.from)
            val end = whole.snap((position * 10).toInt()).coerceIn(minOf(rules.from + wanted, rules.to), rules.to)
            val start = (end - wanted).coerceAtLeast(rules.from)
            val window = whole.snap((start + end - rules.span) / 2).coerceIn(rules.from, rules.to - rules.span)
            return ClipPart(rules, window, start, end)
        }
    }
}
