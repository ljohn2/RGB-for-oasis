# Building the Android App from Source

The Android app is a standalone Kotlin + Jetpack Compose (Material 3) project located in [`android/`](../android).

## Prerequisites
- **JDK 17+** (tested with Android Studio JBR / OpenJDK 25)
- **Android SDK** with Platform **API 36** and Build-Tools **36.0.0** (`minSdk = 26`, `targetSdk = 36`)
- Set `ANDROID_HOME` (or create a local `android/local.properties` file containing `sdk.dir=/path/to/Android/Sdk` — this file is gitignored)

## Debug Build
Using the included Gradle wrapper (`Gradle 9.6.0`):

**macOS / Linux:**
```bash
cd android
./gradlew assembleDebug
```

**Windows (PowerShell):**
```powershell
cd android
.\gradlew.bat assembleDebug
```

Output APK: `android/app/build/outputs/apk/debug/app-debug.apk`

## Signed Release Build
Release signing credentials are **never committed** to the repository. To build a signed release APK, provide a JKS keystore via either `android/keystore.properties` (gitignored) or environment variables:

### Option A: `android/keystore.properties`
```properties
storeFile=/absolute/path/to/your-release.jks
storePassword=your-store-password
keyAlias=your-key-alias
keyPassword=your-key-password
```

### Option B: Environment Variables
- `OASIS_KEYSTORE_PATH`
- `OASIS_KEYSTORE_PASSWORD`
- `OASIS_KEY_ALIAS`
- `OASIS_KEY_PASSWORD`

Then run:
```bash
cd android
./gradlew assembleRelease
```

Output APK: `android/app/build/outputs/apk/release/app-release.apk`

### Generating Your Own Keystore
```bash
keytool -genkeypair -v \
  -keystore release.jks \
  -alias oasislights \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Afterglow, O=Community, C=US"
```
Keep your keystore file and passwords outside the repository.
