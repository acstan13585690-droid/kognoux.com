/**
 * Kognoux / PulseChat — Cardless Free Backend (Cloudflare Workers Free Tier)
 *
 * Replaces Firebase Blaze-only Cloud Functions with a zero-card edge worker:
 *  - GET  /health               -> public readiness flags (never exposes secrets)
 *  - POST /cloudinary-signature -> verifies Firebase ID token, signs Cloudinary upload params (SHA-1)
 *  - POST /call-notify          -> verifies Firebase ID token & Firestore call ownership, dispatches FCM HTTP v1
 *  - GET|POST /turn-credentials -> verifies Firebase ID token, returns STUN + optional TURN credentials
 *
 * Zero npm dependencies; uses native Web Crypto API and fetch().
 */

const GOOGLE_JWKS_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
const CALL_TTL_MILLIS = 65_000;
const DEFAULT_STUN_URLS = [
  "stun:stun.l.google.com:19302",
  "stun:stun1.l.google.com:19302",
];

// Per-isolate caches for Google public JWKS and short-lived FCM/Firestore OAuth2 token
let cachedJwks = null;
let cachedJwksExpiresAt = 0;
let cachedOAuthToken = null;
let cachedOAuthExpiresAt = 0;

function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
      "Access-Control-Allow-Headers": "Content-Type, Authorization",
      "Cache-Control": "no-store",
    },
  });
}

