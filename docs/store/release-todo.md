# Store release: to-dos (for a Claude session on the Mac, with the built-in browser)

Status 2026-12-10. Background: `docs/mobile-app.md` (setup) and `docs/store/listing.md` (all texts and form answers).
The app stays on the test server (`DEFAULT_APP_URL` in `client/capacitor.config.ts`); reviewers use the demo login
there (Foodsharing ID 1308). Already done: Firebase config files, app links on both servers, upload key, store texts,
feature graphic, icon, screenshots (`docs/store/screenshots/`), iOS `arm64` capability.

## 1. Push in production (Firebase + Apple)
- [ ] developer.apple.com → Keys: check whether an APNs key exists; if not, create one ("Apple Push Notifications
      service"), download the `.p8`, note the Key ID. Team ID: `M5Q7Q36545`.
- [ ] Firebase console → Project settings → Cloud Messaging → Apple app configuration: upload the `.p8` (Key ID + Team ID).
- [ ] developer.apple.com → Identifiers → `ch.einab.app`: "Push Notifications" and "Associated Domains" ticked.
- [ ] Check that `FIREBASE_CREDENTIALS_JSON_BASE64` is set in the Kubernetes secret of the test server (and production).

## 2. iOS build → TestFlight
- [ ] `git pull`, then `cd client && npm install && npm run app:sync && npm run app:ios`.
- [ ] Xcode: raise "Build" (currently 2; check TestFlight for the last used number), Product → Archive → Distribute → App Store Connect.
- [ ] Install from TestFlight on a real iPhone: sign in (ID 1308 → "Testen als Neuling"), allow push, book an EinAb,
      check that the push arrives and opens the page. Tap an einab.ch/test-server `/bezirke/…` link: opens in the app?

## 3. App Store Connect
- [ ] Create the app (bundle id `ch.einab.app`, name "EinAb für Foodsharing", primary language German).
- [ ] Texts from `listing.md`: subtitle, promotional text, keywords, description, support URL, privacy URL.
- [ ] Screenshots: `docs/store/screenshots/appstore/` → iPhone 6.9".
- [ ] Category Lifestyle (secondary Productivity), price free, age rating 4+.
- [ ] App Privacy questions (from `listing.md`), tracking: No.
- [ ] App Review Information: sign-in required, user `1308`, password note, review notes from `listing.md`, contact.
- [ ] Select the TestFlight build, submit for review.

## 4. Android build → Play closed test (App Hive testers)
- [ ] Raise `versionCode` in `client/android/app/build.gradle` if a bundle with 1 was uploaded before.
- [ ] `npm run app:android` → Build → Generate Signed App Bundle with the upload keystore.
- [ ] Install on a real Android phone and repeat the push / app-link test from step 2.

## 5. Google Play Console
- [ ] Create the app (`ch.einab.app`, free, app not game).
- [ ] Main store listing: texts from `listing.md`, icon `docs/store/graphics/play-icon-512.png`,
      feature graphic `play-feature-graphic-1024x500.png`, phone screenshots `docs/store/screenshots/play/`.
- [ ] App content: privacy policy, app access (review notes), ads: none, content rating questionnaire,
      target audience (18+ or 13+, not children), data safety (from `listing.md`), data deletion URL
      `https://einab.ch/konto-loeschen`.
- [ ] Closed testing track: upload the AAB, add the App Hive testers, roll out. Enrol in Play App Signing.
- [ ] Wait 14 days with ≥ 12 opted-in testers, then apply for production access and promote the release.

## 6. Afterwards (later, not for the first review)
- [ ] When both stores approved: switch `DEFAULT_APP_URL` to `https://einab.ch`, `npx cap sync`, raise versions,
      upload new builds. Note: reviewers can't use the demo login on production, so the review notes for that and
      later builds need another way in.
