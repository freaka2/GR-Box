package io.github.freaka2.grbox

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.activity.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val permissions = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions(),
            ) { granted ->
                if (granted.values.all { it }) {
                    viewModel.connectWithBluetooth()
                } else {
                    viewModel.showMessage("Autorisation Bluetooth refusée. Tu peux te connecter manuellement.")
                }
            }
            // Android may suspend Wi-Fi transfers once the screen is off.
            LaunchedEffect(state.progress != null) {
                val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                if (state.progress != null) window.addFlags(flag) else window.clearFlags(flag)
            }
            GrBoxTheme {
                if (state.camera == null) {
                    ConnectScreen(
                        state = state,
                        onBluetooth = { permissions.launch(BLUETOOTH_PERMISSIONS) },
                        onManual = viewModel::connectManually,
                        onCancel = { viewModel.disconnect() },
                    )
                } else {
                    PhotosScreen(
                        state = state,
                        thumbnail = viewModel::thumbnail,
                        onImport = viewModel::import,
                        onCancelImport = viewModel::cancelImport,
                        onDisconnect = { viewModel.disconnect() },
                    )
                }
            }
        }
    }

    private companion object {
        val BLUETOOTH_PERMISSIONS =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
    }
}