function base64UrlToBytes(input) {
  const normalized = input.replace(/-/g, "+").replace(/_/g, "/");
  const padded = normalized + "=".repeat((4 - (normalized.length % 4)) % 4);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function bytesToBase64Url(bytes) {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function bytesToBase64(bytes) {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
  return btoa(binary);
}

function bytesToHex(bytes) {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

export function sanitizeFolder(rawFolder) {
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

function parseBearerToken(request) {
  const header = request.headers.get("Authorization") || "";
  if (!header.startsWith("Bearer ")) return "";
  return header.slice("Bearer ".length).trim();
}

async function getGoogleJwks(fetchImpl) {
  const now = Date.now();
  if (cachedJwks && now < cachedJwksExpiresAt) return cachedJwks;

  const resp = await fetchImpl(GOOGLE_JWKS_URL);
  if (!resp.ok) throw new Error(`Failed to fetch Google JWKS (HTTP ${resp.status})`);
  const data = await resp.json();
  if (!Array.isArray(data?.keys)) throw new Error("Invalid Google JWKS response");

  const cc = resp.headers.get("Cache-Control") || "";
  const maxAgeMatch = cc.match(/max-age=(\d+)/i);
  const ttlSec = maxAgeMatch ? Math.min(Number(maxAgeMatch[1]), 3600) : 300;
  cachedJwks = data.keys;
  cachedJwksExpiresAt = now + ttlSec * 1000;
  return cachedJwks;
}

/**
 * Verifies a Firebase Authentication ID token (RS256) strictly using Web Crypto.
 * Returns the decoded claims payload (including `sub` as the verified user UID).
 */
export async function verifyFirebaseIdToken(token, projectId, options = {}) {
  const fetchImpl = options.fetchImpl || fetch;
  const jwksOverride = options.jwks || null;
  const nowSec = options.nowSec ?? Math.floor(Date.now() / 1000);

  if (!token || typeof token !== "string") throw new Error("Missing ID token");
  if (!projectId) throw new Error("Missing FIREBASE_PROJECT_ID");

  const parts = token.split(".");
  if (parts.length !== 3) throw new Error("Malformed JWT");

  const decoder = new TextDecoder();
  const header = JSON.parse(decoder.decode(base64UrlToBytes(parts[0])));
  const payload = JSON.parse(decoder.decode(base64UrlToBytes(parts[1])));

  if (header.alg !== "RS256" || !header.kid) throw new Error("Unsupported JWT header");
  if (payload.aud !== projectId) throw new Error("Invalid token audience");
  if (payload.iss !== `https://securetoken.google.com/${projectId}`) {
    throw new Error("Invalid token issuer");
  }
  if (typeof payload.sub !== "string" || payload.sub.length === 0 || payload.sub.length > 128) {
    throw new Error("Invalid token subject");
  }
  if (typeof payload.exp !== "number" || payload.exp <= nowSec) {
    throw new Error("Expired ID token");
  }
  if (typeof payload.iat !== "number" || payload.iat > nowSec + 300) {
    throw new Error("Invalid token issued-at time");
  }

  const keys = jwksOverride || (await getGoogleJwks(fetchImpl));
  const jwk = keys.find((k) => k.kid === header.kid);
  if (!jwk) throw new Error("Signing key not found");

  const cryptoKey = await crypto.subtle.importKey(
    "jwk",
    jwk,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["verify"]
  );

  const signingInput = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
  const signature = base64UrlToBytes(parts[2]);
  const valid = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", cryptoKey, signature, signingInput);
  if (!valid) throw new Error("Invalid JWT signature");

  return payload;
}

function pemToArrayBuffer(pem) {
  const clean = pem
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  const binary = atob(clean);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes.buffer;
}

async function getGoogleAccessToken(serviceAccountJson, fetchImpl) {
  const now = Date.now();
  if (cachedOAuthToken && now < cachedOAuthExpiresAt) return cachedOAuthToken;

  const sa = JSON.parse(serviceAccountJson);
  if (!sa.client_email || !sa.private_key) {
    throw new Error("Service account JSON missing client_email or private_key");
  }

  const nowSec = Math.floor(now / 1000);
  const enc = new TextEncoder();
  const headerB64 = bytesToBase64Url(enc.encode(JSON.stringify({ alg: "RS256", typ: "JWT" })));
  const claimsB64 = bytesToBase64Url(
    enc.encode(
      JSON.stringify({
        iss: sa.client_email,
        scope:
          "https://www.googleapis.com/auth/firebase.messaging https://www.googleapis.com/auth/datastore",
        aud: GOOGLE_TOKEN_URL,
        iat: nowSec,
        exp: nowSec + 3600,
      })
    )
  );
  const signingInput = `${headerB64}.${claimsB64}`;
  const privateKey = await crypto.subtle.importKey(
    "pkcs8",
    pemToArrayBuffer(sa.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const sig = new Uint8Array(
    await crypto.subtle.sign("RSASSA-PKCS1-v1_5", privateKey, enc.encode(signingInput))
  );
  const assertion = `${signingInput}.${bytesToBase64Url(sig)}`;

  const resp = await fetchImpl(GOOGLE_TOKEN_URL, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!resp.ok) throw new Error(`OAuth2 token exchange failed (HTTP ${resp.status})`);
  const data = await resp.json();
  cachedOAuthToken = data.access_token;
  cachedOAuthExpiresAt = now + Math.max((Number(data.expires_in) || 3600) - 300, 60) * 1000;
  return cachedOAuthToken;
}

function readFirestoreString(fields, key) {
  return fields?.[key]?.stringValue || "";
}

function readFirestoreBool(fields, key, fallback = true) {
  return typeof fields?.[key]?.booleanValue === "boolean" ? fields[key].booleanValue : fallback;
}

function readFirestoreStringArray(fields, key) {
  const vals = fields?.[key]?.arrayValue?.values;
  if (!Array.isArray(vals)) return [];
  return vals.map((v) => v?.stringValue).filter((s) => typeof s === "string");
}

function readFirestoreTimestampMillis(fields, key) {
  const raw = fields?.[key]?.timestampValue;
  if (!raw) return 0;
  const ms = Date.parse(raw);
  return Number.isFinite(ms) ? ms : 0;
}

export async function sha1Hex(text) {
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-1", new TextEncoder().encode(text)));
  return bytesToHex(digest);
}

export async function hmacSha1Base64(secret, message) {
  const enc = new TextEncoder();
  const key = await crypto.subtle.importKey(
    "raw",
    enc.encode(secret),
    { name: "HMAC", hash: "SHA-1" },
    false,
    ["sign"]
  );
  const sig = new Uint8Array(await crypto.subtle.sign("HMAC", key, enc.encode(message)));
  return bytesToBase64(sig);
}

export async function buildTurnResponse(env, uid, nowSec = Math.floor(Date.now() / 1000)) {
  const rawTurnUrls = (env.TURN_URLS || "").trim();
  const turnUrls = rawTurnUrls
    .split(",")
    .map((u) => u.trim())
    .filter((u) => /^turns?:/i.test(u));

  const authSecret = (env.TURN_STATIC_AUTH_SECRET || "").trim();
  if (turnUrls.length > 0 && authSecret) {
    const ttlSeconds = 3600;
    const username = `${nowSec + ttlSeconds}:${uid}`;
    const credential = await hmacSha1Base64(authSecret, username);
    return {
      stunOnly: false,
      ttlSeconds,
      iceServers: [
        ...DEFAULT_STUN_URLS.map((url) => ({ urls: [url] })),
        { urls: turnUrls, username, credential },
      ],
    };
  }

  const staticUser = (env.TURN_USERNAME || "").trim();
  const staticCred = (env.TURN_CREDENTIAL || "").trim();
  if (turnUrls.length > 0 && staticUser && staticCred) {
    return {
      stunOnly: false,
      ttlSeconds: 3600,
      iceServers: [
        ...DEFAULT_STUN_URLS.map((url) => ({ urls: [url] })),
        { urls: turnUrls, username: staticUser, credential: staticCred },
      ],
    };
  }

  return {
    stunOnly: true,
    ttlSeconds: 0,
    iceServers: DEFAULT_STUN_URLS.map((url) => ({ urls: [url] })),
  };
}

export function clearCachesForTests() {
  cachedJwks = null;
  cachedJwksExpiresAt = 0;
  cachedOAuthToken = null;
  cachedOAuthExpiresAt = 0;
}

export async function handleRequest(request, env, options = {}) {
  const fetchImpl = options.fetchImpl || fetch;
  const nowSec = options.nowSec ?? Math.floor(Date.now() / 1000);
  const url = new URL(request.url);

  if (request.method === "OPTIONS") return jsonResponse({}, 204);

  if (url.pathname === "/health" && request.method === "GET") {
    const hasCloudName = Boolean((env.CLOUDINARY_CLOUD_NAME || "").trim());
    const hasApiKey = Boolean((env.CLOUDINARY_API_KEY || "").trim());
    const hasApiSecret = Boolean((env.CLOUDINARY_API_SECRET || "").trim());
    return jsonResponse({
      ok: true,
      mode: "cloudflare-worker-free",
      cloudinaryConfigured: hasCloudName && hasApiKey && hasApiSecret,
      cloudinaryFlags: {
        cloudName: hasCloudName,
        apiKey: hasApiKey,
        apiSecret: hasApiSecret,
      },
      fcmConfigured: Boolean((env.FIREBASE_SERVICE_ACCOUNT_JSON || "").trim() && (env.FIREBASE_PROJECT_ID || "").trim()),
      turnConfigured: Boolean(
        (env.TURN_URLS || "").trim() &&
          ((env.TURN_STATIC_AUTH_SECRET || "").trim() ||
            ((env.TURN_USERNAME || "").trim() && (env.TURN_CREDENTIAL || "").trim()))
      ),
    });
  }

  const supported = ["/cloudinary-signature", "/turn-credentials", "/call-notify"];
  if (!supported.includes(url.pathname)) {
    return jsonResponse({ error: "Not found" }, 404);
  }

  // Authenticate every mutating / credential route with Firebase ID token
  const idToken = parseBearerToken(request);
  if (!idToken) return jsonResponse({ error: "Missing Firebase ID token" }, 401);

  let decoded;
  try {
    decoded = await verifyFirebaseIdToken(idToken, env.FIREBASE_PROJECT_ID, {
      fetchImpl,
      jwks: options.jwks,
      nowSec,
    });
  } catch (_err) {
    return jsonResponse({ error: "Invalid Firebase ID token" }, 401);
  }

  // 1. Cloudinary signed upload parameters (API secret stays exclusively in Worker secrets)
  if (url.pathname === "/cloudinary-signature") {
    if (request.method !== "POST") return jsonResponse({ error: "Method not allowed" }, 405);

    const cloudName = (env.CLOUDINARY_CLOUD_NAME || "").trim();
    const apiKey = (env.CLOUDINARY_API_KEY || "").trim();
    const apiSecret = (env.CLOUDINARY_API_SECRET || "").trim();
    if (!cloudName || !apiKey || !apiSecret) {
      return jsonResponse({ error: "Cloudinary backend secrets are not configured." }, 503);
    }

    const body = await request.json().catch(() => ({}));
    const folder = sanitizeFolder(body?.folder);
    const timestamp = String(nowSec);
    const signature = await sha1Hex(`folder=${folder}&timestamp=${timestamp}${apiSecret}`);
    return jsonResponse({
      signature,
      timestamp,
      api_key: apiKey,
      cloud_name: cloudName,
      folder,
    });
  }

  // 2. WebRTC STUN/TURN credentials
  if (url.pathname === "/turn-credentials") {
    if (request.method !== "GET" && request.method !== "POST") {
      return jsonResponse({ error: "Method not allowed" }, 405);
    }
    return jsonResponse(await buildTurnResponse(env, decoded.sub, nowSec));
  }

  // 3. Zero-trust server-side FCM HTTP v1 incoming-call / cancellation dispatcher
  if (url.pathname === "/call-notify") {
    if (request.method !== "POST") return jsonResponse({ error: "Method not allowed" }, 405);

    const saJson = (env.FIREBASE_SERVICE_ACCOUNT_JSON || "").trim();
    const projectId = (env.FIREBASE_PROJECT_ID || "").trim();
    const dbId = (env.FIRESTORE_DATABASE_ID || "(default)").trim();
    if (!saJson || !projectId) {
      return jsonResponse({ error: "FCM backend service account is not configured." }, 503);
    }

    const body = await request.json().catch(() => ({}));
    const callId = typeof body?.callId === "string" ? body.callId.trim() : "";
    const notifyType = typeof body?.type === "string" ? body.type.trim() : "";
    if (!callId || !/^[A-Za-z0-9_-]{1,128}$/.test(callId)) {
      return jsonResponse({ error: "Invalid callId" }, 400);
    }
    if (notifyType !== "incoming_call" && notifyType !== "call_cancelled") {
      return jsonResponse({ error: "Invalid notification type" }, 400);
    }

    const accessToken =
      options.oauthAccessToken || (await getGoogleAccessToken(saJson, fetchImpl));
    const fsBase = `https://firestore.googleapis.com/v1/projects/${projectId}/databases/${dbId}/documents`;

    // Authoritative read from Firestore (never trust client-supplied calleeId or callerName alone)
    const callResp = await fetchImpl(`${fsBase}/calls/${encodeURIComponent(callId)}`, {
      headers: { Authorization: `Bearer ${accessToken}` },
    });
    if (!callResp.ok) {
      return jsonResponse({ error: "Call not found" }, 404);
    }
    const callDoc = await callResp.json();
    const fields = callDoc.fields || {};
    const callerId = readFirestoreString(fields, "callerId");
    const calleeId = readFirestoreString(fields, "calleeId");
    const participants = readFirestoreStringArray(fields, "participantUids");
    const status = readFirestoreString(fields, "status");
    const callType = readFirestoreString(fields, "type") || "AUDIO";
    const callerName = readFirestoreString(fields, "callerName") || "Incoming call";
    const callerPhotoUrl = readFirestoreString(fields, "callerPhotoUrl");
    const createdAtMillis = readFirestoreTimestampMillis(fields, "createdAt") || nowSec * 1000;

    if (!participants.includes(decoded.sub)) {
      return jsonResponse({ error: "Not authorized for this call" }, 403);
    }
    if (!calleeId || calleeId === callerId) {
      return jsonResponse({ error: "Invalid call recipient" }, 400);
    }

    let fcmData;
    let ttl = "60s";
    if (notifyType === "incoming_call") {
      if (callerId !== decoded.sub) {
        return jsonResponse({ error: "Only the caller can trigger incoming_call" }, 403);
      }
      if (status !== "RINGING") {
        return jsonResponse({ skipped: true, reason: "Call is no longer RINGING" }, 200);
      }
      if (nowSec * 1000 - createdAtMillis > CALL_TTL_MILLIS) {
        return jsonResponse({ skipped: true, reason: "Call expired" }, 200);
      }
      fcmData = {
        type: "incoming_call",
        callId,
        callerId,
        callerName,
        callerPhotoUrl,
        calleeId,
        callType,
        createdAtMillis: String(createdAtMillis),
      };
    } else {
      ttl = "30s";
      fcmData = {
        type: "call_cancelled",
        callId,
        status: status || String(body?.status || "ENDED"),
      };
    }

    const calleeResp = await fetchImpl(`${fsBase}/users/${encodeURIComponent(calleeId)}`, {
      headers: { Authorization: `Bearer ${accessToken}` },
    });
    if (!calleeResp.ok) {
      return jsonResponse({ sent: false, reason: "Recipient profile missing" }, 200);
    }
    const calleeDoc = await calleeResp.json();
    const calleeFields = calleeDoc.fields || {};
    const fcmToken = readFirestoreString(calleeFields, "fcmToken");
    const notificationsEnabled = readFirestoreBool(calleeFields, "notificationsEnabled", true);

    if (!fcmToken || (notifyType === "incoming_call" && !notificationsEnabled)) {
      return jsonResponse({ sent: false, reason: "Recipient notifications unavailable" }, 200);
    }

    const fcmResp = await fetchImpl(
      `https://fcm.googleapis.com/v1/projects/${projectId}/messages:send`,
      {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          message: {
            token: fcmToken,
            android: {
              priority: "HIGH",
              ttl,
            },
            data: fcmData,
          },
        }),
      }
    );

    if (!fcmResp.ok) {
      const errText = await fcmResp.text().catch(() => "");
      if (errText.includes("UNREGISTERED") || errText.includes("INVALID_ARGUMENT")) {
        await fetchImpl(
          `${fsBase}/users/${encodeURIComponent(calleeId)}?updateMask.fieldPaths=fcmToken`,
          {
            method: "PATCH",
            headers: {
              Authorization: `Bearer ${accessToken}`,
              "Content-Type": "application/json",
            },
            body: JSON.stringify({ fields: { fcmToken: { stringValue: "" } } }),
          }
        ).catch(() => {});
      }
      return jsonResponse({ sent: false, error: "FCM dispatch failed" }, 502);
    }

    return jsonResponse({ sent: true, type: notifyType });
  }

  return jsonResponse({ error: "Not found" }, 404);
}

export default {
  async fetch(request, env) {
    return handleRequest(request, env);
  },
};
