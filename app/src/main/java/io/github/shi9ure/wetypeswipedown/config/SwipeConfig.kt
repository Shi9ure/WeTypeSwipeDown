package io.github.shi9ure.wetypeswipedown.config

import android.content.SharedPreferences

data class SwipeConfig(
    val enabled: Boolean = true,
    val haptic: Boolean = true,
    val passwordProtection: Boolean = false,
    val thresholdDp: Int = DEFAULT_THRESHOLD_DP,
    val bindings: Map<String, SwipeAction> = DEFAULT_BINDINGS
) {
    fun actionFor(slotKey: String): SwipeAction = bindings[slotKey] ?: SwipeAction.NONE

    companion object {
        const val PREFS_GROUP = "swipe_prefs"

        const val KEY_ENABLED = "enabled"
        const val KEY_HAPTIC = "haptic"
        const val KEY_PASSWORD_PROTECTION = "password_protection"
        const val KEY_THRESHOLD_DP = "threshold_dp"
        const val BINDING_PREFIX = "bind_"

        const val SLOT_SPACE_UP = "space_up"
        const val SLOT_SPACE_DOWN = "space_down"
        const val SLOT_ENTER_UP = "enter_up"

        const val DEFAULT_THRESHOLD_DP = 20
        const val MIN_THRESHOLD_DP = 10
        const val MAX_THRESHOLD_DP = 50

        val QWERTY_ROWS: List<List<String>> = listOf(
            listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
            listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
            listOf("z", "x", "c", "v", "b", "n", "m")
        )

        val ALL_LETTER_KEYS: List<String> = QWERTY_ROWS.flatten()

        val ALL_SLOTS: List<String> = ALL_LETTER_KEYS + listOf(
            SLOT_SPACE_UP,
            SLOT_SPACE_DOWN,
            SLOT_ENTER_UP
        )

        val DEFAULT_BINDINGS: Map<String, SwipeAction> = mapOf(
            "z" to SwipeAction.SELECT_ALL,
            "x" to SwipeAction.CUT,
            "c" to SwipeAction.COPY,
            "v" to SwipeAction.PASTE,
            SLOT_SPACE_UP to SwipeAction.SWITCH_CN_EN
        )

        fun defaultConfig(): SwipeConfig = SwipeConfig()

        fun fromPrefs(prefs: SharedPreferences): SwipeConfig {
            val enabled = prefs.getBoolean(KEY_ENABLED, true)
            val haptic = prefs.getBoolean(KEY_HAPTIC, true)
            val pwd = prefs.getBoolean(KEY_PASSWORD_PROTECTION, false)
            val threshold = prefs.getInt(KEY_THRESHOLD_DP, DEFAULT_THRESHOLD_DP)
                .coerceIn(MIN_THRESHOLD_DP, MAX_THRESHOLD_DP)

            val map = HashMap<String, SwipeAction>(ALL_SLOTS.size)
            for (slot in ALL_SLOTS) {
                val prefKey = BINDING_PREFIX + slot
                val action = if (prefs.contains(prefKey)) {
                    SwipeAction.fromId(prefs.getString(prefKey, SwipeAction.NONE.id))
                } else {
                    DEFAULT_BINDINGS[slot] ?: SwipeAction.NONE
                }
                if (action != SwipeAction.NONE) {
                    map[slot] = action
                }
            }
            return SwipeConfig(
                enabled = enabled,
                haptic = haptic,
                passwordProtection = pwd,
                thresholdDp = threshold,
                bindings = map
            )
        }

        fun writeToPrefs(prefs: SharedPreferences, config: SwipeConfig) {
            val editor = prefs.edit()
            editor.putBoolean(KEY_ENABLED, config.enabled)
            editor.putBoolean(KEY_HAPTIC, config.haptic)
            editor.putBoolean(KEY_PASSWORD_PROTECTION, config.passwordProtection)
            editor.putInt(KEY_THRESHOLD_DP, config.thresholdDp.coerceIn(MIN_THRESHOLD_DP, MAX_THRESHOLD_DP))
            for (slot in ALL_SLOTS) {
                val action = config.bindings[slot] ?: SwipeAction.NONE
                editor.putString(BINDING_PREFIX + slot, action.id)
            }
            editor.apply()
        }
    }
}
