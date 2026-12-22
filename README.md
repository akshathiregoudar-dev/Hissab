# Hissab — Group Trip Expense Splitter (v2)

Offline-first native Android app (**Kotlin + Jetpack Compose + Material 3**) for fair, respectful group trip expense splitting.

## What's New in v2
- **High-Contrast Warm Travel Theme (Day & Night):** Explicit Material 3 color slots (no default purple fallbacks), crisp WCAG-verified text contrast across Day, Night, dialogs, chips, locked fields, and glowing orange pending cards.
- **Scan-Only Camera Inside Add Expense (Food & Fuel only):** Opens the camera directly, auto-rotates via EXIF, extracts items/amounts with Gemini AI, and **immediately deletes the temp photo file** from cache (zero photo storage). Stay uses simple Place + Amount entry with no camera icon.
- **Locked Amounts:** Once an item or bill amount is entered (by AI or manually), its amount is locked and cannot be altered—even within the creator's 2 allowed edits.
- **Food Claiming & Smart Unclaimed Check:** Uploading a Food bill triggers a notification to all members to pick what they ate and tap **OK** to freeze their selection. If any item/amount stays unclaimed or someone locks with ₹0, only the **uploader** sees a private diagnostic alert and can **Remove** a member from that specific bill if they genuinely didn't eat.
- **Private Tap-to-View Settle Up + Orange Glow:** Removes public "X owes Y ₹Z" rows. Cards display only the expense type/title/uploader, glowing **bright orange** while pending and turning calm sage when settled. Tap a card to view your private share (or, if uploader, mark each friend settled).
- **Private "Lend" Tab (4th Bottom Nav Tab):** Strictly 2-person 1-on-1 micro-loans visible only to the lender and borrower.
- **Real Offline Persistence & Firebase Sync:** Saves all trip data locally on disk so it survives restarts with zero signal, and syncs live via Firebase Auth (Anonymous) + Cloud Firestore when online.

## Setup Instructions
1. Extract this ZIP directly into the **root** of your GitHub repository (keep `.github/workflows/build.yml` at the root).
2. In **Firebase Console** (project `Hissab`, Android package `com.hissab.app`):
   - Enable **Authentication → Sign-in method → Anonymous**.
   - Create a **Cloud Firestore** database (Production mode or Test mode), then paste the contents of **`firestore.rules`** from this repo into **Firestore Database → Rules → Publish**.
3. In your GitHub repo **Settings → Secrets and variables → Actions → Secrets**:
   - `GOOGLE_SERVICES_JSON`: full text of your downloaded `google-services.json`.
   - `GEMINI_API_KEY`: your Gemini API key (optional for UI testing, required for AI camera scanning).
4. Push to `main` (or trigger **Actions → Build Hissab Debug APK → Run workflow**).
5. Download **`Hissab-debug-apk`** from **Artifacts**, unzip, and install `app-debug.apk`.
