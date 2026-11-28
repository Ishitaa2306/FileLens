package com.example.intelligentfileorganizer.domain.model

enum class RetentionDuration(val label: String, val days: Int?, val months: Int?) {
    ONE_DAY("1 Day", 1, null),
    THREE_DAYS("3 Days", 3, null),
    ONE_WEEK("1 Week", 7, null),
    TWO_WEEKS("2 Weeks", 14, null),
    ONE_MONTH("1 Month", null, 1),
    TWO_MONTHS("2 Months", null, 2),
    FOREVER("Forever", null, null);

    companion object {
        fun fromLabel(label: String?): RetentionDuration {
            return entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: FOREVER
        }
    }
}

enum class RetentionStatus {
    ACTIVE,
    EXPIRED,
    KEPT,
    RECYCLED
}
