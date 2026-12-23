# Verbindliche Worker-Änderungen (Referenz für `arien-dev/SQUALL-Messenger`)

Der Worker-/Web-Quellcode (`src/worker.js`, `src/lib.js`, `src/messages.js`,
`src/realtime-hub.js`, `src/push.js`, `web/`) liegt **nicht** in diesem Repository.
Dieses Repository enthält ausschließlich die native Android-App. Die Änderungen aus
Abschnitt 3.3 des Auftrags sind hier als direkt übernehmbare Dateien/Tests abgelegt und
müssen im Worker-Repository angewendet und dort deployt werden. Es wurde nichts deployt
und keine Remote-Migration ausgeführt.

## 1. Data-only FCM für Anrufe (`src/push.js`)

`push.js` in diesem Ordner enthält `buildFcmMessage(token, payloadObj)`:

- `type === "call"` → reine Data-Nachricht ohne `notification`/`android.notification`,
  `android.priority = "high"`, `android.ttl = "60s"`, alle `data`-Werte Strings
  (`type, chat_number, room_id, message_id, sender_name, title, body`).
- `message`, `contact`, Support → weiterhin `notification` + `data` mit Kanal
  `aegis_messages`.

Die Funktion in `src/push.js` übernehmen und als `export { buildFcmMessage }` exportieren.
Test: `node --test worker-changes/worker-changes.test.mjs` (keine Netzwerkaufrufe).

## 2. WebSocket-Push-Logik (`src/realtime-hub.js`)

Im `send`-Zweig (WebSocket-`send`) den Push-Versand analog zum REST-Pfad in `worker.js`
gaten:

```js
const msgType = payload.message_type || payload.type || "";
const isCallOffer = msgType === "call-offer" || msgType === "call";
const isCallSignal = msgType === "call-signal";
if (!isCallSignal) {
  // push senden; bei isCallOffer als type:"call" an buildFcmMessage übergeben
}
```

## 3. Passkey-Origin-Allowlist (`src/worker.js` / `src/lib.js`)

Siehe `passkey-origins.js` → `buildExpectedOrigins(webOrigin, env.WEBAUTHN_ANDROID_ORIGINS)`.
`expectedOrigin` an SimpleWebAuthn 13.3.0 als **Array** übergeben (Web-Origin
`WEBAUTHN_ORIGIN` oder `url.origin` + kommagetrennte `android:apk-key-hash:<base64url>`
aus dem Secret/Env `WEBAUTHN_ANDROID_ORIGINS`). Keine Wildcards, keine Origins aus dem
Request übernehmen. `expectedRPID` bleibt `WEBAUTHN_RP_ID` bzw. Hostname.
Gilt für `/api/passkeys/register/verify` und `/api/passkeys/login/verify`.

Android-Origin-Fingerprint ermitteln:

```bash
# Debug
./gradlew signingReport
# oder
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android
# Release
keytool -list -v -keystore <release.jks> -alias <alias>
```

SHA-256-Zertifikat (Hex mit/ohne Doppelpunkte) in `base64url` ohne Padding umwandeln
(z. B. `openssl x509 -in cert.pem -fingerprint -sha256` bzw. Node
`Buffer.from(hex, "hex").toString("base64url")`) und als
`android:apk-key-hash:<wert>` in `WEBAUTHN_ANDROID_ORIGINS` eintragen (kommagetrennt für
Debug- und Release-Zertifikat).

## 4. Digital Asset Links (`/.well-known/assetlinks.json`)

- Vorlage: `worker-changes/assetlinks.json`.
- **Keine Fingerprints erfinden.** Die Liste `sha256_cert_fingerprints` mit den echten
  Debug-/Release-SHA-256-Fingerprints füllen (Format `AA:BB:...` oder ohne Doppelpunkte,
  wie von Digital Asset Links akzeptiert).
- Über den Worker unter `https://squall.arien-dev.de/.well-known/assetlinks.json` mit
  `Content-Type: application/json` ausliefern (z. B. Route vor dem SPA-Fallback, Datei
  im Repo und `.assetsignore` so anpassen, dass die Datei nicht als Asset unter falschem
  Pfad ausgeliefert wird).
- Ohne Deploy und korrekte Fingerprints bleiben App Links (`autoVerify`) und Passkeys
  deaktiviert; die App zeigt dann klare Fehlermeldungen.

## 5. Deploy-Hinweise (durch dich auszuführen)

1. Änderungen im Worker-Repo übernehmen, `npm test` ausführen.
2. Migration `0006_fcm_tokens` muss in der Ziel-D1 vorhanden sein
   (`npx wrangler d1 migrations apply aegis-db --remote` nur falls nötig).
3. Secrets setzen: `FIREBASE_SERVICE_ACCOUNT`, `WEBAUTHN_ANDROID_ORIGINS`;
   `WEBAUTHN_ORIGIN`/`WEBAUTHN_RP_ID` prüfen.
4. `assetlinks.json` mit echten Fingerprints deployen.
5. `npx wrangler deploy`.
