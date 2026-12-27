package io.github.freaka2.grbox.core

private val TONE = setOf(
    Setting.KEY, Setting.CONTRAST, Setting.CONTRAST_HIGHLIGHT, Setting.CONTRAST_SHADOW,
    Setting.SHARPNESS, Setting.SHADING, Setting.CLARITY,
)
private val COLOR = TONE + setOf(Setting.SATURATION, Setting.HUE)
private val MONOCHROME = TONE + setOf(Setting.TONING, Setting.FILTER_EFFECT, Setting.GRAIN)

/**
 * The looks a recipe can start from, with the Image Control settings each one offers.
 *
 * The manual gives the names but not which settings go with which look: that part comes from community guides.
 */
enum class ImageControl(
    val label: String,
    val settings: Set<Setting>,
    val monochrome: Boolean = false,
    val hint: String? = null,
) {
    STANDARD("Standard", COLOR),
    VIVID("Vif (Vivid)", COLOR),
    MONOTONE("Monotone", MONOCHROME, true),
    SOFT_MONOTONE("Monotone doux (Soft Monotone)", MONOCHROME, true),
    HARD_MONOTONE("Monotone dur (Hard Monotone)", MONOCHROME, true),
    HI_CONTRAST_BW("N&B contrasté (Hi-Contrast B&W)", MONOCHROME, true),
    NEGATIVE_FILM("Film négatif (Negative Film)", COLOR, hint = "Firmware 1.70 du GR III ou 1.20 du GR IIIx minimum"),
    POSITIVE_FILM("Film positif (Positive Film)", COLOR),
    BLEACH_BYPASS("Bleach Bypass", COLOR + Setting.TONING),
    RETRO("Rétro (Retro)", COLOR + Setting.TONING),
    CROSS_PROCESSING("Cross Processing", COLOR + Setting.COLOR_TONE, hint = "Firmware 1.30 du GR III minimum"),
    HDR_TONE("HDR Tone", setOf(Setting.SATURATION, Setting.HUE, Setting.TONING, Setting.HDR_LEVEL)),
}
