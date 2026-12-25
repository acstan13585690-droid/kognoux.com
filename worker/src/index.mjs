/**
 * Kognoux / PulseChat — Cardless Free Backend (Cloudflare Workers Free Tier)
 *
 * Replaces Firebase Blaze-only Cloud Functions with a zero-card edge worker:
 *  - GET  /health               -> public readiness flags (never exposes secrets)
 *  - POST /cloudinary-signature -> verifies Firebase ID token, signs Cloudinary upload params (SHA-1)
 *  - POST /call-notify          -> verifies Firebase ID token & Firestore call record, dispatches FCM HTTP v1
 *  - POST /message-notify       -> verifies Firebase ID token & Firestore message/membership, dispatches OneSignal REST API (FCM fallback if only FCM configured)
 *  - GET|POST /turn-credentials -> verifies Firebase ID token, returns STUN + optional TURN credentials
 *
 * Zero npm dependencies; uses native Web Crypto API and fetch().
 */

const GOOGLE_JWKS_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
const ONESIGNAL_NOTIFICATIONS_URL = "https://api.onesignal.com/notifications";
const CALL_TTL_MILLIS = 65_000;
const DEFAULT_STUN_URLS = [
  "stun:stun.l.google.com:19302",
  "stun:stun1.l.google.com:19302",
];

// Per-isolate caches for Google public JWKS and short-lived FCM/Firestore OAuth2 token
let cachedJwks = null;
let cachedJwksExpiresAt = 0;
let cachedOAuthToken = null;
let cachedOAuthCacheKey = "";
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

function detectGoogleAuth(env) {
  const projectId = (env.FIREBASE_PROJECT_ID || "").trim();
  const wifConfigured = Boolean(env.GOOGLE_CLOUD && typeof env.GOOGLE_CLOUD.fetch === "function");
  const oauthClientId = (env.GOOGLE_OAUTH_CLIENT_ID || "").trim();
  const oauthClientSecret = (env.GOOGLE_OAUTH_CLIENT_SECRET || "").trim();
  const oauthRefreshToken = (env.GOOGLE_OAUTH_REFRESH_TOKEN || "").trim();
  const oauthConfigured = Boolean(oauthClientId && oauthClientSecret && oauthRefreshToken);
  const saJson = (env.FIREBASE_SERVICE_ACCOUNT_JSON || "").trim();
  const serviceAccountConfigured = Boolean(saJson);

  let authMode = "unconfigured";
  if (wifConfigured) authMode = "wif";
  else if (oauthConfigured) authMode = "oauth_refresh_token";
  else if (serviceAccountConfigured) authMode = "service_account_json";

  return {
    projectId,
    wifConfigured,
    oauthConfigured,
    oauthClientId,
    oauthClientSecret,
    oauthRefreshToken,
    serviceAccountConfigured,
    saJson,
    authMode,
    fcmConfigured: Boolean(projectId && authMode !== "unconfigured"),
  };
}

async function getOAuthRefreshAccessToken(clientId, clientSecret, refreshToken, fetchImpl) {
  const now = Date.now();
  const cacheKey = `oauth:${clientId.slice(0, 16)}:${refreshToken.length}`;
  if (cachedOAuthToken && cachedOAuthCacheKey === cacheKey && now < cachedOAuthExpiresAt) {
    return cachedOAuthToken;
  }

  const resp = await fetchImpl(GOOGLE_TOKEN_URL, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "refresh_token",
      client_id: clientId,
      client_secret: clientSecret,
      refresh_token: refreshToken,
    }),
  });
  if (!resp.ok) {
    throw new Error(`OAuth2 refresh token exchange failed (HTTP ${resp.status})`);
  }
  const data = await resp.json();
  if (!data?.access_token) {
    throw new Error("OAuth2 refresh token response missing access_token");
  }
  cachedOAuthToken = data.access_token;
  cachedOAuthCacheKey = cacheKey;
  cachedOAuthExpiresAt = now + Math.max((Number(data.expires_in) || 3600) - 300, 60) * 1000;
  return cachedOAuthToken;
}

