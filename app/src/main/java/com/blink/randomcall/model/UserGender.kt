package com.blink.randomcall.model

enum class UserGender(val label: String, val wireValue: String) {
    Male("Male", "male"),
    Female("Female", "female"),
    Transgender("Transgender", "transgender");

    companion object {
        fun fromWire(value: String?): UserGender? =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) }
    }
}
