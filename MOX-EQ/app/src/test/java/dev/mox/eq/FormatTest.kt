package dev.mox.eq

import dev.mox.eq.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FormatTest {
    private var n = 0
    private val id: (String) -> String = { "id${n++}" }

    @Test fun presetRoundTrip() {
        val p = Preset("x", "My preset", "Rock", false, true, EqConfig(BandLayouts.freqs(15), FloatArray(15) { it - 7f }, -3.5f,
            listOf(Filter(FilterType.HIGH_SHELF, 8000f, 2.5f, .8f), Filter(FilterType.NOTCH, 50f, 0f, 8f, false)), mapOf("width" to 140f, "comp" to 30f)))
        val r = PresetCodec.decode(PresetCodec.encode(p).toString(), id)
        assertNull(r.error); assertEquals(1, r.presets.size)
        val q = r.presets[0]
        assertEquals("My preset", q.name); assertEquals("Rock", q.category); assertTrue(q.favorite)
        assertArrayEquals(p.config.freqs, q.config.freqs, 0f); assertArrayEquals(p.config.gains, q.config.gains, 0f)
        assertEquals(-3.5f, q.config.preamp, 0f); assertEquals(p.config.filters, q.config.filters); assertEquals(p.config.fx, q.config.fx)
    }

    @Test fun rejectsForeignAndBrokenFiles() {
        assertNotNull(PresetCodec.decode("hello", id).error)
        assertNotNull(PresetCodec.decode("{\"format\":\"other\"}", id).error)
        assertNotNull(PresetCodec.decode("{\"format\":\"moxeq\",\"version\":99,\"type\":\"preset\"}", id).error)
        assertNotNull(PresetCodec.decode("{\"format\":\"moxeq\",\"version\":2,\"type\":\"preset\",\"name\":\"a\"}", id).error)
        assertNotNull(PresetCodec.decode("{\"format\":\"moxeq\",\"version\":2,\"type\":\"preset\",\"name\":\"a\",\"eq\":{\"bands\":[{\"f\":5,\"g\":0}]}}", id).error)
        assertNotNull(PresetCodec.decode("{\"format\":\"moxeq\",\"version\":2,\"type\":\"preset\",\"name\":\"\",\"eq\":{\"bands\":[{\"f\":100,\"g\":0}]}}", id).error)
    }

    @Test fun clampsValuesAndNeverDisablesTheLimiter() {
        val t = "{\"format\":\"moxeq\",\"version\":2,\"type\":\"preset\",\"name\":\"Loud\",\"eq\":{\"preamp\":40,\"bands\":[{\"f\":100,\"g\":99},{\"f\":1000,\"g\":-99}]}," +
            "\"filters\":[{\"type\":\"peak\",\"f\":1000,\"g\":50,\"q\":900},{\"type\":\"wat\"}],\"fx\":{\"limiter\":0,\"boost\":80,\"nope\":3}}"
        val r = PresetCodec.decode(t, id)
        assertNull(r.error)
        val c = r.presets[0].config
        assertEquals(12f, c.preamp, 0f); assertEquals(15f, c.gains[0], 0f); assertEquals(-15f, c.gains[1], 0f)
        assertEquals(1, c.filters.size); assertEquals(15f, c.filters[0].gain, 0f); assertEquals(20f, c.filters[0].q, 0f)
        assertEquals(1f, c.fx("limiter"), 0f); assertEquals(12f, c.fx("boost"), 0f); assertFalse(c.fx.containsKey("nope"))
        assertTrue(r.warnings.isNotEmpty())
    }

    @Test fun readsLegacyVersion1Text() {
        val r = PresetCodec.decode("#MOXEQ 1\ntype = preset\nname = Old one\npreamp = -2.0\nbass = 3\nlimiter = off\neq.31 = 4\neq.1k = -2.5\neq.16k = 20\n", id)
        assertNull(r.error)
        val p = r.presets[0]
        assertEquals("Old one", p.name); assertEquals(10, p.config.freqs.size); assertEquals(4f, p.config.gains[0], 0f)
        assertEquals(-2.5f, p.config.gains[5], 0f); assertEquals(15f, p.config.gains[9], 0f); assertEquals(3f, p.config.fx("bass"), 0f)
        assertEquals(1f, p.config.fx("limiter"), 0f)
    }

    @Test fun libraryKeepsValidPresetsAndSkipsBadOnes() {
        val good = PresetCodec.encode(Builtins.list[1])
        val lib = JSONObject().put("format", "moxeq").put("version", 2).put("type", "library")
            .put("presets", org.json.JSONArray().put(good).put(JSONObject().put("name", "bad")))
        val r = PresetCodec.decode(lib.toString(), id)
        assertNull(r.error); assertEquals(1, r.presets.size); assertEquals("Rock", r.presets[0].name)
    }

    @Test fun builtInLibraryIsComplete() {
        val names = Builtins.list.map { it.name }
        for (n in PresetCodec.categories) assertTrue(n, n in names)
        for (n in listOf("MOX Crystal", "MOX Deep", "MOX Studio", "MOX Spatial", "MOX Warm", "MOX Neutral")) assertTrue(n, n in names)
        assertEquals(names.size, Builtins.list.map { it.id }.toSet().size)
        Builtins.list.forEach { assertTrue(it.name, it.config.preamp <= 0f) }
    }

    @Test fun themeRoundTripAndValidation() {
        val t = Themes.builtins[3].copy(name = "Mine", radius = 18f, knob = Style.SKEUO, fontScale = 1.2f)
        val back = Themes.decode(Themes.encode(t))!!
        assertEquals(t.copy(id = "", builtin = false, wallpaper = ""), back)
        assertNull(Themes.decode(JSONObject("{\"format\":\"moxtheme\",\"version\":1,\"name\":\"x\",\"style\":\"neon\"}")))
        assertNull(Themes.decode(JSONObject("{\"format\":\"nope\"}")))
        val clamped = Themes.decode(JSONObject("{\"format\":\"moxtheme\",\"version\":1,\"name\":\"x\",\"style\":\"swiss\",\"shape\":{\"radius\":900},\"typography\":{\"scale\":9}}"))!!
        assertEquals(32f, clamped.radius, 0f); assertEquals(1.4f, clamped.fontScale, 0f)
    }
}
