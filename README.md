# Whopper

Whopper is an Android-first, offline-capable video editing and short-form clipping workspace.

## Current foundation

- Project library with device-local project storage.
- Multi-track video editing timeline, preview, trim/split, effects, text, stickers, keyframes and export.
- Local video, photo and audio import through Android's system media picker.
- Native rendering and H.264/AAC export using Android media codecs.
- On-device Whisper transcription engine. Tiny, Base and Small model variants can be downloaded to the device; after the first model download, transcription runs locally.
- Offline highlight ranking module that explains its suggestions using speech pace, opening hooks, curiosity, expressive language, direct address and clip boundaries.

The automatic analysis interface is being integrated with the editor. Until the analysis screen is connected, the transcription and ranking classes are engine components, not a finished user workflow.

## Device compatibility

- Android 8.0+ (API 26).
- ARM64 devices for the current native build.
- JDK 17, Android SDK 36, NDK 28.2.13676358 and CMake 3.22.1.
- Processing happens on-device. No account, paid API, cloud queue or remote video upload is required.

## Build

Clone with submodules enabled:

```sh
git clone --recurse-submodules https://github.com/xPrengu/Whopper.git
cd Whopper
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is produced at:

`app/build/outputs/apk/debug/app-debug.apk`

GitHub Actions builds the debug APK on pushes to `whopper-next` and `main`, and supports manual builds from the Actions tab.

## AI processing notes

- The Whisper model is downloaded on first use and stored in app-private storage.
- Tiny is the default to keep the initial download and memory requirements modest. Base and quantized variants can be selected for a quality/speed trade-off.
- Transcription produces timestamped speech segments.
- Highlight ranking currently uses explainable offline heuristics. It does not claim to understand every visual event, and its suggestions must be previewed before export.
- Automatic speaker tracking and face-aware reframing are later enhancements, not guaranteed features of this build.

## Attribution and licenses

Whopper's editor foundation includes code from OpenCut (MIT). The local speech engine integration includes code from WhisperNote (MIT) and the upstream whisper.cpp project (MIT). Their notices and third-party terms are retained. See `LICENSE`, `NOTICE` and `THIRD_PARTY_NOTICES.md`.