async function getGoogleAccessToken(serviceAccountJson, fetchImpl) {
  const now = Date.now();
  const sa = JSON.parse(serviceAccountJson);
  if (!sa.client_email || !sa.private_key) {
    throw new Error("Service account JSON missing client_email or private_key");
  }
  const cacheKey = `sa:${sa.client_email}`;
  if (cachedOAuthToken && cachedOAuthCacheKey === cacheKey && now < cachedOAuthExpiresAt) {
    return cachedOAuthToken;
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
  cachedOAuthCacheKey = cacheKey;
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
  cachedOAuthCacheKey = "";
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
    const hasOneSignalAppId = Boolean((env.ONESIGNAL_APP_ID || "").trim());
    const hasOneSignalRestKey = Boolean((env.ONESIGNAL_REST_API_KEY || "").trim());
    const onesignalConfigured = hasOneSignalAppId && hasOneSignalRestKey;
    const googleAuth = detectGoogleAuth(env);
    const fcmConfigured = googleAuth.fcmConfigured;
    return jsonResponse({
      ok: true,
      mode: "cloudflare-worker-free",
      cloudinaryConfigured: hasCloudName && hasApiKey && hasApiSecret,
      cloudinaryFlags: {
        cloudName: hasCloudName,
        apiKey: hasApiKey,
        apiSecret: hasApiSecret,
      },
      onesignalConfigured,
      onesignalFlags: {
        appId: hasOneSignalAppId,
        restApiKey: hasOneSignalRestKey,
      },
      fcmConfigured,
      authMode: googleAuth.authMode,
      authFlags: {
        wif: googleAuth.wifConfigured,
        oauthRefreshToken: googleAuth.oauthConfigured,
        serviceAccountJson: googleAuth.serviceAccountConfigured,
      },
      messagePushProvider: onesignalConfigured
        ? "onesignal"
        : fcmConfigured
          ? "fcm_fallback"
          : "unconfigured",
      callPushProvider: fcmConfigured ? "fcm" : "unconfigured",
      turnConfigured: Boolean(
        (env.TURN_URLS || "").trim() &&
          ((env.TURN_STATIC_AUTH_SECRET || "").trim() ||
            ((env.TURN_USERNAME || "").trim() && (env.TURN_CREDENTIAL || "").trim()))
      ),
    });
  }

  const supported = ["/cloudinary-signature", "/turn-credentials", "/call-notify", "/message-notify"];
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

  // Shared helper setup for FCM & Firestore endpoints (supports WIF binding, OAuth refresh token, or SA JSON)
  const googleAuth = detectGoogleAuth(env);
  const projectId = googleAuth.projectId;
  const dbId = (env.FIRESTORE_DATABASE_ID || "(default)").trim();
  const fsBase = `https://firestore.googleapis.com/v1/projects/${projectId}/databases/${dbId}/documents`;

  const createGoogleClient = async () => {
    if (googleAuth.wifConfigured) {
      return (targetUrl, init = {}) => env.GOOGLE_CLOUD.fetch(targetUrl, init);
    }
    const accessToken = options.oauthAccessToken
      ? options.oauthAccessToken
      : googleAuth.oauthConfigured
        ? await getOAuthRefreshAccessToken(
            googleAuth.oauthClientId,
            googleAuth.oauthClientSecret,
            googleAuth.oauthRefreshToken,
            fetchImpl
          )
        : await getGoogleAccessToken(googleAuth.saJson, fetchImpl);
    return (targetUrl, init = {}) => {
      const headers = new Headers(init.headers || {});
      headers.set("Authorization", `Bearer ${accessToken}`);
      return fetchImpl(targetUrl, { ...init, headers });
    };
  };

  const clearStaleFcmToken = async (targetUid, googleFetch) => {
    await googleFetch(
      `${fsBase}/users/${encodeURIComponent(targetUid)}?updateMask.fieldPaths=fcmToken`,
      {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ fields: { fcmToken: { stringValue: "" } } }),
      }
    ).catch(() => {});
  };

  const sendFcmData = async (fcmToken, data, ttl, googleFetch, targetUid) => {
    const fcmResp = await googleFetch(
      `https://fcm.googleapis.com/v1/projects/${projectId}/messages:send`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          message: {
            token: fcmToken,
            android: {
              priority: "HIGH",
              ttl,
            },
            data,
          },
        }),
      }
    );
    if (!fcmResp.ok) {
      const errText = await fcmResp.text().catch(() => "");
      if (errText.includes("UNREGISTERED") || errText.includes("INVALID_ARGUMENT")) {
        await clearStaleFcmToken(targetUid, googleFetch);
      }
      return false;
    }
    return true;
  };

  const isUserBlocked = async (ownerUid, maybeBlockedUid, googleFetch) => {
    const resp = await googleFetch(
      `${fsBase}/users/${encodeURIComponent(ownerUid)}/blocked/${encodeURIComponent(maybeBlockedUid)}`
    );
    return resp.status === 200;
  };

  // 3. Zero-trust server-side FCM HTTP v1 incoming-call / cancellation dispatcher
  if (url.pathname === "/call-notify") {
    if (request.method !== "POST") return jsonResponse({ error: "Method not allowed" }, 405);
    if (!googleAuth.fcmConfigured) {
      return jsonResponse(
        {
          error:
            "Google auth for FCM is not configured. Configure Cloudflare WIF binding (GOOGLE_CLOUD), OAuth refresh token secrets, or FIREBASE_SERVICE_ACCOUNT_JSON.",
          authMode: googleAuth.authMode,
        },
        503
      );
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

    let googleFetch;
    try {
      googleFetch = await createGoogleClient();
    } catch (_err) {
      return jsonResponse({ error: "Google OAuth authentication failed for FCM backend." }, 502);
    }

    // Authoritative read from Firestore (never trust client-supplied calleeId or callerName alone)
    const callResp = await googleFetch(`${fsBase}/calls/${encodeURIComponent(callId)}`);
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

    let targetUid = calleeId;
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
      if (await isUserBlocked(calleeId, callerId, googleFetch)) {
        return jsonResponse({ sent: false, skipped: true, reason: "Caller is blocked by recipient" }, 200);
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
        playRingtone: "true",
      };
    } else {
      ttl = "30s";
      // When callee rejects/cancels, notify caller; when caller cancels, dismiss callee's ring alert.
      targetUid = decoded.sub === calleeId ? callerId : calleeId;
      fcmData = {
        type: "call_cancelled",
        callId,
        status: status || String(body?.status || "ENDED"),
      };
    }

    const targetResp = await googleFetch(`${fsBase}/users/${encodeURIComponent(targetUid)}`);
    if (!targetResp.ok) {
      return jsonResponse({ sent: false, reason: "Recipient profile missing" }, 200);
    }
    const targetDoc = await targetResp.json();
    const targetFields = targetDoc.fields || {};
    const fcmToken = readFirestoreString(targetFields, "fcmToken");
    const notificationsEnabled = readFirestoreBool(targetFields, "notificationsEnabled", true);
    const callRingtoneEnabled = readFirestoreBool(targetFields, "callRingtoneEnabled", true);

    if (!fcmToken || (notifyType === "incoming_call" && !notificationsEnabled)) {
      return jsonResponse({ sent: false, reason: "Recipient notifications unavailable" }, 200);
    }
    if (notifyType === "incoming_call") {
      fcmData.playRingtone = callRingtoneEnabled ? "true" : "false";
    }

    const ok = await sendFcmData(fcmToken, fcmData, ttl, googleFetch, targetUid);
    if (!ok) {
      return jsonResponse({ sent: false, error: "FCM dispatch failed" }, 502);
    }

    return jsonResponse({ sent: true, type: notifyType, authMode: googleAuth.authMode });
  }

  // 4. Hybrid zero-trust message notification dispatcher:
  //    Primary: OneSignal REST API (targets external_id = Firebase UID)
  //    Fallback: FCM HTTP v1 when OneSignal is not yet configured but FCM service account is
  if (url.pathname === "/message-notify") {
    if (request.method !== "POST") return jsonResponse({ error: "Method not allowed" }, 405);

    const oneSignalAppId = (env.ONESIGNAL_APP_ID || "").trim();
    const oneSignalRestKey = (env.ONESIGNAL_REST_API_KEY || "").trim();
    const hasOneSignal = Boolean(oneSignalAppId && oneSignalRestKey);
    const hasFcm = googleAuth.fcmConfigured;

    if (!hasFcm) {
      // Firestore authoritative verification requires Google auth (WIF binding, OAuth refresh token, or SA JSON)
      return jsonResponse(
        {
          error:
            "Google auth (Cloudflare WIF binding, OAuth refresh token secrets, or FIREBASE_SERVICE_ACCOUNT_JSON) is required to verify messages in Firestore before dispatching notifications.",
          onesignalConfigured: hasOneSignal,
          fcmConfigured: false,
          authMode: googleAuth.authMode,
        },
        503
      );
    }

    const body = await request.json().catch(() => ({}));
    const conversationId = typeof body?.conversationId === "string" ? body.conversationId.trim() : "";
    const messageId = typeof body?.messageId === "string" ? body.messageId.trim() : "";
    if (
      !conversationId || !/^[A-Za-z0-9_-]{1,128}$/.test(conversationId) ||
      !messageId || !/^[A-Za-z0-9_-]{1,128}$/.test(messageId)
    ) {
      return jsonResponse({ error: "Invalid conversationId or messageId" }, 400);
    }

    let googleFetch;
    try {
      googleFetch = await createGoogleClient();
    } catch (_err) {
      return jsonResponse({ error: "Google OAuth authentication failed for message backend." }, 502);
    }

    // Authoritative reads from Firestore so clients can never spoof sender, recipients, or preview
    const [convResp, msgResp] = await Promise.all([
      googleFetch(`${fsBase}/conversations/${encodeURIComponent(conversationId)}`),
      googleFetch(
        `${fsBase}/conversations/${encodeURIComponent(conversationId)}/messages/${encodeURIComponent(messageId)}`
      ),
    ]);
    if (!convResp.ok || !msgResp.ok) {
      return jsonResponse({ error: "Conversation or message not found" }, 404);
    }

    const convFields = (await convResp.json()).fields || {};
    const msgFields = (await msgResp.json()).fields || {};

    const senderId = readFirestoreString(msgFields, "senderId");
    const deleted = readFirestoreBool(msgFields, "deleted", false);
    if (senderId !== decoded.sub) {
      return jsonResponse({ error: "Only the message sender can trigger notification" }, 403);
    }
    const convMembers = readFirestoreStringArray(convFields, "memberUids");
    const msgMembers = readFirestoreStringArray(msgFields, "memberUids");
    const memberUids = Array.from(new Set(convMembers.length > 0 ? convMembers : msgMembers));
    if (!memberUids.includes(decoded.sub)) {
      return jsonResponse({ error: "Not authorized for this conversation" }, 403);
    }
    if (deleted) {
      return jsonResponse({ sent: false, skipped: true, reason: "Message deleted" }, 200);
    }

    const conversationType = readFirestoreString(convFields, "type") || "DIRECT";
    const conversationTitle = readFirestoreString(convFields, "title") || "PulseChat";
    const senderName = readFirestoreString(msgFields, "senderName") || "New message";
    const senderPhotoUrl = readFirestoreString(msgFields, "senderPhotoUrl");
    const msgType = readFirestoreString(msgFields, "type") || "TEXT";
    const msgText = readFirestoreString(msgFields, "text").trim();
    const fileName = readFirestoreString(msgFields, "fileName").trim();
    const silent = readFirestoreBool(msgFields, "silent", false);
    const createdAtMillis = readFirestoreTimestampMillis(msgFields, "createdAt") || nowSec * 1000;

    let previewText = msgText;
    if (!previewText) {
      previewText =
        msgType === "IMAGE" ? "Photo"
          : msgType === "VIDEO" ? "Video"
          : msgType === "VOICE" ? "Voice message"
          : msgType === "AUDIO" ? "Audio file"
          : msgType === "FILE" ? (fileName || "Document")
          : msgType === "GIF" ? "GIF"
          : msgType === "LINK" ? "Link"
          : "New message";
    } else if (msgType === "IMAGE") {
      previewText = `Photo: ${previewText}`;
    } else if (msgType === "VIDEO") {
      previewText = `Video: ${previewText}`;
    }
    previewText = previewText.slice(0, 180);

    const recipients = memberUids.filter((uid) => uid && uid !== senderId).slice(0, 100);
    const eligiblePreview = [];
    const eligibleMasked = [];
    let skippedCount = 0;
    let sentCount = 0;
    let failedCount = 0;

    const batchSize = 10;
    for (let i = 0; i < recipients.length; i += batchSize) {
      const batch = recipients.slice(i, i + batchSize);
      const evaluations = await Promise.all(
        batch.map(async (recipientId) => {
          const [userResp, prefResp, blocked] = await Promise.all([
            googleFetch(`${fsBase}/users/${encodeURIComponent(recipientId)}`),
            googleFetch(
              `${fsBase}/users/${encodeURIComponent(recipientId)}/chat_prefs/${encodeURIComponent(conversationId)}`
            ),
            isUserBlocked(recipientId, senderId, googleFetch),
          ]);
          if (blocked || !userResp.ok) return { status: "skipped" };

          const userFields = (await userResp.json()).fields || {};
          const fcmToken = readFirestoreString(userFields, "fcmToken");
          const notificationsEnabled = readFirestoreBool(userFields, "notificationsEnabled", true);
          const messagePreviewEnabled = readFirestoreBool(userFields, "messagePreviewEnabled", true);
          const channelAlertsEnabled = readFirestoreBool(userFields, "channelAlertsEnabled", true);

          if (!notificationsEnabled) return { status: "skipped" };
          if (conversationType === "CHANNEL" && !channelAlertsEnabled) return { status: "skipped" };
          if (!hasOneSignal && !fcmToken) return { status: "skipped" };

          if (prefResp.ok) {
            const prefFields = (await prefResp.json()).fields || {};
            if (readFirestoreBool(prefFields, "muted", false)) return { status: "skipped" };
          }

          return {
            status: "eligible",
            recipientId,
            fcmToken,
            messagePreviewEnabled,
          };
        })
      );

      for (const ev of evaluations) {
        if (ev.status !== "eligible") {
          skippedCount++;
        } else if (ev.messagePreviewEnabled) {
          eligiblePreview.push(ev);
        } else {
          eligibleMasked.push(ev);
        }
      }
    }

    const displayTitle = conversationType === "DIRECT" ? senderName : conversationTitle;
    const isChannel = conversationType === "CHANNEL";
    const androidChannelId = isChannel ? "pulsechat_broadcasts" : "pulsechat_messages";
    const safeSenderAvatar =
      senderPhotoUrl && senderPhotoUrl.startsWith("https://") ? senderPhotoUrl : "";

    if (hasOneSignal) {
      const sendOneSignalBucket = async (bucket, includePreview) => {
        if (bucket.length === 0) return;
        const bodyText = !includePreview
          ? "New message"
          : conversationType === "GROUP" && senderName
            ? `${senderName}: ${previewText}`
            : previewText;

        const payload = {
          app_id: oneSignalAppId,
          target_channel: "push",
          include_aliases: {
            external_id: bucket.map((item) => item.recipientId),
          },
          headings: { en: displayTitle },
          contents: { en: bodyText },
          existing_android_channel_id: androidChannelId,
          android_group: conversationId,
          collapse_id: messageId,
          priority: isChannel ? 5 : 10,
          ttl: 86400,
          data: {
            type: "new_message",
            messageId,
            conversationId,
            conversationType,
            conversationTitle,
            senderId,
            senderName,
            senderPhotoUrl: includePreview ? safeSenderAvatar : "",
            body: includePreview ? previewText : "New message",
            silent: silent ? "true" : "false",
            createdAtMillis: String(createdAtMillis),
          },
        };
        if (includePreview && safeSenderAvatar) {
          payload.large_icon = safeSenderAvatar;
        }
        if (silent) {
          payload.android_sound = "nil";
        }

        const resp = await fetchImpl(ONESIGNAL_NOTIFICATIONS_URL, {
          method: "POST",
          headers: {
            Authorization: `Key ${oneSignalRestKey}`,
            "Content-Type": "application/json",
          },
          body: JSON.stringify(payload),
        });
        if (resp.ok) {
          sentCount += bucket.length;
        } else {
          failedCount += bucket.length;
        }
      };

      await Promise.all([
        sendOneSignalBucket(eligiblePreview, true),
        sendOneSignalBucket(eligibleMasked, false),
      ]);

      return jsonResponse({
        provider: "onesignal",
        sent: sentCount > 0,
        sentCount,
        skippedCount,
        failedCount,
      });
    }

    // FCM HTTP v1 fallback when OneSignal secrets are not yet configured
    const allEligible = [
      ...eligiblePreview.map((item) => ({ ...item, includePreview: true })),
      ...eligibleMasked.map((item) => ({ ...item, includePreview: false })),
    ];
    for (let i = 0; i < allEligible.length; i += batchSize) {
      const batch = allEligible.slice(i, i + batchSize);
      const results = await Promise.all(
        batch.map(async (item) => {
          if (!item.fcmToken) return "skipped";
          const displayBody = item.includePreview ? previewText : "New message";
          const sent = await sendFcmData(
            item.fcmToken,
            {
              type: "new_message",
              messageId,
              conversationId,
              conversationType,
              conversationTitle,
              senderId,
              senderName,
              senderPhotoUrl: item.includePreview ? safeSenderAvatar : "",
              title: displayTitle,
              body: displayBody,
              silent: silent ? "true" : "false",
              createdAtMillis: String(createdAtMillis),
            },
            "86400s",
            googleFetch,
            item.recipientId
          );
          return sent ? "sent" : "failed";
        })
      );
      for (const r of results) {
        if (r === "sent") sentCount++;
        else if (r === "skipped") skippedCount++;
        else failedCount++;
      }
    }

    return jsonResponse({
      provider: "fcm_fallback",
      sent: sentCount > 0,
      sentCount,
      skippedCount,
      failedCount,
    });
  }

  return jsonResponse({ error: "Not found" }, 404);
}

export default {
  async fetch(request, env) {
    return handleRequest(request, env);
  },
};
