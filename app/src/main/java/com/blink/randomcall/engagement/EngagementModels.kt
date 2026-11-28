package com.blink.randomcall.engagement

enum class QuestId(val title: String, val target: Int, val rewardCoins: Int) {
    ChatThree("Complete 3 chats", 3, 40),
    TalkTwoMin("Talk for 2 minutes total", 120, 35),
    MeetNewCountry("Meet someone from a new country", 1, 50)
}

data class QuestProgress(
    val id: QuestId,
    val progress: Int,
    val completed: Boolean,
    val claimed: Boolean
)

enum class BadgeId(val title: String, val description: String) {
    EarlyBird("Early Bird", "Opened Blink 3 days in a row"),
    GlobeTrotter("Globe Trotter", "Met people from 5 countries"),
    KindChatter("Kind Chatter", "Received 10 likes"),
    SocialSpark("Social Spark", "Added 3 friends"),
    SeasonChamp("Season Champ", "Activated a season pass")
}

enum class GiftType(val label: String, val emoji: String, val coinCost: Int) {
    Wave("Wave", "👋", 5),
    Heart("Heart", "💖", 15),
    Fire("Fire", "🔥", 25),
    Crown("Crown", "👑", 60)
}

enum class SoftLanguage(val label: String, val wireValue: String) {
    Any("Any language", "any"),
    English("English", "en"),
    Hindi("Hindi", "hi"),
    Spanish("Spanish", "es"),
    Arabic("Arabic", "ar")
}

data class EngagementSnapshot(
    val coins: Int = 100,
    val streakDays: Int = 0,
    val xp: Int = 0,
    val level: Int = 1,
    val chatsToday: Int = 0,
    val talkSecondsToday: Int = 0,
    val totalChats: Int = 0,
    val totalTalkSeconds: Int = 0,
    val likesReceived: Int = 0,
    val likesGiven: Int = 0,
    val countriesMet: Set<String> = emptySet(),
    val badges: Set<BadgeId> = emptySet(),
    val quests: List<QuestProgress> = QuestId.entries.map {
        QuestProgress(it, 0, completed = false, claimed = false)
    },
    val seasonPassActive: Boolean = false,
    val seasonPassUntilMs: Long = 0L,
    val dailyBoostAvailable: Boolean = true,
    val boostActiveUntilMs: Long = 0L,
    val friends: Set<String> = emptySet(),
    val pendingFriendRequests: Set<String> = emptySet(),
    val lastGender: String? = null,
    val lastInterest: String? = null,
    val lastLanguage: String = SoftLanguage.Any.wireValue,
    val almostMatchedHint: String? = null
) {
    val xpForNextLevel: Int get() = level * 100
    val xpProgress: Float get() = (xp % 100) / 100f
}

object CoinPrices {
    const val PREFERENCE_MATCH = 30
    const val HIDE_VIDEO_MATCH = 50
    const val BOOST = 40
    const val SEASON_PASS = 199
    const val COIN_PACK_SMALL = 99
    const val COIN_PACK_SMALL_AMOUNT = 120
    const val COIN_PACK_LARGE = 249
    const val COIN_PACK_LARGE_AMOUNT = 400
}
