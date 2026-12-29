package io.github.freaka2.grbox

import android.app.Application
import android.net.Uri
import android.util.AtomicFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.freaka2.grbox.core.CustomSlot
import io.github.freaka2.grbox.core.Recipe
import io.github.freaka2.grbox.core.RecipeFormat
import io.github.freaka2.grbox.core.RecipeLibrary
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface RecipePage {
    data object Library : RecipePage
    data class Detail(val id: String) : RecipePage
    data class Edit(val draft: Recipe, val isNew: Boolean) : RecipePage
    data class Guide(val id: String, val slot: CustomSlot, val step: Int = 0) : RecipePage
}

data class RecipesState(
    val library: RecipeLibrary = RecipeLibrary(),
    val page: RecipePage = RecipePage.Library,
    val message: String? = null,
)

class RecipesViewModel(application: Application) : AndroidViewModel(application) {
    private val resolver = application.contentResolver
    private val path = File(application.filesDir, "recipes.json")
    private val file = AtomicFile(path)

    private val _state = MutableStateFlow(load())
    val state = _state.asStateFlow()

    fun open(page: RecipePage) = _state.update { it.copy(page = page, message = null) }

    fun save(recipe: Recipe) {
        change { it.save(recipe) }
        open(RecipePage.Detail(recipe.id))
    }

    fun toggleFavorite(recipe: Recipe) = change { it.save(recipe.copy(favorite = !recipe.favorite)) }

    fun delete(id: String) {
        open(RecipePage.Library)
        change { it.delete(id) }
    }

    fun assign(slot: CustomSlot, id: String) {
        open(RecipePage.Detail(id))
        change { it.assign(slot, id) }
    }

    fun importText(text: String) {
        val recipes = try {
            RecipeFormat.parse(text)
        } catch (_: IllegalArgumentException) {
            show("Aucune recipe GR-Box trouvée")
            return
        }
        val before = _state.value.library.recipes.size
        if (change { it.import(recipes) }) {
            val added = _state.value.library.recipes.size - before
            show(if (added == 0) "Tu as déjà ces recipes" else "Recipes ajoutées : $added")
        }
    }

    fun importFile(uri: Uri) = withFile {
        val text = withContext(Dispatchers.IO) {
            resolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        } ?: throw IOException()
        importText(text)
    }

    fun exportFile(uri: Uri) = withFile {
        val library = _state.value.library
        withContext(Dispatchers.IO) {
            val out = resolver.openOutputStream(uri, "wt") ?: throw IOException()
            out.use { it.write(RecipeFormat.encode(library).toByteArray()) }
        }
        show("Recipes exportées : ${library.recipes.size}")
    }

    private fun withFile(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (_: IOException) {
                show("Fichier inaccessible")
            } catch (_: SecurityException) {
                show("Fichier inaccessible")
            }
        }
    }

    private fun show(message: String) = _state.update { it.copy(message = message) }

    /** Updates the library on disk first, so that what is shown is what is kept. */
    private fun change(edit: (RecipeLibrary) -> RecipeLibrary): Boolean {
        val library = edit(_state.value.library)
        try {
            val out = file.startWrite()
            try {
                out.write(RecipeFormat.encode(library).toByteArray())
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        } catch (_: IOException) {
            show("Enregistrement impossible : stockage plein ?")
            return false
        }
        _state.update { it.copy(library = library) }
        return true
    }

    private fun load(): RecipesState =
        try {
            RecipesState(RecipeFormat.decode(file.readFully().toString(Charsets.UTF_8)))
        } catch (_: FileNotFoundException) {
            RecipesState()
        } catch (_: IllegalArgumentException) {
            // Keep the unreadable file instead of overwriting it at the next change.
            path.copyTo(File(path.parentFile, "recipes-illisibles.json"), overwrite = true)
            RecipesState(message = "Bibliothèque illisible. Le fichier d'origine a été conservé.")
        }
}
