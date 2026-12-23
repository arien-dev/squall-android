/**
 * Worker change 3.3.1 (SQUALL-Messenger / src/push.js).
 * Merge this buildFcmMessage into the existing push.js and export it for tests.
 *
 * Call pushes are DATA-ONLY (no notification / android.notification block) so the
 * Android app receives onMessageReceived even when killed/backgrounded and can post
 * a CallStyle notification with fullScreenIntent. Every data value is a string.
 */
export function buildFcmMessage(token, payloadObj) {
  const payload = payloadObj || {};
  const type = payload.type || "message";
  if (type === "call") {
    return {
      message: {
        token,
        data: {
          type: "call",
          chat_number: String(payload.chat_number ?? ""),
          room_id: String(payload.room_id ?? ""),
          message_id: String(payload.message_id ?? ""),
          sender_name: String(payload.sender_name ?? ""),
          title: String(payload.title ?? ""),
          body: String(payload.body ?? ""),
        },
        android: { priority: "high", ttl: "60s" },
      },
    };
  }
  return {
    message: {
      token,
      notification: {
        title: String(payload.title ?? "SQUALL"),
        body: String(payload.body ?? ""),
      },
      data: {
        type: String(type),
        chat_number: String(payload.chat_number ?? ""),
        room_id: String(payload.room_id ?? ""),
        message_id: String(payload.message_id ?? ""),
        title: String(payload.title ?? ""),
        body: String(payload.body ?? ""),
      },
      android: {
        priority: "high",
        notification: { channel_id: "aegis_messages" },
      },
    },
  };
}
