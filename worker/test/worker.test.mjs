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
  assert.equal(data.fcmConfigured, false);
  assert.equal(data.turnConfigured, false);

  const partialResp = await handleRequest(new Request("https://worker.test/health"), {
    FIREBASE_PROJECT_ID: "loveflew",
    CLOUDINARY_CLOUD_NAME: "demo",
    CLOUDINARY_API_KEY: "   ",
  });
  const partialData = JSON.parse(await partialResp.text());
  assert.equal(partialData.cloudinaryConfigured, false);
  assert.deepEqual(partialData.cloudinaryFlags, { cloudName: true, apiKey: false, apiSecret: false });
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
    if (url.includes("/documents/users/bob_2")) {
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
});
