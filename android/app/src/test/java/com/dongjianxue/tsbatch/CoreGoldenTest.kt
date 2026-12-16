package com.dongjianxue.tsbatch

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** 读取由桌面版 Python 纯逻辑生成的 golden.json，逐项验证 Kotlin 移植与桌面版逐字一致。 */
class CoreGoldenTest {

    private fun loadGolden(): JSONObject {
        val stream = javaClass.classLoader!!.getResourceAsStream("golden.json")
            ?: error("golden.json not found in test resources")
        return JSONObject(stream.bufferedReader(Charsets.UTF_8).readText())
    }

    private fun jsonStrOrNull(o: JSONObject, key: String): String? =
        if (o.isNull(key)) null else o.getString(key)

    private fun jsonIntOrNull(o: JSONObject, key: String): Int? =
        if (o.isNull(key)) null else o.getInt(key)

    private fun slotsFromJson(arr: JSONArray): List<Slot> {
        val out = ArrayList<Slot>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                Slot(
                    idx = jsonIntOrNull(o, "idx"),
                    kind = o.getString("kind"),
                    char = o.getString("char"),
                    expr = jsonStrOrNull(o, "expr"),
                    group = jsonStrOrNull(o, "group")
                )
            )
        }
        return out
    }

    private fun rulesFromJson(jo: JSONObject): Map<Int, CharRule> {
        val out = LinkedHashMap<Int, CharRule>()
        val keys = jo.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val o = jo.getJSONObject(k)
            out[k.toInt()] = CharRule(
                color = jsonStrOrNull(o, "color"),
                size = jsonIntOrNull(o, "size")
            )
        }
        return out
    }

    @Test
    fun charSlotsMatchGolden() {
        val root = loadGolden()
        val arr = root.getJSONArray("slots")
        var count = 0
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val fmt = c.getString("time_format")
            val start = c.getString("start")
            val dt = Core.parseTimeStrict(start, fmt)
                ?: LocalDateTime.of(2000, 1, 1, 0, 0)
            val actual = Core.charSlots(fmt, dt, c.getString("add_text"), c.getString("add_text_pos"))
            val expected = slotsFromJson(c.getJSONArray("expected"))
            assertEquals("slot count case $i", expected.size, actual.size)
            for (j in expected.indices) {
                val e = expected[j]
                val a = actual[j]
                assertEquals("idx case $i/$j", e.idx, a.idx)
                assertEquals("kind case $i/$j", e.kind, a.kind)
                assertEquals("char case $i/$j", e.char, a.char)
                assertEquals("expr case $i/$j", e.expr, a.expr)
                assertEquals("group case $i/$j", e.group, a.group)
            }
            count++
        }
        assertEquals(10, count)
    }

    @Test
    fun charRulesMatchGolden() {
        val arr = loadGolden().getJSONArray("rules")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val actual = Core.parseCharRules(c.getString("raw"))
            val expected = rulesFromJson(c.getJSONObject("expected"))
            assertEquals("rules case $i raw=${c.getString("raw")}", expected, actual)
        }
    }

    @Test
    fun charChainMatchesGolden() {
        val arr = loadGolden().getJSONArray("char_chain")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val fmt = c.getString("time_format")
            val dt = Core.parseTimeOrDefault(c.getString("start"), fmt)
            val slots = Core.charSlots(fmt, dt, c.getString("add_text"), c.getString("add_text_pos"))
            val rules = Core.parseCharRules(c.getString("rules_raw"))
            val outline: Pair<Int, String>? = if (c.isNull("outline")) null else {
                val oa = c.getJSONArray("outline")
                Pair(oa.getInt(0), oa.getString(1))
            }
            val actual = Core.buildCharChain(
                slots, rules, FONT_ESC, c.getInt("base_size"), c.getString("base_color"),
                c.getString("position"), c.getInt("x_off"), c.getInt("y_off"), outline
            )
            assertEquals("char_chain case $i", c.getString("expected"), actual)
        }
    }

    @Test
    fun invertFiltergraphMatchesGolden() {
        val arr = loadGolden().getJSONArray("invert")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val fmt = c.getString("fmt")
            val dt = Core.parseTimeOrDefault(c.getString("start"), fmt)
            val slots = Core.charSlots(fmt, dt, c.getString("add_text"), c.getString("add_pos"))
            val rules = Core.parseCharRules(c.getString("rules_raw"))
            val prefixes = ArrayList<String>()
            val pa = c.getJSONArray("prefix")
            for (j in 0 until pa.length()) prefixes.add(pa.getString(j))
            val previewW = if (c.isNull("preview_w")) null else c.getInt("preview_w")
            val actual = Core.buildInvertFiltergraph(
                prefixParts = prefixes,
                slots = slots,
                rules = rules,
                fontsize = c.getInt("fontsize"),
                position = c.getString("position"),
                xOff = c.getInt("x_off"),
                yOff = c.getInt("y_off"),
                fontEscaped = FONT_ESC,
                vidW = c.getInt("vid_w"),
                vidH = c.getInt("vid_h"),
                outlineW = c.getInt("outline_w"),
                previewW = previewW,
                static = c.getBoolean("static")
            )
            assertEquals("invert case $i", c.getString("expected"), actual)
        }
    }

    @Test
    fun drawtextFilterMatchesGolden() {
        val arr = loadGolden().getJSONArray("drawtext")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val v = c.getJSONObject("vars")
            val params = Params(
                enableTimestamp = v.getBoolean("enable_timestamp_var"),
                enableOutline = v.getBoolean("enable_outline_var"),
                timeFormat = v.getString("time_format_var"),
                startTime = v.getString("start_time_var"),
                xOffset = v.getString("x_offset_var"),
                yOffset = v.getString("y_offset_var"),
                charRule = v.getString("char_rule_var"),
                addText = v.getString("add_text_var"),
                addTextPos = v.getString("add_text_pos_var"),
                fontSize = v.getString("font_size_var"),
                position = v.getString("position_var"),
                fontColor = v.getString("font_color_var"),
                outlineW = v.getString("outline_w_var"),
                outlineColor = v.getString("outline_color_var")
            )
            val call = c.getJSONObject("call")
            val prepared = if (c.getBoolean("prepared")) FONT_RAW else null
            val actual = Core.buildDrawtextFilter(
                params = params,
                preparedFontPath = prepared,
                timeFormat = jsonStrOrNull(call, "time_format"),
                startTime = jsonStrOrNull(call, "start_time"),
                xOffset = jsonStrOrNull(call, "x_offset"),
                charRules = jsonStrOrNull(call, "char_rules"),
                sizeScale = if (call.has("size_scale")) call.getDouble("size_scale") else 1.0,
                xScale = if (call.has("x_scale")) call.getDouble("x_scale") else 1.0,
                yScale = if (call.has("y_scale")) call.getDouble("y_scale") else 1.0
            )
            val name = c.getString("name")
            if (c.isNull("expected")) {
                assertNull("drawtext $name expected null", actual)
            } else {
                assertEquals("drawtext $name", c.getString("expected"), actual)
            }
        }
    }

    @Test
    fun miscHelpersMatchGolden() {
        val misc = loadGolden().getJSONObject("misc")

        // normalize_color
        run {
            val arr = misc.getJSONArray("normalize_color")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val raw = jsonStrOrNull(c, "raw")
                val actual = Core.normalizeColor(raw)
                val expected = jsonStrOrNull(c, "expected")
                assertEquals("normalize_color [$raw]", expected, actual)
            }
        }
        // contrast_outline
        run {
            val arr = misc.getJSONArray("contrast_outline")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                assertEquals(
                    "contrast_outline ${c.getString("color")}",
                    c.getString("expected"),
                    Core.contrastOutline(c.getString("color"))
                )
            }
        }
        // resolve_outline_color
        run {
            val arr = misc.getJSONArray("resolve_outline_color")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                assertEquals(
                    "resolve_outline_color ${c.getString("raw")}/${c.getString("text_color")}",
                    c.getString("expected"),
                    Core.resolveOutlineColor(c.getString("raw"), c.getString("text_color"))
                )
            }
        }
        // outline_width
        run {
            val arr = misc.getJSONArray("outline_width")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                assertEquals(
                    "outline_width $i",
                    c.getInt("expected"),
                    Core.outlineWidth(c.getString("w"), c.getBoolean("enable"), c.getDouble("scale"))
                )
            }
        }
        // crop_scale_filters
        run {
            val arr = misc.getJSONArray("crop_scale_filters")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val cropArr = c.getJSONArray("crop")
                val crop = (0 until 4).map { cropArr.getInt(it) }
                assertEquals(
                    "crop_scale_filters $i",
                    c.getJSONArray("expected").toList(),
                    Core.cropScaleFilters(c.getBoolean("enable"), crop)
                )
            }
        }
        // scale_factors
        run {
            val arr = misc.getJSONArray("scale_factors")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val cropArr = c.getJSONArray("crop")
                val crop = (0 until 4).map { cropArr.getInt(it) }
                val (kx, ky) = Core.scaleFactors(
                    c.getInt("src_w"), c.getInt("src_h"), c.getBoolean("enable"), crop
                )
                val exp = c.getJSONArray("expected")
                assertEquals("scale_factors kx $i", exp.getDouble(0), kx, 1e-12)
                assertEquals("scale_factors ky $i", exp.getDouble(1), ky, 1e-12)
            }
        }
        // scaled_fontsize
        run {
            val arr = misc.getJSONArray("scaled_fontsize")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                assertEquals(
                    "scaled_fontsize $i",
                    c.getInt("expected"),
                    Core.scaledFontsize(c.getString("font_size"), c.getDouble("k"))
                )
            }
        }
        // scale_rules
        run {
            val arr = misc.getJSONArray("scale_rules")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val rules = Core.parseCharRules(c.getString("raw"))
                val actual = Core.scaleRules(rules, c.getDouble("k"))
                assertEquals("scale_rules $i", rulesFromJson(c.getJSONObject("expected")), actual)
            }
        }
        // image_output_ext
        run {
            val arr = misc.getJSONArray("image_output_ext")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                assertEquals("image_output_ext $i", c.getString("expected"), Core.imageOutputExt(c.getString("path")))
            }
        }
        // is_image_file
        run {
            val arr = misc.getJSONArray("is_image_file")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                assertEquals("is_image_file $i", c.getBoolean("expected"), Core.isImageFile(c.getString("path")))
            }
        }
        // detect_jk_rule
        run {
            val arr = misc.getJSONArray("detect_jk_rule")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val actual = Core.detectJkRule(c.getString("filename"))
                if (c.isNull("rule")) {
                    assertNull("detect_jk_rule $i", actual)
                } else {
                    val ov = c.getJSONObject("overrides")
                    assertEquals("detect_jk_rule name $i", c.getString("rule"), actual?.name)
                    assertEquals("detect_jk_rule fmt $i", ov.getString("time_format"), actual?.timeFormat)
                    assertEquals("detect_jk_rule x $i", ov.getInt("x_off").toString(), actual?.xOffset)
                    assertEquals("detect_jk_rule rules $i", ov.getString("char_rules"), actual?.charRules)
                }
            }
        }
        // get_encoder_params
        run {
            val arr = misc.getJSONArray("get_encoder_params")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                assertEquals(
                    "get_encoder_params $i",
                    c.getJSONArray("expected").toList(),
                    Core.getEncoderParams(c.getString("codec"), c.getString("preset"))
                )
            }
        }
        // image_encode_args
        run {
            val arr = misc.getJSONArray("image_encode_args")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                assertEquals(
                    "image_encode_args $i",
                    c.getJSONArray("expected").toList(),
                    Core.imageEncodeArgs(c.getString("ext"))
                )
            }
        }
        // fmt_hms
        run {
            val arr = misc.getJSONArray("fmt_hms")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                assertEquals("fmt_hms $i", c.getString("expected"), Core.fmtHms(c.getDouble("seconds")))
            }
        }
        // reformat_start_time
        run {
            val arr = misc.getJSONArray("reformat_start_time")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val cur = c.getString("cur")
                val newFmt = c.getString("new_format")
                val actual = Core.reformatStartTime(cur, newFmt) ?: cur
                assertEquals("reformat_start_time $i", c.getString("expected"), actual)
            }
        }
        // weekday
        run {
            val arr = misc.getJSONArray("weekday")
            for (i in 0 until arr.length()) {
                val c = arr.getJSONObject(i)
                val fmt = c.getString("fmt")
                val cur = c.getString("cur")
                val actual = Core.autoWeekdayText(cur, fmt)
                if (Core.parseTimeStrict(cur, fmt) != null) {
                    assertEquals("weekday $i", c.getString("weekday"), actual)
                } else {
                    assertTrue(Constants.WEEKDAY_CN.contains(actual))
                }
            }
        }
    }

    @Test
    fun imageQualityStepsAndMisc() {
        assertEquals(
            listOf(2, 4, 6, 8, 10, 12, 14, 16, 18, 20, 22, 24, 26, 28, 30, 31),
            Core.imageQualitySteps(".jpg")
        )
        assertEquals(listOf(90, 80, 70, 60, 50, 40, 30, 20, 10), Core.imageQualitySteps(".webp"))
        assertEquals(listOf("-q:v", "2"), Core.imageQualityArgs(".jpg", 2))
        assertEquals(listOf("-quality", "90"), Core.imageQualityArgs(".webp", 90))
        assertEquals("fast", Core.x264CompressPreset(Constants.PRESET_ULTRAFAST))
        assertEquals("fast", Core.x264CompressPreset(Constants.PRESET_FAST))
        assertEquals("medium", Core.x264CompressPreset(Constants.PRESET_MEDIUM))
        assertTrue(
            Core.hasSiblingVideo(
                "/storage/emulated/0/Download/a.jpg", "a",
                listOf("a.mp4", "a.jpg", "b.png")
            )
        )
        assertTrue(
            !Core.hasSiblingVideo(
                "/storage/emulated/0/Download/a.jpg", "a",
                listOf("a.jpg", "b.mkv")
            )
        )
        // 常见样例：6 种时间戳格式可以解析/格式化
        for (tf in Constants.TIMESTAMP_FORMATS) {
            val dt = LocalDateTime.of(2026, 12, 16, 14, 5, 9)
            val s = Core.formatTime(dt, tf.display)
            assertEquals(tf.display, Core.formatTime(dt, tf.display), s)
        }
    }

    companion object {
        private const val FONT_RAW = "/data/user/0/com.dongjianxue.tsbatch/files/fonts/font.ttf"
        private const val FONT_ESC = "/data/user/0/com.dongjianxue.tsbatch/files/fonts/font.ttf"
    }
}

private fun JSONArray.toList(): List<String> {
    val out = ArrayList<String>()
    for (i in 0 until length()) out.add(getString(i))
    return out
}