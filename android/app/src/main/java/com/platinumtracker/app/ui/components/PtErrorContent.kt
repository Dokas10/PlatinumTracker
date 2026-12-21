package com.platinumtracker.app.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun PtErrorContent(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    PtEmptyContent(title, message, modifier) {
        if (onRetry != null) PtOutlinedButton(onRetry) { Text("Retry") }
    }
}
