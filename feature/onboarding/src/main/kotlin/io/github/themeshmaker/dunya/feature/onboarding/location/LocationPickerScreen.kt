/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya.feature.onboarding.location

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.themeshmaker.dunya.core.designsystem.component.DeenScaffold
import io.github.themeshmaker.dunya.feature.onboarding.R

@Composable
internal fun LocationPickerScreen(onDone: () -> Unit) {
    DeenScaffold(
        title = stringResource(R.string.feature_onboarding_location_picker_title),
        onBack = onDone,
        backLabel = stringResource(R.string.feature_onboarding_back)
    ) { padding ->
        LocationContent(onSaved = onDone, modifier = Modifier.fillMaxSize().padding(padding))
    }
}
