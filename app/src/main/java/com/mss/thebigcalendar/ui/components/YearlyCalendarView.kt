package com.mss.thebigcalendar.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.mss.thebigcalendar.data.model.Holiday
import com.mss.thebigcalendar.data.model.JsonHoliday
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth

@Composable
fun YearlyCalendarView(
    modifier: Modifier = Modifier,
    year: Int,
    nationalHolidays: Map<LocalDate, Holiday> = emptyMap(),
    jsonHolidays: Map<String, List<JsonHoliday>> = emptyMap(),
    onMonthClicked: (YearMonth) -> Unit
) {
    val months = Month.entries
    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp.dp

    val columns = when {
        screenWidth < 600.dp -> 2
        else -> 3
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(months.size) { index ->
                val month = months[index]
                MiniMonthView(
                    yearMonth = YearMonth.of(year, month),
                    nationalHolidays = nationalHolidays,
                    jsonHolidays = jsonHolidays,
                    onMonthClicked = onMonthClicked
                )
            }
        }
    }
}