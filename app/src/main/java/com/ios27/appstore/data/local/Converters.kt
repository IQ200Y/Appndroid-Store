package com.ios27.appstore.data.local

import androidx.room.TypeConverter
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.ios27.appstore.data.model.AppReview

/**
 * Room type converters backed by Gson. All converters are null-safe and lenient:
 * a malformed cached value must never crash the catalog Flow.
 */
class Converters {

    private val gson = Gson()
    private val stringListType = object : TypeToken<List<String>>() {}.type
    private val intListType = object : TypeToken<List<Int>>() {}.type
    private val reviewListType = object : TypeToken<List<AppReview>>() {}.type

    @TypeConverter
    fun fromStringList(value: List<String>?): String =
        gson.toJson(value ?: emptyList<String>(), stringListType)

    @TypeConverter
    fun toStringList(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        return try {
            val parsed: List<String>? = gson.fromJson(value, stringListType)
            parsed?.filterNotNull()?.map { it.toString() } ?: emptyList()
        } catch (t: Throwable) {
            emptyList()
        }
    }

    @TypeConverter
    fun fromIntList(value: List<Int>?): String =
        gson.toJson(value ?: emptyList<Int>(), intListType)

    @TypeConverter
    fun toIntList(value: String?): List<Int> {
        if (value.isNullOrBlank()) return emptyList()
        return try {
            val parsed: List<Int>? = gson.fromJson(value, intListType)
            parsed?.filterNotNull()?.map { it.toInt() } ?: emptyList()
        } catch (t: Throwable) {
            emptyList()
        }
    }

    @TypeConverter
    fun fromReviews(value: List<AppReview>?): String =
        gson.toJson(value ?: emptyList<AppReview>(), reviewListType)

    @TypeConverter
    fun toReviews(value: String?): List<AppReview> {
        if (value.isNullOrBlank()) return emptyList()
        return try {
            val parsed: List<AppReview>? = gson.fromJson(value, reviewListType)
            parsed?.filterNotNull() ?: emptyList()
        } catch (t: Throwable) {
            emptyList()
        }
    }
}
