# Coturn TURN Server Deployment Guide (PulseChat / Kognoux)

Reliable 1:1 WebRTC audio and video calling across restrictive NATs, corporate firewalls, and symmetric mobile carrier networks requires a deployed **TURN relay server** (such as Coturn). Without a TURN server, the Android app safely builds and uses public Google STUN servers as a temporary direct-connectivity fallback.

## Files in this directory
- `.env.coturn.example` — Environment template (no real credentials included).
- `turnserver.conf.template` — Hardened Coturn configuration template (`lt-cred-mech`, `use-auth-secret`, TLS 1.2+, RFC1918/metadata IP SSRF blocks, quotas).
- `docker-compose.yml` — Host-networked Docker Compose stack mounting read-only Let's Encrypt certificates.
- `deploy.sh` — Validates variables, renders `turnserver.conf` with `0600` permissions, checks TLS certs, and starts Coturn.

## Prerequisites
1. A small Linux VPS (e.g., 1 vCPU / 1 GB RAM, Ubuntu 22.04/24.04) with a public IPv4 address.
2. A DNS `A` record pointing directly to the VPS IP (e.g., `turn.yourdomain.com`). Do **not** proxy through an HTTP-only CDN.
3. Open these firewall / security-group ports:
   - `3478/udp` and `3478/tcp` (STUN / TURN)
   - `5349/tcp` and `5349/udp` (TURNS over TLS / DTLS)
   - `49152-65535/udp` (WebRTC relay media range)
   - `80/tcp` temporarily if issuing Let's Encrypt certificates via Certbot standalone.

## Deploy Steps
1. Issue a TLS certificate on the VPS:
   ```bash
   sudo apt-get update && sudo apt-get install -y certbot gettext-base
   sudo certbot certonly --standalone -d turn.yourdomain.com
   ```
2. Copy the env template and generate a strong shared secret:
   ```bash
   cp .env.coturn.example .env.coturn
   openssl rand -hex 32
   ```
   Fill in `TURN_DOMAIN`, `TURN_EXTERNAL_IP` (use `PUBLIC_IP/PRIVATE_IP` if behind 1:1 cloud NAT), `TURN_REALM`, and `TURN_STATIC_AUTH_SECRET`.
3. Launch Coturn:
   ```bash
   chmod +x deploy.sh
   ./deploy.sh
   ```

## Recommended Authentication (Ephemeral REST Credentials)
This repository's `functions/index.js` includes a `turnCredentials` HTTPS Cloud Function that verifies Firebase ID tokens and issues short-lived (1-hour) HMAC-SHA1 Coturn credentials using the same `TURN_STATIC_AUTH_SECRET`.

When you are ready to enable it on Firebase Functions:
```bash
firebase functions:secrets:set TURN_STATIC_AUTH_SECRET
firebase functions:secrets:set TURN_URLS
# Example TURN_URLS value:
# turn:turn.yourdomain.com:3478?transport=udp,turn:turn.yourdomain.com:3478?transport=tcp,turns:turn.yourdomain.com:5349?transport=tcp
```

## Verification
Test from another network before going live:
- `turnutils_uclient -v -u <username> -w <credential> -p 3478 turn.yourdomain.com`
- Or paste the generated `turn:`/`turns:` URL, username, and credential into the official WebRTC Trickle ICE test page and confirm `relay` candidates appear.

## Android Client Integration (Zero Manual Env Vars)
The Android client (`IceServerConfig.kt`, `TurnCredentialsClient.kt`, and `WebRtcCallManager.kt`) automatically:
- Configures public Google STUN servers (`stun:stun.l.google.com:19302`, `stun:stun1.l.google.com:19302`) with no manual environment variables required.
- Calls your Firebase Cloud Function (`turnCredentials`) with the user's Firebase ID token to fetch short-lived HMAC-SHA1 TURN/TURNS credentials once `functions/` is deployed with `TURN_STATIC_AUTH_SECRET` and `TURN_URLS`.
- Never stores TURN credentials or secrets in the Android APK or `.env.example`.
- Silently falls back to public STUN if the Cloud Function is not yet deployed or returns `stunOnly: true`.
