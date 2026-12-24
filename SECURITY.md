# Sicherheitsupdate Dezember 2026 – SQUALL Android Client

Dieses Dokument beschreibt die Umsetzung der Server-Sicherheitsupdates im nativen
Android-Client (Kotlin / Jetpack Compose), die geänderten Certificate Pins und die
Breaking Changes.

## Umgesetzte Änderungen

1. **Passkey-Login entfernt**
   - UI, ViewModel-Aufrufe, `PasskeyManager`, Worker-Allowlist
     (`worker-changes/passkey-origins.js`) sowie die Abhängigkeiten
     `androidx.credentials` / `credentials-play-services-auth` wurden entfernt.
   - Gespeicherte Passkey-/Credential-Schlüssel und -Dateien älterer Versionen werden beim
     Start und beim Logout über `WebViewSecurity.clearLegacyPasskeyData()` gelöscht.
   - Der Server liefert für die früheren Passkey-Endpunkte 410; der Client ruft sie nicht mehr auf.

2. **Auth-Härtung**
   - Login-Fehler werden über `ErrorMapper.loginMessage()` generisch gemeldet
     (`Nutzername, ID oder Passwort ist falsch.`), unabhängig von 401/403/404 oder
     Kontostatus.
   - Tokens laufen nach spätestens 24 Stunden ab (`SessionData.TOKEN_TTL_MS`), Server-
     Ablaufzeiten (`expires_in`, `expires_at`, `token_expires_at`) werden übernommen, aber
     auf 24 h begrenzt. Abgelaufene Sessions werden beim Entsperren verworfen.
   - Jede 401-/403-Antwort sowie `session_revoked` (HTTP-Body oder WebSocket-Event)
     löscht Session, Vault, lokale Daten, WebView-Speicher (`WebViewSecurity.clearStorage`),
     Benachrichtigungen und kehrt zum Login zurück. Es gibt keine Magic-ID- oder Debug-Bypässe.
   - `WebView.setWebContentsDebuggingEnabled` wird ausschließlich mit `BuildConfig.DEBUG`
     aufgerufen.

3. **Vault-Krypto**
   - `encrypted_private_key` wird mit Argon2id (`m=32768 KiB`, `t=3`, `p=1`, 32 Byte,
     zufälliges 16-Byte-Salz, AES-256-GCM) erzeugt. Die Argon2id/BLAKE2b-Implementierung ist
     pur in Kotlin umgesetzt (`data/crypto/Argon2.kt`) und gegen unabhängige
     Referenzvektoren (Python `argon2`) getestet.
   - Alte PBKDF2-Vaults (100.000 und 600.000 Iterationen, ohne/mit `kdf`) werden weiter
     entschlüsselt. Beim Login wird ein Legacy-Vault mit Argon2id neu verschlüsselt und per
     `PATCH /api/profiles/update` (`encrypted_private_key`) aktualisiert.
   - Private Schlüssel werden nur verschlüsselt im Vault (`session_vault.json`, DEK
     passcode-/biometrie-geschützt über Android Keystore) gehalten; in SharedPreferences
     oder Klartextdateien werden keine privaten Schlüssel gespeichert.

4. **E2EE v2 / SQF1 / Safety Number v2**
   - Nachrichten nutzen das v2-Envelope: ephemeres ECDH P-256, HKDF-SHA256,
     AES-256-GCM, AAD `squall-v2|<sender_key_id>|<ivB64>`, Felder `v:2`,
     `ephemeral_key` (Base64url, 65-Byte-Punkt), `sender_key_id`
     (`sha256Hex(publicKeyB64).take(16)`), `epoch:0`. v1 wird weiter entschlüsselt.
   - Padding erfolgt auf 512-Byte-Buckets (`padded_msg`), Dateien/Sprachnachrichten im
     SQF1-Format (`SQF1` + Big-Endian-Länge) auf 4-KiB-Buckets. Alte Dateien ohne
     SQF1-Header bleiben lesbar.
   - Safety Number: `SQUALL-SN-v2|<sortierter Key A>|<Key B>`, SHA-256 + 5199
     Folgerunden mit `uint32BE(i)` (5200 Runden gesamt), 12 Fünfergruppen.
   - Eigene v2-Nachrichten werden lokal zusätzlich als selbst lesbare v1-Kopie gespeichert
     (der Server speichert weiterhin v2). So bleiben eigene Nachrichten und Gruppen-Echos
     auch nach Neustart/Verlaufssync lesbar; eingehende v1-Nachrichten bleiben lesbar.

