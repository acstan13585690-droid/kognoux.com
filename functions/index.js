"use strict";

const crypto = require("crypto");
const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { onRequest } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const admin = require("firebase-admin");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const {
  buildHealthPayload,
  handleMessageCreated,
  handleCallCreated,
  handleCallUpdated,
} = require("./pushLogic");

// Initialized with Application Default Credentials (default runtime service account).
// No downloaded service account JSON private key is required.
admin.initializeApp();

const DATABASE_ID = "ai-studio-android-pulsecha-89b492d2-a0cd-4be4-8d8d-6f7f12eb575e";
const REGION = process.env.FUNCTIONS_REGION || "us-central1";

// Server-only secrets stored in Google Secret Manager (never in Android code or GitHub).
// Set via: firebase functions:secrets:set CLOUDINARY_CLOUD_NAME CLOUDINARY_API_KEY CLOUDINARY_API_SECRET
const cloudinaryCloudName = defineSecret("CLOUDINARY_CLOUD_NAME");
const cloudinaryApiKey = defineSecret("CLOUDINARY_API_KEY");
const cloudinaryApiSecret = defineSecret("CLOUDINARY_API_SECRET");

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

function getAppDb() {
  return getFirestore(admin.app(), DATABASE_ID);
}

/**
 * Public readiness check verifying Gen 2 Functions + ADC mode without exposing secrets.
 */
exports.health = onRequest({ region: REGION }, (_req, res) => {
  res.set("Cache-Control", "no-store");
  res.json(
    buildHealthPayload({
      projectId: process.env.GCLOUD_PROJECT || admin.app().options.projectId || "loveflew",
      databaseId: DATABASE_ID,
      region: REGION,
    })
  );
});

/**
 * Sends FCM data-only push notifications for new private, group, and channel messages.
 * Uses ADC via default runtime service account (no service account JSON key required).
 */
exports.onMessageCreated = onDocumentCreated(
  {
    document: "conversations/{conversationId}/messages/{messageId}",
    database: DATABASE_ID,
    region: REGION,
  },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    await handleMessageCreated({
      db: getAppDb(),
      messaging: admin.messaging(),
      fieldValue: FieldValue,
      conversationId: event.params.conversationId,
      messageId: event.params.messageId,
      message: snap.data(),
    });
  }
);

/**
 * Sends a high-priority data-only FCM push when a new RINGING call document is created.
 * Wakes up the recipient's Android app when backgrounded or removed from Recent Apps.
 */
exports.onCallCreated = onDocumentCreated(
  {
    document: "calls/{callId}",
    database: DATABASE_ID,
    region: REGION,
  },
  async (event) => {
    const snap = event.data;
    if (!snap) return;
    await handleCallCreated({
      db: getAppDb(),
      messaging: admin.messaging(),
      fieldValue: FieldValue,
      callId: event.params.callId,
      call: snap.data(),
    });
  }
);

/**
 * Handles RINGING transitions (including OUTGOING->RINGING, ACCEPTED, REJECTED, ENDED, MISSED)
 * so ringing notifications dismiss cleanly and callers get rejection/missed alerts immediately.
 */
exports.onCallUpdated = onDocumentUpdated(
  {
    document: "calls/{callId}",
    database: DATABASE_ID,
    region: REGION,
  },
  async (event) => {
    const before = event.data?.before?.data();
    const after = event.data?.after?.data();
    if (!before || !after) return;
    await handleCallUpdated({
      db: getAppDb(),
      messaging: admin.messaging(),
      fieldValue: FieldValue,
      callId: event.params.callId,
      before,
      after,
    });
  }
);

/**
 * Authenticated HTTPS endpoint returning a short-lived Cloudinary upload signature.
 * CLOUDINARY_API_SECRET stays strictly in Secret Manager and is never sent to Android clients.
 */
exports.cloudinarySignature = onRequest(
  {
    region: REGION,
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
 * Authenticated HTTPS endpoint returning short-lived (1 hour) Coturn REST HMAC-SHA1
 * TURN credentials when configured, or public STUN servers with stunOnly: true.
 */
exports.turnCredentials = onRequest({ region: REGION }, async (req, res) => {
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
