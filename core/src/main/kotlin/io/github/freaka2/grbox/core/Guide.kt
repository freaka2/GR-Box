package io.github.freaka2.grbox.core

/** One thing to do on the camera. */
data class GuideStep(val where: String, val title: String, val value: String, val hint: String? = null)

/** What to enter on the camera, in menu order, to store [recipe] in [slot]. */
fun guideSteps(recipe: Recipe, slot: CustomSlot): List<GuideStep> = buildList {
    val place = "Image Control › ${slot.label}"
    add(GuideStep("Menu photo 6 › Image Control", "Choisis l'emplacement", slot.label, "Puis touche Fn pour ouvrir ses réglages"))
    add(GuideStep(place, "Rendu de base", recipe.imageControl.label, recipe.imageControl.hint))
    val (inside, outside) = recipe.settings.partition { it.inImageControl }
    for (setting in inside) {
        val code = recipe[setting]
        if (code != null) {
            add(GuideStep(place, setting.label, setting.labelOf(code), setting.hint))
        } else {
            add(GuideStep(place, setting.label, "Non précisé", "La recipe ne dit rien : remets la valeur d'origine"))
        }
    }
    add(GuideStep(place, "Valide", "OK", "La recipe est enregistrée dans ${slot.label}"))
    for (setting in outside) {
        val code = recipe[setting] ?: continue
        val hint = listOfNotNull(setting.hint, "Réglage séparé, non enregistré dans ${slot.label}").joinToString("\n")
        add(GuideStep(setting.menu.orEmpty(), setting.label, setting.labelOf(code), hint))
    }
}
