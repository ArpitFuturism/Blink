package com.blink.randomcall.safety

import android.content.Context

class BlockStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun blockedIds(): Set<String> =
        prefs.getStringSet(KEY_BLOCKED, emptySet())?.toSet() ?: emptySet()

    fun isBlocked(userId: String): Boolean = blockedIds().contains(userId)

    fun block(userId: String) {
        if (userId.isBlank()) return
        val next = blockedIds().toMutableSet().apply { add(userId) }
        prefs.edit().putStringSet(KEY_BLOCKED, next).apply()
    }

    companion object {
        private const val PREFS = "blink_blocks"
        private const val KEY_BLOCKED = "blocked_ids"
    }
}
