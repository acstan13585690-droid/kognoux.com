import { test } from "node:test";
import assert from "node:assert/strict";
import {
  clearCachesForTests,
  handleRequest,
  sanitizeFolder,
  sha1Hex,
} from "../src/index.mjs";

function toB64Url(input) {
  const bytes = typeof input === "string" ? new TextEncoder().encode(input) : input;
  let bin = "";
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

async function createTestKeyPairAndToken({ projectId = "loveflew", uid = "alice_1", expOffsetSec = 3600 } = {}) {
  const kp = await crypto.subtle.generateKey(
    {
      name: "RSASSA-PKCS1-v1_5",
      modulusLength: 2048,
      publicExponent: new Uint8Array([1, 0, 1]),
      hash: "SHA-256",
    },
    true,
    ["sign", "verify"]
  );
  const pubJwk = await crypto.subtle.exportKey("jwk", kp.publicKey);
  pubJwk.kid = "test-kid-1";

  const nowSec = Math.floor(Date.now() / 1000);
  const header = toB64Url(JSON.stringify({ alg: "RS256", typ: "JWT", kid: "test-kid-1" }));
  const payload = toB64Url(
    JSON.stringify({
      aud: projectId,
      iss: `https://securetoken.google.com/${projectId}`,
      sub: uid,
      iat: nowSec - 10,
      exp: nowSec + expOffsetSec,
    })
  );
  const signingInput = `${header}.${payload}`;
  const sig = new Uint8Array(
    await crypto.subtle.sign("RSASSA-PKCS1-v1_5", kp.privateKey, new TextEncoder().encode(signingInput))
  );
  return { token: `${signingInput}.${toB64Url(sig)}`, jwks: [pubJwk], nowSec };
}

test("GET /health reports flags without leaking any secret values", async () => {
  const resp = await handleRequest(new Request("https://worker.test/health"), {
    FIREBASE_PROJECT_ID: "loveflew",
    CLOUDINARY_CLOUD_NAME: "demo",
    CLOUDINARY_API_KEY: "key",
    CLOUDINARY_API_SECRET: "super-secret-value",
  });
  assert.equal(resp.status, 200);
  const text = await resp.text();
  assert.ok(!text.includes("super-secret-value"));
  const data = JSON.parse(text);
  assert.equal(data.cloudinaryConfigured, true);
  assert.deepEqual(data.cloudinaryFlags, { cloudName: true, apiKey: true, apiSecret: true });
  assert.equal(data.onesignalConfigured, false);
  assert.deepEqual(data.onesignalFlags, { appId: false, restApiKey: false });
  assert.equal(data.fcmConfigured, false);
  assert.equal(data.messagePushProvider, "unconfigured");
  assert.equal(data.callPushProvider, "unconfigured");
  assert.equal(data.turnConfigured, false);

  const partialResp = await handleRequest(new Request("https://worker.test/health"), {
    FIREBASE_PROJECT_ID: "loveflew",
    CLOUDINARY_CLOUD_NAME: "demo",
    CLOUDINARY_API_KEY: "   ",
    ONESIGNAL_APP_ID: "11111111-2222-3333-4444-555555555555",
    ONESIGNAL_REST_API_KEY: "os-secret-value",
    FIREBASE_SERVICE_ACCOUNT_JSON: "{}",
  });
  const partialText = await partialResp.text();
  assert.ok(!partialText.includes("os-secret-value"));
  const partialData = JSON.parse(partialText);
  assert.equal(partialData.cloudinaryConfigured, false);
  assert.deepEqual(partialData.cloudinaryFlags, { cloudName: true, apiKey: false, apiSecret: false });
  assert.equal(partialData.onesignalConfigured, true);
  assert.deepEqual(partialData.onesignalFlags, { appId: true, restApiKey: true });
  assert.equal(partialData.fcmConfigured, true);
  assert.equal(partialData.messagePushProvider, "onesignal");
  assert.equal(partialData.callPushProvider, "fcm");

  const fcmOnlyResp = await handleRequest(new Request("https://worker.test/health"), {
    FIREBASE_PROJECT_ID: "loveflew",
    FIREBASE_SERVICE_ACCOUNT_JSON: "{}",
  });
  const fcmOnlyData = JSON.parse(await fcmOnlyResp.text());
  assert.equal(fcmOnlyData.onesignalConfigured, false);
  assert.equal(fcmOnlyData.fcmConfigured, true);
  assert.equal(fcmOnlyData.messagePushProvider, "fcm_fallback");
  assert.equal(fcmOnlyData.callPushProvider, "fcm");
});

test("POST /cloudinary-signature verifies Firebase ID token, sanitizes folder, and computes exact SHA-1", async () => {
  clearCachesForTests();
  const { token, jwks, nowSec } = await createTestKeyPairAndToken({ uid: "alice_1" });
  const env = {
    FIREBASE_PROJECT_ID: "loveflew",
    CLOUDINARY_CLOUD_NAME: "mycloud",
    CLOUDINARY_API_KEY: "123456",
    CLOUDINARY_API_SECRET: "my-secret",
  };

  // Missing token rejected
  const unauth = await handleRequest(
    new Request("https://worker.test/cloudinary-signature", { method: "POST" }),
    env,
    { jwks, nowSec }
  );
  assert.equal(unauth.status, 401);

  // Valid token + malicious folder injection sanitized
  const resp = await handleRequest(
    new Request("https://worker.test/cloudinary-signature", {
      method: "POST",
      headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ folder: "pulsechat/../avatars&evil=1" }),
    }),
    env,
    { jwks, nowSec }
  );
  assert.equal(resp.status, 200);
  const data = await resp.json();
  assert.equal(data.folder, "pulsechat/avatarsevil1");
  assert.equal(data.cloud_name, "mycloud");
  assert.equal(data.api_key, "123456");
  const expected = await sha1Hex(`folder=${data.folder}&timestamp=${data.timestamp}my-secret`);
  assert.equal(data.signature, expected);
  assert.equal(sanitizeFolder("  /../../ "), "pulsechat");
});

