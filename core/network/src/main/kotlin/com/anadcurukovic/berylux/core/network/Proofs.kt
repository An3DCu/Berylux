package com.anadcurukovic.berylux.core.network

import com.anadcurukovic.berylux.core.model.AccountProof
import com.anadcurukovic.berylux.core.model.AccountResult

internal val AccountProof.password: String? get() = (this as? AccountProof.Password)?.text

internal val AccountProof.googleIdToken: String? get() = (this as? AccountProof.GoogleToken)?.idToken

/** A 401 on a signed-in call: [proof] was wrong, unless the refresh just signed the phone out. */
internal suspend fun TokenStore.refused(proof: AccountProof): AccountResult = when {
    current() == null -> AccountResult.SignedOut
    proof is AccountProof.GoogleToken -> AccountResult.GoogleRefused
    else -> AccountResult.WrongCredentials
}
