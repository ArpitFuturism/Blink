package com.blink.randomcall.safety

import android.content.Context
import java.util.UUID

class UserIdentityStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val userId: String
        get() {
            val existing = prefs.getString(KEY_ID, null)
            if (!existing.isNullOrBlank()) return existing
            val created = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_ID, created).apply()
            return created
        }

    companion object {
        private const val PREFS = "blink_identity"
        private const val KEY_ID = "user_id"
    }
}