5. **Profilbilder**
   - `avatar_url` wird nie an den Server gesendet (`updateProfile` entfernt das Feld).
   - Upload als Raw-Body an `POST /api/avatar` (`image/*`, maximal 512 KB).
   - Anzeige ausschließlich für interne Pfade `/api/avatars/<id>` über authentifiziertes
     `GET /api/avatars/<id>` mit Bearer-Token (`SquallAvatar` nutzt den authentifizierten
     Download; externe URLs werden verworfen). Gespeicherte/empfangene `avatar_url`-Werte
     werden über `AvatarUrls.normalize()` bereinigt.

6. **Realtime und TURN**
   - WebSocket-Verbindung über `POST /api/ws-ticket` und `wss://…/ws?ticket=…`; weder
     Bearer-Token noch Header-Token werden für den WebSocket verwendet.
   - Reconnect-Backoff wie im Web-Client (`min(30000, 1000*2^min(attempt,6)) + 0…499 ms`,
     Reset bei Open) sowie Ping alle 25 s (`{"type":"ping"}`), Pong-Frames werden ignoriert.
   - ICE-Server kommen ausschließlich aus `GET /api/turn-credentials` (keine hartcodierten
     Google-STUN-Server). Bei `relayRecommended=true` wird
     `iceTransportsType = RELAY` gesetzt, sonst `ALL`.

7. **Support und Admin**
   - Ticket-Erstellung verschlüsselt `{subject, category, message}` optional als v2-Payload
     für den Support-Schlüssel (`11111111`) und sendet `encrypted_payload`; Fallback bleibt
     der bisherige Klartext-Pfad, falls kein Support-Schlüssel verfügbar ist.
   - Admin-UI und Update-API verwenden `ticket_ref` (`displayRef`), `ticket_status`
     (`effectiveStatus`) und zeigen verschlüsselte Inhalte als Platzhalter statt
     `user_number`. Die frühere „Chat öffnen“-Aktion mit `ticket_ref` als Peer wurde entfernt.
   - Avatare und Support-Daten werden nur authentifiziert geladen.

8. **Push/FCM datensparsam**
   - `FcmParser` liest nur `type`, `room_id`, `message_id`; Titel/Körper sind immer generisch
     (`SQUALL` / `Neue Nachricht` / `Eingehender Anruf`). Absendernamen, Nummern, Texte,
     Titel und Bodies aus Push-Daten oder Legacy-Notifications werden ignoriert.
   - Deep-Link-Extras enthalten nur `type`, `room_id`, `message_id`; `chat_number` und
     `sender_name` werden ignoriert und nicht mehr in Notification-Extras geschrieben.
     Auch Anruf-Notifications enthalten nur `type`, `room_id`, `message_id` (Caller-Nummern
     werden nicht in PendingIntent-/Activity-Extras übernommen).
   - `room_id`-Deep-Links werden vor der Navigation über die lokale Chatliste (mit
     `syncChats()`-Fallback) zur Peer-Nummer aufgelöst, damit der Chat korrekt geöffnet wird.
   - `worker-changes/push.js` wurde entsprechend angepasst.
   - Beim Start werden alte Benachrichtigungen gelöscht, alte PII-/Token-Keys aus den
     SharedPreferences entfernt und alte FCM-Tokens verworfen, damit sie neu registriert
     werden (`NotificationHelper.clearLegacyPii()`).

9. **Netzwerksicherheit**
   - `network_security_config.xml`: `cleartextTrafficPermitted="false"` global und für
     `squall.arien-dev.de`, SPKI-Pinning mit Leaf-Pin und Backup-Pin (Zwischen-CA),
     Manifest verweist über `android:networkSecurityConfig` darauf,
     `android:usesCleartextTraffic="false"`.
   - Keine `TrustManager`-/`HostnameVerifier`-Overrides im Code.

