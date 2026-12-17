/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app

import chromahub.rhythm.app.shared.presentation.components.common.VybeLogoThemeResolver
import chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeRegistry
import chromahub.rhythm.app.util.VybeLauncherIconManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VybeLauncherIconManagerTest {

    @Test
    fun autoModeFollowsActiveThemePackAndFallsBackToDefault() {
        assertEquals(
            VybeLauncherIconManager.ALIAS_DOOM,
            VybeLauncherIconManager.resolveAliasSuffix(
                VybeLauncherIconManager.MODE_AUTO,
                RhythmThemeRegistry.ID_DOOM
            )
        )
        assertEquals(
            VybeLauncherIconManager.ALIAS_WINTER,
            VybeLauncherIconManager.resolveAliasSuffix(
                VybeLauncherIconManager.MODE_AUTO,
                RhythmThemeRegistry.ID_WINTER
            )
        )
        assertEquals(
            VybeLauncherIconManager.ALIAS_SPIDERVERSE,
            VybeLauncherIconManager.resolveAliasSuffix(
                VybeLauncherIconManager.MODE_AUTO,
                RhythmThemeRegistry.ID_SPIDER_VERSE
            )
        )
        assertEquals(
            VybeLauncherIconManager.ALIAS_DEFAULT,
            VybeLauncherIconManager.resolveAliasSuffix(
                VybeLauncherIconManager.MODE_AUTO,
                null
            )
        )
    }

    @Test
    fun customAndDefaultOverridesWorkIndependentlyOfActiveTheme() {
        assertEquals(
            VybeLauncherIconManager.ALIAS_DEFAULT,
            VybeLauncherIconManager.resolveAliasSuffix(
                VybeLauncherIconManager.MODE_DEFAULT,
                RhythmThemeRegistry.ID_DOOM
            )
        )
        assertEquals(
            VybeLauncherIconManager.ALIAS_WINTER,
            VybeLauncherIconManager.resolveAliasSuffix(
                RhythmThemeRegistry.ID_WINTER,
                RhythmThemeRegistry.ID_DOOM
            )
        )
        assertNull(
            VybeLauncherIconManager.resolvePackIdForLogo(
                VybeLauncherIconManager.MODE_DEFAULT,
                RhythmThemeRegistry.ID_DOOM
            )
        )
        assertEquals(
            RhythmThemeRegistry.ID_WINTER,
            VybeLauncherIconManager.resolvePackIdForLogo(
                RhythmThemeRegistry.ID_WINTER,
                RhythmThemeRegistry.ID_DOOM
            )
        )
    }

    @Test
    fun everyThemePackHasVisualLogoSpec() {
        RhythmThemeRegistry.packs.forEach { pack ->
            assertNotNull("Missing VybeLogoVisualSpec for ${pack.id}", VybeLogoThemeResolver.specFor(pack.id))
        }
    }

    @Test
    fun allPacksProduceCachedDeterministicColorSchemesForLightAndDarkModes() {
        val baseDark = chromahub.rhythm.app.ui.theme.getCustomColorScheme("Default", darkTheme = true)
        val baseLight = chromahub.rhythm.app.ui.theme.getCustomColorScheme("Default", darkTheme = false)
        RhythmThemeRegistry.packs.forEach { pack ->
            val firstDark = chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeColorMutator.applyThemePack(
                baseScheme = baseDark,
                pack = pack,
                blendMode = chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeBlendMode.FULL_PALETTE,
                darkTheme = true,
                themeIntensity = "STANDARD"
            )
            val secondDark = chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeColorMutator.applyThemePack(
                baseScheme = baseDark,
                pack = pack,
                blendMode = chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeBlendMode.FULL_PALETTE,
                darkTheme = true,
                themeIntensity = "STANDARD"
            )
            assertEquals("Expected cached ColorScheme instance for ${pack.id}", firstDark, secondDark)

            val firstLight = chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeColorMutator.applyThemePack(
                baseScheme = baseLight,
                pack = pack,
                blendMode = chromahub.rhythm.app.shared.presentation.theme.dynamic.RhythmThemeBlendMode.FULL_PALETTE,
                darkTheme = false,
                themeIntensity = "STANDARD"
            )
            assertNotNull(firstLight)
        }
    }
}
