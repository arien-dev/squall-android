// Verifies Kotlin-generated crypto values with Node WebCrypto (Android -> Web direction).
// Usage: node tools/verify-kotlin-vectors.mjs <path-to-kotlin-output.json>
import { webcrypto as crypto } from 'node:crypto';
import { readFileSync } from 'node:fs';

const subtle = crypto.subtle;
const enc = new TextEncoder();
const dec = new TextDecoder();
const b64 = (buf) => Buffer.from(buf).toString('base64');
const fromB64 = (s) => new Uint8Array(Buffer.from(s, 'base64'));

const input = JSON.parse(readFileSync(process.argv[2], 'utf8'));
const vectors = JSON.parse(readFileSync(new URL('../app/src/test/resources/crypto-vectors.json', import.meta.url), 'utf8'));
const password = vectors.password;

function fail(msg) {
  console.error('FAIL:', msg);
  process.exit(1);
}

// 1. Public key format: Base64(JSON) with standard padded Base64
const kotlinPubJson = dec.decode(fromB64(input.publicKeyB64));
const kotlinPubJwk = JSON.parse(kotlinPubJson);
if (kotlinPubJwk.kty !== 'EC' || kotlinPubJwk.crv !== 'P-256' || !kotlinPubJwk.x || !kotlinPubJwk.y) {
  fail('public JWK malformed: ' + kotlinPubJson);
}
if (input.publicKeyB64 !== b64(enc.encode(kotlinPubJson)) || !input.publicKeyB64.endsWith('=') && input.publicKeyB64.length % 4 !== 0) {
  fail('public key is not padded standard base64 of JSON');
}
const kotlinPubKey = await subtle.importKey(
  'jwk', { kty: 'EC', crv: 'P-256', x: kotlinPubJwk.x, y: kotlinPubJwk.y },
  { name: 'ECDH', namedCurve: 'P-256' }, true, [],
);

// 2. encrypted_private_key decrypts with password to the private JWK
const encPriv = JSON.parse(input.encryptedPrivateKey);
if (!encPriv.encryptedJwkB64 || !encPriv.saltB64 || !encPriv.ivB64) fail('encrypted_private_key fields missing');
const baseKey = await subtle.importKey('raw', enc.encode(password), 'PBKDF2', false, ['deriveKey']);
const wrapKey = await subtle.deriveKey(
  { name: 'PBKDF2', salt: fromB64(encPriv.saltB64), iterations: 100000, hash: 'SHA-256' },
  baseKey, { name: 'AES-GCM', length: 256 }, false, ['decrypt'],
);
const privPlain = dec.decode(await subtle.decrypt({ name: 'AES-GCM', iv: fromB64(encPriv.ivB64) }, wrapKey, fromB64(encPriv.encryptedJwkB64)));
if (privPlain !== input.privateJwkJson) fail('encrypted private key mismatch');
const privJwk = JSON.parse(privPlain);
if (!privJwk.d) fail('private JWK has no d');
const kotlinPrivKey = await subtle.importKey(
  'jwk', { kty: 'EC', crv: 'P-256', x: privJwk.x, y: privJwk.y, d: privJwk.d },
  { name: 'ECDH', namedCurve: 'P-256' }, false, ['deriveBits'],
);

// 3. Shared secret matches Node reference (Android private + Node Bob public)
const bobPub = await subtle.importKey('jwk', vectors.bob.publicJwk, { name: 'ECDH', namedCurve: 'P-256' }, true, []);
const withBob = new Uint8Array(await subtle.deriveBits({ name: 'ECDH', public: bobPub }, kotlinPrivKey, 256));
if (b64(withBob) !== input.sharedSecretB64) fail('shared secret mismatch with Bob public key');
const secret = withBob;

// 4. Message payload encrypts with shared key and decrypts in Node
const payload = JSON.parse(input.encryptedPayload);
const msgKey = await subtle.importKey('raw', secret, { name: 'AES-GCM' }, false, ['decrypt']);
const plain = dec.decode(await subtle.decrypt({ name: 'AES-GCM', iv: fromB64(payload.ivB64) }, msgKey, fromB64(payload.ciphertextB64)));
if (plain !== input.messagePlaintext) fail('message payload mismatch: ' + plain);

// 5. File format IV||ciphertext decrypts in Node
const fileKey = await subtle.importKey('raw', secret, { name: 'AES-GCM' }, false, ['decrypt']);
const fileBytes = fromB64(input.fileEncryptedB64);
const fileIv = fileBytes.slice(0, 12);
const fileCt = fileBytes.slice(12);
const filePlain = new Uint8Array(await subtle.decrypt({ name: 'AES-GCM', iv: fileIv }, fileKey, fileCt));
if (dec.decode(filePlain) !== input.filePlaintext) fail('file payload mismatch');

console.log('OK: Node WebCrypto decrypted all Kotlin outputs');