test("Expired or wrong-audience JWT is rejected with 401", async () => {
  const expired = await createTestKeyPairAndToken({ expOffsetSec: -60 });
  const r1 = await handleRequest(
    new Request("https://worker.test/turn-credentials", {
      headers: { Authorization: `Bearer ${expired.token}` },
    }),
    { FIREBASE_PROJECT_ID: "loveflew" },
    { jwks: expired.jwks, nowSec: expired.nowSec }
  );
  assert.equal(r1.status, 401);

  const wrongAud = await createTestKeyPairAndToken({ projectId: "other-project" });
  const r2 = await handleRequest(
    new Request("https://worker.test/turn-credentials", {
      headers: { Authorization: `Bearer ${wrongAud.token}` },
    }),
    { FIREBASE_PROJECT_ID: "loveflew" },
    { jwks: wrongAud.jwks, nowSec: wrongAud.nowSec }
  );
  assert.equal(r2.status, 401);
});

test("/turn-credentials returns STUN fallback when unconfigured and HMAC creds when configured", async () => {
  const { token, jwks, nowSec } = await createTestKeyPairAndToken({ uid: "bob_2" });

  const fallbackResp = await handleRequest(
    new Request("https://worker.test/turn-credentials", {
      headers: { Authorization: `Bearer ${token}` },
    }),
    { FIREBASE_PROJECT_ID: "loveflew" },
    { jwks, nowSec }
  );
  const fallback = await fallbackResp.json();
  assert.equal(fallback.stunOnly, true);
  assert.equal(fallback.iceServers.length, 2);

  const hmacResp = await handleRequest(
    new Request("https://worker.test/turn-credentials", {
      headers: { Authorization: `Bearer ${token}` },
    }),
    {
      FIREBASE_PROJECT_ID: "loveflew",
      TURN_URLS: "turn:turn.example.com:3478?transport=udp,turns:turn.example.com:5349?transport=tcp",
      TURN_STATIC_AUTH_SECRET: "shared-secret",
    },
    { jwks, nowSec }
  );
  const hmac = await hmacResp.json();
  assert.equal(hmac.stunOnly, false);
  const relay = hmac.iceServers.at(-1);
  assert.equal(relay.urls.length, 2);
  assert.equal(relay.username, `${nowSec + 3600}:bob_2`);
  assert.ok(relay.credential.length > 10);
});

