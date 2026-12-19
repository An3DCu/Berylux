package com.anadcurukovic.berylux.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.anadcurukovic.berylux.core.designsystem.Berylux
import com.anadcurukovic.berylux.core.designsystem.BeryluxType

/**
 * File-folder tabs at the left of a sheet. The open one is cut from the sheet and joins it. The
 * others sit behind it, a shade back. On paper they're paper; on the desk, the desk's raised tone.
 */
@Composable
fun <T> FolderTabs(
    tabs: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onDesk: Boolean = false,
) {
    val colors = Berylux.colors
    val sheet = if (onDesk) colors.raised else colors.paper
    val behind = if (onDesk) colors.line else colors.paperShade
    val text = if (onDesk) colors.onBackground else colors.ink
    val faded = if (onDesk) colors.onBackgroundFaded else colors.inkFaded
    Row(
        modifier = modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        tabs.forEach { (tab, label) ->
            val open = tab == selected
            Box(
                modifier = Modifier
                    .heightIn(min = TAB_HEIGHT)
                    .clip(FolderTabShape)
                    .background(if (open) sheet else behind)
                    .selectable(selected = open, enabled = enabled, role = Role.Tab) { onSelect(tab) }
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = label, style = BeryluxType.Button, color = if (open) text else faded)
            }
        }
    }
}

private val TAB_HEIGHT = 48.dp

/** A folder tab: the top narrower than the bottom, its sides slanting in by [SLANT]. */
private object FolderTabShape : Shape {
    private val SLANT = 8.dp

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val slant = with(density) { SLANT.toPx() }
        return Outline.Generic(
            Path().apply {
                moveTo(0f, size.height)
                lineTo(slant, 0f)
                lineTo(size.width - slant, 0f)
                lineTo(size.width, size.height)
                close()
            },
        )
    }
}
