# Kognoux Cardless Free Backend (Cloudflare Workers Free Tier)

This Worker lets Kognoux run **without Firebase Blaze** and **without any bank card**.

- **Firebase Spark Free Tier:** Keeps existing Firebase Google Sign-In, Firestore Enterprise DB, security rules, and FCM messaging (for incoming audio/video calls).
- **OneSignal Free Tier (Message Notifications):** Sends background message notifications (text, image, video, audio, file) via the OneSignal REST API (`Authorization: Key <ONESIGNAL_REST_API_KEY>`) targeting users by `external_id` (= Firebase UID).
- **Cloudflare Workers Free Tier:** 100,000 requests/day, no credit card required to sign up. Hosts:
  - `GET /health` (readiness flags only — never exposes secret values)
  - `POST /cloudinary-signature` (verifies Firebase ID token, signs Cloudinary uploads securely)
  - `POST /message-notify` (verifies Firebase ID token + Firestore message/membership, enforces mute/block/preview/channel settings, dispatches via **OneSignal REST API**, with optional FCM fallback if OneSignal is not yet configured)
  - `POST /call-notify` (verifies Firebase ID token + Firestore call record, checks blocked users and ringtone toggle, dispatches high-priority **FCM HTTP v1** incoming-call / cancel data pushes)
  - `GET|POST /turn-credentials` (returns free Google STUN + optional TURN credentials)
- **Cloudinary Free Tier:** `CLOUDINARY_API_SECRET` stays strictly inside Cloudflare Worker secrets.

## Auto-Deployment
This repo (`acstan13585690-droid/kognoux.com`, branch `main`) is connected to **Cloudflare Workers Builds** (`Workers Builds: kognoux-com`). Pushing updated `worker/src/index.mjs` to `main` automatically deploys `kognoux-com` while keeping existing Worker variables/secrets (`keep_vars = true`).

## Required Cloudflare Worker Secrets (`kognoux-com`)
Add these in **Cloudflare Dashboard → Workers & Pages → `kognoux-com` → Settings → Variables and Secrets** (never commit or put them in Android):
1. `CLOUDINARY_CLOUD_NAME` *(already configured)*
2. `CLOUDINARY_API_KEY` *(already configured)*
3. `CLOUDINARY_API_SECRET` *(already configured)*
4. **Google Auth for Firestore verification + FCM HTTP v1** (pick the first supported option):
   - **Option A — Keyless Cloudflare WIF binding (`GOOGLE_CLOUD`):** Requires GCP `roles/iam.workloadIdentityPoolAdmin` (blocked if your account lacks that IAM permission).
   - **Option B — Keyless OAuth 2.0 refresh token (no card, no Blaze, no service-account JSON key):**
     - `GOOGLE_OAUTH_CLIENT_ID`
     - `GOOGLE_OAUTH_CLIENT_SECRET`
     - `GOOGLE_OAUTH_REFRESH_TOKEN`
     *(Scopes required: `https://www.googleapis.com/auth/firebase.messaging https://www.googleapis.com/auth/datastore`. Publish the OAuth consent screen to **In Production** to avoid the 7-day Testing token expiry.)*
   - **Option C — Legacy `FIREBASE_SERVICE_ACCOUNT_JSON`** *(only if org policy allows key creation; currently blocked by `iam.disableServiceAccountKeyCreation` on `loveflew`).*
5. Optional OneSignal secrets (for message pushes; note OneSignal itself also requires FCM credentials in its dashboard to deliver Android pushes):
   - `ONESIGNAL_APP_ID`
   - `ONESIGNAL_REST_API_KEY`
   When OneSignal is unconfigured and Google Auth is configured, `/message-notify` automatically falls back to **FCM HTTP v1** (`provider: "fcm_fallback"`).

## Required Android / AI Studio Secret
- `BACKEND_BASE_URL` — `https://kognoux-com.acstan13585690.workers.dev`
- `ONESIGNAL_APP_ID` — optional public OneSignal App ID (NOT the REST API key!).

## Optional TURN Relay Limits
- By default, WebRTC uses **free public Google STUN servers** (`stun:stun.l.google.com:19302`, `stun:stun1.l.google.com:19302`).
- Restrictive NATs / mobile carrier networks require TURN secrets (`TURN_URLS`, `TURN_USERNAME`, `TURN_CREDENTIAL`, or `TURN_STATIC_AUTH_SECRET`).
