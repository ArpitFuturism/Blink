package com.blink.randomcall.safety

import android.content.Context
import java.util.Calendar

data class AgeAssurance(
    val verified: Boolean,
    val birthYear: Int?,
    val birthMonth: Int?,
    val birthDay: Int?,
    val attestedAtMs: Long?
)

class AgeAssuranceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun current(): AgeAssurance = AgeAssurance(
        verified = prefs.getBoolean(KEY_VERIFIED, false),
        birthYear = prefs.getInt(KEY_YEAR, -1).takeIf { it > 0 },
        birthMonth = prefs.getInt(KEY_MONTH, -1).takeIf { it > 0 },
        birthDay = prefs.getInt(KEY_DAY, -1).takeIf { it > 0 },
        attestedAtMs = prefs.getLong(KEY_ATTESTED, -1L).takeIf { it > 0 }
    )

    fun isAdultVerified(): Boolean = current().verified && ageFromStored() >= MIN_AGE

    fun ageFromStored(): Int {
        val year = prefs.getInt(KEY_YEAR, -1)
        val month = prefs.getInt(KEY_MONTH, -1)
        val day = prefs.getInt(KEY_DAY, -1)
        if (year < 0 || month < 0 || day < 0) return -1
        return ageYears(year, month, day)
    }

    fun submit(birthYear: Int, birthMonth: Int, birthDay: Int, attestedAdult: Boolean): Result<Unit> {
        if (!attestedAdult) {
            return Result.failure(IllegalArgumentException("You must confirm you are 18+."))
        }
        val age = ageYears(birthYear, birthMonth, birthDay)
        if (age < MIN_AGE) {
            return Result.failure(IllegalArgumentException("Blink is only for adults 18 and older."))
        }
        prefs.edit()
            .putBoolean(KEY_VERIFIED, true)
            .putInt(KEY_YEAR, birthYear)
            .putInt(KEY_MONTH, birthMonth)
            .putInt(KEY_DAY, birthDay)
            .putLong(KEY_ATTESTED, System.currentTimeMillis())
            .apply()
        return Result.success(Unit)
    }

    companion object {
        const val MIN_AGE = 18
        private const val PREFS = "blink_age_assurance"
        private const val KEY_VERIFIED = "verified"
        private const val KEY_YEAR = "birth_year"
        private const val KEY_MONTH = "birth_month"
        private const val KEY_DAY = "birth_day"
        private const val KEY_ATTESTED = "attested_at"

        fun ageYears(year: Int, month: Int, day: Int): Int {
            val today = Calendar.getInstance()
            var age = today.get(Calendar.YEAR) - year
            val monthNow = today.get(Calendar.MONTH) + 1
            val dayNow = today.get(Calendar.DAY_OF_MONTH)
            if (monthNow < month || (monthNow == month && dayNow < day)) {
                age -= 1
            }
            return age
        }
    }
}
