package io.github.freaka2.grbox

import android.content.Intent
import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.freaka2.grbox.core.Photo
import io.github.freaka2.grbox.core.PhotoKind

@Composable
fun GrBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFFF8A7A), onPrimary = Color(0xFF3B0A05))) {
        Surface(Modifier.fillMaxSize()) { Box(Modifier.safeDrawingPadding()) { content() } }
    }
}

@Composable
fun ConnectScreen(
    state: UiState,
    type: CameraType,
    /** The network typed in last time for this camera. */
    savedNetwork: WifiCredentials?,
    onType: (CameraType) -> Unit,
    screenOff: Boolean,
    onScreenOff: (Boolean) -> Unit,
    jpegOnly: Boolean,
    onJpegOnly: (Boolean) -> Unit,
    onImportNew: () -> Unit,
    onBluetooth: () -> Unit,
    onManual: (String, String) -> Unit,
    onCancel: () -> Unit,
) {
    var ssid by rememberSaveable(type) { mutableStateOf(savedNetwork?.ssid.orEmpty()) }
    var passphrase by rememberSaveable(type) { mutableStateOf(savedNetwork?.passphrase.orEmpty()) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("GR-Box", style = MaterialTheme.typography.headlineLarge)
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        if (state.offerWifiSettings) {
            val context = LocalContext.current
            OutlinedButton(onClick = { context.startActivity(Intent(Settings.Panel.ACTION_WIFI)) }) {
                Text("Ouvrir les réglages Wi-Fi")
            }
        }
        if (state.step != null) {
            CircularProgressIndicator()
            Text(state.step)
            OutlinedButton(onClick = onCancel) { Text("Annuler") }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (entry in CameraType.entries) {
                    FilterChip(type == entry, { onType(entry) }, { Text(entry.label) })
                }
            }
            if (type.hasBluetooth) {
                Text("Active le Bluetooth de l'appareil photo, puis connecte-toi. Il peut rester éteint si son Bluetooth est réglé sur « toujours ».")
                Button(onClick = onImportNew, modifier = Modifier.fillMaxWidth()) {
                    Text(if (jpegOnly) "Importer les nouveaux JPEG et éteindre" else "Importer les nouvelles et éteindre")
                }
                SwitchRow("JPEG seulement", jpegOnly, onJpegOnly)
                OutlinedButton(onClick = onBluetooth, modifier = Modifier.fillMaxWidth()) {
                    Text("Connecter mon GR et choisir")
                }
                SwitchRow("Garder l'écran du GR éteint (expérimental)", screenOff, onScreenOff)
                Text(
                    "Connexion manuelle",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 24.dp),
                )
                Text("Active le Wi-Fi depuis le menu de l'appareil et recopie le nom et le mot de passe du réseau.")
            } else {
                Text(
                    "1. Allume le KF et appuie sur la touche lecture.\n" +
                        "2. Affiche une seule photo et maintiens la touche Fx2 / Wi-Fi jusqu'au bip.\n" +
                        "3. Connecte-toi, puis laisse le KF en lecture : le transfert devrait y être plus rapide.",
                )
                Text(
                    "Le nom et le mot de passe du réseau sont dans le menu D3 › Wi-Fi › Communication Info. " +
                        "GR-Box les retient après la première connexion.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedTextField(
                ssid, { ssid = it },
                label = { Text("Nom du réseau (SSID)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                passphrase, { passphrase = it },
                label = { Text("Mot de passe") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = { onManual(ssid, passphrase) },
                enabled = ssid.isNotBlank() && passphrase.isNotBlank(),
            ) { Text("Se connecter en Wi-Fi") }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
fun PhotosScreen(
    state: UiState,
    type: CameraType,
    thumbnail: suspend (Photo) -> Bitmap?,
    onImport: (photos: List<Photo>, powerOff: Boolean) -> Unit,
    onCancelImport: () -> Unit,
    onDisconnect: () -> Unit,
) {
    var kinds by remember { mutableStateOf(PhotoKind.entries.toSet()) }
    var selection by remember { mutableStateOf(emptySet<Photo>()) }
    val visible = remember(state.photos, kinds) { state.photos.filter { it.kind in kinds } }
    val fresh = remember(visible, state.imported) { visible.filter { it.path !in state.imported } }
    val chosen = visible.filter { it in selection }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(state.camera?.model ?: "Appareil photo", style = MaterialTheme.typography.titleLarge)
                val battery = state.camera?.battery?.let { "Batterie $it % · " }.orEmpty()
                Text("$battery${state.photos.size} fichiers", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onDisconnect) { Text("Déconnecter") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((kind, label) in KIND_LABELS) {
                FilterChip(
                    selected = kind in kinds,
                    onClick = { kinds = if (kind in kinds) kinds - kind else kinds + kind },
                    label = { Text(label) },
                )
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(108.dp),
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(visible, key = { it.path }) { photo ->
                PhotoCell(photo, photo in selection, photo.path in state.imported, thumbnail) {
                    selection = if (photo in selection) selection - photo else selection + photo
                }
            }
        }
        state.message?.let { Text(it, Modifier.padding(vertical = 4.dp)) }
        val progress = state.progress
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress.done.toFloat() / progress.total },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (progress.reconnecting) "${progress.done}/${progress.total} · $RECONNECTING"
                    else "%d/%d · %.0f Mo · %.1f Mo/s".format(
                        progress.done, progress.total, progress.bytes / 1_000_000.0, progress.megabytesPerSecond,
                    ),
                    Modifier.weight(1f),
                )
                TextButton(onClick = onCancelImport) { Text("Arrêter") }
            }
        } else {
            val target = chosen.ifEmpty { fresh }
            Button(
                onClick = {
                    onImport(target, false)
                    selection = emptySet()
                },
                enabled = target.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                Text(
                    when {
                        chosen.isNotEmpty() -> "Importer la sélection (${chosen.size})"
                        fresh.isNotEmpty() -> "Importer les nouvelles (${fresh.size})"
                        else -> "Tout est importé"
                    },
                )
            }
            OutlinedButton(
                onClick = {
                    onImport(target, true)
                    selection = emptySet()
                },
                enabled = target.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            ) { Text("Importer et éteindre le ${type.shortName}") }
        }
    }
}

@Composable
private fun PhotoCell(
    photo: Photo,
    selected: Boolean,
    imported: Boolean,
    thumbnail: suspend (Photo) -> Bitmap?,
    onClick: () -> Unit,
) {
    val bitmap by produceState<Bitmap?>(null, photo) { value = thumbnail(photo) }
    val background =
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    Box(Modifier.aspectRatio(1f).background(background).clickable(onClick = onClick)) {
        bitmap?.let {
            Image(
                it.asImageBitmap(),
                contentDescription = photo.file,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().padding(if (selected) 6.dp else 0.dp),
            )
        }
        val type = KIND_LABELS[photo.kind].orEmpty()
        Text(
            if (imported) "$type · importée" else type,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.align(Alignment.BottomStart).background(Color(0xA0000000)).padding(4.dp),
        )
    }
}

const val RECONNECTING = "Reconnexion à l'appareil… Accepte la connexion si Android le demande."

private val KIND_LABELS = mapOf(PhotoKind.JPEG to "JPEG", PhotoKind.RAW to "RAW", PhotoKind.VIDEO to "Vidéo")
