# Third-party licences

## Bundled in the APK

| Library | Version | Licence |
|---|---|---|
| Jetpack Compose (ui, foundation, animation, runtime, material3) | BOM 2024.12.01 | Apache 2.0 |
| androidx.activity:activity-compose | 1.9.3 | Apache 2.0 |
| androidx.core:core-ktx (FileProvider) | 1.15.0 | Apache 2.0 |
| Transitive AndroidX libraries (lifecycle, savedstate, annotation, collection, startup, profileinstaller, emoji2, ...) | as resolved | Apache 2.0 |
| Kotlin standard library | 2.0.21 | Apache 2.0 |
| kotlinx.coroutines | as resolved | Apache 2.0 |

Copyright The Android Open Source Project and JetBrains s.r.o. respectively.
Licence text: https://www.apache.org/licenses/LICENSE-2.0

## Build and test only (not in the APK)

Android Gradle Plugin 8.7.3 and Kotlin Gradle/Compose plugins 2.0.21 (Apache 2.0), JUnit 4.13.2 (EPL 1.0),
org.json 20240303 (public domain), Robolectric 4.14.1 (MIT), Roborazzi 1.26.0 (Apache 2.0),
Compose UI Test (Apache 2.0).

## Algorithms

Independent implementations of published techniques: Robert Bristow-Johnson's Audio EQ Cookbook biquads,
a Schroeder/Freeverb-style reverb topology, Paul Kellet's pink-noise filter (public domain coefficients),
a textbook radix-2 FFT, polyBLEP band-limiting for the square and sawtooth generators, a Chamberlin
state-variable filter (auto-wah) and first-order all-pass phaser stages. All are written from the published maths; no library code was copied. No source code, graphics, presets or branding from other equalizer apps are included.
All icons and visuals are drawn in code; there are no bitmap assets.

The Android SDK itself is covered by the Android SDK licence.
