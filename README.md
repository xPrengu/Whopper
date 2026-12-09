# Whopper

Whopper is a native Android video-clipping app. The current milestone lets you select a local video and shows its filename, duration, file size, and thumbnail.

## Automated APK builds

GitHub Actions builds a debug APK whenever a change is pushed to `main`, and also supports manual runs.

1. Open the repository's **Actions** tab.
2. Open the latest **Build Whopper APK** run.
3. After the run succeeds, download the **Whopper-debug-apk** artifact.
4. Extract the downloaded artifact ZIP and install `app-debug.apk` on your Android phone.

Artifacts are retained for 14 days. Debug APKs are for testing and are not signed for Play Store distribution.

## Local build

Use a local Gradle 9.6.1 installation and run:

```sh
gradle --no-daemon clean testDebugUnitTest assembleDebug
```

## Security

Do not commit signing keys, keystore passwords, `release.properties`, or local machine configuration. Signing files are excluded by `.gitignore`.
