package com.blink.randomcall.safety

enum class ReportReason(val label: String, val wireValue: String) {
    Nudity("Nudity / sexual content", "nudity"),
    Harassment("Harassment / abuse", "harassment"),
    Underage("Possible underage user", "underage"),
    Spam("Spam / scam", "spam"),
    Other("Other", "other")
}
