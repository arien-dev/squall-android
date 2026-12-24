/**
 * Worker change (SQUALL-Messenger / src/push.js).
 * Merge this buildFcmMessage into the existing push.js and export it for tests.
 *
 * Privacy-preserving push (December 2026 security update):
 * - Only type, room_id and message_id are sent in FCM data.
 * - No sender names, chat numbers, message texts, titles or bodies are ever included.
 * - Notification title/body are always generic ("SQUALL" / "Neue Nachricht" / "Eingehender Anruf").
 * - Call pushes are DATA-ONLY (no notification / android.notification block) so Android
 *   receives onMessageReceived even when killed/backgrounded and posts a CallStyle notification.
 */
export function buildFcmMessage(token, payloadObj) {
  const payload = payloadObj || {};
  const rawType = String(payload.type || "message").toLowerCase();
  const type = ["message", "call", "support"].includes(rawType) ? rawType : "message";
  const data = {
    type,
    room_id: String(payload.room_id ?? ""),
    message_id: String(payload.message_id ?? ""),
  };
  if (type === "call") {
    return {
      message: {
        token,
        data,
        android: { priority: "high", ttl: "60s" },
      },
    };
  }
  return {
    message: {
      token,
      notification: {
        title: "SQUALL",
        body: "Neue Nachricht",
      },
      data,
      android: {
        priority: "high",
        notification: { channel_id: "aegis_messages" },
      },
    },
  };
}
