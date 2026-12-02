package com.anadcurukovic.berylux.feature.account

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LocalNetworkTest {
    @Test
    fun `Android 17 asks a debug build that doesn't hold the permission yet`() {
        assertThat(LocalNetwork.mustAsk(37, declared = { true }, granted = { false })).isTrue()
        assertThat(LocalNetwork.mustAsk(38, declared = { true }, granted = { false })).isTrue()
    }

    @Test
    fun `a granted permission is never asked again`() {
        assertThat(LocalNetwork.mustAsk(37, declared = { true }, granted = { true })).isFalse()
    }

    @Test
    fun `a release build, which doesn't declare it, is never asked`() {
        assertThat(LocalNetwork.mustAsk(37, declared = { false }, granted = { false })).isFalse()
    }

    @Test
    fun `before Android 17 nothing is asked or even looked up`() {
        var looked = false
        val ask = LocalNetwork.mustAsk(
            sdk = 36,
            declared = {
                looked = true
                true
            },
            granted = {
                looked = true
                false
            },
        )
        assertThat(ask).isFalse()
        assertThat(looked).isFalse()
    }
}
