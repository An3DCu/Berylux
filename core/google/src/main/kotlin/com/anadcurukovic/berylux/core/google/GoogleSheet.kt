package com.anadcurukovic.berylux.core.google

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_SIWG_CREDENTIAL
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import java.security.SecureRandom
import java.util.Base64

/**
 * Shows Google's account sheet while [asking] isn't null, once for each value, and hands what it
 * came to to [onAnswer]. The sheet needs the screen's activity. A turned phone makes a new one,
 * and the sheet that's open stays the one that's answered. [clientId] is the app's Web client ID:
 * the API takes only tokens made for it.
 */
@Composable
fun GoogleSheet(asking: Any?, clientId: String?, onAnswer: (GoogleAnswer) -> Unit) {
    val activity = LocalActivity.current
    val currentOnAnswer by rememberUpdatedState(onAnswer)
    val open = viewModel<OpenSheet>()
    if (asking != null) {
        LaunchedEffect(asking) {
            val answer = open.answer {
                if (activity == null || clientId == null) GoogleAnswer.Failed else ask(activity, clientId)
            }
            currentOnAnswer(answer)
        }
    }
}

/**
 * The sheet that's open, kept while the screen is made again. Asking a second time would leave the
 * player tapping a sheet nobody listens to. It holds the old activity only until the sheet closes.
 */
internal class OpenSheet : ViewModel() {
    private var sheet: Deferred<GoogleAnswer>? = null

    /** The open sheet's answer, or a new sheet's by [ask] when none is open. */
    suspend fun answer(ask: suspend () -> GoogleAnswer): GoogleAnswer {
        val open = sheet ?: viewModelScope.async { ask() }.also { sheet = it }
        return open.await().also { sheet = null }
    }
}

/**
 * The button's own request, never the one that can sign in without a tap: a delete rests on this
 * answer too. The nonce makes Google write a new token each time. Nothing checks it.
 */
private suspend fun ask(activity: Context, clientId: String): GoogleAnswer {
    val nonce = ByteArray(NONCE_BYTES).also(SecureRandom()::nextBytes)
    val option = GetSignInWithGoogleOption.Builder(clientId)
        .setNonce(Base64.getUrlEncoder().withoutPadding().encodeToString(nonce))
        .build()
    return try {
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential
        val google = (credential as? CustomCredential)?.takeIf { it.type in TYPES }
            ?.let { GoogleIdTokenCredential.createFrom(it.data) }
        val email = google?.email
        if (email == null) GoogleAnswer.Failed else GoogleAnswer.Picked(google.idToken, email)
    } catch (_: GetCredentialCancellationException) {
        GoogleAnswer.Closed
    } catch (_: GetCredentialException) {
        GoogleAnswer.Failed
    } catch (_: GoogleIdTokenParsingException) {
        GoogleAnswer.Failed
    }
}

private const val NONCE_BYTES = 16

// Google answers its button with either.
private val TYPES = setOf(TYPE_GOOGLE_ID_TOKEN_CREDENTIAL, TYPE_GOOGLE_ID_TOKEN_SIWG_CREDENTIAL)
