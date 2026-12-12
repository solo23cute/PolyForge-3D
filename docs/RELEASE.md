# Release checklist

Four tracks, in order of risk. Do the top items first.

## 1. Signing key safety

The key `my-upload-key.jks` signs every update. If you lose it, you cannot
update the app for people who installed it. Treat it as the most important
file in this project.

Current certificate (not a secret, use it to check a backup):

- SHA-1: `A2:15:F3:B7:86:F5:DB:18:6D:F4:39:F4:19:60:66:78:9E:5A:3F:4D`
- SHA-256 of the cert: `46adb15aad9d3fc044a6350f63c97e0e7dbb36a58ec9b4b4745aae3fa2fc399f`

Do these once:

1. Copy `my-upload-key.jks` to a password manager (as a file) or a private
   encrypted disk. Do not keep the only copy in this workspace.
2. Keep the two passwords in the same password manager entry.
3. Set a strong store and key password. Change it with:
   `keytool -storepasswd -keystore my-upload-key.jks` and
   `keytool -keypasswd -alias upload -keystore my-upload-key.jks`.
4. After a password change, put the new values in Freebuff under
   **Settings → Project settings → Secrets** as `STORE_PASSWORD` and
   `KEY_PASSWORD`, and put the key path in `KEYSTORE_PATH`.
5. Never commit the key. `.gitignore` blocks `*.jks` and `*.keystore`.

Build a signed APK only with the secrets set:

```
gradle :app:assembleRelease
```

## 2. Version numbers

`version.properties` is the only place with the version:

```
versionCode=2
versionName=1.1.0
```

- Raise `versionCode` by 1 for every APK you give to anyone and every store
  upload. The store rejects a build with a code it already has.
- Raise `versionName` for a visible change: `major.minor.patch`.
- The Library screen and every crash report show the version, so a report
  always matches one build.

## 3. App Check on sideloaded builds

- Normal release builds use the reCAPTCHA provider with the site key in
  `app/src/main/res/values/firebase_applet_config.xml`.
- A build you install by hand may fail to get an App Check token. App Check
  guards the AI calls only. The app has no login and no cloud database now.
- Build a test copy that uses the debug provider:

```
gradle :app:assembleRelease -Psideload=true
```

Install it, open the app, then read the debug token from logcat:

```
adb logcat | grep -i "App Check"
```

Add that token in the Firebase console: **App Check → Apps → your Android app
→ Manage debug tokens → Add**. The token is tied to one install; make a new
one when the app data is cleared.

- Never ship a `-Psideload=true` build to the store.

## 4. Store testing (Play Console)

Do this after 1 to 3.

1. Create a Play Console account and a new app with package
   `com.aistudio.polyforge3d.mrvqtz`.
2. Build the store bundle: `gradle :app:bundleRelease`. The file is
   `app/build/outputs/bundle/release/app-release.aab`. Upload the AAB, not the
   APK.
3. Turn on Play App Signing. Google signs the store build with its own key.
4. Copy the **App signing key certificate SHA-1** from **Play Console → Test
   and release → Setup → App signing** and add it as a fingerprint in the
   Firebase Android app. This is a second SHA-1, next to the upload key.
5. Upload to **Testing → Internal testing**, add testers, and send the opt-in
   link.
6. Raise `versionCode` for every later upload.
