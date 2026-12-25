"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const {
  buildMessagePreview,
  buildHealthPayload,
  handleMessageCreated,
  handleCallCreated,
  handleCallUpdated,
} = require("../pushLogic");

function makeFakeDb(docs = {}) {
  const updates = [];
  const makeDocRef = (path) => ({
    async get() {
      if (Object.prototype.hasOwnProperty.call(docs, path)) {
        return { exists: true, data: () => docs[path] };
      }
      return { exists: false, data: () => undefined };
    },
    async update(patch) {
      updates.push({ path, patch });
    },
    collection(sub) {
      return {
        doc(id) {
          return makeDocRef(`${path}/${sub}/${id}`);
        },
      };
    },
  });
  return {
    updates,
    collection(name) {
      return {
        doc(id) {
          return makeDocRef(`${name}/${id}`);
        },
      };
    },
  };
}

const fakeFieldValue = { serverTimestamp: () => "__SERVER_TS__" };

test("buildMessagePreview formats text, media captions, audio, voice, files, GIF, and links", () => {
  assert.equal(buildMessagePreview({ type: "TEXT", text: "Hello!" }), "Hello!");
  assert.equal(buildMessagePreview({ type: "IMAGE", text: "" }), "Photo");
  assert.equal(buildMessagePreview({ type: "IMAGE", text: "Beach" }), "Photo: Beach");
  assert.equal(buildMessagePreview({ type: "VIDEO", text: "" }), "Video");
  assert.equal(buildMessagePreview({ type: "VIDEO", text: "Clip" }), "Video: Clip");
  assert.equal(buildMessagePreview({ type: "VOICE", text: "" }), "Voice message");
  assert.equal(buildMessagePreview({ type: "AUDIO", text: "" }), "Audio file");
  assert.equal(buildMessagePreview({ type: "FILE", fileName: "notes.pdf" }), "notes.pdf");
  assert.equal(buildMessagePreview({ type: "FILE", fileName: "" }), "Document");
  assert.equal(buildMessagePreview({ type: "GIF", text: "" }), "GIF");
  assert.equal(buildMessagePreview({ type: "LINK", text: "" }), "Link");
});

test("buildHealthPayload confirms Gen 2 ADC mode with zero service account key requirement", () => {
  const payload = buildHealthPayload({
    projectId: "loveflew",
    databaseId: "ai-studio-android-pulsecha-89b492d2-a0cd-4be4-8d8d-6f7f12eb575e",
    region: "us-central1",
  });
  assert.equal(payload.ok, true);
  assert.equal(payload.mode, "firebase-functions-gen2-adc");
  assert.equal(payload.authMode, "application-default-credentials");
  assert.equal(payload.requiresServiceAccountKey, false);
  assert.equal(payload.oneSignalRequired, false);
  assert.deepEqual(payload.triggers, ["onMessageCreated", "onCallCreated", "onCallUpdated"]);
});

test("handleMessageCreated excludes sender, skips blocked/muted/disabled, masks preview, includes chatId, and clears stale tokens", async () => {
  const nowMs = 1_700_000_000_000;
  const db = makeFakeDb({
    "conversations/grp_1": {
      type: "GROUP",
      title: "Team Chat",
      memberUids: ["alice", "bob", "carol", "dave", "eve", "frank", "grace"],
    },
    "users/bob": { fcmToken: "tok-bob", notificationsEnabled: true, messagePreviewEnabled: true },
    "users/carol": { fcmToken: "tok-carol", notificationsEnabled: true, messagePreviewEnabled: false },
    "users/dave": { fcmToken: "tok-dave", notificationsEnabled: true },
    "users/dave/chat_prefs/grp_1": { muted: true },
    "users/eve": { fcmToken: "tok-eve", notificationsEnabled: true },
    "users/eve/blocked/alice": { blockedUserId: "alice" },
    "users/frank": { fcmToken: "tok-frank", notificationsEnabled: false },
    "users/grace": { fcmToken: "tok-grace-stale", notificationsEnabled: true },
  });

  const sent = [];
  const messaging = {
    async send(msg) {
      if (msg.token === "tok-grace-stale") {
        const err = new Error("Not registered");
        err.code = "messaging/registration-token-not-registered";
        throw err;
      }
      sent.push(msg);
    },
  };

  const result = await handleMessageCreated({
    db,
    messaging,
    fieldValue: fakeFieldValue,
    conversationId: "grp_1",
    messageId: "msg_42",
    message: {
      senderId: "alice",
      senderName: "Alice",
      senderPhotoUrl: "https://res.cloudinary.com/demo/alice.jpg",
      type: "IMAGE",
      text: "Sunset",
      silent: false,
      deleted: false,
      createdAt: nowMs,
    },
    nowMs,
  });

  assert.equal(result.sentCount, 2);
  assert.equal(result.skippedCount, 3);
  assert.equal(result.failedCount, 1);
  assert.equal(sent.length, 2);

  const bobMsg = sent.find((m) => m.token === "tok-bob");
  const carolMsg = sent.find((m) => m.token === "tok-carol");
  assert.ok(bobMsg);
  assert.ok(carolMsg);

  assert.equal(bobMsg.android.priority, "high");
  assert.equal(bobMsg.android.collapseKey, "msg_42");
  assert.equal(bobMsg.data.type, "new_message");
  assert.equal(bobMsg.data.conversationId, "grp_1");
  assert.equal(bobMsg.data.chatId, "grp_1");
  assert.equal(bobMsg.data.senderId, "alice");
  assert.equal(bobMsg.data.senderName, "Alice");
  assert.equal(bobMsg.data.body, "Photo: Sunset");
  assert.equal(bobMsg.data.senderPhotoUrl, "https://res.cloudinary.com/demo/alice.jpg");

  assert.equal(carolMsg.data.body, "New message");
  assert.equal(carolMsg.data.senderPhotoUrl, "");

  assert.equal(db.updates.length, 1);
  assert.equal(db.updates[0].path, "users/grace");
  assert.equal(db.updates[0].patch.fcmToken, "");

  // Deleted messages never notify
  const deletedRes = await handleMessageCreated({
    db,
    messaging,
    fieldValue: fakeFieldValue,
    conversationId: "grp_1",
    messageId: "msg_del",
    message: { senderId: "alice", deleted: true },
    nowMs,
  });
  assert.equal(deletedRes.sentCount, 0);
  assert.equal(deletedRes.reason, "message_deleted");
});

