package io.github.freaka2.grbox

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import io.github.freaka2.grbox.core.CameraProps
import io.github.freaka2.grbox.core.CustomSlot
import io.github.freaka2.grbox.core.ImageControl
import io.github.freaka2.grbox.core.Photo
import io.github.freaka2.grbox.core.Recipe
import io.github.freaka2.grbox.core.RecipeFormat
import io.github.freaka2.grbox.core.Setting
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecipesScreenTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun showRecipes(): RecipesViewModel {
        val model = RecipesViewModel(app)
        compose.setContent {
            val state by model.state.collectAsState()
            GrBoxTheme { RecipesScreen(state, model) }
        }
        return model
    }

    /** Set GRBOX_SCREENSHOTS to a folder to look at the screens. */
    private fun screenshot(name: String) {
        val folder = System.getenv("GRBOX_SCREENSHOTS") ?: return
        compose.waitForIdle()
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `creates a recipe, follows the guide and remembers the slot`() {
        val model = showRecipes()
        screenshot("1-vide")
        compose.onNodeWithText("Nouvelle recipe").performClick()
        compose.onNodeWithText("Nom").performTextInput("Chrome d'été")
        compose.onNodeWithContentDescription("Augmenter Saturation").performScrollTo().performClick().performClick()
        screenshot("2-edition")
        compose.onNodeWithText("Enregistrer").performScrollTo().performClick()
        screenshot("3-detail")

        compose.onNodeWithText("Custom2").performClick()
        compose.onNodeWithText("Suivant").performClick()
        compose.onNodeWithText("Suivant").performClick()
        compose.onNodeWithText("+2").assertIsDisplayed()
        screenshot("4-guide")
        while (compose.onAllNodesWithText("Suivant").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithText("Suivant").performClick()
        }
        compose.onNodeWithText("Retenir").performClick()
        compose.onNodeWithText("Dans l'appareil : Custom2").assertIsDisplayed()

        val saved = model.state.value.library
        assertEquals("+2", saved.recipes.single()[Setting.SATURATION])
        assertEquals("The library survives a restart", saved, RecipesViewModel(app).state.value.library)
    }

    @Test fun `imports a shared recipe`() {
        val model = showRecipes()
        val recipe = Recipe(name = "Rue", imageControl = ImageControl.HARD_MONOTONE).with(Setting.TONING, "Red")
        model.importText(RecipeFormat.share(recipe))
        model.save(recipe.copy(id = "b", name = "Portrait", imageControl = ImageControl.RETRO, favorite = true))
        model.assign(CustomSlot.CUSTOM1, "b")
        model.open(RecipePage.Library)
        compose.onNodeWithText("Rue").assertIsDisplayed()
        screenshot("5-bibliotheque")
        model.open(RecipePage.Edit(recipe, isNew = false))
        screenshot("6-edition-nb")
        model.importText("bonjour")
        assertEquals(2, model.state.value.library.recipes.size)
    }

    @Test fun `offers to turn the camera off after the import`() {
        var asked: Boolean? = null
        val state = UiState(
            camera = CameraProps(model = "RICOH GR IIIx", battery = 67),
            photos = listOf(Photo("100RICOH", "R0000002.JPG"), Photo("100RICOH", "R0000001.DNG")),
            imported = setOf("100RICOH/R0000001.DNG"),
        )
        compose.setContent {
            GrBoxTheme { PhotosScreen(state, CameraType.GR, { null }, { _, powerOff -> asked = powerOff }, {}, {}) }
        }
        screenshot("7-photos")
        compose.onNodeWithText("Importer et éteindre le GR").performClick()
        assertEquals(true, asked)
    }

    @Test fun `reconnects to a KF with the saved network`() {
        val network = WifiCredentials("PENTAX_123456", "secret12")
        CameraSettings(app).remember(CameraType.KF, network)
        assertEquals(null, CameraSettings(app).network(CameraType.GR))
        var used: WifiCredentials? = null
        compose.setContent {
            GrBoxTheme {
                ConnectScreen(
                    UiState(), CameraType.KF, CameraSettings(app).network(CameraType.KF), {}, false, {}, false, {}, {}, {},
                    { ssid, passphrase -> used = WifiCredentials(ssid, passphrase) }, {},
                )
            }
        }
        compose.onNodeWithText("Connecter mon GR et choisir").assertDoesNotExist()
        screenshot("9-kf")
        compose.onNodeWithText("Se connecter en Wi-Fi").performScrollTo().performClick()
        assertEquals(network, used)
    }

    @Test fun `connection screen`() {
        var jpegOnly by mutableStateOf(false)
        var imports = 0
        compose.setContent {
            GrBoxTheme {
                ConnectScreen(
                    UiState(), CameraType.GR, null, {}, false, {}, jpegOnly, { jpegOnly = it }, { imports++ }, {},
                    { _, _ -> }, {},
                )
            }
        }
        compose.onNodeWithText("Connecter mon GR et choisir").assertIsDisplayed()
        compose.onNodeWithText("Importer les nouvelles et éteindre").assertIsDisplayed()
        compose.onNodeWithText("JPEG seulement").performClick()
        compose.onNodeWithText("Importer les nouveaux JPEG et éteindre").performClick()
        assertEquals(1, imports)
        screenshot("8-connexion")
    }
}
