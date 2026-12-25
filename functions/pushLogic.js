"use strict";

const CALL_TTL_SECONDS = 60;
const CALL_TTL_GRACE_MS = 65_000;
const MAX_RECIPIENTS_PER_MESSAGE = 100;
const RECIPIENT_BATCH_SIZE = 10;

function isInvalidTokenError(err) {
  const code = err?.code || "";
  return (
    code === "messaging/registration-token-not-registered" ||
    code === "messaging/invalid-registration-token"
  );
}

function buildMessagePreview({ type = "TEXT", text = "", fileName = "" } = {}) {
  const cleanText = String(text || "").trim();
  const cleanFile = String(fileName || "").trim();
  let preview = cleanText;
  if (!preview) {
    preview =
      type === "IMAGE" ? "Photo"
        : type === "VIDEO" ? "Video"
        : type === "VOICE" ? "Voice message"
        : type === "AUDIO" ? "Audio file"
        : type === "FILE" ? (cleanFile || "Document")
        : type === "GIF" ? "GIF"
        : type === "LINK" ? "Link"
        : "New message";
  } else if (type === "IMAGE") {
    preview = `Photo: ${cleanText}`;
  } else if (type === "VIDEO") {
    preview = `Video: ${cleanText}`;
  }
  return preview.slice(0, 180);
}

function toMillis(ts, fallbackMs) {
  if (ts && typeof ts.toMillis === "function") return ts.toMillis();
  if (typeof ts === "number" && Number.isFinite(ts) && ts > 0) return ts;
  return fallbackMs;
}

function safeHttpsUrl(raw) {
  const s = String(raw || "").trim();
  return s.startsWith("https://") ? s.slice(0, 600) : "";
}

async function sendFcmSafely({ db, messaging, fieldValue, targetUid, message }) {
  try {
    await messaging.send(message);
    return { sent: true, clearedToken: false };
  } catch (err) {
    if (isInvalidTokenError(err) && targetUid) {
      await db.collection("users").doc(targetUid).update({
        fcmToken: "",
        updatedAt: fieldValue.serverTimestamp(),
      }).catch(() => {});
      return { sent: false, clearedToken: true };
    }
    return { sent: false, clearedToken: false, error: err?.message || String(err) };
  }
}

async function isBlocked(db, ownerUid, senderUid) {
  if (!ownerUid || !senderUid) return false;
  const snap = await db.collection("users").doc(ownerUid).collection("blocked").doc(senderUid).get();
  return snap.exists === true;
}

async function handleMessageCreated({
  db,
  messaging,
  fieldValue,
  conversationId,
  messageId,
  message,
  nowMs = Date.now(),
}) {
  if (!conversationId || !messageId || !message) {
    return { sentCount: 0, skippedCount: 0, failedCount: 0, reason: "invalid_input" };
  }
  if (message.deleted === true) {
    return { sentCount: 0, skippedCount: 0, failedCount: 0, reason: "message_deleted" };
  }
  const senderId = String(message.senderId || "").trim();
  if (!senderId) {
    return { sentCount: 0, skippedCount: 0, failedCount: 0, reason: "missing_sender" };
  }

  const convSnap = await db.collection("conversations").doc(conversationId).get();
  const conv = convSnap.exists ? (convSnap.data() || {}) : {};
  const convMembers = Array.isArray(conv.memberUids) ? conv.memberUids : [];
  const msgMembers = Array.isArray(message.memberUids) ? message.memberUids : [];
  const memberUids = Array.from(new Set(convMembers.length > 0 ? convMembers : msgMembers))
    .filter((u) => typeof u === "string" && u.trim().length > 0);

  const recipients = memberUids.filter((uid) => uid !== senderId).slice(0, MAX_RECIPIENTS_PER_MESSAGE);
  if (recipients.length === 0) {
    return { sentCount: 0, skippedCount: 0, failedCount: 0, reason: "no_recipients" };
  }

  const conversationType = String(conv.type || "DIRECT");
  const conversationTitle = String(conv.title || "PulseChat").slice(0, 80);
  const senderName = String(message.senderName || "New message").slice(0, 80);
  const senderPhotoUrl = safeHttpsUrl(message.senderPhotoUrl);
  const displayTitle = conversationType === "DIRECT" ? senderName : conversationTitle;
  const previewText = buildMessagePreview({
    type: String(message.type || "TEXT"),
    text: message.text,
    fileName: message.fileName,
  });
  const silent = message.silent === true;
  const createdAtMillis = toMillis(message.createdAt, nowMs);

  let sentCount = 0;
  let skippedCount = 0;
  let failedCount = 0;

  for (let i = 0; i < recipients.length; i += RECIPIENT_BATCH_SIZE) {
    const batch = recipients.slice(i, i + RECIPIENT_BATCH_SIZE);
    const results = await Promise.all(
      batch.map(async (recipientId) => {
        const [userSnap, prefSnap, blocked] = await Promise.all([
          db.collection("users").doc(recipientId).get(),
          db.collection("users").doc(recipientId).collection("chat_prefs").doc(conversationId).get(),
          isBlocked(db, recipientId, senderId),
        ]);
        if (blocked || !userSnap.exists) return "skipped";

        const user = userSnap.data() || {};
        const fcmToken = String(user.fcmToken || "").trim();
        if (!fcmToken) return "skipped";
        if (user.notificationsEnabled === false) return "skipped";
        if (conversationType === "CHANNEL" && user.channelAlertsEnabled === false) return "skipped";
        if (prefSnap.exists && prefSnap.data()?.muted === true) return "skipped";

        const includePreview = user.messagePreviewEnabled !== false;
        const body = includePreview ? previewText : "New message";
        const avatar = includePreview ? senderPhotoUrl : "";

        const res = await sendFcmSafely({
          db,
          messaging,
          fieldValue,
          targetUid: recipientId,
          message: {
            token: fcmToken,
            android: {
              priority: conversationType === "CHANNEL" ? "normal" : "high",
              ttl: 86_400 * 1000,
              collapseKey: String(messageId).slice(0, 64),
            },
            data: {
              type: "new_message",
              messageId: String(messageId),
              conversationId: String(conversationId),
              chatId: String(conversationId),
              conversationType,
              conversationTitle,
              senderId,
              senderName,
              senderPhotoUrl: avatar,
              title: displayTitle,
              body,
              silent: silent ? "true" : "false",
              createdAtMillis: String(createdAtMillis),
            },
          },
        });
        return res.sent ? "sent" : "failed";
      })
    );

    for (const r of results) {
      if (r === "sent") sentCount++;
      else if (r === "skipped") skippedCount++;
      else failedCount++;
    }
  }

  return { sentCount, skippedCount, failedCount, provider: "fcm_functions_gen2_adc" };
}

