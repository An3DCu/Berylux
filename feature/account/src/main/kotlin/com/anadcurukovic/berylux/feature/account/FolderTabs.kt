package com.anadcurukovic.berylux.feature.account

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
 * Two file-folder tabs at the left of the sheet. The open one is cut from the sheet's own paper
 * and joins it. The other sits behind it in the shaded paper.
 */
@Composable
internal fun FolderTabs(
    selected: CredentialsTab,
    labels: Map<CredentialsTab, String>,
    onSelect: (CredentialsTab) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = Berylux.colors
    Row(
        modifier = modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        CredentialsTab.entries.forEach { tab ->
            val open = tab == selected
            Box(
                modifier = Modifier
                    .heightIn(min = TAB_HEIGHT)
                    .clip(FolderTabShape)
                    .background(if (open) colors.paper else colors.paperShade)
                    .selectable(selected = open, enabled = enabled, role = Role.Tab) { onSelect(tab) }
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = labels.getValue(tab),
                    style = BeryluxType.Button,
                    color = if (open) colors.ink else colors.inkFaded,
                )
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
