# MOX-EQ

Android equalizer and audio app: graphic and parametric EQ, effects, Sound Lab, presets, device profiles,
automation and Theme Studio. Kotlin and Jetpack Compose.

| | |
|---|---|
| Package | `dev.mox.eq` |
| Version | 1.0.0 (code 1) |
| Android | 9 (API 28) or newer, target 35 |

## Credits

Built by MOX.dev with the help of AI. Main controls and features made with Claude, instructions by GPT,
UI help from Lovable.

## What Android allows

Other apps' audio can only be processed with Android's own audio effects, and support depends on the phone.
MOX-EQ's own DSP works on Sound Lab audio and the experimental capture engine.

## Updates and messages

- Update: publish a GitHub Release with a tag such as `v1.0.1` and attach the APK. Raise `versionName`
  and `versionCode` in `app/build.gradle.kts` first.
- Messages: put `messages.json` in the repository root:
  `[{"date": "2027-01-01", "title": "Hello", "text": "A short note."}]`
- The repository must be public.

## Privacy

Internet is used only to read releases and messages from GitHub. Audio stays on the phone.
