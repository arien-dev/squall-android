package com.aegischat.app.data.passkey

import android.content.Context
import android.net.Uri
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException

class PasskeyException(message: String) : Exception(message)

object PasskeyManager {
    private fun originFor(baseUrl: String): String {
        val uri = runCatching { Uri.parse(baseUrl.trim()) }.getOrNull()
        val scheme = uri?.scheme?.takeIf { it == "http" || it == "https" } ?: "https"
        val host = uri?.host?.takeIf { it.isNotBlank() } ?: "squall.arien-dev.de"
        val port = uri?.port ?: -1
        return if (port > 0) "$scheme://$host:$port" else "$scheme://$host"
    }

    /** Returns the WebAuthn authentication response JSON produced by Credential Manager. */
    suspend fun getAssertion(context: Context, requestJson: String, baseUrl: String): String {
        val manager = CredentialManager.create(context)
        val option = GetPublicKeyCredentialOption(requestJson)
        val request = GetCredentialRequest(listOf(option), originFor(baseUrl))
        try {
            val response = manager.getCredential(context, request)
            val credential = response.credential
            if (credential is PublicKeyCredential) {
                return credential.authenticationResponseJson
            }
            throw PasskeyException("Unerwarteter Passkey-Typ.")
        } catch (e: PasskeyException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            throw PasskeyException("Passkey-Anmeldung wurde abgebrochen.")
        } catch (e: NoCredentialException) {
            throw PasskeyException("Kein Passkey für dieses Konto gefunden. Lege zuerst in den Einstellungen einen an.")
        } catch (e: Exception) {
            throw PasskeyException(
                "Passkey konnte nicht verwendet werden. Ist der Passkey-Login auf dem Server eingerichtet " +
                    "und die Domain mit der App verknüpft?",
            )
        }
    }

    /** Returns the WebAuthn registration response JSON produced by Credential Manager. */
    suspend fun createCredential(context: Context, requestJson: String, baseUrl: String): String {
        val manager = CredentialManager.create(context)
        val request = CreatePublicKeyCredentialRequest(requestJson)
        try {
            val response = manager.createCredential(context, request)
            if (response is CreatePublicKeyCredentialResponse) {
                return response.registrationResponseJson
            }
            throw PasskeyException("Unerwartete Passkey-Antwort.")
        } catch (e: PasskeyException) {
            throw e
        } catch (e: CreateCredentialCancellationException) {
            throw PasskeyException("Passkey-Erstellung wurde abgebrochen.")
        } catch (e: Exception) {
            throw PasskeyException(
                "Passkey konnte nicht erstellt werden. Ist die Passkey-Registrierung auf dem Server eingerichtet " +
                    "und die Domain mit der App verknüpft?",
            )
        }
    }
}
