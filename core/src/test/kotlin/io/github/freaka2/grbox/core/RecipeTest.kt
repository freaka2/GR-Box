package io.github.freaka2.grbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RecipeTest {
    private val chrome = Recipe(id = "a", name = "Chrome d'été", imageControl = ImageControl.POSITIVE_FILM)
        .with(Setting.SATURATION, "+2")
        .with(Setting.WHITE_BALANCE_AB, "A4")

    @Test fun `every default is a valid option`() {
        for (setting in Setting.entries.filter { it.default != null }) {
            assertTrue(setting.name, setting.options.any { it.code == setting.default })
        }
    }

    @Test fun `optional settings stay unset`() {
        assertNull(chrome[Setting.WHITE_BALANCE])
        assertNull(chrome.with(Setting.WHITE_BALANCE_AB, null)[Setting.WHITE_BALANCE_AB])
        assertEquals("0", chrome[Setting.HUE])
    }

    @Test fun `drops settings the image control does not offer`() {
        val mono = chrome.copy(imageControl = ImageControl.HARD_MONOTONE).cleaned()
        assertEquals(mapOf(Setting.WHITE_BALANCE_AB to "A4"), mono.values)
        assertTrue(chrome.with(Setting.HUE, "+9").cleaned().values.keys.none { it == Setting.HUE })
    }

    @Test fun `guide enters defaults too and leaves unset settings out`() {
        val steps = guideSteps(chrome, CustomSlot.CUSTOM2)
        assertEquals("Custom2", steps.first().value)
        assertEquals("0", steps.first { it.title == Setting.HUE.label }.value)
        assertEquals("+2", steps.first { it.title == Setting.SATURATION.label }.value)
        assertTrue(steps.none { it.title == Setting.WHITE_BALANCE.label || it.title == Setting.TONING.label })
        assertEquals(Setting.WHITE_BALANCE_AB.label, steps.last().title)
    }

    @Test fun `colour temperature needs the matching white balance`() {
        val warm = chrome.with(Setting.WHITE_BALANCE, "color_temperature").with(Setting.COLOR_TEMPERATURE, " 5600 ")
        assertEquals("5600", warm.cleaned()[Setting.COLOR_TEMPERATURE])
        assertNull(warm.with(Setting.WHITE_BALANCE, "shade").cleaned()[Setting.COLOR_TEMPERATURE])
    }

    @Test fun `undocumented settings are free text`() {
        val mono = Recipe(name = "Rue", imageControl = ImageControl.MONOTONE)
        assertEquals("Red", mono.with(Setting.TONING, "Red").cleaned()[Setting.TONING])
        assertNull(mono.with(Setting.TONING, "  ").cleaned()[Setting.TONING])
        assertEquals("Non précisé", guideSteps(mono, CustomSlot.CUSTOM1).first { it.title == Setting.TONING.label }.value)
    }

    @Test fun `editing the settings forgets the slot, renaming does not`() {
        val library = RecipeLibrary().save(chrome).assign(CustomSlot.CUSTOM1, "a")
        assertEquals(listOf(CustomSlot.CUSTOM1), library.save(chrome.copy(name = "Été")).slotsOf("a"))
        assertTrue(library.save(chrome.with(Setting.CLARITY, "-1")).slotsOf("a").isEmpty())
        assertTrue(library.delete("a").slots.isEmpty())
    }

    @Test fun `import never overwrites`() {
        val library = RecipeLibrary().save(chrome)
        assertEquals(1, library.import(listOf(chrome)).recipes.size)
        val merged = library.import(listOf(chrome.with(Setting.CLARITY, "+1")))
        assertEquals(chrome, merged["a"])
        assertEquals(2, merged.recipes.size)
        assertNotEquals("a", merged.recipes.last().id)
    }

    @Test fun `shared text and exported file can be read back`() {
        val text = "Salut, essaie ça :\n${RecipeFormat.share(chrome)}\nBonne soirée"
        assertEquals(listOf(chrome), RecipeFormat.parse(text))
        val library = RecipeLibrary().save(chrome).assign(CustomSlot.CUSTOM1, "a")
        assertEquals(library, RecipeFormat.decode(RecipeFormat.encode(library)))
        assertEquals(listOf(chrome), RecipeFormat.parse(RecipeFormat.encode(library)))
    }

    @Test fun `rejects anything else`() {
        for (text in listOf("", "bonjour", "{}", "grbox:zzzz", "grbox:a", """{"recipes":[{"imageControl":"X"}]}""")) {
            assertThrows(text, IllegalArgumentException::class.java) { RecipeFormat.parse(text) }
        }
    }

    @Test fun `searches name, notes and look`() {
        assertTrue(chrome.matches("ÉTÉ "))
        assertTrue(chrome.matches("positif"))
        assertFalse(chrome.matches("portra"))
    }
}
