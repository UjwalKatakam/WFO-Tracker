package com.example.ui.components

import com.example.data.local.CheckInLog
import com.example.data.local.LeaveHoliday
import java.util.Calendar
import java.util.Locale

data class DashboardHeroMessage(
    val text: String,
    val isPaceWarning: Boolean
)

enum class OutlookTone {
    MUTED,
    SHORT,
    DANGER
}

data class QuotaOutlook(
    val text: String,
    val tone: OutlookTone
)

enum class GreetingTimeOfDay {
    MORNING,
    AFTERNOON,
    EVENING
}

enum class HeaderScene {
    MORNING,
    AFTERNOON,
    EVENING,
    NIGHT
}

object DashboardCalculations {

    fun timeOfDay(hourOfDay: Int): GreetingTimeOfDay {
        return when (hourOfDay) {
            in 5..11 -> GreetingTimeOfDay.MORNING
            in 12..16 -> GreetingTimeOfDay.AFTERNOON
            else -> GreetingTimeOfDay.EVENING
        }
    }

    fun selectHeaderScene(isDark: Boolean, hourOfDay: Int): HeaderScene {
        return if (isDark) {
            HeaderScene.NIGHT
        } else {
            when (timeOfDay(hourOfDay)) {
                GreetingTimeOfDay.MORNING -> HeaderScene.MORNING
                GreetingTimeOfDay.AFTERNOON -> HeaderScene.AFTERNOON
                GreetingTimeOfDay.EVENING -> HeaderScene.EVENING
            }
        }
    }

    fun greetingParts(employeeName: String, hourOfDay: Int): Pair<String, String?> {
        val salutation = when (timeOfDay(hourOfDay)) {
            GreetingTimeOfDay.MORNING -> "Good morning"
            GreetingTimeOfDay.AFTERNOON -> "Good afternoon"
            GreetingTimeOfDay.EVENING -> "Good evening"
        }
        val trimmed = employeeName.trim()
        val firstName = if (trimmed.isEmpty() || trimmed.equals("Employee", ignoreCase = true)) {
            null
        } else {
            trimmed.split(Regex("\\s+")).firstOrNull()?.takeIf { it.isNotEmpty() }
        }
        return if (firstName == null) {
            salutation to null
        } else {
            "$salutation," to firstName
        }
    }

    fun computeQuotaOutlook(
        requiredDays: Int,
        validDays: Int,
        remainingWorkdays: Int
    ): QuotaOutlook? {
        val need = maxOf(0, requiredDays - validDays)
        if (need == 0) return null
        val workdays = maxOf(0, remainingWorkdays)
        return when {
            need < workdays -> {
                val needWord = if (need == 1) "office day" else "office days"
                val workWord = if (workdays == 1) "working day" else "working days"
                QuotaOutlook(
                    text = "$need more $needWord needed, $workdays $workWord left",
                    tone = OutlookTone.MUTED
                )
            }
            need == workdays -> {
                QuotaOutlook(
                    text = "Every remaining working day counts",
                    tone = OutlookTone.SHORT
                )
            }
            else -> {
                val deficit = need - workdays
                QuotaOutlook(
                    text = "Short by $deficit even if you go every remaining day",
                    tone = OutlookTone.DANGER
                )
            }
        }
    }

    fun countRemainingWorkdays(
        navYear: Int,
        navMonth: Int,
        logs: List<CheckInLog>,
        leaves: List<LeaveHoliday>,
        minHours: Double,
        isPunchedInToday: Boolean = false,
        nowCalendar: Calendar = Calendar.getInstance()
    ): Int {
        val todayYear = nowCalendar.get(Calendar.YEAR)
        val todayMonth = nowCalendar.get(Calendar.MONTH)
        val todayDom = nowCalendar.get(Calendar.DAY_OF_MONTH)
        val navYm = navYear * 12 + navMonth
        val todayYm = todayYear * 12 + todayMonth
        if (navYm < todayYm) return 0

        val todayStr = String.format(
            Locale.US,
            "%04d-%02d-%02d",
            todayYear,
            todayMonth + 1,
            todayDom
        )
        val leaveDates = leaves.map { it.date }.toSet()
        val todayLoggedValid = logs.any { it.date == todayStr && it.isValidWFODay(minHours) }

        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, navYear)
            set(Calendar.MONTH, navMonth)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val startDay = if (navYm > todayYm) 1 else todayDom
        if (startDay > maxDay) return 0

