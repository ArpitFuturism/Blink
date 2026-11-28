package com.blink.randomcall.engagement

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.TimeUnit

class EngagementStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _snapshot = MutableStateFlow(read())
    val snapshot: StateFlow<EngagementSnapshot> = _snapshot.asStateFlow()

    init {
        rolloverDayIfNeeded()
        refreshSeasonAndBoost()
    }

    fun current(): EngagementSnapshot = _snapshot.value

    fun rememberPreferences(gender: String?, interest: String?, language: String) {
        prefs.edit()
            .putString(KEY_LAST_GENDER, gender)
            .putString(KEY_LAST_INTEREST, interest)
            .putString(KEY_LAST_LANGUAGE, language)
            .apply()
        publish()
    }

    fun addCoins(amount: Int) {
        prefs.edit().putInt(KEY_COINS, prefs.getInt(KEY_COINS, 100) + amount).apply()
        publish()
    }

    fun spendCoins(amount: Int): Boolean {
        val coins = prefs.getInt(KEY_COINS, 100)
        if (coins < amount) return false
        prefs.edit().putInt(KEY_COINS, coins - amount).apply()
        publish()
        return true
    }

    fun buyCoinPack(small: Boolean) {
        val amount = if (small) CoinPrices.COIN_PACK_SMALL_AMOUNT else CoinPrices.COIN_PACK_LARGE_AMOUNT
        addCoins(amount)
    }

    fun activateSeasonPass() {
        if (!spendCoins(CoinPrices.SEASON_PASS)) return
        val until = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(7)
        prefs.edit().putLong(KEY_SEASON_UNTIL, until).apply()
        unlockBadge(BadgeId.SeasonChamp)
        publish()
    }

    fun activateBoost(): Boolean {
        refreshSeasonAndBoost()
        val snap = current()
        val free = snap.dailyBoostAvailable || snap.seasonPassActive
        if (!free && !spendCoins(CoinPrices.BOOST)) return false
        if (free && snap.dailyBoostAvailable) {
            prefs.edit().putBoolean(KEY_DAILY_BOOST, false).apply()
        }
        val until = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(10)
        prefs.edit().putLong(KEY_BOOST_UNTIL, until).apply()
        publish()
        return true
    }

    fun isBoostActive(): Boolean {
        refreshSeasonAndBoost()
        return current().boostActiveUntilMs > System.currentTimeMillis()
    }

    fun recordMatchStarted(country: String?) {
        rolloverDayIfNeeded()
        val chatsToday = prefs.getInt(KEY_CHATS_TODAY, 0) + 1
        val totalChats = prefs.getInt(KEY_TOTAL_CHATS, 0) + 1
        prefs.edit()
            .putInt(KEY_CHATS_TODAY, chatsToday)
            .putInt(KEY_TOTAL_CHATS, totalChats)
            .apply()
        bumpQuest(QuestId.ChatThree, 1)
        if (!country.isNullOrBlank()) {
            val countries = countries().toMutableSet()
            val isNew = countries.add(country)
            saveCountries(countries)
            if (isNew) bumpQuest(QuestId.MeetNewCountry, 1)
            if (countries.size >= 5) unlockBadge(BadgeId.GlobeTrotter)
        }
        addXp(12)
        publish()
    }

    fun recordTalkSeconds(seconds: Int) {
        if (seconds <= 0) return
        rolloverDayIfNeeded()
        prefs.edit()
            .putInt(KEY_TALK_TODAY, prefs.getInt(KEY_TALK_TODAY, 0) + seconds)
            .putInt(KEY_TOTAL_TALK, prefs.getInt(KEY_TOTAL_TALK, 0) + seconds)
            .apply()
        bumpQuest(QuestId.TalkTwoMin, seconds)
        addXp(seconds / 5)
        publish()
    }

    fun recordLikeGiven() {
        prefs.edit().putInt(KEY_LIKES_GIVEN, prefs.getInt(KEY_LIKES_GIVEN, 0) + 1).apply()
        addXp(8)
        publish()
    }

    fun recordLikeReceived() {
        val likes = prefs.getInt(KEY_LIKES_RECEIVED, 0) + 1
        prefs.edit().putInt(KEY_LIKES_RECEIVED, likes).apply()
        if (likes >= 10) unlockBadge(BadgeId.KindChatter)
        addXp(10)
        addCoins(5)
        publish()
    }

    fun claimQuest(id: QuestId): Boolean {
        val keyDone = questClaimKey(id)
        val progress = questProgress(id)
        if (progress < id.target || prefs.getBoolean(keyDone, false)) return false
        prefs.edit().putBoolean(keyDone, true).apply()
        val reward = if (current().seasonPassActive) id.rewardCoins * 2 else id.rewardCoins
        addCoins(reward)
        addXp(20)
        publish()
        return true
    }

    fun addFriend(userId: String) {
        if (userId.isBlank()) return
        val friends = friends().toMutableSet().apply { add(userId) }
        saveStringSet(KEY_FRIENDS, friends)
        if (friends.size >= 3) unlockBadge(BadgeId.SocialSpark)
        addXp(15)
        publish()
    }

    fun addPendingFriend(userId: String) {
        if (userId.isBlank()) return
        val pending = pendingFriends().toMutableSet().apply { add(userId) }
        saveStringSet(KEY_PENDING_FRIENDS, pending)
        publish()
    }

    fun acceptFriend(userId: String) {
        val pending = pendingFriends().toMutableSet().apply { remove(userId) }
        saveStringSet(KEY_PENDING_FRIENDS, pending)
        addFriend(userId)
    }

    fun setAlmostMatchedHint(hint: String?) {
        if (hint == null) prefs.edit().remove(KEY_ALMOST).apply()
        else prefs.edit().putString(KEY_ALMOST, hint).apply()
        publish()
    }

    fun noteAppOpen() {
        rolloverDayIfNeeded()
        val today = dayKey()
        val last = prefs.getString(KEY_LAST_OPEN_DAY, null)
        val streak = prefs.getInt(KEY_STREAK, 0)
        when {
            last == today -> Unit
            last == previousDayKey() -> {
                val next = streak + 1
                prefs.edit().putInt(KEY_STREAK, next).putString(KEY_LAST_OPEN_DAY, today).apply()
                if (next >= 3) unlockBadge(BadgeId.EarlyBird)
            }
            else -> prefs.edit().putInt(KEY_STREAK, 1).putString(KEY_LAST_OPEN_DAY, today).apply()
        }
        publish()
    }

    private fun bumpQuest(id: QuestId, delta: Int) {
        val key = questProgressKey(id)
        val next = (prefs.getInt(key, 0) + delta).coerceAtMost(id.target * 4)
        prefs.edit().putInt(key, next).apply()
    }

    private fun questProgress(id: QuestId): Int = prefs.getInt(questProgressKey(id), 0)

    private fun addXp(amount: Int) {
        var xp = prefs.getInt(KEY_XP, 0) + amount
        var level = prefs.getInt(KEY_LEVEL, 1)
        while (xp >= level * 100) {
            xp -= level * 100
            level += 1
            addCoins(25)
        }
        prefs.edit().putInt(KEY_XP, xp).putInt(KEY_LEVEL, level).apply()
    }

    private fun unlockBadge(badge: BadgeId) {
        val badges = badges().toMutableSet().apply { add(badge.name) }
        saveStringSet(KEY_BADGES, badges)
    }

    private fun rolloverDayIfNeeded() {
        val today = dayKey()
        val marked = prefs.getString(KEY_QUEST_DAY, null)
        if (marked == today) return
        prefs.edit()
            .putString(KEY_QUEST_DAY, today)
            .putInt(KEY_CHATS_TODAY, 0)
            .putInt(KEY_TALK_TODAY, 0)
            .putBoolean(KEY_DAILY_BOOST, true)
            .apply()
        QuestId.entries.forEach { id ->
            prefs.edit()
                .putInt(questProgressKey(id), 0)
                .putBoolean(questClaimKey(id), false)
                .apply()
        }
    }

    private fun refreshSeasonAndBoost() {
        val now = System.currentTimeMillis()
        if (prefs.getLong(KEY_SEASON_UNTIL, 0L) < now) {
            prefs.edit().putLong(KEY_SEASON_UNTIL, 0L).apply()
        }
        if (prefs.getLong(KEY_BOOST_UNTIL, 0L) < now) {
            prefs.edit().putLong(KEY_BOOST_UNTIL, 0L).apply()
        }
        publish()
    }

    private fun read(): EngagementSnapshot {
        val seasonUntil = prefs.getLong(KEY_SEASON_UNTIL, 0L)
        val boostUntil = prefs.getLong(KEY_BOOST_UNTIL, 0L)
        return EngagementSnapshot(
            coins = prefs.getInt(KEY_COINS, 100),
            streakDays = prefs.getInt(KEY_STREAK, 0),
            xp = prefs.getInt(KEY_XP, 0),
            level = prefs.getInt(KEY_LEVEL, 1),
            chatsToday = prefs.getInt(KEY_CHATS_TODAY, 0),
            talkSecondsToday = prefs.getInt(KEY_TALK_TODAY, 0),
            totalChats = prefs.getInt(KEY_TOTAL_CHATS, 0),
            totalTalkSeconds = prefs.getInt(KEY_TOTAL_TALK, 0),
            likesReceived = prefs.getInt(KEY_LIKES_RECEIVED, 0),
            likesGiven = prefs.getInt(KEY_LIKES_GIVEN, 0),
            countriesMet = countries(),
            badges = badges().mapNotNull { runCatching { BadgeId.valueOf(it) }.getOrNull() }.toSet(),
            quests = QuestId.entries.map { id ->
                val progress = questProgress(id)
                QuestProgress(
                    id = id,
                    progress = progress.coerceAtMost(id.target),
                    completed = progress >= id.target,
                    claimed = prefs.getBoolean(questClaimKey(id), false)
                )
            },
            seasonPassActive = seasonUntil > System.currentTimeMillis(),
            seasonPassUntilMs = seasonUntil,
            dailyBoostAvailable = prefs.getBoolean(KEY_DAILY_BOOST, true),
            boostActiveUntilMs = boostUntil,
            friends = friends(),
            pendingFriendRequests = pendingFriends(),
            lastGender = prefs.getString(KEY_LAST_GENDER, null),
            lastInterest = prefs.getString(KEY_LAST_INTEREST, null),
            lastLanguage = prefs.getString(KEY_LAST_LANGUAGE, SoftLanguage.Any.wireValue)
                ?: SoftLanguage.Any.wireValue,
            almostMatchedHint = prefs.getString(KEY_ALMOST, null)
        )
    }

    private fun publish() {
        _snapshot.update { read() }
    }

    private fun countries(): Set<String> = prefs.getStringSet(KEY_COUNTRIES, emptySet())?.toSet() ?: emptySet()
    private fun saveCountries(set: Set<String>) = saveStringSet(KEY_COUNTRIES, set)
    private fun friends(): Set<String> = prefs.getStringSet(KEY_FRIENDS, emptySet())?.toSet() ?: emptySet()
    private fun pendingFriends(): Set<String> =
        prefs.getStringSet(KEY_PENDING_FRIENDS, emptySet())?.toSet() ?: emptySet()
    private fun badges(): Set<String> = prefs.getStringSet(KEY_BADGES, emptySet())?.toSet() ?: emptySet()

    private fun saveStringSet(key: String, values: Set<String>) {
        prefs.edit().putStringSet(key, values).apply()
    }

    private fun questProgressKey(id: QuestId) = "quest_progress_${id.name}"
    private fun questClaimKey(id: QuestId) = "quest_claimed_${id.name}"

    private fun dayKey(): String {
        val c = Calendar.getInstance()
        return "${c.get(Calendar.YEAR)}-${c.get(Calendar.DAY_OF_YEAR)}"
    }

    private fun previousDayKey(): String {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, -1)
        return "${c.get(Calendar.YEAR)}-${c.get(Calendar.DAY_OF_YEAR)}"
    }

    fun exportCountriesJson(): String = JSONArray(countries().toList()).toString()

    fun importAlmostFromServer(payload: JSONObject?) {
        val count = payload?.optInt("count", 0) ?: 0
        val interest = payload?.optString("interest").orEmpty()
        if (count > 0) {
            setAlmostMatchedHint("$count people wanted “$interest” in the last hour")
        }
    }

    companion object {
        private const val PREFS = "blink_engagement"
        private const val KEY_COINS = "coins"
        private const val KEY_STREAK = "streak"
        private const val KEY_XP = "xp"
        private const val KEY_LEVEL = "level"
        private const val KEY_CHATS_TODAY = "chats_today"
        private const val KEY_TALK_TODAY = "talk_today"
        private const val KEY_TOTAL_CHATS = "total_chats"
        private const val KEY_TOTAL_TALK = "total_talk"
        private const val KEY_LIKES_RECEIVED = "likes_received"
        private const val KEY_LIKES_GIVEN = "likes_given"
        private const val KEY_COUNTRIES = "countries"
        private const val KEY_BADGES = "badges"
        private const val KEY_FRIENDS = "friends"
        private const val KEY_PENDING_FRIENDS = "pending_friends"
        private const val KEY_SEASON_UNTIL = "season_until"
        private const val KEY_DAILY_BOOST = "daily_boost"
        private const val KEY_BOOST_UNTIL = "boost_until"
        private const val KEY_QUEST_DAY = "quest_day"
        private const val KEY_LAST_OPEN_DAY = "last_open_day"
        private const val KEY_LAST_GENDER = "last_gender"
        private const val KEY_LAST_INTEREST = "last_interest"
        private const val KEY_LAST_LANGUAGE = "last_language"
        private const val KEY_ALMOST = "almost_hint"
    }
}
