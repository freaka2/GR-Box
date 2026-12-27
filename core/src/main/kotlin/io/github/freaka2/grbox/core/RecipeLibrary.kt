package io.github.freaka2.grbox.core

import java.util.Base64
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class RecipeLibrary(
    val recipes: List<Recipe> = emptyList(),
    /** Which recipe the user last entered in each slot of the camera. */
    val slots: Map<CustomSlot, String> = emptyMap(),
) {
    operator fun get(id: String): Recipe? = recipes.firstOrNull { it.id == id }

    /** Adds the recipe, or replaces the one with the same id. */
    fun save(recipe: Recipe): RecipeLibrary {
        val previous = this[recipe.id]
        val saved = copy(recipes = recipes.filter { it.id != recipe.id } + recipe.cleaned())
        // The camera still holds the old settings.
        val outdated = previous != null && !previous.sameSettings(recipe)
        return if (outdated) saved.copy(slots = slots.filterValues { it != recipe.id }) else saved
    }

    fun delete(id: String) =
        RecipeLibrary(recipes.filter { it.id != id }, slots.filterValues { it != id })

    fun assign(slot: CustomSlot, id: String) = copy(slots = slots + (slot to id))

    fun slotsOf(id: String): List<CustomSlot> = CustomSlot.entries.filter { slots[it] == id }

    /** Adds recipes from elsewhere without ever overwriting an existing one. */
    fun import(incoming: List<Recipe>): RecipeLibrary {
        val result = recipes.toMutableList()
        for (recipe in incoming.map { it.cleaned() }) {
            if (recipe in result) continue
            val taken = result.any { it.id == recipe.id }
            result += if (taken) recipe.copy(id = UUID.randomUUID().toString()) else recipe
        }
        return copy(recipes = result)
    }
}

/** Reads and writes recipes, as files or as text to send to someone. */
object RecipeFormat {
    private const val PREFIX = "grbox:"
    private val SHARED = Regex("$PREFIX([A-Za-z0-9_-]+)")
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(library: RecipeLibrary): String = json.encodeToString(library)

    /** Throws IllegalArgumentException if [text] is not a library. */
    fun decode(text: String): RecipeLibrary = json.decodeFromString(text)

    /** A readable description, ending with a code that GR-Box can import. */
    fun share(recipe: Recipe): String = buildString {
        appendLine(recipe.name)
        appendLine("Rendu : ${recipe.imageControl.label}")
        for (setting in recipe.settings) {
            val code = recipe[setting] ?: continue
            appendLine("${setting.label} : ${setting.labelOf(code)}")
        }
        if (recipe.notes.isNotEmpty()) appendLine().appendLine(recipe.notes)
        appendLine()
        val bytes = encode(RecipeLibrary(listOf(recipe.copy(favorite = false)))).toByteArray()
        append(PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes))
    }

    /** Recipes found in a shared text or an exported file. Throws IllegalArgumentException if there are none. */
    fun parse(text: String): List<Recipe> {
        val codes = SHARED.findAll(text).map { it.groupValues[1] }.toList()
        val recipes =
            if (codes.isEmpty()) {
                decode(text.trim()).recipes
            } else {
                codes.flatMap { decode(Base64.getUrlDecoder().decode(it).toString(Charsets.UTF_8)).recipes }
            }
        require(recipes.isNotEmpty()) { "Aucune recipe" }
        return recipes
    }
}
