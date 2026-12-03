package com.anadcurukovic.berylux.core.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.anadcurukovic.berylux.core.designsystem.BeryluxType

/**
 * A screen's heading. A screen opened over a tab passes [onBack]. An arrow beside the heading then
 * leads back, like Android's Back. The arrow takes the heading's color: chalk on the desk, ink on
 * case paper.
 */
@Composable
fun ScreenHeading(text: String, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.ic_back_arrow),
                    contentDescription = stringResource(R.string.core_ui_back),
                    tint = LocalContentColor.current,
                )
            }
        }
        Text(text = text, style = BeryluxType.Heading, modifier = Modifier.semantics { heading() })
    }
}
