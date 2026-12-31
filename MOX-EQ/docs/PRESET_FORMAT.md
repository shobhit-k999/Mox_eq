# MOX-EQ file formats: presets, libraries, backups

All files are UTF-8 JSON with `"format": "moxeq"` and `"version": 2`. The `type` field says what the file is.
File extension for presets and libraries is `.moxeq`; backups are `.json`. Maximum size 2 MB (backups 8 MB).

## Preset (`"type": "preset"`)

```json
{
  "format": "moxeq", "version": 2, "type": "preset",
  "name": "My preset", "category": "Rock", "favorite": false, "id": "optional-uuid",
  "eq": {
    "preamp": -3.0,
    "bands": [ { "f": 31, "g": 4.0 }, { "f": 62, "g": 2.5 }, { "f": 16000, "g": 1.0 } ]
  },
  "filters": [ { "type": "highshelf", "f": 8000, "g": 2.5, "q": 0.8, "on": true } ],
  "fx": { "width": 135, "comp": 30 }
}
```

| Field | Rule |
|---|---|
| `name` | required, 1 to 64 characters, control characters removed |
| `category` | optional, default `User` |
| `eq.bands` | required, 1 to 31 bands, `f` 10 to 24000 Hz and unique, `g` clamped to -15..+15 dB; sorted on load |
| `eq.preamp` | clamped to -24..+12 dB |
| `filters` | optional, first 8 kept; `type` is `peak`, `lowshelf`, `highshelf`, `highpass`, `lowpass`, `notch` or `bandpass`; `f` 20..20000, `g` -15..+15, `q` 0.1..20 |
| `fx` | optional; only values that differ from the default need to be present; unknown keys are ignored; values are clamped to each effect's range |

Effect keys: `bass mid treble tilt vocal loud sub dbass subh comp cl cm ch deess gate loudgain width midg sideg
xfeed haas balance mono swap pol virt rev room damp exc tube tape boost limiter ceiling protect agc dither`.
Ranges and defaults are defined in `core/Model.kt` (`Fx.all`).

Safety rules on import: a file can never switch the limiter off (`"limiter": 0` is dropped with a warning);
imported presets are added to the library and are not applied automatically; a file that fails validation
changes nothing.

Applying a preset replaces bands, preamp, filters and effects. `limiter`, `ceiling`, `protect` and `balance`
keep their current value unless the preset sets them. Built-in presets are re-sampled onto the band layout
in use; user presets bring their own layout.

## Library (`"type": "library"`)

`{ "format": "moxeq", "version": 2, "type": "library", "presets": [ <preset>, ... ] }`
Invalid entries are skipped and reported; valid ones are imported.

## Backup (`"type": "backup"`)

```json
{ "format": "moxeq", "version": 2, "type": "backup", "app": "1.0.0", "created": 1790000000000,
  "presets": [ ... ], "builtinFavorites": [ "builtin:rock" ],
  "themes": [ <theme objects, see THEME_FORMAT.md> ],
  "devices": { "version": 1, "active": "id", "profiles": [ { "id", "name", "category", "kind", "match", "preset", "configName", "auto", "config" } ] },
  "rules": { "version": 1, "rules": [ { "id", "name", "enabled", "trigger", "arg", "actions": [ { "type", "arg", "value" } ] } ] },
  "state": { <live configuration, same shape as a preset body plus "on", "presetId", "presetName"> },
  "prefs": { <application preferences> } }
```

Restoring validates the header, writes a local backup of the current configuration, then replaces each
section; sections that are missing or unreadable are left as they are. Wallpaper images are not part of a backup.

## Version 1 (legacy, import only)

Text files starting with `#MOXEQ 1` (`key = value` lines: `name`, `preamp`, `gain`,
`bass`, `mid`, `treble`, `balance`, `limiter.ceiling`, `eq.31` ... `eq.16k`) are still accepted and become
10-band presets.


## Additional keys

- Filter type `"allpass"` (frequency and Q; gain is ignored).
- New effect keys, all optional and clamped like the others, including `rtype` (0 to 7), `rdiff`, `rer`, `rwidth`,
  `esync` (0 to 7), `bpm`, `expand`, `expthr`, `tatk`, `tsus`, `rotary`, `rotfast`, `fshift`, and the keys
  (`chorus`, `flang`, `phaser`, `vib`, `trem`, `apan`, `wah`, `ring`, `drive`, `clip`, `bits`, `down`, `dgate`, `predelay`, `etone`, `estraight`).
  Older app versions report unknown keys as warnings and ignore them.