test("handleCallCreated enforces RINGING, TTL, blocked users, and ringtone preference", async () => {
  const nowMs = 1_700_000_000_000;
  const sent = [];
  const messaging = { async send(msg) { sent.push(msg); } };

  const blockedDb = makeFakeDb({
    "users/bob": { fcmToken: "tok-bob", notificationsEnabled: true, callRingtoneEnabled: false },
    "users/bob/blocked/alice": { blockedUserId: "alice" },
  });
  const blockedRes = await handleCallCreated({
    db: blockedDb,
    messaging,
    fieldValue: fakeFieldValue,
    callId: "call_1",
    call: { callerId: "alice", calleeId: "bob", status: "RINGING", type: "VIDEO", createdAt: nowMs },
    nowMs,
  });
  assert.equal(blockedRes.skipped, true);
  assert.equal(blockedRes.reason, "caller_blocked");
  assert.equal(sent.length, 0);

  const okDb = makeFakeDb({
    "users/bob": { fcmToken: "tok-bob", notificationsEnabled: true, callRingtoneEnabled: false },
  });
  const expiredRes = await handleCallCreated({
    db: okDb,
    messaging,
    fieldValue: fakeFieldValue,
    callId: "call_old",
    call: { callerId: "alice", calleeId: "bob", status: "RINGING", type: "AUDIO", createdAt: nowMs - 120_000 },
    nowMs,
  });
  assert.equal(expiredRes.reason, "call_expired");

  const okRes = await handleCallCreated({
    db: okDb,
    messaging,
    fieldValue: fakeFieldValue,
    callId: "call_2",
    call: {
      callerId: "alice",
      callerName: "Alice",
      callerPhotoUrl: "https://res.cloudinary.com/demo/alice.jpg",
      calleeId: "bob",
      status: "RINGING",
      type: "VIDEO",
      createdAt: nowMs,
    },
    nowMs,
  });
  assert.equal(okRes.sent, true);
  assert.equal(okRes.playRingtone, false);
  assert.equal(sent.length, 1);
  assert.equal(sent[0].android.priority, "high");
  assert.equal(sent[0].data.type, "incoming_call");
  assert.equal(sent[0].data.callId, "call_2");
  assert.equal(sent[0].data.callType, "VIDEO");
  assert.equal(sent[0].data.playRingtone, "false");
  assert.equal(sent[0].data.callerPhotoUrl, "https://res.cloudinary.com/demo/alice.jpg");
});

test("handleCallUpdated handles OUTGOING->RINGING, ACCEPTED dismiss, and REJECTED notifying both sides", async () => {
  const nowMs = 1_700_000_000_000;
  const sent = [];
  const messaging = { async send(msg) { sent.push(msg); } };
  const db = makeFakeDb({
    "users/alice": { fcmToken: "tok-alice", notificationsEnabled: true },
    "users/bob": { fcmToken: "tok-bob", notificationsEnabled: true, callRingtoneEnabled: true },
  });

  // OUTGOING -> RINGING triggers incoming_call
  const r1 = await handleCallUpdated({
    db,
    messaging,
    fieldValue: fakeFieldValue,
    callId: "c1",
    before: { status: "OUTGOING" },
    after: { callerId: "alice", calleeId: "bob", callerName: "Alice", status: "RINGING", type: "AUDIO", createdAt: nowMs },
    nowMs,
  });
  assert.equal(r1.action, "incoming_call");
  assert.equal(r1.sentCount, 1);
  assert.equal(sent[0].token, "tok-bob");
  assert.equal(sent[0].data.type, "incoming_call");

  // RINGING -> ACCEPTED dismisses callee ringing notification only
  sent.length = 0;
  const r2 = await handleCallUpdated({
    db,
    messaging,
    fieldValue: fakeFieldValue,
    callId: "c1",
    before: { status: "RINGING" },
    after: { callerId: "alice", calleeId: "bob", status: "ACCEPTED" },
    nowMs,
  });
  assert.equal(r2.action, "call_cancelled");
  assert.equal(r2.sentCount, 1);
  assert.equal(sent[0].token, "tok-bob");
  assert.equal(sent[0].data.status, "ACCEPTED");

  // RINGING -> REJECTED notifies both callee and caller
  sent.length = 0;
  const r3 = await handleCallUpdated({
    db,
    messaging,
    fieldValue: fakeFieldValue,
    callId: "c1",
    before: { status: "RINGING" },
    after: { callerId: "alice", calleeId: "bob", status: "REJECTED" },
    nowMs,
  });
  assert.equal(r3.action, "call_cancelled");
  assert.equal(r3.sentCount, 2);
  assert.deepEqual(sent.map((m) => m.token).sort(), ["tok-alice", "tok-bob"]);
  assert.ok(sent.every((m) => m.data.type === "call_cancelled" && m.data.status === "REJECTED"));
});
