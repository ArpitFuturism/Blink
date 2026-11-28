package com.blink.randomcall.model

enum class InterestPreference(val label: String, val wireValue: String) {
    Anyone("Anyone", "any"),
    Male("Male", "male"),
    Female("Female", "female"),
    Transgender("Transgender", "transgender");

    val requiresPreferencePack: Boolean
        get() = this != Anyone

    companion object {
        fun fromWire(value: String?): InterestPreference =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: Anyone
    }
}
