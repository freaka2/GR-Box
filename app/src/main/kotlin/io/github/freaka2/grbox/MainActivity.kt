package io.github.freaka2.grbox

import android.Manifest
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val session by lazy { (application as GrBoxApplication).session }
    private val recipes: RecipesViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session.onScreenOpened()
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            val state by session.state.collectAsStateWithLifecycle()
            val type by session.type.collectAsStateWithLifecycle()
            val recipesState by recipes.state.collectAsStateWithLifecycle()
            val notifications = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions(),
            ) {}
            var screenOff by rememberSaveable { mutableStateOf(false) }
            var jpegOnly by remember { mutableStateOf(session.settings.jpegOnly) }
            var importNew by rememberSaveable { mutableStateOf(false) }
            val permissions = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions(),
            ) { granted ->
                if (granted.filterKeys { it in BLUETOOTH_PERMISSIONS }.values.all { it }) {
                    if (importNew) {
                        session.importNewAndPowerOff(screenOff, jpegOnly)
                    } else {
                        session.connectWithBluetooth(screenOff)
                    }
                } else {
                    session.showMessage("Autorisation Bluetooth refusée. Tu peux te connecter manuellement.")
                }
            }
            // The guide is read with both hands on the camera.
            val keepOn = recipesState.page is RecipePage.Guide
            LaunchedEffect(keepOn) {
                val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                if (keepOn) window.addFlags(flag) else window.clearFlags(flag)
            }
            GrBoxTheme {
                var tab by rememberSaveable { mutableStateOf(Section.PHOTOS) }
                Column {
                    Box(Modifier.weight(1f)) {
                        when (tab) {
                            Section.PHOTOS ->
                                if (state.camera == null) {
                                    ConnectScreen(
                                        state = state,
                                        type = type,
                                        savedNetwork = remember(type) { session.settings.network(type) },
                                        onType = session::selectType,
                                        screenOff = screenOff,
                                        onScreenOff = { screenOff = it },
                                        jpegOnly = jpegOnly,
                                        onJpegOnly = {
                                            jpegOnly = it
                                            session.settings.jpegOnly = it
                                        },
                                        onImportNew = {
                                            importNew = true
                                            permissions.launch(BLUETOOTH_PERMISSIONS + NOTIFICATIONS)
                                        },
                                        onBluetooth = {
                                            importNew = false
                                            permissions.launch(BLUETOOTH_PERMISSIONS + NOTIFICATIONS)
                                        },
                                        onManual = { ssid, passphrase ->
                                            notifications.launch(NOTIFICATIONS)
                                            session.connectManually(ssid, passphrase)
                                        },
                                        onCancel = { session.disconnect() },
                                    )
                                } else {
                                    PhotosScreen(
                                        state = state,
                                        type = type,
                                        thumbnail = session::thumbnail,
                                        onImport = session::import,
                                        onCancelImport = session::cancelImport,
                                        onDisconnect = { session.disconnect() },
                                    )
                                }
                            Section.RECIPES -> RecipesScreen(recipesState, recipes)
                        }
                    }
                    SecondaryTabRow(tab.ordinal) {
                        for (entry in Section.entries) {
                            Tab(tab == entry, { tab = entry }, text = { Text(entry.label) })
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) session.onScreenClosed()
    }

    private enum class Section(val label: String) { PHOTOS("Photos"), RECIPES("Recipes") }

    private companion object {
        /** Optional: imports work without it, but show nothing while the app is closed. */
        val NOTIFICATIONS =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                arrayOf(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                emptyArray()
            }
        val BLUETOOTH_PERMISSIONS =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
    }
}
