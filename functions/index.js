const crypto = require("crypto");
const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { onRequest } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const admin = require("firebase-admin");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");

admin.initializeApp();

const DATABASE_ID = "ai-studio-android-pulsecha-89b492d2-a0cd-4be4-8d8d-6f7f12eb575e";
const CALL_TTL_SECONDS = 60;

// Server-only secrets (set via: firebase functions:secrets:set CLOUDINARY_CLOUD_NAME CLOUDINARY_API_KEY CLOUDINARY_API_SECRET)
const cloudinaryCloudName = defineSecret("CLOUDINARY_CLOUD_NAME");
const cloudinaryApiKey = defineSecret("CLOUDINARY_API_KEY");
const cloudinaryApiSecret = defineSecret("CLOUDINARY_API_SECRET");

function isInvalidTokenError(err) {
  const code = err?.code || "";
  return (
    code === "messaging/registration-token-not-registered" ||
    code === "messaging/invalid-registration-token"
  );
}

async function sendFcmSafely(db, targetUid, message) {
  try {
    await admin.messaging().send(message);
  } catch (err) {
    if (isInvalidTokenError(err) && targetUid) {
      await db.collection("users").doc(targetUid).update({
        fcmToken: "",
        updatedAt: FieldValue.serverTimestamp(),
      }).catch(() => {});
      return;
    }
    throw err;
  }
}

function sanitizeFolder(rawFolder) {
  if (typeof rawFolder !== "string") return "pulsechat";
  const cleaned = rawFolder
    .trim()
    .replace(/\.\./g, "")
    .replace(/[^a-zA-Z0-9/_-]/g, "")
    .replace(/\/+/g, "/")
    .replace(/^\/+|\/+$/g, "")
    .slice(0, 120);
  return cleaned || "pulsechat";
}

/**
 * Sends a high-priority data-only FCM push when a new RINGING call document is created.
 * Wakes up the recipient's Android app even when backgrounded or terminated.
 */
exports.onCallCreated = onDocumentCreated(
  {
    document: "calls/{callId}",
    database: DATABASE_ID,
  },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    const call = snap.data();
    const callId = event.params.callId;

    if (!call || call.status !== "RINGING" || !call.calleeId || call.calleeId === call.callerId) {
      return;
    }

    const db = getFirestore(DATABASE_ID);
    const calleeSnap = await db.collection("users").doc(call.calleeId).get();
    if (!calleeSnap.exists) return;

    const callee = calleeSnap.data();
    const fcmToken = callee?.fcmToken;
    if (!fcmToken || callee?.notificationsEnabled === false) return;

    const createdAtMillis = call.createdAt?.toMillis ? call.createdAt.toMillis() : Date.now();
    if (Date.now() - createdAtMillis > CALL_TTL_SECONDS * 1000) return;

    await sendFcmSafely(db, call.calleeId, {
      token: fcmToken,
      android: {
        priority: "high",
        ttl: CALL_TTL_SECONDS * 1000,
      },
      data: {
        type: "incoming_call",
        callId: String(callId),
        callerId: String(call.callerId || ""),
        callerName: String(call.callerName || "Incoming call"),
        callerPhotoUrl: String(call.callerPhotoUrl || ""),
        calleeId: String(call.calleeId),
        callType: String(call.type || "AUDIO"),
        createdAtMillis: String(createdAtMillis),
      },
    });
  }
);

/**
 * Sends a cancellation data push when a ringing call is accepted, rejected, ended, or missed
 * so ringing notifications dismiss cleanly across devices.
 */
exports.onCallUpdated = onDocumentUpdated(
  {
    document: "calls/{callId}",
    database: DATABASE_ID,
  },
  async (event) => {
    const before = event.data?.before?.data();
    const after = event.data?.after?.data();
    const callId = event.params.callId;
    if (!before || !after || !after.calleeId) return;

    if (before.status === "RINGING" && after.status !== "RINGING") {
      const db = getFirestore(DATABASE_ID);
      const calleeSnap = await db.collection("users").doc(after.calleeId).get();
      const fcmToken = calleeSnap.data()?.fcmToken;
      if (!fcmToken) return;

      await sendFcmSafely(db, after.calleeId, {
        token: fcmToken,
        android: {
          priority: "high",
          ttl: 30_000,
        },
        data: {
          type: "call_cancelled",
          callId: String(callId),
          status: String(after.status),
        },
      });
    }
  }
);

