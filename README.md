[![Build APK](https://github.com/arien-dev/squall-android/actions/workflows/release-apk.yml/badge.svg)](https://github.com/arien-dev/squall-android/actions/workflows/release-apk.yml)


# SQUALL – Native Android-App (Kotlin / Jetpack Compose)

Dieses Repository enthält die native Android-App **SQUALL** (AegisChat, Paket
`com.aegischat.app`). Sie ist vollständig nativ (Compose/Material 3, kein WebView, kein
Capacitor) und spricht mit dem bestehenden Cloudflare-Worker unter
`https://squall.arien-dev.de` (D1 `aegis-db`, Durable Object `RealtimeHub`,
R2 `aegis-chat-attachments`).

> **Wichtig zum Repository-Umfang:** Hier liegt **nur** die Android-App. Der Worker und
> die Web-App (`src/worker.js`, `src/lib.js`, `src/messages.js`, `src/realtime-hub.js`,
> `src/push.js`, `app.js`, `index.html`, `style.css`, `migrations/`, `package.json`)
> liegen im separaten Repository `arien-dev/SQUALL-Messenger`. Die dort nötigen
> Worker-Änderungen (Abschnitt „Worker-Änderungen“) sind hier als übernehmbare
> Referenzdateien samt Tests unter `worker-changes/` abgelegt und wurden **nicht**
> deployt und **nicht** remote migriert.

## Funktionen

- **Auth**: Login (Nutzername oder 8-stellige Haupt-ID), Registrierung mit optionalem
  Invite-Code, Wartungsmodus, Banner, Konto deaktivieren (`/api/auth/deactivate`),
  Konto löschen (`/api/auth/delete-account`, Bestätigung mit eigenem Nutzernamen),
  deutsche Fehlermeldungen aus `{"error":"..."}`, zentrale 401-Behandlung.
- **E2EE byte-kompatibel zur Web-App**: ECDH P-256, PBKDF2-HMAC-SHA256 100.000
  Iterationen, AES-256-GCM, JWK-Formate, Padding (`padded_msg`), Dateien als
  `IV || Ciphertext`, `encrypted_private_key` als `{encryptedJwkB64,saltB64,ivB64}`.
  Cross-Language-Vektoren: `tools/generate-crypto-vectors.mjs`,
  `tools/verify-kotlin-vectors.mjs`, `app/src/test/resources/crypto-vectors.json`.
- **Vault mit drei DEK-Wraps**: zufälliger 256-Bit-DEK, AES-256-GCM; gewrappt
  (1) mit nicht exportierbarem Keystore-Key (Biometrie, `setUserAuthenticationRequired`,
  `setInvalidatedByBiometricEnrollment`, `BIOMETRIC_STRONG` per `CryptoObject`),
  (2) mit App-Passcode (PBKDF2-HMAC-SHA256 ≥ 210.000, 16-Byte-Salt),
  (3) mit Kontopasswort (gleiche KDF, eigenes Salt; transient, nie gespeichert).
  Passcode-Wechsel erzeugt nur Wrap 2 neu.
- **Pre-Unlock-Ablage** (`PreUnlockStore`, nicht-biometrischer Keystore-AES-GCM-Key):
  nur gesalzener Panik-Verifier, Dead-Man-Option + `last_activity_epoch_ms`,
  FCM-Token und `hasVault`. Keine E2EE-Schlüssel/Tokens/Nachrichten.
- **Pflicht-Sperre**: 6-stelliger App-Passcode nach Login/Registrierung zwingend,
  Sperre bei Kaltstart und jedem Hintergrundwechsel (`ProcessLifecycleOwner` ON_STOP),
  `FLAG_SECURE` auf allen Activities, `allowBackup=false`, keine Backups,
  Fehlversuche persistent (5 Versuche → 30 s, verdoppelnd).
  Lock-Screen zusätzlich „Mit Passwort entsperren“: zuerst Panik-Verifier, dann
  Kontopasswort-Wrap; falsche Eingaben im selben Fehlversuchszähler.
- **Panik-Passwort**: gesalzener KDF-Verifier außerhalb des Vaults; Treffer am Login
  oder Lock-Screen → stiller lokaler Wipe (Vault, Room, Caches, Pre-Unlock,
  Benachrichtigungen, FCM-Token best effort), generische Meldung, kein Server-Wipe,
  kein Konto-Löschen. Nach Abmelden/401/Notfall-Sperre ist es gelöscht.
- **Dead-Man's-Switch**: `off | 24h | 48h | 7d`, `last_activity_epoch_ms` in der
  Pre-Unlock-Ablage, Prüfung bei Start und per `DeadManWorker` (WorkManager, min. 15 min),
  lokaler Wipe bei Überschreitung. Nur lokal; Serverkonto bleibt.
- **Notfall-Sperre**: entfernt Token/Schlüssel aus RAM, leert Vault, Room, Caches,
  Pre-Unlock, Push-Token, Benachrichtigungen, WorkManager; zurück zum Login.
- **Chats**: REST-Verlauf mit Cursor-Pagination, WebSocket (Reconnect 1–30 s,
  Heartbeat 25 s, Fallback-Polling 15 s, `pending` bei Resume), Room-Cache nur als
  Ciphertext, Ticks, Datumstrenner, Tippen, Zustell-/Lesebestätigungen gemäß
  `read_receipts_enabled`, Retention (`forever|view_once|duration`), View-Once-Text
  (2,5 s → `/api/messages/:id/viewed`) und View-Once-Medien (Spoiler, danach
  `/api/files/burn` + `DELETE /api/messages?id=`), eigene Nachricht löschen,
  Chat löschen/alle löschen, lokale Suche.
- **Medien**: verschlüsselte Dateien/Bilder mit Fortschritt, Sprachnachrichten
  (AAC/M4A, `audio/mp4`), Standortsuche (`/api/geo/search|reverse`), Events,
  Link-Vorschau (`/api/link-preview`, stille Fehler), Karten-Links,
  Vollbildansicht mit SAF-Download und optionalem Wasserzeichen.
- **Kontakte**: Auflösen per Nummer/Nutzername, öffentlicher Schlüssel, Shared Key,
  Nickname, Löschen mit lokalem Marker, Kontaktkarte mit Tabs „Alle/Medien/Dateien/
  Links/Orte“ (Verlauf bis 12×100), Sicherheitsnummer (12×5 Ziffern) und Fingerprints,
  Status `unverified|verified|changed|unavailable`, deutliche Warnung bei
  Schlüsseländerung. Support-Kontakt (`11111111`) öffnet das Ticket-UI.
- **Burner & QR**: 8-stellige Einweg-Nummern mit Ablauf, QR-Anzeige (ZXing),
  QR-Scanner, Absenderwahl „Senden als“.
- **Gruppen (lokal)**: Anlegen, Umbenennen, Löschen; `group_chat`-Payload mit
  `groupId, groupName, text, sender, members`; eingehende unbekannte Gruppen werden
  automatisch angelegt; Verlauf in Room; Dateien/Sprachnachrichten nur als Text/Link.
  Gruppen sind nicht geräteübergreifend synchronisiert.
- **Anrufe (1:1 + Gruppen-Mesh)**: WebRTC (`io.getstream:stream-webrtc-android 1.3.10`),
  Google-STUN, Signalisierung als verschlüsselte `call-signal`-Nachrichten
  (`call-offer`, `call-answer`, `call-ice-candidate`, `call-end`), Call-ID pro Anruf,
  ICE-Puffer, Busy, 45-s-Timeout, Pending-Signale (60-s-Fenster, Offers max. 45 s alt),
  lokales `call_event` (`ended`/`missed`), Call-Signale werden nach Verarbeitung aus
  D1/Room entfernt. Gruppen-Mesh: Peer-Schlüssel `(callId, peerNumber)`, mehrere Offers
  derselben Gruppe, Mesh-Aufbau ohne Doppel-Offers mit Glare-Tie-Break, pro Peer
  eigene PeerConnection/ICE-Puffer/Kachel.
- **Vollbild-Anruf**: `CallActivity` (`showWhenLocked`, `turnScreenOn`, `FLAG_SECURE`,
  `excludeFromRecents`, PiP), dunkles Vollbild-Theme, Security-Badge, Lock-Gate bei
  gesperrtem Vault (nur Anruferdaten, Annehmen/Ablehnen, Entsperren vor Annahme),
  Pending-Answer nach Unlock, „Anruf verpasst“ bei abgelaufenem Offer,
  `CallForegroundService` mit Typ `microphone` bzw. `microphone|camera` (nie pauschal
  alle Typen), Kanal `aegis_call_service`, PiP beim Verlassen eines Videoanrufs.
- **Stimmverfremdung**: Biquad-Kette Low-Shelf 350 Hz +14 dB → High-Pass 120 Hz →
  Peaking 800 Hz Q 3.0 +10 dB (RBJ/WebAudio-konform), über
  `ExternalAudioProcessingFactory` + `JavaAudioDeviceModule` in den
  PeerConnectionFactory-Builder eingebunden; Bypass-Toggle `setBypassFlagForCapturePost`
  wirkt auf 1:1 und alle Mesh-Peers. Button „Stimme“ + Status im Anrufbildschirm.
- **Push/FCM**: Kanäle exakt `aegis_messages`, `aegis_calls` (HIGH, stumm, keine
  Vibration, PUBLIC; Ton/Vibration über `IncomingCallRinger`), `aegis_call_ui`
  (CallStyle, HIGH, stumm, PUBLIC), `aegis_call_service` (LOW, stumm). Data-only
  Call-Push → sofortige `CallStyle`-Benachrichtigung mit `fullScreenIntent`
  (API 31+) bzw. High-Priority-Aktionen (API 26–30), `IncomingCallRinger` (Ringtone
  schleifend, Vibrationsmuster, 45 s Timeout, Singleton), Deduplizierung über
  `message_id` (15 s), Vorschau nur bei entsperrtem Vault + Einstellung (max. 140
  Zeichen), sonst „Neue Nachricht“. Support-Push ohne `chat_number` öffnet
  Ticketbereich, nie einen Chat mit `11111111`. Test-Benachrichtigung unabhängig von
  Firebase. Status „Firebase fehlt“ / „Push-Server nicht eingerichtet“ / aktiv.
  `canUseFullScreenIntent()`-Prüfung + Button zu
  `ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT`.
- **Admin-Dashboard** (nur `profile.is_admin`): 5 Tabs Statistik, Einladungen,
  Banner/System, Nutzer (Suche, Einfrieren), Support-Tickets (Status, Reply-Push,
  E2EE-Direktchat aus dem eigenen Admin-Konto öffnen).
- **Support-Tickets**: Erstellen (Betreff ≤120, Kategorien wie Web, Nachricht ≤5000),
  eigene Tickets mit Status; Support-Kontakt hat keinen Composer/Anrufe/Ticks/E2EE.
- **Passkeys (Credential Manager)**: Registrierung/Login mit `flowId`/`options`,
  Liste/Entfernen, klare Fehlermeldung „Passkeys sind noch nicht freigeschaltet
  (assetlinks.json/Server-Konfiguration prüfen).“ Private JWK wird nach Passkey-Login
  weiterhin einmalig mit dem Kontopasswort entschlüsselt und nie im Klartext abgelegt.
- **Schlüssel-Backup**: SAF-Export `squall-keys-backup-<main_number>.json` mit
  `publicKey` + bereits verschlüsseltem `encrypted_private_key` und Metadaten; kein
  `d`-Feld im Klartext; entschlüsselbar mit Kontopasswort (Web hat keinen Import).
- **Onboarding**: 3 Schritte (Haupt-ID/Keypair, Burner, E2EE/Anonymität), einmalig nach
  Registrierung (`onboardedV1`), erneut startbar.
- **Darstellung**: System/Hell/Dunkel, 6 Chat-Themes (`default, ocean, violet, rose,
  sunset, midnight`), Schriftgröße 12–22 (0,5-Schritte), Blasengröße 50–88 %,
  eigene Blasenfarbe + Zurücksetzen, Kontrastfarbe nach Luminanzformel; Wasserzeichen
  `SQUALL • <username> (ID: <main_number>) • <Datum> <Uhrzeit> • VERTRAULICH`,
  3×4 Texte, alle 15 s aktualisiert, nicht in Medien eingebrannt.
- **Stealth-Modus**: `off|calculator|notes` über Launcher-Aliase
  `LauncherSquall/LauncherCalculator/LauncherNotes`; genau ein Alias aktiv, Recents-
  Titel passend. Reine Tarnung, kein Sicherheitsschutz.
- **Steganografie**: optional beim Bildversand (LSB RGB, Alpha übersprungen,
  `AEGIS_STEGO:` + 4-Byte-Big-Endian-Länge + E2EE-Envelope-JSON, PNG lossless);
  Empfänger prüft LSB nach Entschlüsselung und zeigt „Versteckte Nachricht gefunden“.
- **Android-Integration**: App Links `https://squall.arien-dev.de/` (`autoVerify`,
  Pfade `/`, `/index.html`, `/admin/dashboard`; Parameter `chat`, `id`, `action`,
  `share_title/share_text/share_url`), Schema `squall://`, Teilen-Ziel `ACTION_SEND`
  (Text in Composer übernehmen, nicht automatisch senden), statische Shortcuts
  („Neuer Chat“, „Einstellungen“, „Support-Ticket“), Badge über stille
  Summary-Benachrichtigung (`setNumber(unread)`).

## Architektur

```
app/src/main/java/com/aegischat/app/
├── MainActivity.kt, AppViewModel.kt, SquallApp.kt   # Activity, App-State, DI-Container, wipeLocalState
├── data/
│   ├── api/        ApiClient (OkHttp, Auth, Fehler, 401, Admin/Passkey/Geo/Link)
│   ├── ws/         RealtimeClient (WebSocket, Backoff, Heartbeat)
│   ├── crypto/     CryptoEngine (E2EE, JWK, PBKDF2, AES-GCM, Padding, Dateien)
│   ├── passkey/    PasskeyManager (Credential Manager)
│   ├── local/      Room, SettingsStore, CacheStore, PreUnlockStore
│   └── session/    SessionVault, VaultCrypto, BiometricKeyStore, ChatRepository
├── domain/         Modelle, Payloads, SecurityPolicy (Panik/Dead-Man/Backup/
│                   Sicherheitsnummer), Stego (StegoCodec, VoiceMaskProcessor),
│                   AdminModels, Lock-Logik
├── notifications/  NotificationHelper, IncomingCallRinger, SquallMessagingService, DeadManWorker
├── service/        CallForegroundService
└── ui/
    ├── theme/      Farbtokens, Theme, ChatVisuals, Komponenten
    ├── auth/       AuthViewModel, AuthScreen
    ├── lock/       LockViewModel, LockScreen, PasscodeSetupScreen, BiometricHelper
    ├── chats/      ChatsViewModel, ChatsScreen, BurnersScreen, QrScreen
    ├── chat/       ChatViewModel, ChatScreen
    ├── settings/   SettingsViewModel, SettingsScreen
    ├── support/    SupportViewModel, SupportScreen
    ├── admin/      AdminViewModel, AdminScreen
    ├── onboarding/ OnboardingScreen
    └── calls/      CallManager, GroupCallManager, CallActivity, VoiceMaskFactory, Overlays
```

- UDF mit ViewModel + StateFlow, Coroutines, Coil, Media3/MediaPlayer, WorkManager,
  Firebase Messaging (nur wenn `google-services.json` vorhanden), ZXing.
- BuildConfig `API_BASE_URL` Standard `https://squall.arien-dev.de`, überschreibbar
  per `-PapiBaseUrl=...`. Kein Cleartext (`network_security_config.xml` ohne
  Ausnahmen), kein Trust-all.
- Manifest: `MainActivity` `singleTask` + `adjustResize`, keine breiten
  `configChanges`, `enableOnBackInvokedCallback=true`, Launcher nur über Aliase,
  App Links/Share, `CallActivity` und `CallForegroundService` wie gefordert.
- Inset/Layout: `enableEdgeToEdge`, Chat-Root mit `safeDrawingPadding()` (keine
  Doppel-Insets), `imeNestedScroll()`, `adjustResize`, scrollbare Formulare mit
  `imePadding()`.

## Build

Voraussetzungen: JDK 21, Android SDK Platform 37 (`minSdk 26`, `compileSdk/targetSdk 37`).

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

- Ohne `app/google-services.json` baut alles; `BuildConfig.HAS_FIREBASE=false`, die App
  meldet „Firebase fehlt“ und Push bleibt deaktiviert, der Rest funktioniert.
- APK: `app/build/outputs/apk/debug/app-debug.apk`.
- Lokales Backend (nur HTTPS bzw. Emulator-HTTPS-Tunnel empfohlen, da Cleartext
  ausgeschlossen ist): `-PapiBaseUrl=https://...`.

## Firebase / Google Services

1. Firebase-Projekt mit Android-App `com.aegischat.app` anlegen.
2. `google-services.json` als `app/google-services.json` ablegen (gitignored; im CI als
   Secret `GOOGLE_SERVICES_JSON`). Datei niemals committen oder ausgeben.
3. Das Google-Services-Plugin wird nur angewendet, wenn die Datei existiert.
4. Worker-Seite: Firebase-Servicekonto als Secret `FIREBASE_SERVICE_ACCOUNT` setzen
   (Cloudflare Worker, separates Repo). Ohne Secret antwortet `/api/push/fcm` mit
   `fcmConfigured:false` → App zeigt „Push-Server nicht eingerichtet
   (FIREBASE_SERVICE_ACCOUNT fehlt)“.
5. `POST_NOTIFICATIONS` (Android 13+) wird zur Laufzeit angefragt; auf Android 14+ ggf.
   Full-Screen-Berechtigung in den Einstellungen erteilen.
6. Die App holt das FCM-Token aktiv per `FirebaseMessaging.getInstance().token`
   (nach Login/Unlock, beim Einschalten von Push und bei erteilter
   Notification-Berechtigung), speichert es im Vault/Pre-Unlock und registriert es per
   `POST /api/push/fcm { token, platform:"android" }`. Die Antwort `fcmConfigured` wird
   ausgewertet: `false` → Einstellungen zeigen „Push-Server nicht eingerichtet
   (FIREBASE_SERVICE_ACCOUNT fehlt)“; fehlt `google-services.json` → „Firebase fehlt
   (google-services.json)“. `onNewToken` aktualisiert und registriert den Token erneut.
   Voraussetzung für echte Zustellung bleibt der Worker-Deploy (data-only Call-Push)
   und eine Geräteinstallation mit Play Services.

## Worker-Änderungen (separates Repo, zwingend zu deployen)

Der Worker-Quellcode liegt nicht hier. Die Änderungen aus Abschnitt 3.3 sind unter
`worker-changes/` als Referenz enthalten (siehe `worker-changes/README.md`) und mit
`node --test worker-changes/worker-changes.test.mjs` getestet:

1. **`src/push.js`**: `buildFcmMessage` liefert für `type==="call"` eine data-only
   Nachricht (`android.priority="high"`, `ttl="60s"`, alle `data`-Werte Strings:
   `type, chat_number, room_id, message_id, sender_name, title, body`); `message`,
   `contact`, Support bleiben `notification`+`data` mit Kanal `aegis_messages`.
2. **`src/realtime-hub.js`**: im `send`-Zweig keinen Push für `call-signal`;
   `call-offer`/`call` als Anruf behandeln (wie REST-Pfad).
3. **Passkey-Origins**: `expectedOrigin` als explizite Allowlist (Web-Origin
   `WEBAUTHN_ORIGIN`/`url.origin` + kommagetrenntes Secret `WEBAUTHN_ANDROID_ORIGINS`
   mit `android:apk-key-hash:<base64url(SHA-256-Zertifikat)>`), keine Wildcards.
   SimpleWebAuthn 13.3.0 akzeptiert ein Array. Betrifft
   `/api/passkeys/register/verify` und `/api/passkeys/login/verify`.
4. **Digital Asset Links**: `worker-changes/assetlinks.json` als Vorlage unter
   `https://squall.arien-dev.de/.well-known/assetlinks.json` (Content-Type
   `application/json`) ausliefern, Relationen `common.handle_all_urls` +
   `common.get_login_creds`, Paket `com.aegischat.app`, echte Debug-/Release-SHA-256-
   Fingerprints eintragen. `.assetsignore` so anpassen, dass die Datei nicht als Asset
   unter falschem Pfad ausgeliefert wird.
5. **Deploy**: im Worker-Repo Änderungen übernehmen, `npm test`, Secrets setzen
   (`FIREBASE_SERVICE_ACCOUNT`, `WEBAUTHN_ANDROID_ORIGINS`), `assetlinks.json` mit
   Fingerprints befüllen, `npx wrangler deploy`. Prüfen, dass Migration
   `0006_fcm_tokens` in der Ziel-D1 vorhanden ist (nicht remote angewendet).
6. Keine weiteren Worker-Änderungen, keine Änderung an E2EE-Formaten.

Fingerprints ermitteln: `./gradlew signingReport` oder
`keytool -list -v -keystore <keystore> -alias <alias>` (SHA-256), Hex in Base64url ohne
Padding wandeln für `android:apk-key-hash:...`; SHA-256 mit Doppelpunkten für
`assetlinks.json`.

Ohne Worker-Deploy (data-only Call-Push) erscheint bei beendeter App nur eine normale
Benachrichtigung statt des Vollbild-Anrufs. Ohne korrektes `assetlinks.json` und
Allowlist bleiben App Links/Passkeys deaktiviert und melden einen Hinweis.

## Support-Ablauf

- Tickets werden über `/api/support/tickets` erstellt/gelesen (Betreff ≤120,
  Kategorie ≤40, Nachricht ≤5000).
- Das Systemkonto `11111111` hat keinen nutzbaren privaten Schlüssel und ist kein
  Chatpartner: kein Composer, keine Anrufe, kein E2EE, keine Ticks. Der Support-Eintrag
  öffnet die Ticket-UI.
- Support-Antworten schreibt ein Admin aus seinem eigenen Konto als normale
  E2EE-Direktnachricht an die Nutzer-ID; sie erscheinen beim Nutzer als Nachricht von
  der Admin-Nummer. Der Push `SQUALL Support / Neue Support-Antwort erhalten` hat kein
  `chat_number` und öffnet den Ticketbereich, niemals einen Chat mit `11111111`.
- Im Admin-Dashboard erzeugt `reply_message` nur einen Push; die eigentliche Antwort
  wird im E2EE-Direktchat mit `user_number` aus dem eigenen Admin-Konto geschrieben.
  Kein Klartext-Ticket-Insert in `messages`.

## Sicherheitsmodell

- Sensible Sitzungsdaten (Token, User, Profil, privater E2EE-Schlüssel, Kontakte,
  Gruppen, Verifizierungsstatus, Einstellungen, FCM-Token) liegen ausschließlich im
  AES-256-GCM-verschlüsselten Session-Vault; KEK-Wraps siehe oben.
- Room speichert nur Ciphertext + Metadaten; entschlüsselte Inhalte/Medien nur im
  Speicher bzw. bei Logout/Lock gelöschtem Cache.
- Pre-Unlock-Metadaten (Panik-Verifier, Dead-Man, FCM-Token, `hasVault`) sind nur lokal
  per Keystore-Key geschützt und gegen Geräte-Rooting/Manipulation der Uhr nicht
  absolut sicher.
- `FLAG_SECURE` auf allen Activities, `allowBackup=false`, Backup-/Extraktionsregeln
  schließen alle App-Daten aus, keine Secrets/Logs.
- Lockout: 5 Fehlversuche → 30 s, danach Verdopplung (Cap 15 min), persistent; kein
  Wipe durch Fehlversuche.

## Tests

```bash
./gradlew testDebugUnitTest
node tools/generate-crypto-vectors.mjs
node tools/verify-kotlin-vectors.mjs <kotlin-output.json>
node --test worker-changes/worker-changes.test.mjs
```

- `CryptoEngineTest`: Web↔Android-Referenzvektoren (Schlüssel/JWK ohne `d`,
  `encrypted_private_key`, Shared Secret, Payload, Padding, Dateien).
- `VaultCryptoTest`: Passcode-Verifier, Wraps/Unwrap/Rewrap, Biometrie-Flags ohne
  Keystore; `SecurityAndFeaturesTest` prüft dritten Kontopasswort-Wrap, Panik-Verifier
  (gesalzen, konstantzeitig), Dead-Man-Zeitlogik, Backup ohne Klartext-`d`,
  Sicherheitsnummer/Fingerprints, neue Payloads (`group_chat` mit `members`,   `event`, `call-signal`, `call_event`), Stego-Roundtrip/Kapazität, Voice-Mask-Filter,
  Link-/Karten-Erkennung, FCM-Payload-Parsing (Call data-only/Support/Vorschau/Call-Titel).
- `DomainLogicTest`, `ExtendedFeaturesTest`, `ApiClientFakeTest`: Payloads, Retention/
  Expiry, Lockout, Lock-State-Machine, Fehlermapping, Fake-HTTP-Server.
- `app/src/androidTest`: Compose-Layout-/Inset-Tests (nur mit Emulator/Gerät).
- Worker-Referenztests: Call-Push data-only/High/TTL 60 s/Strings, Message-Push
  unverändert, Passkey-Origin-Allowlist.

## Bekannte Grenzen und nicht getestete Punkte

- **Kein Gerät/Emulator mit Play Services**: Biometrie, FCM bei beendeter App,
  Vollbild-Banner über dem Lockscreen, Full-Screen-Berechtigung, Push-Token,
  WebRTC-Medien (1:1 + Mesh), Stimmverfremdung im echten Audio-Thread, PiP, Passkeys mit
  echter `assetlinks`-Verifizierung, Kamera/Mikrofon und IME-Verhalten auf API 26/30/35/37
  wurden **nicht** auf Hardware geprüft.
- **Worker nicht deployt**: Dieser Ordner enthält keinen Worker; die Änderungen sind als
  Referenz + Tests abgelegt und müssen im Worker-Repo übernommen und deployt werden.
- **Firebase**: `app/google-services.json` ist lokal vorhanden (gitignored, wird nicht
  ausgegeben) und der Build funktioniert mit und ohne Datei; echte FCM-Zustellung nicht
  getestet.
- **Kein TURN**: nur Google-STUN; bei restriktivem NAT kann die Medienverbindung
  scheitern (TURN optional konfigurierbar, standardmäßig leer).
- **Gruppen**: lokal ohne Server-Sync/geräteübergreifende Synchronisierung; Gruppen-Mesh
  ist für kleine Gruppen gedacht; Interop mit der Web-App bei eingehenden Gruppen-Offers
  eingeschränkt (Web lehnt weitere Offers ggf. mit „busy“ ab); native-zu-native ist das
  Ziel.
- **Medien in Gruppen** werden wie in der Web-App nicht unterstützt (nur Text, Standort/
  Event als Text/Link).
- **App-Link-/Stealth-/Badge-Verhalten** ist hersteller-/launcher-abhängig: Stealth ist
  nur Tarnung (App bleibt in Einstellungen sichtbar), Badge via `setNumber` nur bei
  unterstützenden Launchern, Recents-Titel nur teilweise wirksam.
- **FCM-Grenzen**: Vom Nutzer erzwungen gestoppte App erhält kein FCM bis zum nächsten
  Öffnen; Energiesparmodi (Doze/Hersteller) können FCM verzögern; der Klingelton läuft
  im App-Prozess (Ende bei Prozess-Stopp, Benachrichtigung bleibt); bei entsperrtem Gerät
  zeigt Android ggf. nur Heads-up statt Vollbild.
- **Dead-Man**: Doze/ausgeschaltetes Gerät, gelöschte App-Daten oder Manipulation der
  Systemuhr können die Prüfung verzögern/umgehen; Löschung ist nur lokal.
- **Panik**: Das im Web gesetzte Panik-Passwort gilt nicht in der App und muss neu
  gesetzt werden; nach Abmelden/401/Notfall-Sperre ist es gelöscht; Wipe ist nur lokal,
  Serverkonto bleibt.
- **Link-Vorschau/Geo/Event/Kontaktkarte** sind nativ verdrahtet: Link-Vorschau-Karten
  (Coil, stiller Fehler), Karten-Link-Erkennung (OSM/Google/Apple/Bing) mit „In Karten
  öffnen“, Geo-Suche/„Mein Standort“ mit Reverse-Geocoding, Event-Dialog (inkl. Gruppen
  als Text) und Kalender-Intent, Event-/Standort-Blasen, Kontaktkarte mit Tabs
  „Alle/Medien/Dateien/Links/Orte“, Sicherheitsnummern-Dialog mit Verifizieren/Aufheben
  (im Vault gespeichert) sowie Schlüsseländerungs-Warnung. Nicht auf Gerät geprüft.
- **Passkeys**: Funktionieren nur mit deploytem `assetlinks.json` und
  `WEBAUTHN_ANDROID_ORIGINS`; private JWK wird weiterhin per Kontopasswort entschlüsselt.
- **Backup**: Die Web-App hat keinen Import; Backup ist nur mit dem Kontopasswort
  entschlüsselbar.