10. **WebView-Härtung**
    - `WebViewSecurity.harden()` setzt `allowFileAccess`, `allowContentAccess`,
      `allowFileAccessFromFileURLs`, `allowUniversalAccessFromFileURLs` auf `false`,
      `MIXED_CONTENT_NEVER_ALLOW`, Safe Browsing an, Geolocation aus, keine
      privilegierten JavaScript-Bridges; Debugging nur in Debug-Builds.
    - Es werden keine externen Skripte/CDNs injiziert; die CSP des Servers bleibt wirksam.

## Certificate Pins (geprüft am 2026-12-24 gegen die live ausgelieferte Kette)

`openssl s_client -servername squall.arien-dev.de -connect squall.arien-dev.de:443 -showcerts`
lieferte drei Zertifikate:

| Position | Zertifikat | SPKI SHA-256 Pin |
|---|---|---|
| Leaf | `CN=arien-dev.de`, Issuer Google Trust Services `WE1`, gültig 2026-12-17 bis 2027-02-15 | `Xh6aP6OBLA/DLmIN6dXiS4O+ALWvMKJ0hpspIeuC6is=` |
| Backup (Intermediate) | `CN=WE1`, Issuer GTS Root R4, gültig bis 2029-02-20 | `kIdp6NNEd8wsugYyyIYFsi1ylMCED3hZbSR8ZFsa/A4=` |
| Root (nicht gepinnt) | `CN=GTS Root R4`, Issuer GlobalSign Root CA | `mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=` |

Der `<pin-set>` enthält Leaf- und Intermediate-Pin mit `expiration="2029-02-20"`.
**Bei Rotation:** Leaf-Pin und Ablaufdatum aktualisieren; der Backup-Pin bleibt gültig,
solange die Zwischen-CA `WE1` eingesetzt wird. Nach Ablauf des Pin-Sets blockiert Android
die Verbindung, bis die Config aktualisiert wurde.

## Breaking Changes

- Passkey-Login ist nicht mehr verfügbar (Server-Endpunkte liefern 410); bestehende Nutzer
  melden sich mit Kennung/Nutzername und Passwort an.
- Bestehende PBKDF2-Vaults werden beim ersten erfolgreichen Login automatisch auf
  Argon2id migriert; der Server speichert danach nur noch das Argon2id-Format.
- Nachrichten werden im v2-Format gesendet (ältere Clients ohne v2-Unterstützung können
  neue Nachrichten nicht entschlüsseln). v1 bleibt für eingehende Nachrichten lesbar.
- Dateien/Sprachnachrichten werden im SQF1-Format mit 4-KiB-Padding gesendet; ältere
  Clients, die SQF1 nicht kennen, können neue Dateien nicht entschlüsseln.
- Safety Numbers ändern sich durch `SQUALL-SN-v2` und müssen neu verglichen werden.
- `avatar_url` wird nicht mehr über Profil-Updates gesetzt; Profilbilder müssen über
  `POST /api/avatar` hochgeladen werden.
- Push-Nachrichten enthalten keine Namen, Nummern oder Nachrichtentexte mehr; Vorschau-
  Texte in Benachrichtigungen sind immer generisch.
- Admin-Support-Update nutzt `ticket_ref` statt `user_number`.

## Verifikation

Ausgeführt in einer frischen Umgebung mit JDK 21 und Android SDK Platform 37:

- `./gradlew testDebugUnitTest` – 54 Unit-Tests, 0 Fehler (inkl. Argon2id-Referenzvektoren,
  v1/v2-Envelope, SQF1-Roundtrips, Safety Number v2, PII-freie FCM-Payloads,
  Avatar-Validierung, WS-Ticket/TURN-Credentials und Session-Revocation).
- `./gradlew lintDebug` – Lint erfolgreich (0 Fehler, nur bestehende Warnungen).
- `./gradlew assembleDebug assembleRelease` – Debug- und Release-APK gebaut; die
  `network_security_config.xml` mit aktivem Pinning ist in beiden APKs enthalten.
- `node --test worker-changes/worker-changes.test.mjs` – Worker-Tests grün.
- Pins gegen die live ausgelieferte Zertifikatskette geprüft (siehe Tabelle).

Hinweis: Es wurden keine echten Geräte-/Emulator-UI-Tests durchgeführt; die APK-Builds
wurden ohne Release-Signing-Keystore (sofern keine `KEYSTORE_*`-Variablen gesetzt sind)
erstellt.