/**
 * Authenticated HTTPS endpoint returning a short-lived Cloudinary upload signature.
 * CLOUDINARY_API_SECRET stays strictly on the backend and is never sent to Android clients.
 */
exports.cloudinarySignature = onRequest(
  {
    secrets: [cloudinaryCloudName, cloudinaryApiKey, cloudinaryApiSecret],
  },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method not allowed" });
      return;
    }

    const authHeader = req.headers.authorization || "";
    if (!authHeader.startsWith("Bearer ")) {
      res.status(401).json({ error: "Missing Firebase ID token" });
      return;
    }

    try {
      await admin.auth().verifyIdToken(authHeader.slice("Bearer ".length));
    } catch (_err) {
      res.status(401).json({ error: "Invalid Firebase ID token" });
      return;
    }

    const cloudName = (cloudinaryCloudName.value() || "").trim();
    const apiKey = (cloudinaryApiKey.value() || "").trim();
    const apiSecret = (cloudinaryApiSecret.value() || "").trim();
    if (!cloudName || !apiKey || !apiSecret) {
      res.status(503).json({ error: "Cloudinary backend secrets are not configured." });
      return;
    }

    const folder = sanitizeFolder(req.body?.folder);
    const timestamp = Math.floor(Date.now() / 1000);
    const paramsToSign = `folder=${folder}&timestamp=${timestamp}${apiSecret}`;
    const signature = crypto.createHash("sha1").update(paramsToSign).digest("hex");

    res.json({
      signature,
      timestamp: String(timestamp),
      api_key: apiKey,
      cloud_name: cloudName,
      folder,
    });
  }
);

/**
 * Optional authenticated HTTPS endpoint returning short-lived (1 hour) Coturn REST HMAC-SHA1
 * TURN credentials once a real TURN server is deployed.
 *
 * When TURN_STATIC_AUTH_SECRET or TURN_URLS are not set, it does NOT invent fake servers —
 * it safely returns public STUN servers with stunOnly: true.
 */
exports.turnCredentials = onRequest(async (req, res) => {
  if (req.method !== "POST" && req.method !== "GET") {
    res.status(405).json({ error: "Method not allowed" });
    return;
  }

  const authHeader = req.headers.authorization || "";
  if (!authHeader.startsWith("Bearer ")) {
    res.status(401).json({ error: "Missing Firebase ID token" });
    return;
  }

  let uid;
  try {
    const decoded = await admin.auth().verifyIdToken(authHeader.slice("Bearer ".length));
    uid = decoded.uid;
  } catch (_err) {
    res.status(401).json({ error: "Invalid Firebase ID token" });
    return;
  }

  const stunUrls = [
    "stun:stun.l.google.com:19302",
    "stun:stun1.l.google.com:19302",
  ];
  const rawTurnUrls = (process.env.TURN_URLS || "").trim();
  const authSecret = (process.env.TURN_STATIC_AUTH_SECRET || "").trim();

  const turnUrls = rawTurnUrls
    .split(",")
    .map((u) => u.trim())
    .filter((u) => /^turns?:/i.test(u));

  if (!authSecret || turnUrls.length === 0) {
    res.json({
      stunOnly: true,
      ttlSeconds: 0,
      iceServers: stunUrls.map((url) => ({ urls: [url] })),
    });
    return;
  }

  const ttlSeconds = 3600;
  const expiresAt = Math.floor(Date.now() / 1000) + ttlSeconds;
  const username = `${expiresAt}:${uid}`;
  const credential = crypto
    .createHmac("sha1", authSecret)
    .update(username)
    .digest("base64");

  res.json({
    stunOnly: false,
    ttlSeconds,
    iceServers: [
      ...stunUrls.map((url) => ({ urls: [url] })),
      {
        urls: turnUrls,
        username,
        credential,
      },
    ],
  });
});
