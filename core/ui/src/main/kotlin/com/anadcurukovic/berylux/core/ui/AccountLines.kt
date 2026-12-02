package com.anadcurukovic.berylux.core.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

/*
 * The pieces both account screens share: sign in and register, and the delete dialog in Settings.
 */

/** "Too many tries. The desk reopens in 15 minutes.", said once from the API's wait. */
@Composable
fun tooManyTriesLine(waitSeconds: Long): String {
    val wait = Wait.of(waitSeconds)
    val hours = pluralStringResource(R.plurals.core_ui_wait_hours, wait.hours.toInt(), wait.hours)
    val minutes = pluralStringResource(R.plurals.core_ui_wait_minutes, wait.minutes.toInt(), wait.minutes)
    val text = when {
        wait.aMinute -> stringResource(R.string.core_ui_wait_a_minute)
        wait.hours == 0L -> minutes
        wait.minutes == 0L -> hours
        else -> stringResource(R.string.core_ui_wait_hours_minutes, hours, minutes)
    }
    return stringResource(R.string.core_ui_too_many, text)
}

@Composable
fun noConnectionLine(): String = stringResource(R.string.core_ui_no_connection)

@Composable
fun serverTroubleLine(): String = stringResource(R.string.core_ui_server_trouble)

/** The eye at the end of a password field. It shows what's typed, or hides it again. */
@Composable
fun PasswordEye(shown: Boolean, onToggle: () -> Unit, tint: Color) {
    IconButton(onClick = onToggle) {
        Icon(
            painter = painterResource(if (shown) R.drawable.ic_eye_off else R.drawable.ic_eye),
            contentDescription = stringResource(
                if (shown) R.string.core_ui_hide_password else R.string.core_ui_show_password,
            ),
            tint = tint,
        )
    }
}
