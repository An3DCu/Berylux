package com.anadcurukovic.berylux.core.domain

import com.anadcurukovic.berylux.core.model.FieldProblem
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.ZoneId
import java.time.ZoneOffset

class AccountRulesTest {
    @Test
    fun `an email needs one @ and a dot after it, with no spaces`() {
        assertThat(AccountRules.emailProblem("player@example.com")).isNull()
        assertThat(AccountRules.emailProblem("  Player@Example.com  ")).isNull()
        assertThat(AccountRules.emailProblem("")).isEqualTo(FieldProblem.MISSING)
        assertThat(AccountRules.emailProblem("   ")).isEqualTo(FieldProblem.MISSING)
        assertThat(AccountRules.emailProblem("player@example")).isEqualTo(FieldProblem.INVALID)
        assertThat(AccountRules.emailProblem("player.example.com")).isEqualTo(FieldProblem.INVALID)
        assertThat(AccountRules.emailProblem("pl@yer@example.com")).isEqualTo(FieldProblem.INVALID)
        assertThat(AccountRules.emailProblem("pla yer@example.com")).isEqualTo(FieldProblem.INVALID)
    }

    @Test
    fun `an email can be 254 characters, not 255`() {
        // "@example.com" is 12 characters: 242 + 12 = 254.
        assertThat(AccountRules.emailProblem("a".repeat(242) + "@example.com")).isNull()
        assertThat(AccountRules.emailProblem("a".repeat(243) + "@example.com")).isEqualTo(FieldProblem.TOO_LONG)
    }

    @Test
    fun `an email is sent trimmed and in lower case`() {
        assertThat(AccountRules.cleanEmail("  Player@Example.COM ")).isEqualTo("player@example.com")
    }

    @Test
    fun `a password takes 10 to 128 characters`() {
        assertThat(AccountRules.passwordProblem("")).isEqualTo(FieldProblem.MISSING)
        assertThat(AccountRules.passwordProblem("x".repeat(9))).isEqualTo(FieldProblem.TOO_SHORT)
        assertThat(AccountRules.passwordProblem("x".repeat(10))).isNull()
        assertThat(AccountRules.passwordProblem("x".repeat(128))).isNull()
        assertThat(AccountRules.passwordProblem("x".repeat(129))).isEqualTo(FieldProblem.TOO_LONG)
    }

    @Test
    fun `a password is counted in characters, not halves of an emoji, and never trimmed`() {
        // Nine emoji are 18 UTF-16 units but 9 characters: one short.
        assertThat(AccountRules.passwordProblem("😀".repeat(9))).isEqualTo(FieldProblem.TOO_SHORT)
        assertThat(AccountRules.passwordProblem("😀".repeat(10))).isNull()
        // Nine spaces and a letter are ten characters.
        assertThat(AccountRules.passwordProblem("         a")).isNull()
    }

    @Test
    fun `a named zone goes as it is`() {
        assertThat(AccountRules.zoneIdFor(ZoneId.of("Europe/Sarajevo"))).isEqualTo("Europe/Sarajevo")
        assertThat(AccountRules.zoneIdFor(ZoneId.of("GMT"))).isEqualTo("GMT")
    }

    @Test
    fun `a bare whole-hour offset goes as its Etc zone, with the sign turned round`() {
        assertThat(AccountRules.zoneIdFor(ZoneId.of("GMT+02:00"))).isEqualTo("Etc/GMT-2")
        assertThat(AccountRules.zoneIdFor(ZoneId.of("UTC-05:00"))).isEqualTo("Etc/GMT+5")
        assertThat(AccountRules.zoneIdFor(ZoneOffset.ofHours(14))).isEqualTo("Etc/GMT-14")
        assertThat(AccountRules.zoneIdFor(ZoneOffset.UTC)).isEqualTo("Etc/UTC")
    }

    @Test
    fun `an offset with no Etc zone goes as it is`() {
        assertThat(AccountRules.zoneIdFor(ZoneOffset.ofHoursMinutes(5, 30))).isEqualTo("+05:30")
    }
}
