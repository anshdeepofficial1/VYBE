/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.viewmodel

import chromahub.rhythm.app.network.GitHubAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterLogicTest {

    @Test
    fun computeSemanticVersionCode_matchesGradleVersioningAndOldVybeCutoff() {
        assertEquals(20000, AppUpdaterViewModel.computeSemanticVersionCode("2.0.0"))
        assertEquals(20000, AppUpdaterViewModel.computeSemanticVersionCode("v2.0.0"))
        assertEquals(20001, AppUpdaterViewModel.computeSemanticVersionCode("2.0.1"))
        assertEquals(20100, AppUpdaterViewModel.computeSemanticVersionCode("2.1.0"))
        assertEquals(20005, AppUpdaterViewModel.computeSemanticVersionCode("2.0.0-build-5"))
        assertEquals(1401, AppUpdaterViewModel.computeSemanticVersionCode("0.14.1"))

        // Ensures VYBE 2.0.0 cleanly supersedes old GitHub VYBE v0.14.0 (14000)
        assertTrue(AppUpdaterViewModel.computeSemanticVersionCode("2.0.0") > 14000)
    }

    @Test
    fun selectReleaseApkAssetFromList_prefersGithubFlavorAndFallsBackToUniversalRelease() {
        val fdroidAsset = asset("VYBE-2.0.0-fdroidRelease.apk")
        val debugAsset = asset("VYBE-2.0.0-githubDebug.apk")
        val abiAsset = asset("VYBE-2.0.0-githubRelease-arm64-v8a.apk")
        val universalGithubAsset = asset("VYBE-2.0.0-githubRelease-universal.apk")

        val selectedGithub = AppUpdaterViewModel.selectReleaseApkAssetFromList(
            assets = listOf(fdroidAsset, debugAsset, abiAsset, universalGithubAsset),
            flavor = "github",
        )
        assertNotNull(selectedGithub)
        assertEquals(universalGithubAsset.name, selectedGithub?.name)

        // When release publishes a plain release APK (e.g. VYBE-v2.0.1-release.apk), github flavor falls back cleanly
        val plainRelease = asset("VYBE-v2.0.1-release.apk")
        val selectedFallback = AppUpdaterViewModel.selectReleaseApkAssetFromList(
            assets = listOf(fdroidAsset, debugAsset, plainRelease),
            flavor = "github",
        )
        assertNotNull(selectedFallback)
        assertEquals(plainRelease.name, selectedFallback?.name)

        // Pending (non-uploaded) APKs must be ignored
        val unuploaded = asset("VYBE-2.0.0-githubRelease.apk", state = "starter")
        assertNull(
            AppUpdaterViewModel.selectReleaseApkAssetFromList(
                assets = listOf(unuploaded),
                flavor = "github",
            ),
        )
    }

    private fun asset(name: String, state: String = "uploaded"): GitHubAsset =
        GitHubAsset(
            id = 1L,
            name = name,
            browser_download_url = "https://github.com/anshdeepofficial1/VYBE/releases/download/v2.0.0/$name",
            content_type = "application/vnd.android.package-archive",
            size = 42_000_000L,
            state = state,
            download_count = 0L,
        )
}