test("POST /call-notify authorizes call participants and dispatches FCM HTTP v1 to callee only", async () => {
  const alice = await createTestKeyPairAndToken({ uid: "alice_1" });
  const intruder = await createTestKeyPairAndToken({ uid: "charlie_3" });
  const sentMessages = [];
  const env = {
    FIREBASE_PROJECT_ID: "loveflew",
    FIRESTORE_DATABASE_ID: "ai-studio-android-pulsecha-89b492d2-a0cd-4be4-8d8d-6f7f12eb575e",
    FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "sa@test", private_key: "stub" }),
  };

  const mockFetch = async (url, init) => {
    if (url.includes("/documents/calls/call_99")) {
      return new Response(
        JSON.stringify({
          fields: {
            callerId: { stringValue: "alice_1" },
            calleeId: { stringValue: "bob_2" },
            callerName: { stringValue: "Alice" },
            type: { stringValue: "VIDEO" },
            status: { stringValue: "RINGING" },
            participantUids: {
              arrayValue: { values: [{ stringValue: "alice_1" }, { stringValue: "bob_2" }] },
            },
            createdAt: { timestampValue: new Date(alice.nowSec * 1000).toISOString() },
          },
        }),
        { status: 200 }
      );
    }
    if (url.endsWith("/documents/users/bob_2")) {
      return new Response(
        JSON.stringify({
          fields: {
            fcmToken: { stringValue: "bob-device-token" },
            notificationsEnabled: { booleanValue: true },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("fcm.googleapis.com/v1/projects/loveflew/messages:send")) {
      sentMessages.push(JSON.parse(init.body));
      return new Response(JSON.stringify({ name: "projects/loveflew/messages/1" }), { status: 200 });
    }
    return new Response("not found", { status: 404 });
  };

  // Non-participant blocked
  const blockedResp = await handleRequest(
    new Request("https://worker.test/call-notify", {
      method: "POST",
      headers: { Authorization: `Bearer ${intruder.token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: "call_99", type: "incoming_call" }),
    }),
    env,
    { fetchImpl: mockFetch, jwks: intruder.jwks, nowSec: intruder.nowSec, oauthAccessToken: "tok" }
  );
  assert.equal(blockedResp.status, 403);
  assert.equal(sentMessages.length, 0);

  // Authorized caller dispatches high-priority push to Bob
  const okResp = await handleRequest(
    new Request("https://worker.test/call-notify", {
      method: "POST",
      headers: { Authorization: `Bearer ${alice.token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: "call_99", type: "incoming_call" }),
    }),
    env,
    { fetchImpl: mockFetch, jwks: alice.jwks, nowSec: alice.nowSec, oauthAccessToken: "tok" }
  );
  assert.equal(okResp.status, 200);
  const okData = await okResp.json();
  assert.equal(okData.sent, true);
  assert.equal(sentMessages.length, 1);
  assert.equal(sentMessages[0].message.token, "bob-device-token");
  assert.equal(sentMessages[0].message.android.priority, "HIGH");
  assert.equal(sentMessages[0].message.data.callId, "call_99");
  assert.equal(sentMessages[0].message.data.callType, "VIDEO");
  assert.equal(sentMessages[0].message.data.playRingtone, "true");
});

test("POST /call-notify respects blocked users, ringtone toggle, and routes callee cancel to caller", async () => {
  const alice = await createTestKeyPairAndToken({ uid: "alice_1" });
  const bob = await createTestKeyPairAndToken({ uid: "bob_2" });
  const sentMessages = [];
  let isBlocked = true;
  let ringtoneEnabled = false;
  const env = {
    FIREBASE_PROJECT_ID: "loveflew",
    FIRESTORE_DATABASE_ID: "ai-studio-android-pulsecha-89b492d2-a0cd-4be4-8d8d-6f7f12eb575e",
    FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "sa@test", private_key: "stub" }),
  };

  const mockFetch = async (url, init) => {
    if (url.includes("/documents/calls/call_77")) {
      return new Response(
        JSON.stringify({
          fields: {
            callerId: { stringValue: "alice_1" },
            calleeId: { stringValue: "bob_2" },
            callerName: { stringValue: "Alice" },
            type: { stringValue: "AUDIO" },
            status: { stringValue: "RINGING" },
            participantUids: {
              arrayValue: { values: [{ stringValue: "alice_1" }, { stringValue: "bob_2" }] },
            },
            createdAt: { timestampValue: new Date(alice.nowSec * 1000).toISOString() },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("/documents/users/bob_2/blocked/alice_1")) {
      return isBlocked ? new Response("{}", { status: 200 }) : new Response("{}", { status: 404 });
    }
    if (url.includes("/documents/users/bob_2")) {
      return new Response(
        JSON.stringify({
          fields: {
            fcmToken: { stringValue: "bob-tok" },
            notificationsEnabled: { booleanValue: true },
            callRingtoneEnabled: { booleanValue: ringtoneEnabled },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("/documents/users/alice_1")) {
      return new Response(
        JSON.stringify({
          fields: {
            fcmToken: { stringValue: "alice-tok" },
            notificationsEnabled: { booleanValue: true },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("fcm.googleapis.com/v1/projects/loveflew/messages:send")) {
      sentMessages.push(JSON.parse(init.body));
      return new Response(JSON.stringify({ name: "ok" }), { status: 200 });
    }
    return new Response("not found", { status: 404 });
  };

  // Blocked caller skipped
  const rBlocked = await handleRequest(
    new Request("https://worker.test/call-notify", {
      method: "POST",
      headers: { Authorization: `Bearer ${alice.token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: "call_77", type: "incoming_call" }),
    }),
    env,
    { fetchImpl: mockFetch, jwks: alice.jwks, nowSec: alice.nowSec, oauthAccessToken: "tok" }
  );
  assert.equal(rBlocked.status, 200);
  const blockedBody = await rBlocked.json();
  assert.equal(blockedBody.skipped, true);
  assert.equal(sentMessages.length, 0);

  // Unblocked with ringtone disabled still sends data with playRingtone="false"
  isBlocked = false;
  const rSilent = await handleRequest(
    new Request("https://worker.test/call-notify", {
      method: "POST",
      headers: { Authorization: `Bearer ${alice.token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: "call_77", type: "incoming_call" }),
    }),
    env,
    { fetchImpl: mockFetch, jwks: alice.jwks, nowSec: alice.nowSec, oauthAccessToken: "tok" }
  );
  assert.equal(rSilent.status, 200);
  assert.equal(sentMessages.length, 1);
  assert.equal(sentMessages[0].message.data.playRingtone, "false");

  // Callee cancelling routes call_cancelled to caller
  const rCancel = await handleRequest(
    new Request("https://worker.test/call-notify", {
      method: "POST",
      headers: { Authorization: `Bearer ${bob.token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: "call_77", type: "call_cancelled", status: "REJECTED" }),
    }),
    env,
    { fetchImpl: mockFetch, jwks: bob.jwks, nowSec: bob.nowSec, oauthAccessToken: "tok" }
  );
  assert.equal(rCancel.status, 200);
  assert.equal(sentMessages.length, 2);
  assert.equal(sentMessages[1].message.token, "alice-tok");
  assert.equal(sentMessages[1].message.data.type, "call_cancelled");
});

test("POST /message-notify enforces sender auth, filters mute/block/sender, hides preview, and clears stale tokens", async () => {
  const alice = await createTestKeyPairAndToken({ uid: "alice_1" });
  const intruder = await createTestKeyPairAndToken({ uid: "bob_2" });
  const sentMessages = [];
  const clearedTokens = [];
  const env = {
    FIREBASE_PROJECT_ID: "loveflew",
    FIRESTORE_DATABASE_ID: "ai-studio-android-pulsecha-89b492d2-a0cd-4be4-8d8d-6f7f12eb575e",
    FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "sa@test", private_key: "stub" }),
  };

  const mockFetch = async (url, init) => {
    if (url.includes("/documents/conversations/grp_1/messages/msg_1")) {
      return new Response(
        JSON.stringify({
          fields: {
            senderId: { stringValue: "alice_1" },
            senderName: { stringValue: "Alice" },
            senderPhotoUrl: { stringValue: "https://res.cloudinary.com/demo/a.jpg" },
            type: { stringValue: "TEXT" },
            text: { stringValue: "Secret hello" },
            silent: { booleanValue: false },
            deleted: { booleanValue: false },
            memberUids: {
              arrayValue: {
                values: [
                  { stringValue: "alice_1" },
                  { stringValue: "bob_2" },      // receives masked preview
                  { stringValue: "carol_3" },    // muted -> skipped
                  { stringValue: "dave_4" },     // blocked Alice -> skipped
                  { stringValue: "eve_5" },      // stale token -> cleared
                ],
              },
            },
            createdAt: { timestampValue: new Date(alice.nowSec * 1000).toISOString() },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("/documents/conversations/grp_1")) {
      return new Response(
        JSON.stringify({
          fields: {
            type: { stringValue: "GROUP" },
            title: { stringValue: "Weekend Crew" },
            memberUids: {
              arrayValue: {
                values: [
                  { stringValue: "alice_1" },
                  { stringValue: "bob_2" },
                  { stringValue: "carol_3" },
                  { stringValue: "dave_4" },
                  { stringValue: "eve_5" },
                ],
              },
            },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("/users/dave_4/blocked/alice_1")) return new Response("{}", { status: 200 });
    if (url.includes("/blocked/")) return new Response("{}", { status: 404 });
    if (url.includes("/users/carol_3/chat_prefs/grp_1")) {
      return new Response(JSON.stringify({ fields: { muted: { booleanValue: true } } }), { status: 200 });
    }
    if (url.includes("/chat_prefs/")) return new Response("{}", { status: 404 });

    if (url.includes("/documents/users/bob_2")) {
      return new Response(
        JSON.stringify({
          fields: {
            fcmToken: { stringValue: "tok-bob" },
            notificationsEnabled: { booleanValue: true },
            messagePreviewEnabled: { booleanValue: false },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("/documents/users/carol_3")) {
      return new Response(
        JSON.stringify({
          fields: {
            fcmToken: { stringValue: "tok-carol" },
            notificationsEnabled: { booleanValue: true },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("/documents/users/dave_4")) {
      return new Response(
        JSON.stringify({
          fields: {
            fcmToken: { stringValue: "tok-dave" },
            notificationsEnabled: { booleanValue: true },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("/documents/users/eve_5") && init?.method === "PATCH") {
      clearedTokens.push(url);
      return new Response("{}", { status: 200 });
    }
    if (url.includes("/documents/users/eve_5")) {
      return new Response(
        JSON.stringify({
          fields: {
            fcmToken: { stringValue: "tok-eve-stale" },
            notificationsEnabled: { booleanValue: true },
            messagePreviewEnabled: { booleanValue: true },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("fcm.googleapis.com/v1/projects/loveflew/messages:send")) {
      const payload = JSON.parse(init.body);
      if (payload.message.token === "tok-eve-stale") {
        return new Response(JSON.stringify({ error: { status: "UNREGISTERED" } }), { status: 404 });
      }
      sentMessages.push(payload);
      return new Response(JSON.stringify({ name: "ok" }), { status: 200 });
    }
    return new Response("not found", { status: 404 });
  };

  // Non-sender rejected with 403
  const forbidden = await handleRequest(
    new Request("https://worker.test/message-notify", {
      method: "POST",
      headers: { Authorization: `Bearer ${intruder.token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ conversationId: "grp_1", messageId: "msg_1" }),
    }),
    env,
    { fetchImpl: mockFetch, jwks: intruder.jwks, nowSec: intruder.nowSec, oauthAccessToken: "tok" }
  );
  assert.equal(forbidden.status, 403);
  assert.equal(sentMessages.length, 0);

  // Authorized sender dispatches strictly to Bob (masked preview); Carol muted, Dave blocked, Eve stale cleared
  const okResp = await handleRequest(
    new Request("https://worker.test/message-notify", {
      method: "POST",
      headers: { Authorization: `Bearer ${alice.token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ conversationId: "grp_1", messageId: "msg_1" }),
    }),
    env,
    { fetchImpl: mockFetch, jwks: alice.jwks, nowSec: alice.nowSec, oauthAccessToken: "tok" }
  );
  assert.equal(okResp.status, 200);
  const okBody = await okResp.json();
  assert.equal(okBody.provider, "fcm_fallback");
  assert.equal(okBody.sent, true);
  assert.equal(okBody.sentCount, 1);
  assert.equal(okBody.skippedCount, 2);
  assert.equal(okBody.failedCount, 1);
  assert.equal(sentMessages.length, 1);
  assert.equal(sentMessages[0].message.token, "tok-bob");
  assert.equal(sentMessages[0].message.data.conversationId, "grp_1");
  assert.equal(sentMessages[0].message.data.conversationTitle, "Weekend Crew");
  assert.equal(sentMessages[0].message.data.senderName, "Alice");
  assert.equal(sentMessages[0].message.data.body, "New message");
  assert.equal(clearedTokens.length, 1);
});

test("POST /message-notify uses OneSignal primary API with preview/masked split, media caption, silent flag, and requires service account", async () => {
  const alice = await createTestKeyPairAndToken({ uid: "alice_1" });
  const intruder = await createTestKeyPairAndToken({ uid: "bob_2" });
  const oneSignalCalls = [];
  const fcmCalls = [];
  const envMissingSa = {
    FIREBASE_PROJECT_ID: "loveflew",
    ONESIGNAL_APP_ID: "11111111-2222-3333-4444-555555555555",
    ONESIGNAL_REST_API_KEY: "os_v2_app_secret_key",
  };

  // Without FIREBASE_SERVICE_ACCOUNT_JSON, worker must refuse with 503 rather than trust unverified client payloads
  const missingSaResp = await handleRequest(
    new Request("https://worker.test/message-notify", {
      method: "POST",
      headers: { Authorization: `Bearer ${alice.token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ conversationId: "grp_os", messageId: "msg_os" }),
    }),
    envMissingSa,
    { jwks: alice.jwks, nowSec: alice.nowSec }
  );
  assert.equal(missingSaResp.status, 503);
  const missingSaBody = await missingSaResp.json();
  assert.equal(missingSaBody.onesignalConfigured, true);
  assert.equal(missingSaBody.fcmConfigured, false);

  const env = {
    ...envMissingSa,
    FIRESTORE_DATABASE_ID: "ai-studio-android-pulsecha-89b492d2-a0cd-4be4-8d8d-6f7f12eb575e",
    FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "sa@test", private_key: "stub" }),
  };

  const mockFetch = async (url, init) => {
    if (url.includes("/documents/conversations/grp_os/messages/msg_os")) {
      return new Response(
        JSON.stringify({
          fields: {
            senderId: { stringValue: "alice_1" },
            senderName: { stringValue: "Alice" },
            senderPhotoUrl: { stringValue: "https://res.cloudinary.com/demo/alice.jpg" },
            type: { stringValue: "IMAGE" },
            text: { stringValue: "Sunset view" },
            silent: { booleanValue: true },
            deleted: { booleanValue: false },
            memberUids: {
              arrayValue: {
                values: [
                  { stringValue: "alice_1" }, // sender -> excluded
                  { stringValue: "bob_2" },   // preview enabled -> receives photo caption + avatar
                  { stringValue: "carol_3" }, // preview disabled -> receives masked "New message" without avatar
                  { stringValue: "dave_4" },  // muted -> skipped
                  { stringValue: "eve_5" },   // blocked Alice -> skipped
                  { stringValue: "frank_6" }, // notificationsEnabled=false -> skipped
                ],
              },
            },
            createdAt: { timestampValue: new Date(alice.nowSec * 1000).toISOString() },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("/documents/conversations/grp_os")) {
      return new Response(
        JSON.stringify({
          fields: {
            type: { stringValue: "GROUP" },
            title: { stringValue: "Trip Photos" },
            memberUids: {
              arrayValue: {
                values: [
                  { stringValue: "alice_1" },
                  { stringValue: "bob_2" },
                  { stringValue: "carol_3" },
                  { stringValue: "dave_4" },
                  { stringValue: "eve_5" },
                  { stringValue: "frank_6" },
                ],
              },
            },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("/users/eve_5/blocked/alice_1")) return new Response("{}", { status: 200 });
    if (url.includes("/blocked/")) return new Response("{}", { status: 404 });
    if (url.includes("/users/dave_4/chat_prefs/grp_os")) {
      return new Response(JSON.stringify({ fields: { muted: { booleanValue: true } } }), { status: 200 });
    }
    if (url.includes("/chat_prefs/")) return new Response("{}", { status: 404 });
    if (url.endsWith("/documents/users/bob_2")) {
      return new Response(
        JSON.stringify({
          fields: {
            notificationsEnabled: { booleanValue: true },
            messagePreviewEnabled: { booleanValue: true },
          },
        }),
        { status: 200 }
      );
    }
    if (url.endsWith("/documents/users/carol_3")) {
      return new Response(
        JSON.stringify({
          fields: {
            notificationsEnabled: { booleanValue: true },
            messagePreviewEnabled: { booleanValue: false },
          },
        }),
        { status: 200 }
      );
    }
    if (url.endsWith("/documents/users/dave_4") || url.endsWith("/documents/users/eve_5")) {
      return new Response(
        JSON.stringify({ fields: { notificationsEnabled: { booleanValue: true } } }),
        { status: 200 }
      );
    }
    if (url.endsWith("/documents/users/frank_6")) {
      return new Response(
        JSON.stringify({ fields: { notificationsEnabled: { booleanValue: false } } }),
        { status: 200 }
      );
    }
    if (url === "https://api.onesignal.com/notifications") {
      oneSignalCalls.push({
        auth: init.headers.Authorization,
        body: JSON.parse(init.body),
      });
      return new Response(JSON.stringify({ id: "os-notif-1" }), { status: 200 });
    }
    if (url.includes("fcm.googleapis.com")) {
      fcmCalls.push(url);
      return new Response("{}", { status: 200 });
    }
    return new Response("not found", { status: 404 });
  };

  // Non-sender blocked
  const forbidden = await handleRequest(
    new Request("https://worker.test/message-notify", {
      method: "POST",
      headers: { Authorization: `Bearer ${intruder.token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ conversationId: "grp_os", messageId: "msg_os" }),
    }),
    env,
    { fetchImpl: mockFetch, jwks: intruder.jwks, nowSec: intruder.nowSec, oauthAccessToken: "tok" }
  );
  assert.equal(forbidden.status, 403);
  assert.equal(oneSignalCalls.length, 0);

  // Authorized sender uses OneSignal (NOT FCM) and splits preview vs masked recipients cleanly
  const resp = await handleRequest(
    new Request("https://worker.test/message-notify", {
      method: "POST",
      headers: { Authorization: `Bearer ${alice.token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ conversationId: "grp_os", messageId: "msg_os" }),
    }),
    env,
    { fetchImpl: mockFetch, jwks: alice.jwks, nowSec: alice.nowSec, oauthAccessToken: "tok" }
  );
  assert.equal(resp.status, 200);
  const body = await resp.json();
  assert.equal(body.provider, "onesignal");
  assert.equal(body.sent, true);
  assert.equal(body.sentCount, 2);
  assert.equal(body.skippedCount, 3);
  assert.equal(body.failedCount, 0);
  assert.equal(fcmCalls.length, 0);
  assert.equal(oneSignalCalls.length, 2);

  for (const call of oneSignalCalls) {
    assert.equal(call.auth, "Key os_v2_app_secret_key");
    assert.equal(call.body.app_id, "11111111-2222-3333-4444-555555555555");
    assert.equal(call.body.target_channel, "push");
    assert.equal(call.body.existing_android_channel_id, "pulsechat_messages");
    assert.equal(call.body.android_group, "grp_os");
    assert.equal(call.body.collapse_id, "msg_os");
    assert.equal(call.body.android_sound, "nil");
    assert.equal(call.body.headings.en, "Trip Photos");
  }

  const previewCall = oneSignalCalls.find((c) => c.body.include_aliases.external_id.includes("bob_2"));
  const maskedCall = oneSignalCalls.find((c) => c.body.include_aliases.external_id.includes("carol_3"));
  assert.ok(previewCall);
  assert.ok(maskedCall);
  assert.equal(previewCall.body.contents.en, "Alice: Photo: Sunset view");
  assert.equal(previewCall.body.large_icon, "https://res.cloudinary.com/demo/alice.jpg");
  assert.equal(previewCall.body.data.body, "Photo: Sunset view");
  assert.equal(maskedCall.body.contents.en, "New message");
  assert.equal(maskedCall.body.large_icon, undefined);
  assert.equal(maskedCall.body.data.body, "New message");
  assert.equal(maskedCall.body.data.senderPhotoUrl, "");
});

test("GET /health and POST /call-notify support keyless WIF binding without private keys", async () => {
  clearCachesForTests();
  const alice = await createTestKeyPairAndToken({ uid: "alice_1" });
  const wifCalls = [];
  const defaultFetchCalls = [];

  const env = {
    FIREBASE_PROJECT_ID: "loveflew",
    FIRESTORE_DATABASE_ID: "ai-studio-android-pulsecha-89b492d2-a0cd-4be4-8d8d-6f7f12eb575e",
    GOOGLE_CLOUD: {
      fetch: async (url, init) => {
        wifCalls.push({ url, method: init?.method || "GET" });
        if (url.includes("/documents/calls/call_wif")) {
          return new Response(
            JSON.stringify({
              fields: {
                callerId: { stringValue: "alice_1" },
                calleeId: { stringValue: "bob_2" },
                callerName: { stringValue: "Alice" },
                type: { stringValue: "AUDIO" },
                status: { stringValue: "RINGING" },
                participantUids: {
                  arrayValue: { values: [{ stringValue: "alice_1" }, { stringValue: "bob_2" }] },
                },
                createdAt: { timestampValue: new Date(alice.nowSec * 1000).toISOString() },
              },
            }),
            { status: 200 }
          );
        }
        if (url.includes("/blocked/")) return new Response("{}", { status: 404 });
        if (url.endsWith("/documents/users/bob_2")) {
          return new Response(
            JSON.stringify({
              fields: {
                fcmToken: { stringValue: "bob-wif-token" },
                notificationsEnabled: { booleanValue: true },
              },
            }),
            { status: 200 }
          );
        }
        if (url.includes("fcm.googleapis.com/v1/projects/loveflew/messages:send")) {
          return new Response(JSON.stringify({ name: "projects/loveflew/messages/wif-1" }), { status: 200 });
        }
        return new Response("not found", { status: 404 });
      },
    },
  };

  const healthResp = await handleRequest(new Request("https://worker.test/health"), env);
  const health = await healthResp.json();
  assert.equal(health.fcmConfigured, true);
  assert.equal(health.authMode, "wif");
  assert.deepEqual(health.authFlags, {
    wif: true,
    oauthRefreshToken: false,
    serviceAccountJson: false,
  });
  assert.equal(health.callPushProvider, "fcm");

  const resp = await handleRequest(
    new Request("https://worker.test/call-notify", {
      method: "POST",
      headers: { Authorization: `Bearer ${alice.token}`, "Content-Type": "application/json" },
      body: JSON.stringify({ callId: "call_wif", type: "incoming_call" }),
    }),
    env,
    {
      jwks: alice.jwks,
      nowSec: alice.nowSec,
      fetchImpl: async (url) => {
        defaultFetchCalls.push(url);
        return new Response("should not be called", { status: 500 });
      },
    }
  );
  assert.equal(resp.status, 200);
  const data = await resp.json();
  assert.equal(data.sent, true);
  assert.equal(data.authMode, "wif");
  assert.equal(defaultFetchCalls.length, 0);
  assert.ok(wifCalls.some((c) => c.url.includes("fcm.googleapis.com/v1/projects/loveflew/messages:send")));
});

test("POST /call-notify exchanges OAuth 2.0 refresh token and caches access token safely", async () => {
  clearCachesForTests();
  const alice = await createTestKeyPairAndToken({ uid: "alice_1" });
  let tokenExchangeCount = 0;
  let lastFcmAuthHeader = "";

  const env = {
    FIREBASE_PROJECT_ID: "loveflew",
    FIRESTORE_DATABASE_ID: "ai-studio-android-pulsecha-89b492d2-a0cd-4be4-8d8d-6f7f12eb575e",
    GOOGLE_OAUTH_CLIENT_ID: "12345.apps.googleusercontent.com",
    GOOGLE_OAUTH_CLIENT_SECRET: "oauth-secret-never-leak",
    GOOGLE_OAUTH_REFRESH_TOKEN: "1//refresh-token-never-leak",
  };

  const healthResp = await handleRequest(new Request("https://worker.test/health"), env);
  const healthText = await healthResp.text();
  assert.ok(!healthText.includes("oauth-secret-never-leak"));
  assert.ok(!healthText.includes("refresh-token-never-leak"));
  const health = JSON.parse(healthText);
  assert.equal(health.fcmConfigured, true);
  assert.equal(health.authMode, "oauth_refresh_token");
  assert.deepEqual(health.authFlags, {
    wif: false,
    oauthRefreshToken: true,
    serviceAccountJson: false,
  });

  const mockFetch = async (url, init) => {
    if (url === "https://oauth2.googleapis.com/token") {
      tokenExchangeCount++;
      const bodyStr = init.body.toString();
      assert.ok(bodyStr.includes("grant_type=refresh_token"));
      assert.ok(bodyStr.includes("client_id=12345.apps.googleusercontent.com"));
      return new Response(
        JSON.stringify({ access_token: "ephemeral-access-token", expires_in: 3600 }),
        { status: 200 }
      );
    }
    if (url.includes("/documents/calls/call_oauth")) {
      return new Response(
        JSON.stringify({
          fields: {
            callerId: { stringValue: "alice_1" },
            calleeId: { stringValue: "bob_2" },
            callerName: { stringValue: "Alice" },
            type: { stringValue: "VIDEO" },
            status: { stringValue: "RINGING" },
            participantUids: {
              arrayValue: { values: [{ stringValue: "alice_1" }, { stringValue: "bob_2" }] },
            },
            createdAt: { timestampValue: new Date(alice.nowSec * 1000).toISOString() },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("/blocked/")) return new Response("{}", { status: 404 });
    if (url.endsWith("/documents/users/bob_2")) {
      return new Response(
        JSON.stringify({
          fields: {
            fcmToken: { stringValue: "bob-oauth-token" },
            notificationsEnabled: { booleanValue: true },
          },
        }),
        { status: 200 }
      );
    }
    if (url.includes("fcm.googleapis.com/v1/projects/loveflew/messages:send")) {
      lastFcmAuthHeader = new Headers(init.headers).get("Authorization") || "";
      return new Response(JSON.stringify({ name: "projects/loveflew/messages/oauth-1" }), { status: 200 });
    }
    return new Response("not found", { status: 404 });
  };

  for (let i = 0; i < 2; i++) {
    const resp = await handleRequest(
      new Request("https://worker.test/call-notify", {
        method: "POST",
        headers: { Authorization: `Bearer ${alice.token}`, "Content-Type": "application/json" },
        body: JSON.stringify({ callId: "call_oauth", type: "incoming_call" }),
      }),
      env,
      { fetchImpl: mockFetch, jwks: alice.jwks, nowSec: alice.nowSec }
    );
    assert.equal(resp.status, 200);
    const data = await resp.json();
    assert.equal(data.sent, true);
    assert.equal(data.authMode, "oauth_refresh_token");
  }

  assert.equal(tokenExchangeCount, 1);
  assert.equal(lastFcmAuthHeader, "Bearer ephemeral-access-token");
});