        var count = 0
        for (day in startDay..maxDay) {
            cal.set(Calendar.DAY_OF_MONTH, day)
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) continue

            val dateStr = String.format(
                Locale.US,
                "%04d-%02d-%02d",
                navYear,
                navMonth + 1,
                day
            )
            if (dateStr in leaveDates) continue
            if (navYm == todayYm && day == todayDom && todayLoggedValid && !isPunchedInToday) continue

            count++
        }
        return count
    }

    fun computeHeroMessage(
        monthName: String,
        validDays: Int,
        requiredDays: Int,
        targetDaysPerWeek: Int,
        navYear: Int,
        navMonth: Int,
        logs: List<CheckInLog>,
        minHours: Double,
        leaves: List<LeaveHoliday> = emptyList(),
        isPunchedInToday: Boolean = false,
        nowCalendar: Calendar = Calendar.getInstance()
    ): DashboardHeroMessage {
        if (requiredDays <= 0 || validDays >= requiredDays) {
            return DashboardHeroMessage(
                text = "Quota met for $monthName.",
                isPaceWarning = false
            )
        }

        val remainingDays = requiredDays - validDays
        val remPhrase = if (remainingDays == 1) "1 day" else "$remainingDays days"
        val todayYear = nowCalendar.get(Calendar.YEAR)
        val todayMonth = nowCalendar.get(Calendar.MONTH)
        val isCurrentMonth = navYear == todayYear && navMonth == todayMonth

        val remainingWorkdays = countRemainingWorkdays(
            navYear = navYear,
            navMonth = navMonth,
            logs = logs,
            leaves = leaves,
            minHours = minHours,
            isPunchedInToday = isPunchedInToday,
            nowCalendar = nowCalendar
        )

        if (isCurrentMonth) {
            if (remainingDays > remainingWorkdays) {
                return DashboardHeroMessage(
                    text = "Quota out of reach for $monthName.",
                    isPaceWarning = false
                )
            }
            if (remainingDays == remainingWorkdays) {
                return DashboardHeroMessage(
                    text = "Tight finish for $monthName.",
                    isPaceWarning = false
                )
            }
            val remainingWeeks = if (remainingWorkdays > 0) (remainingWorkdays + 4) / 5 else 0
            val policyCapacity = remainingWeeks * maxOf(1, targetDaysPerWeek)
            val underPaceButPossible = remainingWeeks == 0 || remainingDays > policyCapacity
            if (underPaceButPossible) {
                return DashboardHeroMessage(
                    text = "Behind pace for $monthName.",
                    isPaceWarning = true
                )
            }
            val pct = (validDays * 100) / requiredDays
            val text = when {
                validDays == 0 -> "Fresh month. About $targetDaysPerWeek a week gets you there."
                pct < 25 -> "Good start for $monthName."
                pct < 50 -> "Building up for $monthName."
                pct < 75 -> "Halfway there."
                else -> "Almost there."
            }
            return DashboardHeroMessage(
                text = text,
                isPaceWarning = false
            )
        }

        if (remainingDays > remainingWorkdays) {
            val workingDayWord = if (remainingWorkdays == 1) "working day" else "working days"
            return DashboardHeroMessage(
                text = "$remainingWorkdays $workingDayWord left this month.",
                isPaceWarning = false
            )
        }

        val remainingWeeks = if (remainingWorkdays > 0) (remainingWorkdays + 4) / 5 else 0
        val policyCapacity = remainingWeeks * maxOf(1, targetDaysPerWeek)
        val underPaceButPossible = remainingWeeks == 0 || remainingDays > policyCapacity

        if (underPaceButPossible) {
            val text = if (remainingWeeks > 0) {
                val weekPhrase = if (remainingWeeks == 1) "1 week" else "$remainingWeeks weeks"
                "$remPhrase in $weekPhrase. Every office day counts."
            } else {
                "$remPhrase left this month. Every office day counts."
            }
            return DashboardHeroMessage(
                text = text,
                isPaceWarning = true
            )
        }

        val pct = (validDays * 100) / requiredDays
        val text = when {
            validDays == 0 -> "Fresh month. About $targetDaysPerWeek a week gets you there."
            pct < 25 -> "Good start. $remPhrase to go, about $targetDaysPerWeek a week."
            pct < 50 -> "Building up. $remPhrase to go."
            pct < 75 -> "Halfway there. $remPhrase to go."
            else -> "Almost there. $remPhrase to go."
        }
        return DashboardHeroMessage(
            text = text,
            isPaceWarning = false
        )
    }
}
