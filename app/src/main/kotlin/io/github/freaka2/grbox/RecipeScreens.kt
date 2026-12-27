package io.github.freaka2.grbox

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.freaka2.grbox.core.CustomSlot
import io.github.freaka2.grbox.core.ImageControl
import io.github.freaka2.grbox.core.Recipe
import io.github.freaka2.grbox.core.RecipeFormat
import io.github.freaka2.grbox.core.Setting
import io.github.freaka2.grbox.core.guideSteps

@Composable
fun RecipesScreen(state: RecipesState, model: RecipesViewModel) {
    val library = state.library
    when (val page = state.page) {
        RecipePage.Library -> LibraryPage(state, model)
        is RecipePage.Detail -> library[page.id]?.let { DetailPage(it, library.slotsOf(it.id), state.message, model) }
        is RecipePage.Edit -> EditPage(page, state.message, model)
        is RecipePage.Guide -> library[page.id]?.let { GuidePage(it, page, model) }
    }
}

private enum class LibraryFilter(val label: String) { ALL("Toutes"), FAVORITES("Favorites"), COLOR("Couleur"), MONO("N&B") }

@Composable
private fun LibraryPage(state: RecipesState, model: RecipesViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var menu by remember { mutableStateOf(false) }
    var pasting by remember { mutableStateOf(false) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::importFile)
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(model::exportFile)
    }
    val library = state.library
    val visible = library.recipes
        .filter {
            when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.FAVORITES -> it.favorite
                LibraryFilter.COLOR -> !it.imageControl.monochrome
                LibraryFilter.MONO -> it.imageControl.monochrome
            } && it.matches(query)
        }
        .sortedWith(compareBy({ !it.favorite }, { it.name.lowercase() }))

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Recipes", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Box {
                TextButton(onClick = { menu = true }) { Text("Plus") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Coller une recipe reçue") }, { menu = false; pasting = true })
                    DropdownMenuItem({ Text("Importer un fichier") }, { menu = false; import.launch(arrayOf("*/*")) })
                    DropdownMenuItem(
                        { Text("Exporter la bibliothèque") },
                        { menu = false; export.launch("GR-Box-recipes.json") },
                        enabled = library.recipes.isNotEmpty(),
                    )
                }
            }
        }
        for (slot in CustomSlot.entries) {
            val name = library.slots[slot]?.let { library[it]?.name } ?: "non renseigné"
            Text("${slot.label} : $name", style = MaterialTheme.typography.bodyMedium)
        }
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        if (library.recipes.isNotEmpty()) {
            OutlinedTextField(
                query, { query = it },
                label = { Text("Rechercher") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (entry in LibraryFilter.entries) {
                    FilterChip(filter == entry, { filter = entry }, { Text(entry.label) })
                }
            }
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (visible.isEmpty()) {
                item {
                    Text(
                        if (library.recipes.isEmpty()) "Crée ta première recipe, ou colle celle qu'on t'a envoyée."
                        else "Aucune recipe ne correspond.",
                    )
                }
            }
            items(visible, key = { it.id }) { recipe ->
                Card(Modifier.fillMaxWidth().clickable { model.open(RecipePage.Detail(recipe.id)) }) {
                    Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                            Text(recipe.name, style = MaterialTheme.typography.titleMedium)
                            val slots = library.slotsOf(recipe.id).joinToString("") { " · ${it.label}" }
                            Text(recipe.imageControl.label + slots, style = MaterialTheme.typography.bodySmall)
                        }
                        FavoriteButton(recipe, model)
                    }
                }
            }
        }
        Button(
            onClick = { model.open(RecipePage.Edit(Recipe(), isNew = true)) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) { Text("Nouvelle recipe") }
    }

    if (pasting) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pasting = false },
            title = { Text("Coller une recipe") },
            text = {
                OutlinedTextField(
                    text, { text = it },
                    label = { Text("Message reçu, code grbox compris") }, maxLines = 8,
                )
            },
            confirmButton = {
                TextButton({ pasting = false; model.importText(text) }, enabled = text.isNotBlank()) { Text("Ajouter") }
            },
            dismissButton = { TextButton({ pasting = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun FavoriteButton(recipe: Recipe, model: RecipesViewModel) {
    TextButton(
        onClick = { model.toggleFavorite(recipe) },
        modifier = Modifier.semantics {
            contentDescription = if (recipe.favorite) "Retirer des favorites" else "Ajouter aux favorites"
        },
    ) { Text(if (recipe.favorite) "★" else "☆", style = MaterialTheme.typography.titleLarge) }
}

@Composable
private fun DetailPage(recipe: Recipe, slots: List<CustomSlot>, message: String?, model: RecipesViewModel) {
    val context = LocalContext.current
    var deleting by remember { mutableStateOf(false) }
    val back = { model.open(RecipePage.Library) }
    BackHandler(onBack = back)
    ScrollingPage {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = back) { Text("‹ Recipes") }
            Spacer(Modifier.weight(1f))
            FavoriteButton(recipe, model)
        }
        Text(recipe.name, style = MaterialTheme.typography.headlineMedium)
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        if (slots.isNotEmpty()) Text("Dans l'appareil : " + slots.joinToString { it.label })
        if (recipe.notes.isNotEmpty()) Text(recipe.notes)
        Text("Saisir dans l'appareil", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (slot in CustomSlot.entries) {
                Button({ model.open(RecipePage.Guide(recipe.id, slot)) }, Modifier.weight(1f)) { Text(slot.label) }
            }
        }
        ValueRow("Rendu", recipe.imageControl.label)
        for (setting in recipe.settings) {
            recipe[setting]?.let { ValueRow(setting.label, setting.labelOf(it)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ model.open(RecipePage.Edit(recipe, isNew = false)) }) { Text("Modifier") }
            OutlinedButton({
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, RecipeFormat.share(recipe))
                context.startActivity(Intent.createChooser(send, "Partager la recipe"))
            }) { Text("Partager") }
            TextButton({ deleting = true }) { Text("Supprimer") }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Supprimer « ${recipe.name} » ?") },
            confirmButton = { TextButton({ model.delete(recipe.id) }) { Text("Supprimer") } },
            dismissButton = { TextButton({ deleting = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun ValueRow(label: String, value: String) {
    Row {
        Text(label, Modifier.weight(1f))
        Text(value, color = MaterialTheme.colorScheme.primary)
    }
    HorizontalDivider()
}

@Composable
private fun EditPage(page: RecipePage.Edit, message: String?, model: RecipesViewModel) {
    val recipe = page.draft
    val update = { changed: Recipe -> model.open(page.copy(draft = changed)) }
    val back = { model.open(if (page.isNew) RecipePage.Library else RecipePage.Detail(recipe.id)) }
    BackHandler(onBack = back)
    ScrollingPage {
        Text(if (page.isNew) "Nouvelle recipe" else "Modifier", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            recipe.name, { update(recipe.copy(name = it)) },
            label = { Text("Nom") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Picker("Rendu de base", recipe.imageControl.label, ImageControl.entries.map { it to it.label }) {
            update(recipe.copy(imageControl = it))
        }
        recipe.imageControl.hint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        val (inside, outside) = recipe.settings.partition { it.inImageControl }
        for (setting in inside) SettingEditor(setting, recipe, update)
        Text("Réglages de l'appareil (facultatifs)", style = MaterialTheme.typography.titleMedium)
        for (setting in outside) SettingEditor(setting, recipe, update)
        OutlinedTextField(
            recipe.notes, { update(recipe.copy(notes = it)) },
            label = { Text("Notes") }, modifier = Modifier.fillMaxWidth(),
        )
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(back, Modifier.weight(1f)) { Text("Annuler") }
            Button({ model.save(recipe) }, Modifier.weight(1f), enabled = recipe.name.isNotBlank()) {
                Text("Enregistrer")
            }
        }
    }
}

@Composable
private fun SettingEditor(setting: Setting, recipe: Recipe, onChange: (Recipe) -> Unit) {
    val code = recipe[setting]
    if (setting.isLevel) {
        val index = setting.options.indexOfFirst { it.code == code }
        val move = { step: Int -> onChange(recipe.with(setting, setting.options[index + step].code)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(setting.label, Modifier.weight(1f))
            OutlinedButton(
                { move(-1) }, enabled = index > 0,
                modifier = Modifier.semantics { contentDescription = "Diminuer ${setting.label}" },
            ) { Text("−") }
            Text(setting.labelOf(code.orEmpty()), Modifier.padding(horizontal = 12.dp))
            OutlinedButton(
                { move(1) }, enabled = index < setting.options.lastIndex,
                modifier = Modifier.semantics { contentDescription = "Augmenter ${setting.label}" },
            ) { Text("+") }
        }
    } else if (setting.isFreeText) {
        OutlinedTextField(
            code.orEmpty(), { onChange(recipe.with(setting, it.ifEmpty { null })) },
            label = { Text(setting.label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text(setting.hint ?: "Recopie la valeur affichée par le GR") },
        )
    } else {
        val none = if (setting.inImageControl) emptyList() else listOf(null to UNSET)
        Picker(setting.label, code?.let(setting::labelOf) ?: UNSET, none + setting.options.map { it.code to it.label }) {
            onChange(recipe.with(setting, it))
        }
    }
}

@Composable
private fun <T> Picker(label: String, current: String, options: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Box {
            OutlinedButton({ open = true }) { Text(current) }
            DropdownMenu(open, { open = false }) {
                for ((value, name) in options) {
                    DropdownMenuItem({ Text(name) }, { open = false; onPick(value) })
                }
            }
        }
    }
}

@Composable
private fun GuidePage(recipe: Recipe, page: RecipePage.Guide, model: RecipesViewModel) {
    val steps = remember(recipe, page.slot) { guideSteps(recipe, page.slot) }
    val quit = { model.open(RecipePage.Detail(recipe.id)) }
    val previous = { if (page.step == 0) quit() else model.open(page.copy(step = page.step - 1)) }
    BackHandler(onBack = previous)
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(recipe.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(quit) { Text("Quitter") }
        }
        LinearProgressIndicator({ page.step.toFloat() / steps.size }, Modifier.fillMaxWidth())
        val step = steps.getOrNull(page.step)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (step != null) {
                Text(step.where, textAlign = TextAlign.Center)
                Text(step.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(
                    step.value,
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
                step.hint?.let { Text(it, textAlign = TextAlign.Center) }
            } else {
                Text("Terminé", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "GR-Box peut retenir que cette recipe est maintenant dans ${page.slot.label}.",
                    textAlign = TextAlign.Center,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(previous, Modifier.weight(1f)) { Text("Précédent") }
            if (step != null) {
                Button({ model.open(page.copy(step = page.step + 1)) }, Modifier.weight(1f)) { Text("Suivant") }
            } else {
                Button({ model.assign(page.slot, recipe.id) }, Modifier.weight(1f)) { Text("Retenir") }
            }
        }
    }
}

@Composable
private fun ScrollingPage(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

private const val UNSET = "Non précisé"
