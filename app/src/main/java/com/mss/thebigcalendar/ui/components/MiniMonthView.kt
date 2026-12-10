package com.mss.thebigcalendar.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.mss.thebigcalendar.data.model.Holiday
import com.mss.thebigcalendar.data.model.HolidayType
import com.mss.thebigcalendar.data.model.JsonHoliday
import com.mss.thebigcalendar.ui.theme.glass.GlassCard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val MINI_MONTH_DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd")

@Composable
fun MiniMonthView(
    modifier: Modifier = Modifier,
    yearMonth: YearMonth,
    onMonthClicked: (YearMonth) -> Unit,
    highlightWeekends: Boolean = true,
    nationalHolidays: Map<LocalDate, Holiday> = emptyMap(),
    jsonHolidays: Map<String, List<JsonHoliday>> = emptyMap()
) {
    val monthName = yearMonth.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
        .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }

    val firstDayOfMonth = yearMonth.atDay(1)
    val daysFromPrevMonthOffset = (firstDayOfMonth.dayOfWeek.value % 7) // Sunday-first grid
    val gridStartDate = firstDayOfMonth.minusDays(daysFromPrevMonthOffset.toLong())

    val daysInGrid = remember(yearMonth) {
        List(42) { i ->
            gridStartDate.plusDays(i.toLong())
        }
    }
    val weekDayAbbreviations = getWeekDayAbbreviations()

    GlassCard(
        modifier = modifier,
        cornerRadiusDp = 12.dp,
        fallbackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        onClick = { onMonthClicked(yearMonth) }
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = monthName,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 4.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                weekDayAbbreviations.forEach { dayAbbr ->
                    Text(
                        text = dayAbbr.first().toString(),
                        fontSize = 10.sp,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(modifier = Modifier.padding(top = 4.dp)) {
                val chunkSize = 7
                daysInGrid.chunked(chunkSize).forEach { week ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        week.forEach { date ->
                            val isCurrentMonth = date.month == yearMonth.month
                            val isSunday = date.dayOfWeek == DayOfWeek.SUNDAY
                            val isSaturday = date.dayOfWeek == DayOfWeek.SATURDAY
                            val holiday = if (isCurrentMonth) nationalHolidays[date] else null
                            val monthDayKey = if (isCurrentMonth) MINI_MONTH_DAY_FORMATTER.format(date) else null
                            val dayJsonHolidays = if (monthDayKey != null) jsonHolidays[monthDayKey].orEmpty() else emptyList()

                            val dayTextColor = when {
                                !isCurrentMonth -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                holiday != null -> if (holiday.type == HolidayType.NATIONAL) Color.Red else MaterialTheme.colorScheme.secondary
                                dayJsonHolidays.isNotEmpty() -> dayJsonHolidays.first().calendarColor
                                highlightWeekends && (isSunday || isSaturday) -> Color.Red.copy(alpha = 0.8f)
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                            val dayFontWeight = if (isCurrentMonth && (holiday != null || dayJsonHolidays.isNotEmpty())) {
                                FontWeight.Bold
                            } else {
                                FontWeight.Normal
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = date.dayOfMonth.toString(),
                                    fontSize = 10.sp,
                                    fontWeight = dayFontWeight,
                                    textAlign = TextAlign.Center,
                                    color = dayTextColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}