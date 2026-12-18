package com.aegischat.app

import com.aegischat.app.data.session.VaultCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultCryptoTest {
    private val payload = """{"accessToken":"token-123","user":{"main_number":"12345678"}}"""

    @Test
    fun passcodeValidation() {
        assertTrue(VaultCrypto.isValidPasscode("123456"))
        assertFalse(VaultCrypto.isValidPasscode("12345"))
        assertFalse(VaultCrypto.isValidPasscode("12a456"))
        assertFalse(VaultCrypto.isValidPasscode("1234567"))
    }

    @Test
    fun createAndUnwrapWithPasscode() {
        val created = VaultCrypto.create(payload, "654321")
        assertEquals(32, created.dek.size)
        val unwrapped = VaultCrypto.unwrapWithPasscode(created.record, "654321")
        assertNotNull(unwrapped)
        assertArrayEquals(created.dek, unwrapped)
        assertEquals(payload, VaultCrypto.decryptPayload(created.record, unwrapped!!))
    }

    @Test
    fun wrongPasscodeReturnsNull() {
        val created = VaultCrypto.create(payload, "654321")
        assertNull(VaultCrypto.unwrapWithPasscode(created.record, "111111"))
    }

    @Test
    fun rewrapPasscodeKeepsDekAndPayload() {
        val created = VaultCrypto.create(payload, "654321")
        val rewrapped = VaultCrypto.rewrapPasscode(created.record, created.dek, "999999")
        assertNull(VaultCrypto.unwrapWithPasscode(rewrapped, "654321"))
        val unwrapped = VaultCrypto.unwrapWithPasscode(rewrapped, "999999")
        assertArrayEquals(created.dek, unwrapped)
        assertEquals(payload, VaultCrypto.decryptPayload(rewrapped, unwrapped!!))
    }

    @Test
    fun updatePayloadKeepsPasscodeWrap() {
        val created = VaultCrypto.create(payload, "654321")
        val updated = VaultCrypto.withPayload(created.record, created.dek, """{"accessToken":"new"}""")
        val unwrapped = VaultCrypto.unwrapWithPasscode(updated, "654321")
        assertNotNull(unwrapped)
        assertEquals("""{"accessToken":"new"}""", VaultCrypto.decryptPayload(updated, unwrapped!!))
    }

    @Test
    fun biometricWrapFlags() {
        val created = VaultCrypto.create(payload, "654321")
        assertFalse(VaultCrypto.hasBiometricWrap(created.record))
        val withBio = VaultCrypto.withBiometricWrap(created.record, "iv", "ct")
        assertTrue(VaultCrypto.hasBiometricWrap(withBio))
        assertFalse(VaultCrypto.hasBiometricWrap(VaultCrypto.withoutBiometricWrap(withBio)))
    }
}
