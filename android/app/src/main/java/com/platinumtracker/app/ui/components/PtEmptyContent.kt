package com.platinumtracker.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.platinumtracker.app.ui.theme.PlatinumSpacing

@Composable
fun PtEmptyContent(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.sm)) {
        PtSectionHeader(title)
        Text(message)
        action?.invoke()
    }
}
