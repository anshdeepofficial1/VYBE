/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.debug

import kotlin.jvm.JvmStatic

/**
 * LeakCanary disabled.
 */
object LeakCanaryDebugConfig {
    @JvmStatic
    fun applyKnownReferenceMatchers() {
        // No-op
    }
}
