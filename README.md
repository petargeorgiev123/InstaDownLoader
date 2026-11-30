# InstaDownLoader

Android app (Kotlin, Jetpack Compose, Android 8.0+) that saves Instagram videos to the phone. Share a Reel or
video post from Instagram to InstaDownLoader and it downloads in the background to `Movies/InstaDownLoader`.

For personal use only. It reads Instagram's public web pages, which goes against Instagram's Terms of Use and
can stop working when Instagram changes them. Only download content you have the right to save.

The spec is in `.kiro/specs/insta-downloader/` (requirements, design, tasks).

## Get the APK

The app is built by GitHub Actions on every push to `main` (workflow `.github/workflows/android.yml`).

Direct link to the latest APK (no login needed, open it on the phone):
https://github.com/petargeorgiev123/InstaDownLoader/releases/download/latest-build/InstaDownLoader.apk

Or from the run artifacts (needs a GitHub login):

1. Open the repository on GitHub, go to **Actions**, open the latest **Android build** run.
2. Download the **InstaDownLoader-N** artifact (a zip) and unzip it to get `app-debug.apk`.
3. Copy it to the phone and open it. Allow "Install unknown apps" for your file manager or browser when asked.

### Installing updates over an older build

Without a fixed signing key, each CI run signs with a different debug key, so Android refuses to install a new
build over an old one ("App not installed"). Either uninstall the old one first, or set a fixed key once:

1. Create a key: `keytool -genkeypair -v -keystore insta.jks -alias insta -keyalg RSA -keysize 2048 -validity 10000`
2. In the repository **Settings > Secrets and variables > Actions**, add:
   - `SIGNING_KEYSTORE_BASE64`: output of `base64 -w0 insta.jks`
   - `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` (`insta`), `SIGNING_KEY_PASSWORD`
3. Keep `insta.jks` private and never commit it (it is in `.gitignore`).

## Build locally

Needs JDK 17 and the Android SDK (or Android Studio). No Gradle wrapper is committed, so use Gradle 8.10.2:

```
gradle testDebugUnitTest assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```
