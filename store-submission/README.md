# Damoves — Google Play Store Submission Package

Everything needed to publish **Damoves v1.1.0** (`versionCode 3`) to Google Play Console.

## Pre-Submission Checklist (Action Required Before First Upload)

1. **Change `applicationId` for Google Play**
   - Currently `android/app/build.gradle` uses `applicationId "com.example.soundboard"` (kept for compatibility with the existing local Pixel installation).
   - **Google Play rejects package names starting with `com.example.`**. Before uploading your first release to Play Console, change `applicationId` to your own reverse-domain ID (for example `com.yourname.damoves` or `app.damoves`).
2. **Check bundled clips in `android/app/src/main/res/raw/`**
   - Local dance videos are ignored by Git, so confirm whether you want only public/royalty-free starter clips (or no bundled clips—Damoves includes a full empty-library onboarding prompt!) in the Play Store binary.
3. **Build the signed Android App Bundle (`.aab`)**
   - Google Play requires `.aab` (not `.apk`) for new apps.
   - Ensure your release keystore properties exist at `~/.local/share/damoves/signing/release.properties` (or pass `-PdamovesSigningProperties=...`), then run:
     ```sh
     cd android
     ./gradlew :app:testDebugUnitTest :app:lintRelease :app:bundleRelease
     ```
   - Upload `android/app/build/outputs/bundle/release/app-release.aab` to Play Console and enroll in **Play App Signing**.
4. **Host the Privacy Policy**
   - Upload [privacy-policy.html](privacy-policy.html) to a public HTTPS URL (e.g., GitHub Pages or your website) and paste that URL into **Play Console → Policy and programs → App content → Privacy policy**.

---

## Package Contents

| File | Play Console Destination | Spec / Limit |
|---|---|---|
| [texts/title.txt](texts/title.txt) | Store listing → App name | 7 / 30 chars |
| [texts/short-description.txt](texts/short-description.txt) | Store listing → Short description | 79 / 80 chars |
| [texts/full-description.txt](texts/full-description.txt) | Store listing → Full description | ~1,380 / 4,000 chars |
| [texts/release-notes-v1.1.0.txt](texts/release-notes-v1.1.0.txt) | Production release → Release notes | ~420 / 500 chars |
| [play-store-listing.md](play-store-listing.md) | Reference sheet with categories, tags, Data Safety, Content Rating, and App Access answers | — |
| [privacy-policy.html](privacy-policy.html) / [privacy-policy.md](privacy-policy.md) | App content → Privacy policy (host at HTTPS URL) | Required |
| [graphics/app-icon-512x512.png](graphics/app-icon-512x512.png) | Store listing → App icon | 512 × 512 px, 32-bit PNG |
| [graphics/feature-graphic-1024x500.png](graphics/feature-graphic-1024x500.png) | Store listing → Feature graphic | 1024 × 500 px, PNG |
| `screenshots/phone-store/*.png` | Store listing → Phone screenshots (recommended — framed with headlines) | 5 × 1080 × 1920 px (9:16) PNG |
| `screenshots/phone-raw/*.png` | Raw unframed emulator screenshots (backup / alternative) | 6 × 1080 × 2400 px PNG |

---

## Attribution

The Damoves launcher and store icon artwork incorporates Google Noto Emoji licensed under the SIL Open Font License 1.1; see [../licenses/noto-emoji-LICENSE.txt](../licenses/noto-emoji-LICENSE.txt).
