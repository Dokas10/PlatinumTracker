package com.platinumtracker.app.core.preferences

enum class ThemeMode {
    SYSTEM, DARK, LIGHT;

    companion object {
        fun parse(value: String?): ThemeMode = entries.find { it.name == value } ?: SYSTEM
    }
}
