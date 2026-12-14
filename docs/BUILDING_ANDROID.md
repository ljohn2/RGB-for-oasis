# Building the Android app from source

The Android app is a standalone Kotlin and Jetpack Compose (Material 3) project in [`android/`](../android).

## Prerequisites

- JDK 17 or newer (tested with Android Studio JBR / OpenJDK 25)
- Android SDK with Platform API 36 and Build-Tools 36.0.0 (`minSdk = 26`, `targetSdk = 36`)
- `ANDROID_HOME` set in your environment, or a local `android/local.properties` file containing `sdk.dir=/path/to/Android/Sdk` (gitignored)

## Debug build

Using the included Gradle wrapper (Gradle 9.6.0):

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

## Signed release build

Release signing credentials are never committed to the repository. To build a signed release APK, provide a JKS keystore through `android/keystore.properties` (gitignored) or environment variables.

### Option A: `android/keystore.properties`

```properties
storeFile=/absolute/path/to/your-release.jks
storePassword=your-store-password
keyAlias=your-key-alias
keyPassword=your-key-password
```

### Option B: Environment variables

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

### Generating your own keystore

```bash
keytool -genkeypair -v \
  -keystore release.jks \
  -alias oasislights \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Afterglow, O=Community, C=US"
```

Keep your keystore file and passwords outside the repository.
