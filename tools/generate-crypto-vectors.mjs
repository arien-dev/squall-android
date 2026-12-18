// Generates reference vectors with Node WebCrypto for the SQUALL E2EE format.
// Output: app/src/test/resources/crypto-vectors.json
import { webcrypto as crypto } from 'node:crypto';
import { writeFileSync, mkdirSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = dirname(fileURLToPath(import.meta.url));
const root = resolve(__dirname, '..');
const subtle = crypto.subtle;
const enc = new TextEncoder();

const b64 = (buf) => Buffer.from(buf).toString('base64');
const b64url = (buf) => Buffer.from(buf).toString('base64url');
const hex = (h) => Uint8Array.from(Buffer.from(h, 'hex'));
const fromB64 = (s) => new Uint8Array(Buffer.from(s, 'base64'));

const password = 'Testpasswort!123';
const fixedSalt = hex('00112233445566778899aabbccddeeff');
const fixedIv = hex('a1b2c3d4e5f60718293a4b5c');
const fixedMsgIv = hex('0f1e2d3c4b5a69788796a5b4');
const fixedFileIv = hex('102030405060708090a0b0c0');

async function genKeyPair() {
  const pair = await subtle.generateKey({ name: 'ECDH', namedCurve: 'P-256' }, true, ['deriveBits']);
  const pub = await subtle.exportKey('jwk', pair.publicKey);
  const priv = await subtle.exportKey('jwk', pair.privateKey);
  const publicJwk = { kty: 'EC', crv: 'P-256', x: pub.x, y: pub.y };
  const privateJwk = { kty: 'EC', crv: 'P-256', x: priv.x, y: priv.y, d: priv.d };
  return {
    publicKey: pair.publicKey,
    privateKey: pair.privateKey,
    publicJwk,
    privateJwk,
    publicKeyB64: b64(enc.encode(JSON.stringify(publicJwk))),
  };
}

async function encryptPrivateKey(privateJwk, pwd, salt, iv) {
  const baseKey = await subtle.importKey('raw', enc.encode(pwd), 'PBKDF2', false, ['deriveKey']);
  const key = await subtle.deriveKey(
    { name: 'PBKDF2', salt, iterations: 100000, hash: 'SHA-256' },
    baseKey,
    { name: 'AES-GCM', length: 256 },
    false,
    ['encrypt'],
  );
  const plaintext = JSON.stringify({ kty: 'EC', crv: 'P-256', x: privateJwk.x, y: privateJwk.y, d: privateJwk.d });
  const ct = await subtle.encrypt({ name: 'AES-GCM', iv }, key, enc.encode(plaintext));
  return JSON.stringify({
    encryptedJwkB64: b64(ct),
    saltB64: b64(salt),
    ivB64: b64(iv),
  });
}

async function sharedSecret(privateKey, publicKey) {
  const bits = await subtle.deriveBits({ name: 'ECDH', public: publicKey }, privateKey, 256);
  return new Uint8Array(bits);
}

async function encryptPayload(text, keyBytes, iv) {
  const key = await subtle.importKey('raw', keyBytes, { name: 'AES-GCM' }, false, ['encrypt']);
  const ct = await subtle.encrypt({ name: 'AES-GCM', iv }, key, enc.encode(text));
  return JSON.stringify({ ivB64: b64(iv), ciphertextB64: b64(ct) });
}

async function encryptFile(bytes, keyBytes, iv) {
  const key = await subtle.importKey('raw', keyBytes, { name: 'AES-GCM' }, false, ['encrypt']);
  const ct = new Uint8Array(await subtle.encrypt({ name: 'AES-GCM', iv }, key, bytes));
  const out = new Uint8Array(iv.length + ct.length);
  out.set(iv, 0);
  out.set(ct, iv.length);
  return b64(out);
}

const alice = await genKeyPair();
const bob = await genKeyPair();

const aliceEncryptedPrivateKey = await encryptPrivateKey(alice.privateJwk, password, fixedSalt, fixedIv);
const secret = await sharedSecret(alice.privateKey, bob.publicKey);
const secretFromBob = await sharedSecret(bob.privateKey, alice.publicKey);
if (b64(secret) !== b64(secretFromBob)) throw new Error('ECDH mismatch');

const plaintextText = 'Hallo von der Web-App 👋';
const messagePayload = await encryptPayload(plaintextText, secret, fixedMsgIv);

const fileBytes = enc.encode('SQUALL Testdatei mit Umlauten äöü');
const fileEncrypted = await encryptFile(fileBytes, secret, fixedFileIv);

// Also include a few additional deterministic check values
const vectors = {
  _comment: 'Generated with Node WebCrypto. Do not edit by hand. Run node tools/generate-crypto-vectors.mjs',
  password,
  alice: {
    publicJwk: alice.publicJwk,
    privateJwk: alice.privateJwk,
    publicKeyB64: alice.publicKeyB64,
    encryptedPrivateKey: aliceEncryptedPrivateKey,
  },
  bob: {
    publicKeyB64: bob.publicKeyB64,
    publicJwk: bob.publicJwk,
  },
  sharedSecretB64: b64(secret),
  message: {
    plaintext: plaintextText,
    encryptedPayload: messagePayload,
  },
  file: {
    plaintextB64: b64(fileBytes),
    encryptedB64: fileEncrypted,
  },
  fixed: {
    msgIvHex: Buffer.from(fixedMsgIv).toString('hex'),
  },
};

const outPath = resolve(root, 'app/src/test/resources/crypto-vectors.json');
mkdirSync(dirname(outPath), { recursive: true });
writeFileSync(outPath, JSON.stringify(vectors, null, 2));
console.log('Wrote', outPath);
console.log('shared secret:', b64(secret));
