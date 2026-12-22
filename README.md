[![Build APK](https://github.com/arien-dev/squall-android/actions/workflows/release-apk.yml/badge.svg)](https://github.com/arien-dev/squall-android/actions/workflows/release-apk.yml)


# SQUALL – Native Android-App (Kotlin / Jetpack Compose)

Dieses Repository enthält die native Android-App **SQUALL** (AegisChat) mit dem Paket
`com.aegischat.app`. Sie ersetzt den früheren Capacitor-WebView-Wrapper vollständig und
kommuniziert mit dem bestehenden Cloudflare-Worker unter `https://squall.arien-dev.de`
(D1 `aegis-db`, Durable Object `RealtimeHub`, R2 `aegis-chat-attachments`).

> **Hinweis zum Repository-Stand:** Bei Beginn der Arbeit enthielt das Repository nur ein
> leeres Android-Template (`com.arien.squall`). Die im Auftrag genannten Dateien
> `src/worker.js`, `src/lib.js`, `src/messages.js`, `src/realtime-hub.js`, `src/push.js`,
> `app.js`, `index.html`, `style.css`, `migrations/`, `README.md`, `package.json`,
> `capacitor.config.json` sowie ein alter Ordner `android/` waren **nicht vorhanden**.
> Die App wurde daher anhand der im Auftrag dokumentierten API- und Krypto-Verträge
> implementiert. Es gibt keinen WebView- oder Capacitor-Code im Repository; es gab
> auch nichts zu entfernen.

## Funktionen

- **Authentifizierung**: Login (Nutzername oder 8-stellige ID), Registrierung mit
  optionalem Einladungscode (`GET /api/settings/public`), Banner/Wartungsmodus,
  deutsche Fehlermeldungen aus `{ "error": "..." }`, zentrale 401-Behandlung.
- **Passkey-Login (WebAuthn)**: Android Credential Manager (`androidx.credentials`),
  Login-Button „Mit Passkey anmelden“ sowie „Passkey hinzufügen“ in den Einstellungen.
  Da der private Chat-Schlüssel serverseitig passwortbasiert verschlüsselt ist, wird das
  Kontopasswort weiterhin zum Entschlüsseln des Chat-Schlüssels benötigt (siehe Grenzen).
- **E2EE byte-kompatibel zur Web-App**:
  - ECDH P-256, öffentlicher Schlüssel als `Base64(JSON.stringify(publicJwk))`
    (Standard-Base64 mit Padding), JWK `{kty,crv,x,y[,d]}` mit Base64url ohne Padding.
  - `encrypted_private_key`: PBKDF2-HMAC-SHA256 (100.000 Iterationen, 16-Byte-Salt,
    UTF-8-Passwort), AES-256-GCM (12-Byte-IV, keine AAD), Klartext = privater JWK.
  - Gemeinsamer Chat-Schlüssel = rohes 32-Byte-ECDH-Secret direkt als AES-256-GCM-Key.
  - Nachricht: `{"ivB64","ciphertextB64"}`, AES-256-GCM inkl. 16-Byte-Tag.
  - Optionales Padding (`padded_msg`, 2048/1024-Byte-Schritte) beim Entschlüsseln
    erkannt, standardmäßig deaktiviert.
  - Dateien: `IV || Ciphertext`, Upload als `application/octet-stream`.
  - Cross-Language-Tests gegen Node-WebCrypto (`tools/generate-crypto-vectors.mjs`,
    `tools/verify-kotlin-vectors.mjs`, `app/src/test/resources/crypto-vectors.json`).
- **Pflicht-Sperre & Session-Vault**:
  - 6-stelliger App-Passcode nach Login/Registrierung zwingend, Keypad, kein Überspringen.
  - Vault (`session_vault.json`): 256-Bit-DEK, AES-256-GCM; DEK zweifach gewrappt:
    (1) nicht exportierbarer Android-Keystore-Key mit `setUserAuthenticationRequired(true)`,
    `setInvalidatedByBiometricEnrollment(true)`, `BIOMETRIC_STRONG` per `CryptoObject`;
    (2) PBKDF2-HMAC-SHA256 mit 210.000 Iterationen + zufälligem Salt.
  - Passcode-Verifier separat gehasht, Vergleich in konstanter Zeit.
  - Biometrie über `BiometricPrompt` mit Negativ-Button „Passcode verwenden“;
    bei neuer Fingerabdruck-Registrierung bleibt der Passcode-Fallback erhalten.
  - Sperre bei Kaltstart und `ProcessLifecycleOwner` ON_STOP; Unterdrückung nur während
    Biometrie-Prompt, Berechtigungsdialog und Dateiauswahl. `FLAG_SECURE`, `allowBackup=false`,
    Backup-/Extraktionsregeln schließen alle App-Daten aus.
  - Fehlversuche persistent; ab 5 Fehlversuchen 30 s Sperre, danach Verdopplung.
    Kein Daten-Wipe.
- **Chats & Nachrichten**:
  - `GET /api/chats`, `GET /api/conversations/:peer/messages` mit Cursor-Pagination,
    WebSocket-Echtzeit, Reconnect (1–30 s Backoff), Heartbeat alle 25 s,
    Fallback-Polling (Chats alle 15 s, Pending nach Resume/Login/Tap).
  - Room-Cache (Ciphertext), Entschlüsselung beim Anzeigen, Deduplizierung über Message-ID,
    Uhrzeit, Ticks ✓/✓✓/blau, Datumstrenner, „Ältere Nachrichten laden“.
  - Senden/Empfangen von Text, verschlüsselten Dateien/Bildern (Fortschritt),
    Sprachnachrichten (MediaRecorder/MediaPlayer), Standort, View-Once,
    Löschen eigener Nachrichten, Retention pro Chat (`forever`/`view_once`/`duration`).
  - Lesebestätigungen nur bei aktivem `read_receipts_enabled`.
- **Kontakte, Burner, QR, Gruppen**:
  - Kontakte per Nummer/Nutzername auflösen, speichern, umbenennen, löschen;
    Kontakte ohne Chat werden angezeigt.
  - Eigene 8-stellige ID, QR-Anzeige (ZXing) und QR-Scan.
  - Burner-IDs anlegen/löschen; Absender-ID beim Senden wählen.
  - Lokale Gruppen (clientseitig) mit `group_chat`-Payload pro Mitglied verschlüsselt.
- **1:1-Anrufe (Audio/Video)**:
  - WebRTC (`io.getstream:stream-webrtc-android`) mit Google-STUN-Servern.
  - Signalisierung als verschlüsselte `call-signal`-Nachrichten
    (`call-offer`, `call-answer`, `call-ice-candidate`, `call-end`), `message_type:"call-offer"`
    nur beim Offer; Klingel-Timeout 45 s, busy, ICE-Puffer.
  - Eingehende Offers über WebSocket und `GET /api/messages/pending`.
  - `CallForegroundService` (Typ `microphone|camera`), Benachrichtigung „Anruf läuft“.
  - Stummschalten, Lautsprecher, Kamera wechseln, Audio-Fokus, Näherungssensor.
- **Gruppenanrufe (Audio/Video)**: WebRTC-Mesh zwischen den Gruppenmitgliedern, gestartet
  über die Anrufsymbole im Gruppen-Chat. Die Signalisierung nutzt dieselben verschlüsselten
  `call-signal`-Nachrichten mit zusätzlichen Feldern (`groupCall`, `groupId`, `groupName`,
  `participants`); pro Peer entsteht eine eigene PeerConnection, eingehende Offers werden
  automatisch beantwortet, Klingel-Timeout 45 s, Busy-Handling, Stummschalten,
  Lautsprecher, Kamera, Gruppen-Overlay mit Video-Kacheln.
- **Support-Tickets**: Eigener Support-Bereich in den Einstellungen mit Ticketliste,
  neuem Ticket (Betreff, Kategorie, Nachricht), Ticketverlauf und Antworten.
  Nicht eingerichtete Server-Endpunkte werden klar als „Support ist auf dem Server noch
  nicht eingerichtet“ angezeigt.
- **Push (FCM)**:
  - Kanäle `aegis_messages` und `aegis_calls` (hohe Priorität, Klingelton/Vibration).
  - Firebase wird nur initialisiert, wenn `app/google-services.json` existiert und das
    Google-Services-Plugin angewendet wurde (`BuildConfig.HAS_FIREBASE`).
    Ohne Datei baut die App weiter; Einstellungen zeigen „Push noch nicht eingerichtet“.
  - Token-Registrierung nach Login/Unlock, `onNewToken`, Löschen bei Abmelden/Opt-out.
  - Notification-Tap öffnet `MainActivity` mit Extras; erst Unlock, dann Chat/Call.
- **Profil & Einstellungen**: Anzeigename, Bio, Avatar-URL, Share-Profil,
  Lesebestätigungen, Padding, Theme (System/Hell/Dunkel), Push-Opt-out, Passcode ändern,
  Biometrie an/aus, Abmelden, Konto deaktivieren/löschen (mit Bestätigung).

## Architektur

```
app/src/main/java/com/aegischat/app/
├── MainActivity.kt, AppViewModel.kt, SquallApp.kt   # Activity, App-State, DI-Container
├── data/
│   ├── api/        ApiClient (OkHttp + kotlinx.serialization, Fehlermapping, 401)
│   ├── ws/         RealtimeClient (WebSocket, Reconnect, Heartbeat)
│   ├── crypto/     CryptoEngine (E2EE, JWK, PBKDF2, AES-GCM, Dateien, Padding)
│   ├── passkey/    PasskeyManager (Credential Manager / WebAuthn)
│   ├── local/      Room (Entities, DAOs, AppDatabase), SettingsStore, CacheStore
│   └── session/    SessionVault, VaultCrypto, BiometricKeyStore, ChatRepository
├── domain/         Modelle, Payloads, Retention, LockStateMachine, LockoutPolicy
├── notifications/  NotificationHelper, SquallMessagingService (FCM)
├── service/        CallForegroundService
└── ui/
    ├── theme/      Farbtokens, Theme, Komponenten
    ├── auth/       AuthViewModel, AuthScreen (Login/Registrieren/Invite)
    ├── lock/       LockViewModel, LockScreen, PasscodeSetupScreen, BiometricHelper
    ├── chats/      ChatsViewModel, ChatsScreen, BurnersScreen, QrScreen
    ├── chat/       ChatViewModel, ChatScreen (Blasen, Composer, Medien, Retention)
    ├── settings/   SettingsViewModel, SettingsScreen (inkl. Passkey-Registrierung)
    ├── support/    SupportViewModel, SupportScreen (Ticketliste, Verlauf, Antworten)
    └── calls/      CallManager (WebRTC 1:1), CallOverlay, GroupCallManager (Mesh), GroupCallOverlay
```

- **UI**: Jetpack Compose + Material 3, Navigation Compose, ViewModel + StateFlow (UDF),
  Coroutines, Coil (entschlüsselte Bilder als `ByteBuffer`), MediaPlayer/MediaRecorder.
- **Design**: Tokens aus `index.html`/`style.css` (Apple-HIG-inspiriert):
  Light Seite `#f2f2f7`, Fläche `#ffffff`, Akzent `#007aff`, Fremd-Bubble `#e9e9eb`,
  Danger `#c90012`; Dark Seite `#000000`, Fläche `#1c1c1e`, Fläche 2 `#2c2c2e`,
  Akzent `#0a84ff`, Fremd-Bubble `#26262a`, Danger `#ff453a`; Radien 10/14/22 dp,
  Mindest-Touchhöhe 44 dp, Systemschrift.
- **Tastatur/Insets**: `enableEdgeToEdge()`, `adjustResize`, keine breiten `configChanges`.
  Chat: Root `fillMaxSize().imePadding()`, Header `statusBarsPadding()`,
  `LazyColumn(reverseLayout = true, modifier = Modifier.weight(1f).imeNestedScroll())`,
  Composer mit `navigationBarsPadding()` nur wenn IME nicht sichtbar (keine Doppel-Insets).
  Login/Passcode/Einstellungen scrollbar mit `imePadding()` und `BringIntoViewRequester`
  nach der IME-Animation. BottomSheet mit `imePadding()`/`navigationBarsPadding()`.
  `enableOnBackInvokedCallback="true"`.

## Build

Voraussetzungen: JDK 21 (oder neuer zum Kompilieren gegen Java 21), Android SDK mit
Platform **Android 37.0** (`compileSdk = 37`, `targetSdk = 37`, `minSdk = 26`).

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

- Standard-Basis-URL: `https://squall.arien-dev.de` (BuildConfig `API_BASE_URL`).
- Überschreiben z. B. für lokales `wrangler dev`:
  ```bash
  ./gradlew assembleDebug -PapiBaseUrl=http://10.0.2.2:8787
  ```
- Produktion nutzt HTTPS/WSS mit normaler Zertifikatsprüfung. Klartext ist nur für
  `10.0.2.2`, `localhost` und `127.0.0.1` über `network_security_config.xml` erlaubt.
- Debug- und Release-Build benötigen keine lokalen Secrets.
- Ausgabe-APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Firebase / Push einrichten

**Android-Seite**

1. In der Firebase Console ein Projekt anlegen und dort eine Android-App mit dem
   Paketnamen `com.aegischat.app` hinzufügen. Der SHA-1/SHA-256-Fingerprint ist für reines
   FCM nicht nötig (wohl aber für Passkey-Digital-Asset-Links, siehe unten).
2. Die heruntergeladene Datei als `app/google-services.json` ablegen. Sie ist in
   `.gitignore` ausgeschlossen und darf **nicht** eingecheckt oder geteilt werden.
   Für den Release-Workflow den Dateiinhalt als GitHub-Secret `GOOGLE_SERVICES_JSON`
   hinterlegen; der Workflow schreibt ihn vor dem Build nach `app/google-services.json`.
3. Projekt neu bauen (z. B. `./gradlew assembleDebug`). `app/build.gradle.kts` prüft
   `file("google-services.json").exists()`, wendet dann das Google-Services-Plugin an und
   setzt `BuildConfig.HAS_FIREBASE = true`. Ohne Datei bleibt der Wert `false`, die App
   baut weiter und zeigt in den Einstellungen „Push noch nicht eingerichtet“.
4. Cloud Messaging API (V1) im Firebase-Projekt aktivieren. Das ist Standard, falls die
   API nicht bereits aktiviert ist.
5. Beim ersten Entsperren fragt die App unter Android 13+ nach `POST_NOTIFICATIONS`.
   Die Kanäle `aegis_messages` und `aegis_calls` werden beim App-Start angelegt.

**Worker-/Server-Seite (separates Repo `arien-dev/SQUALL-Messenger`)**

Der FCM-Push ist dort implementiert (`src/worker.js`, `src/push.js`, Migration
`migrations/0006_fcm_tokens.sql`) und in Produktion deployt:

1. Ein Firebase-Servicekonto (Project Settings → Service accounts → Generate new private
   key) anlegen. Die JSON-Datei ist ein Secret und gehört als verschlüsseltes Secret in den
   Cloudflare Worker (`npx wrangler secret put FIREBASE_SERVICE_ACCOUNT`), niemals ins Repo.
   **Ohne dieses Secret** nimmt der Worker Tokens an (`fcmConfigured: false`), versendet
   aber keine FCM-Push-Nachrichten.
2. Der Worker speichert `POST /api/push/fcm` mit
   `{ "token": "...", "platform": "android" }` pro Nutzer (max. 10 Geräte-Tokens) und
   entfernt sie per `DELETE /api/push/fcm` beim Abmelden/Opt-out. Beide Aufrufe sind im
   Android-Client (`ApiClient.registerPushToken`/`deletePushToken`) implementiert.
3. Beim Empfang einer neuen Nachricht oder eines eingehenden Anrufs sendet der Worker über
   die FCM HTTP v1 API (`buildMessagePushPayload`) an die registrierten Android-Tokens.
   Die `data`-Felder, die `SquallMessagingService` auswertet:
   - `type`: `"message"` oder `"call"`
   - `chat_number` (Peer-ID/Absendernummer), `room_id`, `message_id`
   - `sender_name` sowie `title`/`body` für die Anzeige
   Die App routet die Notification in die Kanäle `aegis_messages` (Nachrichten) bzw.
   `aegis_calls` (Anrufe mit Klingelton/Vibration). Ein Tap öffnet nach dem Entsperren
   den passenden Chat; bei `type:"call"` wird das Call-Overlay angezeigt.
4. Für Anrufe im Hintergrund sind auf dem Server keine WebRTC-Medien nötig: die App holt
   das verschlüsselte Offer nach dem Entsperren über `GET /api/messages/pending` nach.
   Die Push-Nachricht dient nur als Weckruf.
5. Worker-Änderungen deployen (im Worker-Repo):
   ```bash
   npm install
   npx wrangler d1 migrations apply aegis-db --remote
   npx wrangler deploy
   ```
   Test: In der Firebase Console unter Messaging eine Testnachricht an ein Token senden
   oder ein echtes Konto mit hinterlegtem Token anschreiben. Der Status in den
   Einstellungen sollte „Aktiv“ zeigen; ohne Opt-out registriert sich das Gerät nach
   Login/Unlock erneut.

Ohne `google-services.json`, ohne `FIREBASE_SERVICE_ACCOUNT` oder ohne Netzwerk bleibt die
App voll funktionsfähig (ohne Push).

## Passkey (WebAuthn) einrichten

**Android** ist fertig: Credential Manager (`androidx.credentials:credentials` und
`credentials-play-services-auth`), Login-Button und Registrierung in den Einstellungen.
Damit Passkeys funktionieren, muss der Worker folgende Endpunkte bereitstellen und die
Domain verknüpfen:

1. **Digital Asset Links**: `https://squall.arien-dev.de/.well-known/assetlinks.json`
   mit dem SHA-256-Fingerprint des **Signing-Zertifikats** der Release-App:
   ```json
   [{
     "relation": ["delegate_permission/common.handle_all_urls"],
     "target": {
       "namespace": "android_app",
       "package_name": "com.aegischat.app",
       "sha256_cert_fingerprints": ["<SHA-256-FINGERPRINT>:"]
     }
   }]
   ```
   Der Fingerprint muss ohne Doppelpunkte bzw. exakt im kolonseparierten Format eingetragen
   werden; üblich ist Großschreibung mit Doppelpunkten (z. B. aus `keytool -list -v`).
   Der Passkey wird für die Relying-Party-ID `squall.arien-dev.de` (bzw. den Host aus
   `API_BASE_URL`) angelegt.
2. **Endpunkte** (Annahme, da Worker-Code fehlt; im Client so implementiert):
   - `POST /api/auth/passkey/login/options` (ohne Auth), Body optional `{identifier}` →
     WebAuthn-Request-Options (`publicKey`-Objekt oder direkt die Optionen mit `challenge`,
     `rpId`, `allowCredentials`, `userVerification`, `timeout`).
   - `POST /api/auth/passkey/login/verify` (ohne Auth), Body = Credential-JSON aus
     Credential Manager (`id`, `rawId`, `type`, `response`, `clientExtensionResults`) plus
     optional `identifier` → Antwort wie `/api/auth/login` (`user`, `profile`, `access_token`).
   - `POST /api/auth/passkey/register/options` (Bearer-Auth), Body `{name}` →
     WebAuthn-Creation-Options (`publicKey` mit `rp`, `user`, `challenge`, `pubKeyCredParams`,
     `excludeCredentials`, `authenticatorSelection`).
   - `POST /api/auth/passkey/register/verify` (Bearer-Auth), Body = Registration-Response-JSON
     aus Credential Manager → 2xx bei Erfolg.
3. Der Server muss die WebAuthn-Signatur prüfen, Challenge/Origin (`https://squall.arien-dev.de`)
   validieren, den Public Key sowie den Credential-Zähler speichern und `rpId` exakt auf
   den Domain-Host setzen.

**Wichtig:** Der private Chat-Schlüssel liegt als `encrypted_private_key` passwortbasiert
verschlüsselt auf dem Server. Ein reiner Passkey-Login ohne Passwort kann ihn daher nicht
entschlüsseln. Die App verlangt beim Passkey-Login weiterhin das Kontopasswort für die
E2EE-Entschlüsselung. Für echten passwortlosen Login müsste der Server den privaten
Schlüssel zusätzlich per WebAuthn-PRF-Erweiterung oder einem gerätegebundenen Schlüssel
wrappen.

Ohne die Endpunkte zeigt die App „Passkey-Login ist auf dem Server noch nicht eingerichtet.“

## Support-Tickets einrichten

Der Client erwartet folgende Worker-Endpunkte (Annahme, da Worker-Code fehlt):

- `GET /api/support/tickets` → `{ "tickets": [...] }` oder Array; Ticketfelder tolerant:
  `id`/`ticket_id`, `subject`/`title`, `status`, `category`, `created_at`, `updated_at`,
  `last_message`.
- `POST /api/support/tickets` Body `{ "subject", "message", "category"? }` → Ticketobjekt.
- `GET /api/support/tickets/:id/messages` → `{ "messages": [...] }` oder Array;
  Nachrichtenfelder `id`, `message`/`body`/`text`, `from_support`/`sender_type:"support"`,
  `created_at`.
- `POST /api/support/tickets/:id/messages` Body `{ "message": "..." }` → Nachricht.

Fehlen die Endpunkte (404/405/501), zeigt der Support-Bereich einen Hinweis und bietet
„Erneut versuchen“ an, statt die App zu blockieren.

## Gruppenanrufe

- Gruppen sind lokal in Room gespeichert; die Mitgliederliste wird im `call-signal`-Payload
  (`participants`) mitgesendet. Jedes Mitglied baut zu jedem anderen eine eigene
  WebRTC-PeerConnection auf (Mesh, Audio/Video).
- Die Signalisierung läuft weiterhin als verschlüsselte Chat-Nachricht über den Worker
  (`message_type:"call-offer"` bzw. `"call-signal"`); der Worker muss nichts Neues
  implementieren, außer die Nachrichten wie bisher zuzustellen. Die zusätzlichen Felder
  (`groupCall`, `groupId`, `groupName`, `participants`) stecken im verschlüsselten Klartext.
- Mesh ist für kleine Gruppen (praktikabel ca. 2–4 Teilnehmer) gedacht; für größere
  Gruppen wäre ein SFU nötig. Ohne Kamera-/Mikrofonberechtigung oder bei fehlenden
  Shared Keys erscheint eine verständliche Meldung.

## Tests

```bash
# JVM-Unit-Tests (Crypto-Referenzvektoren, Vault, Domain, Lock, API-Fake)
./gradlew testDebugUnitTest

# Cross-Language-Vektoren neu erzeugen / Node-Gegenprüfung
node tools/generate-crypto-vectors.mjs
node tools/verify-kotlin-vectors.mjs <kotlin-output.json>
```

- `CryptoEngineTest`: Web→Android (Private Key, Shared Secret, Nachricht, Datei),
  Padding, sowie Android→Web (Kotlin-Ausgaben werden von Node-WebCrypto entschlüsselt).
- `VaultCryptoTest`: Passcode-Verifier, Wrap/Unwrap, Re-Wrap, Biometrie-Flags ohne Keystore.
- `DomainLogicTest`: Payload-Serialisierung, Retention/Expiry, Lockout-Policy, Lock-State-Machine,
  Fehlermapping.
- `ApiClientFakeTest`: lokaler Fake-HTTP-Server (`127.0.0.1`), Auth-Header, Fehlerabbildung,
  Profil-Array, Chats, Upload und E2EE-Send-/Empfangs-Roundtrip (keine Produktionsdaten).
- Instrumented/Compose-Tests (`app/src/androidTest`): Login-Screen, Keypad, Chat-Inset-Layout.
  Ausführung nur mit Emulator/Gerät: `./gradlew connectedDebugAndroidTest`.

## Bekannte Grenzen und Annahmen

- **Fehlender Repo-Code**: `src/worker.js` und Web-App waren nicht vorhanden. Folgende
  Punkte sind daher Annahmen und vor einem Release gegen den Worker zu prüfen:
  - Account-Endpunkte `POST /api/account/deactivate` und `POST /api/account/delete`
    (`ApiClient`), da die exakten Worker-Endpunkte unbekannt waren.
  - Feldnamen von `GET /api/settings/public` werden tolerant geparst
    (`require_invite_code`/`invite_required`, `maintenance_mode`/`maintenance`,
    `banner` als String oder Objekt).
  - Rechtslinks (`/docs`, `/impressum`, `/datenschutz`, `/agb`) sind relative Pfade zur Basis-URL.
  - `message_type:"view_once"` wird für View-Once-Textnachrichten gesetzt; bei
    Dateien/Sprachnachrichten steckt `view_once` zusätzlich im verschlüsselten Payload.
  - Padding wird als JSON-Wrapper `{"type":"padded_msg","payload":"..."}` mit
    alphanumerischem Filler am Ende bis 2048/1024-Byte-Grenze umgesetzt.
- **Firebase-Konfiguration** (`app/google-services.json`) ist lokal vorhanden und wird
  nicht eingecheckt; im CI-Release wird sie über das Secret `GOOGLE_SERVICES_JSON` gesetzt.
  Der Worker-Code zum Speichern der Tokens und Versenden der FCM-Nachrichten ist im
  separaten Repo `arien-dev/SQUALL-Messenger` implementiert und deployt; `/api/push/fcm`
  ist in Produktion aktiv (401 ohne Auth). Damit tatsächlich Pushes versendet werden, muss
  im Cloudflare Worker noch das Secret `FIREBASE_SERVICE_ACCOUNT` gesetzt sein.
- **Passkey-/Support-Endpunkte sind Annahmen**: Der Worker muss die oben beschriebenen
  Endpunkte und `assetlinks.json` bereitstellen. Ohne sie zeigen die UI-Aktionen klare
  Hinweise. Ein passwortloser Passkey-Login ist mit dem aktuellen serverseitigen
  Passwort-Wrapping des privaten Schlüssels nicht möglich; das Passwort wird weiterhin
  zum Entschlüsseln benötigt.
- **Gruppenanrufe** sind als Mesh umgesetzt und nicht auf Gerät getestet; die
  Signalisierung setzt voraus, dass alle Mitglieder Shared Keys besitzen und die App
  entsperrt ist. Sehr große Gruppen sind wegen der Mesh-Topologie nicht praktikabel.
- **Keine echten Gerätetests ausgeführt**: Biometrie (`BiometricPrompt`), FCM-Zustellung,
  WebRTC-Medienfluss (1:1 und Gruppe), Audio-Fokus/Näherungssensor und echtes IME-Verhalten
  auf API 26/30/35/37 wurden nicht auf Gerät/Emulator verifiziert. Die Compose-Inset-Tests
  decken Struktur/Layout ab.
- **Kein Vollbild-Anruf über den Sperrbildschirm**; eingehende Anrufe im Hintergrund laufen
  über FCM-Benachrichtigung, das Offer wird nach dem Entsperren per `pending` nachgeholt.
- **Nicht Teil der App**: Admin-Dashboard, Steganografie, Panik-Passwort, Dead-Man-Switch
  und Wasserzeichen.
- **Web-App und Worker** liegen im separaten Repository `arien-dev/SQUALL-Messenger`; für
  FCM-Push wurde der aktuelle Worker-Stand von dort deployt (inkl. Migration
  `0006_fcm_tokens`).
