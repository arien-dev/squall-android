/**
 * Worker change 3.3.3 (SQUALL-Messenger / src/lib.js or src/worker.js).
 * Builds the explicit expectedOrigin allowlist for SimpleWebAuthn 13.3.0 verification.
 * No wildcards, no request origins.
 */
export function buildExpectedOrigins(webOrigin, androidOriginsEnv) {
  const origins = [];
  if (typeof webOrigin === "string" && webOrigin.trim()) {
    origins.push(webOrigin.trim().replace(/\/$/, ""));
  }
  if (typeof androidOriginsEnv === "string") {
    for (const part of androidOriginsEnv.split(",")) {
      const value = part.trim();
      if (/^android:apk-key-hash:[A-Za-z0-9_-]+$/.test(value)) {
        origins.push(value);
      }
    }
  }
  return [...new Set(origins)];
}
