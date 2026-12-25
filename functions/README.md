# Kognoux / PulseChat — Firebase Cloud Functions Gen 2 (ADC, Zero Private Key)

This backend sends **real-time FCM background message notifications** and **high-priority incoming audio/video call notifications** using **Application Default Credentials (ADC)** via the default Cloud Functions runtime service account.

**No downloaded Firebase service account JSON private key is ever needed**, so it works fully under Google Cloud organization policy `iam.disableServiceAccountKeyCreation`.

## Architecture
- **Message pushes:** `onMessageCreated` (`conversations/{conversationId}/messages/{messageId}`, Gen 2 Firestore trigger)
  - Skips deleted messages and excludes the sender.
  - Checks `users/{uid}/blocked/{senderId}`, `users/{uid}/chat_prefs/{conversationId}.muted`, `notificationsEnabled`, `channelAlertsEnabled`, and `messagePreviewEnabled`.
  - Dispatches FCM data-only pushes including `conversationId`, `chatId`, `senderId`, `senderName`, `body`, `senderPhotoUrl`, and `silent`.
  - Clears invalid/unregistered `fcmToken` values automatically.
- **Incoming call pushes:** `onCallCreated` and `onCallUpdated` (`calls/{callId}`, Gen 2 Firestore triggers)
  - Sends high-priority FCM data-only pushes when a call enters `RINGING` (respects blocked users, TTL, and `callRingtoneEnabled`).
  - Handles `OUTGOING -> RINGING`, `ACCEPTED`, `REJECTED`, `ENDED`, and `MISSED` transitions, sending `call_cancelled` to dismiss ringing notifications and notify the caller on rejection/missed calls.
- **Health endpoint:** `health` (HTTPS Gen 2) — returns `{ ok: true, mode: "firebase-functions-gen2-adc", authMode: "application-default-credentials", requiresServiceAccountKey: false, ... }`.
- **Optional Secret Manager endpoints:** `cloudinarySignature` (uses Secret Manager via `defineSecret`) and `turnCredentials`. Note: Cloudinary uploads currently continue working on your existing Cloudflare Worker (`kognoux-com`) without changes.
- **OneSignal:** Not required for delivery under this architecture (no service account JSON upload to OneSignal needed). Android `OneSignalBridge.DELIVERY_ENABLED` is `false` to prevent duplicate notifications.

## Prerequisites
1. **Firebase Blaze plan** is required for Firebase Cloud Functions Gen 2 and Eventarc Firestore triggers.
2. Enable required APIs in Google Cloud project **`loveflew`** (project number `991729457269`):
   - `cloudfunctions.googleapis.com`
   - `run.googleapis.com`
   - `eventarc.googleapis.com`
   - `cloudbuild.googleapis.com`
   - `artifactregistry.googleapis.com`
   - `secretmanager.googleapis.com`
   - `fcm.googleapis.com`
   - `firestore.googleapis.com`

## Least-Privilege IAM Roles (No Key File!)
Verify the default runtime service account (typically `991729457269-compute@developer.gserviceaccount.com`) has only what it needs:
- `roles/firebasecloudmessaging.admin` — send FCM messages via ADC
- `roles/datastore.user` — read/update user tokens, preferences, blocks, conversations, and calls in Firestore
- `roles/eventarc.eventReceiver` — receive Gen 2 Firestore Eventarc triggers

## Deploy from Google Cloud Shell (No PC or key file required)
You can run these directly inside Google Cloud Shell in your browser:

```bash
# 1. Confirm project and APIs
gcloud config set project loveflew
gcloud services enable cloudfunctions.googleapis.com run.googleapis.com eventarc.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com secretmanager.googleapis.com fcm.googleapis.com firestore.googleapis.com

# 2. Check your Firestore database region (must match FUNCTIONS_REGION if not nam5/us-central1)
gcloud firestore databases describe --database="ai-studio-android-pulsecha-89b492d2-a0cd-4be4-8d8d-6f7f12eb575e" --format="value(locationId)"

# 3. Grant least-privilege IAM roles to the default runtime service account
PROJECT_NUMBER=991729457269
SA="${PROJECT_NUMBER}-compute@developer.gserviceaccount.com"
gcloud projects add-iam-policy-binding loveflew --member="serviceAccount:${SA}" --role="roles/firebasecloudmessaging.admin"
gcloud projects add-iam-policy-binding loveflew --member="serviceAccount:${SA}" --role="roles/datastore.user"
gcloud projects add-iam-policy-binding loveflew --member="serviceAccount:${SA}" --role="roles/eventarc.eventReceiver"

# 4. Install dependencies & run unit tests
cd functions
npm install
npm test

# 5. Deploy ONLY the push notification functions + health check first
#    (keeps Cloudinary on your existing Cloudflare Worker with zero interruption)
cd ..
firebase deploy --only functions:health,functions:onMessageCreated,functions:onCallCreated,functions:onCallUpdated --project loveflew
```

If you later also want to migrate Cloudinary signing off the Cloudflare Worker into Secret Manager:
```bash
firebase functions:secrets:set CLOUDINARY_CLOUD_NAME --project loveflew
firebase functions:secrets:set CLOUDINARY_API_KEY --project loveflew
firebase functions:secrets:set CLOUDINARY_API_SECRET --project loveflew
firebase deploy --only functions:cloudinarySignature --project loveflew
```

## Verify Deployment
```bash
curl -sS https://<REGION>-loveflew.cloudfunctions.net/health
```
Expected response includes `"ok":true`, `"authMode":"application-default-credentials"`, `"requiresServiceAccountKey":false`, and `"triggers":["onMessageCreated","onCallCreated","onCallUpdated"]`.