async function handleCallCreated({
  db,
  messaging,
  fieldValue,
  callId,
  call,
  nowMs = Date.now(),
}) {
  if (!callId || !call || call.status !== "RINGING") {
    return { sent: false, skipped: true, reason: "not_ringing" };
  }
  const callerId = String(call.callerId || "").trim();
  const calleeId = String(call.calleeId || "").trim();
  if (!calleeId || calleeId === callerId) {
    return { sent: false, skipped: true, reason: "invalid_recipient" };
  }

  const createdAtMillis = toMillis(call.createdAt, nowMs);
  if (nowMs - createdAtMillis > CALL_TTL_GRACE_MS) {
    return { sent: false, skipped: true, reason: "call_expired" };
  }

  const [calleeSnap, blocked] = await Promise.all([
    db.collection("users").doc(calleeId).get(),
    isBlocked(db, calleeId, callerId),
  ]);
  if (blocked) {
    return { sent: false, skipped: true, reason: "caller_blocked" };
  }
  if (!calleeSnap.exists) {
    return { sent: false, skipped: true, reason: "callee_missing" };
  }

  const callee = calleeSnap.data() || {};
  const fcmToken = String(callee.fcmToken || "").trim();
  if (!fcmToken || callee.notificationsEnabled === false) {
    return { sent: false, skipped: true, reason: "callee_notifications_unavailable" };
  }

  const playRingtone = callee.callRingtoneEnabled !== false;
  const res = await sendFcmSafely({
    db,
    messaging,
    fieldValue,
    targetUid: calleeId,
    message: {
      token: fcmToken,
      android: {
        priority: "high",
        ttl: CALL_TTL_SECONDS * 1000,
      },
      data: {
        type: "incoming_call",
        callId: String(callId),
        callerId,
        callerName: String(call.callerName || "Incoming call").slice(0, 80),
        callerPhotoUrl: safeHttpsUrl(call.callerPhotoUrl),
        calleeId,
        callType: String(call.type || "AUDIO"),
        createdAtMillis: String(createdAtMillis),
        playRingtone: playRingtone ? "true" : "false",
      },
    },
  });

  return { sent: res.sent, clearedToken: res.clearedToken, playRingtone, provider: "fcm_functions_gen2_adc" };
}

async function handleCallUpdated({
  db,
  messaging,
  fieldValue,
  callId,
  before,
  after,
  nowMs = Date.now(),
}) {
  if (!callId || !before || !after) {
    return { sentCount: 0, skipped: true, reason: "invalid_input" };
  }

  // Cover calls that transition into RINGING after creation
  if (before.status !== "RINGING" && after.status === "RINGING") {
    const incoming = await handleCallCreated({ db, messaging, fieldValue, callId, call: after, nowMs });
    return { sentCount: incoming.sent ? 1 : 0, action: "incoming_call", incoming };
  }

  if (before.status === "RINGING" && after.status !== "RINGING") {
    const status = String(after.status || "ENDED");
    const targets = new Set();
    if (after.calleeId) targets.add(String(after.calleeId));
    if (after.callerId && (status === "REJECTED" || status === "MISSED")) {
      targets.add(String(after.callerId));
    }

    let sentCount = 0;
    await Promise.all(
      Array.from(targets).map(async (uid) => {
        const snap = await db.collection("users").doc(uid).get();
        const fcmToken = snap.exists ? String(snap.data()?.fcmToken || "").trim() : "";
        if (!fcmToken) return;
        const res = await sendFcmSafely({
          db,
          messaging,
          fieldValue,
          targetUid: uid,
          message: {
            token: fcmToken,
            android: {
              priority: "high",
              ttl: 30_000,
            },
            data: {
              type: "call_cancelled",
              callId: String(callId),
              status,
            },
          },
        });
        if (res.sent) sentCount++;
      })
    );
    return { sentCount, action: "call_cancelled", status, targets: Array.from(targets) };
  }

  return { sentCount: 0, skipped: true, reason: "no_status_transition" };
}

function buildHealthPayload({ projectId, databaseId, region }) {
  return {
    ok: true,
    mode: "firebase-functions-gen2-adc",
    authMode: "application-default-credentials",
    requiresServiceAccountKey: false,
    projectId: String(projectId || ""),
    databaseId: String(databaseId || ""),
    region: String(region || "us-central1"),
    pushProvider: "fcm",
    oneSignalRequired: false,
    triggers: ["onMessageCreated", "onCallCreated", "onCallUpdated"],
    endpoints: ["health", "cloudinarySignature", "turnCredentials"],
  };
}

module.exports = {
  CALL_TTL_SECONDS,
  buildMessagePreview,
  buildHealthPayload,
  isInvalidTokenError,
  handleMessageCreated,
  handleCallCreated,
  handleCallUpdated,
};
