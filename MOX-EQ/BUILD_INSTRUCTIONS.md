# Build

JDK 17 or newer and Android SDK 35.

```bash
gradle -p MOX-EQ assembleDebug -PrepoId=123456    # -PrepoId is not needed on GitHub Actions
gradle -p MOX-EQ testDebugUnitTest
```

APK: `app/build/outputs/apk/debug/app-debug.apk`
