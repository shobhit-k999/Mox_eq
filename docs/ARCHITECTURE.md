# Architecture

```
            features/ (screens)            ui/ (theme renderer, controls, graphs)
                    |                                   |
                    v                                   v
   core/AudioState  --- EqConfig --->  engine/Engines.apply()
   (live, observable)                    |            |               |
        ^      ^                         v            v               v
        |      |                  SystemEngine   LabEngine.chain  CaptureEngine.chain
  PresetStore  Profiles           (AudioEffect)   (DspChain)        (DspChain)
  Automation   Backup                                 \               /
                                                     engine/Analyzer  ---> graphs
```

## One model, three consumers

`EqConfig` (bands, preamp, parametric filters, effect values) is the only description of a sound.
`Curve.filters(config)` turns it into a list of biquad filters: one peaking filter per graphic band, the tone
controls as shelves and peaks, the user's parametric filters, and the speaker-protection high-pass.

- **Graphs** evaluate that list analytically (`Biquad.magDb`).
- **MOX DSP** (`DspChain`) runs exactly those biquads, then the non-linear and stereo stages.
- **System engine** cannot run arbitrary filters, so it samples the same curve at 31 one-third-octave points
  and loads them into `DynamicsProcessing` pre-EQ bands.

`DspTest.measuredGainMatchesTheDrawnCurve` plays sines through the chain and checks them against the drawn curve.

## Threads

- UI thread: all state. `AudioState.apply()` coalesces changes to one engine update per frame.
- Audio threads (`mox-lab`, `mox-capture`): generate or read, `DspChain.process`, write. No allocation,
  no locks except one uncontended monitor per block for meter accumulators. Parameters arrive as an
  immutable block through a volatile reference.
- Analyser: FFT and UI state on a background dispatcher, only while a screen showing it is visible.

## Storage

App-private JSON files written atomically (`Store.write`: temp file, fsync, rename, previous version kept as
`.bak` and used if the main file is damaged): `state.json`, `presets.json`, `devices.json`, `rules.json`,
`themes.json`, plus `backups/` and `wallpapers/`. Preferences are in SharedPreferences (`Prefs`).

## Adding an effect

1. Add an `FxDef` to `Fx.all` in `core/Model.kt` (key, label, group, range, default, path).
2. If it shapes the frequency response, add its filter in `Curve.filters`; otherwise add a stage in
   `DspChain.process` with its parameters in the `P` block, or a system effect in `EffectRack.apply`.
3. Nothing else: the effects screen, presets, validation, automation, backups and the availability list
   are generated from `Fx.all`.

## Adding a screen

Add a composable in `features/`, a name in `Nav.sections`, a glyph in `NavGlyph` and a branch in `Content`.


## MOX DSP signal order

```text
input guard (NaN/Inf -> silence) -> polarity / swap / mono -> smoothed preamp
 -> biquad cascade (graphic bands, tone, parametric filters, speaker protection)
 -> tube -> tape -> exciter -> subharmonic
 -> FxRack: gate -> expander -> transient shaper -> overdrive -> sample-rate reducer -> bit crusher -> auto-wah
            -> phaser -> flanger -> chorus -> vibrato -> rotary -> frequency shifter -> ring mod -> tremolo -> auto-pan
 -> mid/side width -> crossfeed -> Haas -> reverb (type, pre-delay, early reflections, width) -> echo (free or tempo-synced)
 -> compressor -> smoothed boost / balance -> auto gain -> limiter -> dither
 -> output guard (non-finite -> reset all states) -> hard clamp to full scale
```

`FxRack` (engine/Effects.kt) owns its delay lines and LFO phases; `RackParams` is its immutable parameter block,
built in `DspChain.configure()` off the audio thread. A stage whose amount is zero costs one comparison.

## Analyser data

Audio threads write into three rings (mono sum, left, right). `Analyzer.update()` (background dispatcher, display rate)
derives everything else: spectrum bars, peak hold, strongest peak, one spectrogram column per frame, and a 512-point
oscilloscope/vectorscope snapshot. `frozen` simply stops `update()`, so every view holds the same instant.


## Loudness

`engine/Loudness.kt` is fed per sample from `Analyzer.feedPost` (audio thread, no allocation): two K-weighting biquads per
channel, 100 ms energy hops in a one-hour ring, and a 4-phase, 12-tap interpolator for true peak. `Analyzer.update()`
reads momentary, short-term and gated integrated values about ten times a second.
