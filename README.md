# Bolo

Bolo is a Bangla text-to-speech Android app (`com.hexvai.banglavoice`).

- Java only, no Kotlin
- No third-party libraries; UI built in Java code
- minSdk 24, compileSdk / targetSdk 37 (Android 17)
- Dark and light mode; phone, tablet and landscape layouts

## Build the APK (phone only, no PC)

1. Create a GitHub repository.
2. Upload the **contents** of this project to the repository root
   (not the zip file itself), keeping the folder structure.
3. Open the repository's **Actions** tab.
4. Select **Android APK**, then **Run workflow**.
5. When the run finishes, download the **Bolo-debug-apk**
   artifact, unzip it, and install `app-debug.apk`.

Pushing to `main` also builds the APK automatically.

This Phase 1 build is a debug-signed APK for testing. Release signing
is added in a later phase.

## API key

No Gemini API key is stored in this code or repository, and none must
ever be committed here. In the app, open **Settings** to paste, save
or delete your own key. It is stored only on the device, encrypted
with an Android Keystore AES-GCM key, shown masked, and excluded
from backup.
