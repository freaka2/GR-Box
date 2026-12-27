package io.github.freaka2.grbox.core

import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable
data class Recipe(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val notes: String = "",
    val favorite: Boolean = false,
    val imageControl: ImageControl = ImageControl.STANDARD,
    /** Option codes. Only holds what differs from the default. */
    val values: Map<Setting, String> = emptyMap(),
) {
    /** Settings that make sense for this recipe, in menu order. */
    val settings: List<Setting>
        get() = Setting.entries.filter { it in imageControl.settings || !it.inImageControl && isRelevant(it) }

    /** The option code, or null if the recipe leaves this setting alone. */
    operator fun get(setting: Setting): String? = values[setting] ?: setting.default

    fun with(setting: Setting, code: String?): Recipe =
        copy(values = if (code == null || code == setting.default) values - setting else values + (setting to code))

    /** Drops what the camera would not accept. */
    fun cleaned(): Recipe = copy(
        name = name.trim(),
        notes = notes.trim(),
        values = values.mapValues { it.value.trim() }.filter { (setting, code) ->
            setting in settings && code != setting.default && setting.accepts(code)
        },
    )

    /** Same look, whatever the name and the notes. */
    fun sameSettings(other: Recipe) =
        imageControl == other.imageControl && cleaned().values == other.cleaned().values

    fun matches(query: String): Boolean =
        listOf(name, notes, imageControl.label).any { it.contains(query.trim(), ignoreCase = true) }

    private fun isRelevant(setting: Setting) =
        setting != Setting.COLOR_TEMPERATURE || this[Setting.WHITE_BALANCE] == "color_temperature"
}

/** The two places where the GR III and GR IIIx can keep a customised Image Control. */
@Serializable
enum class CustomSlot(val label: String) { CUSTOM1("Custom1"), CUSTOM2("Custom2") }
