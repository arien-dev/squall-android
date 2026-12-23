import test from "node:test";
import assert from "node:assert/strict";
import { buildFcmMessage } from "./push.js";
import { buildExpectedOrigins } from "./passkey-origins.js";

test("call push is data-only, high priority, ttl 60s and all strings", () => {
  const msg = buildFcmMessage("tok", {
    type: "call",
    chat_number: "12345678",
    room_id: "room-1",
    message_id: "m-1",
    sender_name: "Alice",
    title: "Eingehender Anruf",
    body: "",
  }).message;
  assert.equal(msg.notification, undefined);
  assert.equal(msg.android.notification, undefined);
  assert.equal(msg.android.priority, "high");
  assert.equal(msg.android.ttl, "60s");
  assert.deepEqual(Object.keys(msg.data).sort(), [
    "body", "chat_number", "message_id", "room_id", "sender_name", "title", "type",
  ]);
  for (const value of Object.values(msg.data)) assert.equal(typeof value, "string");
  assert.equal(msg.data.type, "call");
  assert.equal(msg.data.sender_name, "Alice");
  // No plaintext message / SDP / call id added.
  assert.equal(Object.keys(msg.data).includes("sdp"), false);
  assert.equal(Object.keys(msg.data).includes("callId"), false);
});

test("message push keeps notification + data with aegis_messages channel", () => {
  const msg = buildFcmMessage("tok", {
    type: "message",
    chat_number: "12345678",
    room_id: "room-1",
    message_id: "m-2",
    title: "SQUALL",
    body: "Neue Nachricht",
  }).message;
  assert.equal(msg.notification.title, "SQUALL");
  assert.equal(msg.notification.body, "Neue Nachricht");
  assert.equal(msg.android.notification.channel_id, "aegis_messages");
  assert.equal(msg.data.type, "message");
  assert.equal(msg.data.chat_number, "12345678");
});

test("passkey origin allowlist accepts web + android hash and rejects garbage", () => {
  const hash = "android:apk-key-hash:AbCdEf0123456789_-";
  const origins = buildExpectedOrigins("https://squall.arien-dev.de/", `${hash}, https://evil.example, android:apk-key-hash:bad dot`);
  assert.deepEqual(origins, ["https://squall.arien-dev.de", hash]);
  assert.deepEqual(buildExpectedOrigins("https://squall.arien-dev.de", ""), ["https://squall.arien-dev.de"]);
  assert.deepEqual(buildExpectedOrigins("", ""), []);
});
