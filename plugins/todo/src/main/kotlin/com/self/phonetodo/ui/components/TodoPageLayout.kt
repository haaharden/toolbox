package com.self.phonetodo.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Shared geometry measured from the bottom of the main tab title. */
internal object TodoPageLayout {
    val top = 4.dp
    val toolbarHeight = 48.dp
    val gap = 8.dp
    val firstCardTop = top + toolbarHeight + gap

    fun padding(bottom: Dp, top: Dp = firstCardTop) =
        PaddingValues(start = 18.dp, top = top, end = 18.dp, bottom = bottom)
}
