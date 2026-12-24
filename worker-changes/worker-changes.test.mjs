import test from "node:test";
import assert from "node:assert/strict";
import { buildFcmMessage } from "./push.js";

test("call push is data-only, high priority, ttl 60s and contains no PII", () => {
  const msg = buildFcmMessage("tok", {
    type: "call",
    chat_number: "12345678",
    room_id: "room-1",
    message_id: "m-1",
    sender_name: "Alice",
    title: "Eingehender Anruf",
    body: "geheimer Text",
  }).message;
  assert.equal(msg.notification, undefined);
  assert.equal(msg.android.notification, undefined);
  assert.equal(msg.android.priority, "high");
  assert.equal(msg.android.ttl, "60s");
  assert.deepEqual(Object.keys(msg.data).sort(), ["message_id", "room_id", "type"]);
  for (const value of Object.values(msg.data)) assert.equal(typeof value, "string");
  assert.equal(msg.data.type, "call");
  assert.equal(JSON.stringify(msg).includes("Alice"), false);
  assert.equal(JSON.stringify(msg).includes("12345678"), false);
  assert.equal(JSON.stringify(msg).includes("geheimer Text"), false);
  assert.equal(Object.keys(msg.data).includes("sdp"), false);
  assert.equal(Object.keys(msg.data).includes("callId"), false);
});

test("message push keeps generic notification + data with aegis_messages channel", () => {
  const msg = buildFcmMessage("tok", {
    type: "message",
    chat_number: "12345678",
    room_id: "room-1",
    message_id: "m-2",
    sender_name: "Alice",
    title: "Alice",
    body: "Hallo geheim",
  }).message;
  assert.equal(msg.notification.title, "SQUALL");
  assert.equal(msg.notification.body, "Neue Nachricht");
  assert.equal(msg.android.notification.channel_id, "aegis_messages");
  assert.deepEqual(Object.keys(msg.data).sort(), ["message_id", "room_id", "type"]);
  assert.equal(JSON.stringify(msg).includes("Alice"), false);
  assert.equal(JSON.stringify(msg).includes("12345678"), false);
  assert.equal(JSON.stringify(msg).includes("Hallo geheim"), false);
});
