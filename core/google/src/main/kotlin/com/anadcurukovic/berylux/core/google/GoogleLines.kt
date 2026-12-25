package com.anadcurukovic.berylux.core.google

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/** Google couldn't answer, isn't on this phone, or the API turned its token away. */
@Composable
fun googleFailedLine(): String = stringResource(R.string.google_failed)

/** The account picked to confirm isn't the one signed in. */
@Composable
fun googleOtherLine(): String = stringResource(R.string.google_other)
