package com.kkazakov.externalkeyboardswitcher.data

enum class SwitchPreset(val storageValue: String, val label: String) {
    DISABLED("disabled", "Disabled"),
    CAPS_LOCK("caps_lock", "Caps Lock"),
    RIGHT_ALT_TAP("right_alt_tap", "Right Alt tap"),
    ALT_SHIFT("alt_shift", "Alt + Shift"),
    CTRL_SPACE("ctrl_space", "Ctrl + Space");

    companion object {
        fun fromStorage(value: String?): SwitchPreset =
            entries.firstOrNull { it.storageValue == value } ?: DISABLED
    }
}

data class LayoutSpec(
    val id: String,
    val label: String,
    val summary: String,
)

object LayoutCatalog {
    val specs: List<LayoutSpec> = listOf(
        LayoutSpec("en_us", "English (US)", "US QWERTY"),
        LayoutSpec("en_gb", "English (UK)", "UK QWERTY"),
        LayoutSpec("de_de", "German (QWERTZ)", "Germany, QWERTZ"),
        LayoutSpec("fr_fr", "French (AZERTY)", "France, AZERTY"),
        LayoutSpec("ru_ru", "Russian", "Russian ЙЦУКЕН"),
        LayoutSpec("uk_ua", "Ukrainian", "Ukrainian ЙЦУКЕН"),
        LayoutSpec("bg_bds", "Bulgarian (BDS/Typewriter)", "Traditional Bulgarian"),
        LayoutSpec("bg_phonetic", "Bulgarian (Phonetic)", "Traditional phonetic Bulgarian"),
    )

    val defaultId: String = "en_us"
    private val byId = specs.associateBy { it.id }

    fun isKnown(id: String?): Boolean = id != null && byId.containsKey(id)

    fun spec(id: String?): LayoutSpec? = byId[id]

    fun label(id: String?): String = byId[id]?.label ?: "English (US)"

    /** Short language code for the optional active-layout status icon. */
    fun statusCode(id: String?): String =
        spec(id)?.id?.substringBefore('_') ?: defaultId.substringBefore('_')
}
