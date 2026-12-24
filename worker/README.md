# Kognoux Cardless Free Backend (Cloudflare Workers Free Tier)

This Worker lets Kognoux run **without Firebase Blaze** and **without any bank card**.

- **Firebase Spark Free Tier:** Keeps existing Firebase Google Sign-In, Firestore Enterprise DB, security rules, and FCM messaging (all free, no card).
- **Cloudflare Workers Free Tier:** 100,000 requests/day, no credit card required to sign up. Hosts:
  - `GET /health`
  - `POST /cloudinary-signature` (verifies Firebase ID token, signs Cloudinary uploads securely)
  - `POST /call-notify` (verifies Firebase ID token + Firestore call record, sends FCM HTTP v1 incoming-call / cancel pushes)
  - `GET|POST /turn-credentials` (returns free Google STUN + optional TURN credentials)
- **Cloudinary Free Tier:** No credit card required; `CLOUDINARY_API_SECRET` stays strictly inside Cloudflare Worker secrets.

## Free Setup Steps (No Credit Card Required)
1. Create a free Cloudflare account and connect this Git repository in **Workers & Pages → `kognoux-com` → Settings → Builds**:
   - **Root directory:** `worker`
   - **Build command:** *(leave empty — zero dependencies)*
   - **Deploy command:** `npx wrangler deploy`
   *(A matching root `wrangler.toml` is also included as a fallback if Root directory is left as `/`.)*
2. Add these secrets in Cloudflare Dashboard (or `wrangler secret put`):
   - `CLOUDINARY_CLOUD_NAME`
   - `CLOUDINARY_API_KEY`
   - `CLOUDINARY_API_SECRET`
   - `FIREBASE_SERVICE_ACCOUNT_JSON` (from Firebase Console → Project Settings → Service accounts → Generate new private key; **never** put this in the Android app)
3. Set `BACKEND_BASE_URL` in AI Studio Secrets to your deployed Worker URL (e.g. `https://kognoux-com.<your-subdomain>.workers.dev`).

## Optional Free-Tier TURN Limits (Honest Note)
- By default, WebRTC uses **free public Google STUN servers** (`stun:stun.l.google.com:19302`, `stun:stun1.l.google.com:19302`).
- Public STUN alone works on many Wi-Fi and direct connections, **but cannot guarantee calls across strict NATs, corporate firewalls, or symmetric mobile carrier networks**.
- For free TURN, you can optionally add credentials from a cardless free-tier TURN provider (such as Metered Free Plan / OpenRelay if available in your region, noting monthly bandwidth caps and no SLA) via Cloudflare Worker secrets `TURN_URLS`, `TURN_USERNAME`, and `TURN_CREDENTIAL` — or `TURN_STATIC_AUTH_SECRET` for self-hosted Coturn (`coturn/`).
