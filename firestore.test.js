const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const CHARLIE_UID = "charlie_789";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("public_profiles").get());
  await assertFails(unauth.collection("conversations").get());
  await assertFails(unauth.collection("calls").get());
  await assertFails(unauth.collection("news_posts").get());
});

test("User accounts: owner CRUD works, cross-user PII read & premium escalation fail", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      online: true,
      privacyLastSeen: "EVERYBODY",
      privacyOnline: "EVERYBODY",
      privacyProfilePhoto: "EVERYBODY",
      notificationsEnabled: true,
      messagePreviewEnabled: true,
      callRingtoneEnabled: true,
      channelAlertsEnabled: true,
      darkThemeEnabled: false,
      languageCode: "en",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob cannot read Alice's private user account (email/phone PII)
  await assertFails(bob.collection("users").doc(ALICE_UID).get());

  // Owner cannot self-promote to premium
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      premium: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Owner can update allowed profile fields preserving createdAt
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Rahman",
      bio: "Hey there!",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      bio: "Future",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Public profiles: signed-in search works, cross-user write fails", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    alice.collection("public_profiles").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      bio: "Available",
      avatarColorHex: "#16A34A",
      online: true,
      updatedAt: now,
    })
  );

  await assertSucceeds(bob.collection("public_profiles").limit(100).get());
  await assertFails(bob.collection("public_profiles").get());
  await assertFails(
    bob.collection("public_profiles").doc(ALICE_UID).update({
      displayName: "Hacked",
      updatedAt: now,
    })
  );
});

test("Conversations & messages: members allowed, non-members denied", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlie = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    alice.collection("conversations").doc("conv_1").set({
      ownerId: ALICE_UID,
      type: "DIRECT",
      title: "Alice & Bob",
      memberUids: [ALICE_UID, BOB_UID],
      adminUids: [ALICE_UID],
      lastMessageText: "",
      lastMessageType: "TEXT",
      lastMessageSenderId: ALICE_UID,
      lastMessageAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    alice
      .collection("conversations")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(charlie.collection("conversations").doc("conv_1").get());

  await assertSucceeds(
    alice
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .set({
        conversationId: "conv_1",
        senderId: ALICE_UID,
        senderName: "Alice",
        memberUids: [ALICE_UID, BOB_UID],
        text: "Assalamu Alaikum!",
        type: "TEXT",
        status: "SENT",
        createdAt: now,
        updatedAt: now,
      })
  );

  await assertSucceeds(
    bob
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(
    charlie
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .get()
  );

  // Bob can react and mark read, but cannot edit Alice's text
  await assertSucceeds(
    bob
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .update({
        reactions: { [BOB_UID]: "❤️" },
        readByUids: [BOB_UID],
        status: "READ",
        updatedAt: new Date(Date.now() - 500),
      })
  );
  await assertFails(
    bob
      .collection("conversations")
      .doc("conv_1")
      .collection("messages")
      .doc("msg_1")
      .update({
        text: "Tampered",
        updatedAt: new Date(Date.now() - 500),
      })
  );
});

test("Calls: participants allowed, terminal status locked, non-participants denied", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlie = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    alice.collection("calls").doc("call_1").set({
      callerId: ALICE_UID,
      callerName: "Alice",
      calleeId: BOB_UID,
      calleeName: "Bob",
      participantUids: [ALICE_UID, BOB_UID],
      type: "VIDEO",
      status: "RINGING",
      durationSeconds: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Large WebRTC SDP offer/answer payloads and ICE candidates must be accepted for participants
  const largeSdp = "v=0\r\n" + "a=candidate:".repeat(850); // ~10 KB
  await assertSucceeds(
    alice.collection("calls").doc("call_1").update({
      sdpOffer: largeSdp,
      updatedAt: new Date(Date.now() - 1200),
    })
  );
  await assertSucceeds(
    bob.collection("calls").doc("call_1").update({
      sdpAnswer: largeSdp,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    alice.collection("calls").doc("call_1").collection("candidates").doc("cand_1").set({
      senderId: ALICE_UID,
      participantUids: [ALICE_UID, BOB_UID],
      sdpMid: "0",
      sdpMLineIndex: 0,
      candidate: "candidate:" + "x".repeat(1200),
      createdAt: new Date(Date.now() - 900),
    })
  );

  await assertFails(charlie.collection("calls").doc("call_1").get());
  await assertSucceeds(
    bob.collection("calls").doc("call_1").update({
      status: "ENDED",
      durationSeconds: 42,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Terminal state lock: ENDED cannot transition back to ACCEPTED
  await assertFails(
    bob.collection("calls").doc("call_1").update({
      status: "ACCEPTED",
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("FCM token up to 400 chars is allowed for owner and denied for non-owner", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      online: true,
      privacyLastSeen: "EVERYBODY",
      privacyOnline: "EVERYBODY",
      privacyProfilePhoto: "EVERYBODY",
      notificationsEnabled: true,
      messagePreviewEnabled: true,
      callRingtoneEnabled: true,
      channelAlertsEnabled: true,
      darkThemeEnabled: false,
      languageCode: "en",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      fcmToken: "t".repeat(350),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bob.collection("users").doc(ALICE_UID).update({
      fcmToken: "hijacked",
      updatedAt: new Date(Date.now() - 300),
    })
  );
});

test("News posts and reports enforce ownership and create-only rules", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    alice.collection("news_posts").doc("post_1").set({
      authorId: ALICE_UID,
      authorName: "Alice",
      category: "Technology",
      feedBucket: "FOR_YOU",
      title: "Welcome to PulseChat",
      summary: "Share updates with your community.",
      viewCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    bob.collection("news_posts").doc("post_1").update({
      viewCount: 1,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bob.collection("news_posts").doc("post_1").update({
      title: "Overwritten",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(
    bob.collection("reports").doc("rep_1").set({
      reporterId: BOB_UID,
      targetId: ALICE_UID,
      targetType: "USER",
      reason: "Spam",
      createdAt: now,
    })
  );
  await assertFails(bob.collection("reports").doc("rep_1").get());
});
