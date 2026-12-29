package io.github.freaka2.grbox.core

data class Option(val code: String, val label: String)

private fun level(range: IntRange) =
    range.map { value -> (if (value > 0) "+$value" else "$value").let { Option(it, it) } }

private fun shift(negative: String, positive: String) =
    (14 downTo 1).map { Option("$negative$it", "$negative$it") } +
        Option("0", "0") +
        (1..14).map { Option("$positive$it", "$positive$it") }

private fun choices(vararg options: Pair<String, String>) = options.map { (code, label) -> Option(code, label) }

/**
 * Everything a recipe can set, in the order of the camera's menus, with the
 * names of the official GR III manual.
 *
 * Settings without a [menu] belong to the Image Control. The others are separate
 * camera settings that a Custom slot does not hold.
 *
 * Settings without [options] are typed in: Ricoh does not document their values.
 */
enum class Setting(
    val label: String,
    val options: List<Option>,
    /** Entered even when the recipe does not change it, as the slot may hold an older recipe. */
    val default: String? = null,
    val menu: String? = null,
    val hint: String? = null,
) {
    SATURATION("Saturation", level(-4..4), "0"),
    HUE("Teinte (Hue)", level(-4..4), "0"),
    KEY("Clé haute/basse (High/Low Key)", level(-4..4), "0"),
    CONTRAST("Contraste (Contrast)", level(-4..4), "0"),
    CONTRAST_HIGHLIGHT("Contraste hautes lumières (Highlight)", level(-4..4), "0"),
    CONTRAST_SHADOW("Contraste ombres (Shadow)", level(-4..4), "0"),
    SHARPNESS("Netteté (Sharpness)", level(-4..4), "0"),
    SHADING("Vignetage (Shading)", level(-4..4), "0"),
    CLARITY("Clarté (Clarity)", level(-4..4), "0"),
    TONING("Virage (Toning)", emptyList()),
    FILTER_EFFECT("Effet de filtre (Filter Effect)", emptyList()),
    GRAIN(
        "Grain (Grain Effect)",
        choices("off" to "Off", "1" to "1 (Weak)", "2" to "2 (Medium)", "3" to "3 (Strong)"),
        "off",
    ),
    HDR_LEVEL("Niveau HDR (HDR Tone Level)", emptyList()),
    COLOR_TONE("Tonalité (Color Tone)", emptyList()),

    WHITE_BALANCE(
        "Balance des blancs (White Balance)",
        choices(
            "auto" to "Auto",
            "multi_auto" to "Multi Auto",
            "daylight" to "Soleil (Daylight)",
            "shade" to "Ombre (Shade)",
            "cloudy" to "Nuageux (Cloudy)",
            "fl_daylight_color" to "Fluo Daylight Color",
            "fl_daylight_white" to "Fluo Daylight White",
            "fl_cool_white" to "Fluo Cool White",
            "fl_warm_white" to "Fluo Warm White",
            "tungsten" to "Tungstène (Tungsten)",
            "cte" to "CTE",
            "manual" to "Manuelle (Manual)",
            "color_temperature" to "Température (Color Temperature)",
        ),
        menu = "Menu photo 3 › White Balance",
    ),
    COLOR_TEMPERATURE(
        "Température de couleur", emptyList(),
        menu = "Menu photo 3 › White Balance", hint = "De 2500 à 10000 K, par pas de 10",
    ),
    WHITE_BALANCE_AB("Décalage bleu / ambre", shift("B", "A"), menu = "Menu photo 3 › White Balance"),
    WHITE_BALANCE_GM("Décalage vert / magenta", shift("G", "M"), menu = "Menu photo 3 › White Balance"),
    PERIPHERAL_ILLUMINATION(
        "Peripheral Illumin. Corr.", choices("on" to "On", "off" to "Off"), menu = "Menu photo 6",
    ),
    HIGHLIGHT_CORRECTION(
        "Highlight Correction", choices("auto" to "Auto", "on" to "On", "off" to "Off"),
        menu = "Menu photo 6 › D-Range Correction", hint = "Sans effet sous 200 ISO",
    ),
    SHADOW_CORRECTION(
        "Shadow Correction",
        choices("auto" to "Auto", "low" to "Low", "medium" to "Medium", "high" to "High", "off" to "Off"),
        menu = "Menu photo 6 › D-Range Correction",
    ),
    EXPOSURE_COMPENSATION("Correction d'exposition", emptyList(), menu = "Prise de vue", hint = "Par exemple -1/3"),
    ;

    val inImageControl: Boolean get() = menu == null
    val isFreeText: Boolean get() = options.isEmpty()

    /** A scale to step through, as opposed to a list of choices. */
    val isLevel: Boolean get() = default == "0"

    fun accepts(code: String) = if (isFreeText) code.isNotBlank() else options.any { it.code == code }

    fun labelOf(code: String): String = options.firstOrNull { it.code == code }?.label ?: code
}
