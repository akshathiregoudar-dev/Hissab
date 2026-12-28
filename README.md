# Hissab — Group Trip Expense Splitter (Android)

Offline-first Kotlin + Jetpack Compose app for fair group trip expense splitting with:
- **Warm travel theme** + **Day / Night toggle** in the top-right corner
- **Offline bill photo queue** (parses receipts via Gemini API when back on Wi-Fi)
- **Creator-only edit locking** (max 2 edits per entry + warning popup)
- **Invite link deep link** (`hissab://join/CODE`)
- **Settle Up** screen with minimum transfers, **Mark as Settled**, and **Copy WhatsApp Summary**

## Quick GitHub Setup
1. Upload/extract these files into your GitHub repository root (make sure `.github/workflows/build.yml` is preserved).
2. In Firebase Console:
   - Create a project and register Android package `com.hissab.app`.
   - Enable **Anonymous Authentication** and **Cloud Firestore**.
   - Download `google-services.json`.
3. In your GitHub repo go to **Settings → Secrets and variables → Actions** and add:
   - `GOOGLE_SERVICES_JSON` → full contents of `google-services.json`
   - `GEMINI_API_KEY` → your Gemini API key
4. Push to `main` (or trigger **Actions → Build Hissab Debug APK → Run workflow**).
5. Download `Hissab-debug-apk` from **Artifacts**, unzip, and install `app-debug.apk`.
