package com.spendsense.offlinetracker.data.local

import androidx.room.TypeConverter

class Converters {
    @TypeConverter
    fun fromMatchMode(value: MatchMode): String = value.name

    @TypeConverter
    fun toMatchMode(value: String): MatchMode =
        runCatching { MatchMode.valueOf(value) }.getOrDefault(MatchMode.CONTAINS)

    @TypeConverter
    fun fromCategory(value: TransactionCategory): String = value.name

    @TypeConverter
    fun toCategory(value: String): TransactionCategory =
        runCatching { TransactionCategory.valueOf(value) }.getOrDefault(TransactionCategory.NEEDS_REVIEW)

    @TypeConverter
    fun fromActivityOutcome(value: ActivityOutcome): String = value.name

    @TypeConverter
    fun toActivityOutcome(value: String): ActivityOutcome =
        runCatching { ActivityOutcome.valueOf(value) }.getOrDefault(ActivityOutcome.ERROR)
}
