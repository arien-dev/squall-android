package com.aegischat.app.data.api

import java.io.IOException

open class ApiException(
    override val message: String,
    val statusCode: Int = 0,
    val serverError: String? = null,
) : Exception(message)

class UnauthorizedException(message: String = "Sitzung abgelaufen. Bitte erneut anmelden.", statusCode: Int = 401) : ApiException(message, statusCode)

class SessionRevokedException(message: String = "Sitzung wurde vom Server widerrufen. Bitte erneut anmelden.") : ApiException(message, 401, "session_revoked")

object ErrorMapper {
    const val GENERIC_LOGIN_ERROR = "Nutzername, ID oder Passwort ist falsch."

    /** Never reveals whether identifier, password or account state caused a login failure. */
    fun loginMessage(e: Throwable): String = when (e) {
        is ApiException -> if (e.statusCode in 400..403 || e.serverError != null) GENERIC_LOGIN_ERROR else networkMessage(e)
        is IOException -> networkMessage(e)
        else -> GENERIC_LOGIN_ERROR
    }

    fun httpMessage(status: Int, serverError: String?): String {
        if (!serverError.isNullOrBlank()) return germanize(serverError)
        return when (status) {
            400 -> "Ungültige Eingabe."
            401 -> "Sitzung abgelaufen. Bitte erneut anmelden."
            403 -> "Keine Berechtigung für diese Aktion."
            404 -> "Nicht gefunden."
            409 -> "Dieser Eintrag existiert bereits."
            413 -> "Die Datei ist zu groß (maximal 25 MB)."
            429 -> "Zu viele Anfragen. Bitte versuche es später erneut."
            in 500..599 -> "Der Server ist gerade nicht erreichbar. Bitte versuche es später erneut."
            else -> "Fehler beim Server ($status)."
        }
    }

    private fun germanize(message: String): String {
        // The worker returns German messages already; map common English fallbacks.
        val lower = message.lowercase()
        return when {
            lower.contains("invalid credentials") || lower.contains("invalid password") -> "Nutzername, ID oder Passwort ist falsch."
            lower.contains("user not found") -> GENERIC_LOGIN_ERROR
            lower.contains("username taken") || lower.contains("already exists") -> "Dieser Nutzername ist bereits vergeben."
            lower.contains("invite") -> message
            lower.contains("unauthorized") || lower.contains("session") -> "Sitzung abgelaufen. Bitte erneut anmelden."
            else -> message
        }
    }

    fun networkMessage(e: Throwable): String = when (e) {
        is ApiException -> e.message
        is IOException -> "Keine Verbindung zum Server. Bitte prüfe deine Internetverbindung."
        is kotlinx.serialization.SerializationException -> "Unerwartete Antwort vom Server."
        else -> "Ein unerwarteter Fehler ist aufgetreten."
    }

    fun toApiException(e: Throwable): ApiException = when (e) {
        is ApiException -> e
        else -> ApiException(networkMessage(e))
    }
}
