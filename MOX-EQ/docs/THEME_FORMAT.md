# MOX-EQ theme format (`.moxtheme`)

UTF-8 JSON, `"format": "moxtheme"`, `"version": 1`. Themes are data only; all drawing code lives in `ui/`.

```json
{
  "format": "moxtheme", "version": 1,
  "name": "My graphite",
  "style": "graphite",
  "dark": true,
  "colors": { "accent": "#FF3DDC84", "background": "#FF101214", "surface": "#FF1B1E21", "text": "#FFD9DDE0" },
  "typography": { "family": "condensed", "scale": 1.0 },
  "shape": { "radius": 4 },
  "controls": { "button": "graphite", "slider": "graphite", "knob": "skeuo", "card": "graphite" },
  "motion": 0.8,
  "blur": 0.5
}
```

| Field | Values |
|---|---|
| `name` | required, 1 to 64 characters |
| `style` | required: `swiss`, `skeuo`, `graphite`, `glass`. Sets the window background, header and navigation treatment |
| `dark` | light or dark base |
| `colors.*` | `#RRGGBB` or `#AARRGGBB`; alpha is ignored. Missing colours fall back to the style's palette |
| `typography.family` | `sans`, `serif`, `mono`, `condensed` |
| `typography.scale` | 0.8 to 1.4 |
| `shape.radius` | 0 to 32 dp |
| `controls.*` | each one of the four style names; missing values follow `style` |
| `motion` | 0 to 1 (0 turns transitions off) |
| `blur` | 0 to 1, wallpaper blur; needs Android 12 or newer |

Out-of-range numbers are clamped. A file with a wrong `format`, an unsupported `version`, an unknown `style`
or no `name` is rejected and nothing changes.

Wallpapers are local: the chosen image is copied into the app's private `wallpapers/` folder and referenced
by file name in the internal store only. Exported themes never contain or reference an image.

Internal storage: `themes.json` holds the user's themes in this format plus `id` and `wallpaper`.
The selected theme id and the light/dark override for built-in themes are application preferences.
