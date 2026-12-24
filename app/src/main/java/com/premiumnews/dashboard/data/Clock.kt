package com.premiumnews.dashboard.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Точное время вместо «5 минут назад»: подпись не устаревает на виджете. */
fun clock(time: Long, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): String {
    val moment = Instant.ofEpochMilli(time).atZone(zone)
    val pattern = when {
        moment.toLocalDate() == today -> "HH:mm"
        moment.year == today.year -> "d MMM, HH:mm"
        else -> "d MMM yyyy"
    }
    return moment.format(DateTimeFormatter.ofPattern(pattern, Locale("ru")))
}
