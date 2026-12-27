package red.elevated.phmobile.ui.screens.community

import android.content.Context
import android.icu.text.DateFormat
import red.elevated.phmobile.R
import red.elevated.phmobile.data.AppLanguages
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Date

/** A time as the site writes it under messages ("2026-12-25 06:26:21"); its clock runs on UTC. */
internal fun siteTime(stamp: String?): Instant? =
    stamp?.let { runCatching { LocalDateTime.parse(it.trim().replace(' ', 'T')).toInstant(ZoneOffset.UTC) }.getOrNull() }

internal fun siteStamp(time: Instant): String =
    DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(LocalDateTime.ofInstant(time.truncatedTo(ChronoUnit.SECONDS), ZoneOffset.UTC)).replace('T', ' ')

/** 12 or 24 hours, as the phone is set. */
internal fun clock(context: Context, time: Instant): String = android.text.format.DateFormat.getTimeFormat(context).format(Date.from(time))

private fun day(day: LocalDate, zone: ZoneId, skeleton: String): String =
    DateFormat.getInstanceForSkeleton(skeleton, AppLanguages.locale).format(Date.from(day.atStartOfDay(zone).toInstant()))

/** "Today", "Yesterday", "Fri, 25 Dec", in the order of the app's language. */
internal fun dayName(context: Context, day: LocalDate, zone: ZoneId): String {
    val today = LocalDate.now(zone)
    return when (day) {
        today -> context.getString(R.string.period_today)
        today.minusDays(1) -> context.getString(R.string.history_yesterday)
        else -> day(day, zone, if (day.year == today.year) "EEEdMMM" else "dMMMyyyy")
    }
}

/** For a list: the time of today, the weekday of the last days, else the date. */
internal fun shortTime(context: Context, time: Instant, zone: ZoneId): String {
    val day = time.atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)
    return when {
        day == today -> clock(context, time)
        ChronoUnit.DAYS.between(day, today) in 1..6 -> day(day, zone, "EEE")
        day.year == today.year -> day(day, zone, "dMMM")
        else -> day(day, zone, "dMMMyyyy")
    }
}
