package com.anadcurukovic.berylux.core.google

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Google's dark button, drawn to its branding rules: its own colours, font, G and spacing, none of
 * them the app's. The G keeps its size at any text size. It sits on the same dark as the button.
 */
@Composable
fun GoogleButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else WAITING_ALPHA)
            .semantics { role = Role.Button },
        enabled = enabled,
        shape = RoundedCornerShape(4.dp),
        color = Fill,
        contentColor = Label,
        border = BorderStroke(1.dp, Edge),
    ) {
        Row(
            modifier = Modifier.defaultMinSize(minHeight = 40.dp).padding(PaddingValues(12.dp, 10.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Image(painterResource(R.drawable.google_g), contentDescription = null, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.google_continue), style = LabelStyle)
        }
    }
}

private val Fill = Color(0xFF131314)
private val Edge = Color(0xFF8E918F)
private val Label = Color(0xFFE3E3E3)
private const val WAITING_ALPHA = 0.6f

// Cut down to its Medium weight and the plain letters (see NOTICE). Only this button uses it.
private val GoogleSans = FontFamily(Font(R.font.google_sans_medium_latin, FontWeight.Medium))
private val LabelStyle =
    TextStyle(fontFamily = GoogleSans, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp)

@Preview
@Composable
private fun GoogleButtonPreview() {
    GoogleButton(onClick = {})
}
