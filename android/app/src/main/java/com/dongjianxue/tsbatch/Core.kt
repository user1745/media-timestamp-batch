package com.dongjianxue.tsbatch

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale
import kotlin.math.max

/** 纯逻辑/常量层：与桌面版 video_batch_tool.py 逐行对应，方便 JVM 黄金测试逐字比对。 */
object Constants {
    val VIDEO_EXTENSIONS = setOf(
        ".mp4", ".mkv", ".avi", ".mov", ".flv", ".wmv", ".m4v", ".ts", ".webm", ".mpg", ".mpeg"
    )
    val IMAGE_EXTENSIONS = setOf(".jpg", ".jpeg", ".png", ".bmp", ".webp", ".tif", ".tiff")
    val MEDIA_EXTENSIONS = VIDEO_EXTENSIONS + IMAGE_EXTENSIONS
    val LOSSY_IMAGE_EXTENSIONS = setOf(".jpg", ".jpeg", ".webp")

    const val PREVIEW_THROTTLE_MS = 140L
    const val INTERCEPT_COOLDOWN_S = 5.0

    val WEEKDAY_CN = listOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")

    val COLOR_NAME_MAP = mapOf(
        "黑" to "#000000", "黑色" to "#000000",
        "白" to "#ffffff", "白色" to "#ffffff",
        "红" to "#ff0000", "红色" to "#ff0000",
        "绿" to "#00ff00", "绿色" to "#00ff00",
        "蓝" to "#0000ff", "蓝色" to "#0000ff",
        "黄" to "#ffff00", "黄色" to "#ffff00",
        "灰" to "#808080", "灰色" to "#808080",
        "橙" to "#ff8000", "橙色" to "#ff8000",
        "紫" to "#8000ff", "紫色" to "#8000ff"
    )

    val COLOR_NAME_HEX = mapOf(
        "black" to "#000000", "white" to "#ffffff", "red" to "#ff0000", "green" to "#008000",
        "lime" to "#00ff00", "blue" to "#0000ff", "yellow" to "#ffff00", "cyan" to "#00ffff",
        "aqua" to "#00ffff", "magenta" to "#ff00ff", "fuchsia" to "#ff00ff", "gray" to "#808080",
        "grey" to "#808080", "silver" to "#c0c0c0", "maroon" to "#800000", "olive" to "#808000",
        "navy" to "#000080", "purple" to "#800080", "teal" to "#008080", "orange" to "#ffa500"
    )

    const val CUE_NOTES_SUCCESS = "1046.5:0.09,1318.5:0.09,1568.0:0.17"
    const val CUE_NOTES_FAILURE = "440.0:0.16,0.0:0.05,293.7:0.30"

    const val PRESET_ULTRAFAST = "极速模式 (ultrafast - 强烈推荐)"
    const val PRESET_FAST = "快速模式 (fast - 速度与体积兼顾)"
    const val PRESET_MEDIUM = "标准模式 (medium - 高压缩率)"
    val PRESET_OPTIONS = listOf(PRESET_ULTRAFAST, PRESET_FAST, PRESET_MEDIUM)

    const val POSITIONS = "正中,左上,右上,左下,右下,中上,中下"
    val POSITION_OPTIONS = listOf("正中", "左上", "右上", "左下", "右下", "中上", "中下")
    val ADD_TEXT_POS_OPTIONS = listOf("时间戳开头", "日期和时间之间", "时间戳末尾")

    const val DEFAULT_FONT_NAME = "凤凰点阵体VonwaonBitmap16px.ttf"

    data class TimeFormat(
        val display: String,
        val parsePattern: String,   // java.time 解析/显示用
        val strftime: String        // 与 Python strftime 格式一致，用于拆 token
    )

    val TIMESTAMP_FORMATS = listOf(
        TimeFormat("YYYY-MM-DD HH:MM:SS", "yyyy-MM-dd HH:mm:ss", "%Y-%m-%d %H:%M:%S"),
        TimeFormat("YYYY/MM/DD HH:MM:SS", "yyyy/MM/dd HH:mm:ss", "%Y/%m/%d %H:%M:%S"),
        TimeFormat("DD-MM-YYYY HH:MM:SS", "dd-MM-yyyy HH:mm:ss", "%d-%m-%Y %H:%M:%S"),
        TimeFormat("YYYY年MM月DD日 HH:MM:SS", "yyyy年MM月dd日 HH:mm:ss", "%Y年%m月%d日 %H:%M:%S"),
        TimeFormat("YYYY-MM-DD HH:MM", "yyyy-MM-dd HH:mm", "%Y-%m-%d %H:%M"),
        TimeFormat("HH:MM", "HH:mm", "%H:%M")
    )

    fun formatEntry(display: String): TimeFormat =
        TIMESTAMP_FORMATS.firstOrNull { it.display == display } ?: TIMESTAMP_FORMATS[0]
}

data class Params(
    val enableCropScale: Boolean = true,
    val crop: List<Int> = listOf(0, 0, 0, 0),          // 上 下 左 右
    val enableTimestamp: Boolean = true,
    val enableOutline: Boolean = true,
    val enableCompress: Boolean = true,
    val targetMb: String = "15",
    val preset: String = Constants.PRESET_ULTRAFAST,
    val timeFormat: String = Constants.TIMESTAMP_FORMATS[0].display,
    val startTime: String = "",
    val position: String = "左上",
    val fontColor: String = "#ffffff",
    val fontFile: String = "",
    val fontSize: String = "49",
    val xOffset: String = "50",
    val yOffset: String = "56",
    val addText: String = "",
    val addTextPos: String = "日期和时间之间",
    val outlineW: String = "2",
    val outlineColor: String = "自动",
    val charRule: String = "",
    val autoInvert: Boolean = true
)

data class Slot(
    var idx: Int?,
    val kind: String,        // space / static / dyn
    val char: String,
    val expr: String?,
    var group: String?
)

data class CharRule(val color: String? = null, val size: Int? = null)

data class JkOverride(val name: String, val timeFormat: String, val xOffset: String, val charRules: String)

/** 一个可独立测试的纯逻辑核心。 */
object Core {

    // ------------------------------------------------------------------ 文件类型
    fun isImageFile(path: String): Boolean {
        val ext = extOf(path)
        return ext in Constants.IMAGE_EXTENSIONS
    }

    fun extOf(path: String): String {
        val name = path.substringAfterLast('/').substringAfterLast('\\')
        val i = name.lastIndexOf('.')
        return if (i >= 0) name.substring(i).lowercase(Locale.ROOT) else ""
    }

    fun baseName(path: String): String = path.substringAfterLast('/').substringAfterLast('\\')

    fun stemOf(name: String): String {
        val base = baseName(name)
        val i = base.lastIndexOf('.')
        return if (i >= 0) base.substring(0, i) else base
    }

    fun imageOutputExt(path: String): String {
        val ext = extOf(path)
        return if (ext == ".jpg" || ext == ".jpeg") ".jpg" else ext
    }

    fun hasSiblingVideo(srcFile: String, nameWithoutExt: String, siblingNames: List<String>): Boolean {
        val target = nameWithoutExt.lowercase(Locale.ROOT)
        for (f in siblingNames) {
            val ext = extOf(f)
            if (ext in Constants.VIDEO_EXTENSIONS && stemOf(f).lowercase(Locale.ROOT) == target) return true
        }
        return false
    }

    // ------------------------------------------------------------------ 时间格式化
    fun parseTimeStrict(input: String, display: String): LocalDateTime? {
        val tf = Constants.formatEntry(display)
        return try {
            // 与 Python datetime.strptime 对齐: 缺省字段按 1900-01-01 00:00:00 补齐, 严格校验日期
            val pattern = tf.parsePattern.replace("yyyy", "uuuu")
            val fmt = DateTimeFormatterBuilder()
                .appendPattern(pattern)
                .parseDefaulting(ChronoField.YEAR, 1900)
                .parseDefaulting(ChronoField.MONTH_OF_YEAR, 1)
                .parseDefaulting(ChronoField.DAY_OF_MONTH, 1)
                .parseDefaulting(ChronoField.HOUR_OF_DAY, 0)
                .parseDefaulting(ChronoField.MINUTE_OF_HOUR, 0)
                .parseDefaulting(ChronoField.SECOND_OF_MINUTE, 0)
                .toFormatter(Locale.ROOT)
                .withResolverStyle(ResolverStyle.STRICT)
            LocalDateTime.parse(input.trim(), fmt)
        } catch (_: Exception) {
            null
        }
    }

    /** 对应 datetime.strptime(input, fmt)，失败按 now() 兜底。 */
    fun parseTimeOrDefault(input: String, display: String): LocalDateTime =
        parseTimeStrict(input, display) ?: LocalDateTime.now().withNano(0)

    fun formatTime(dt: LocalDateTime, display: String): String {
        val tf = Constants.formatEntry(display)
        return dt.format(DateTimeFormatter.ofPattern(tf.parsePattern, Locale.ROOT))
    }

    /** 对应 on_time_format_changed：按旧格式尝试重格式化到新格式。 */
    fun reformatStartTime(cur: String, newDisplay: String): String? {
        for (old in Constants.TIMESTAMP_FORMATS) {
            val parsed = try {
                LocalDateTime.parse(cur.trim(), DateTimeFormatter.ofPattern(old.parsePattern, Locale.ROOT))
            } catch (_: Exception) {
                continue
            }
            return try {
                formatTime(parsed, newDisplay)
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    /** 起始时间解析(严格)；用于“无效时保留原值”的判断。 */
    fun startTimeOrNow(input: String, display: String): LocalDateTime =
        parseTimeStrict(input, display) ?: LocalDateTime.now().withNano(0)

    fun autoWeekdayText(startTime: String, timeFormat: String): String {
        val dt = parseTimeOrDefault(startTime, timeFormat)
        return Constants.WEEKDAY_CN[dt.dayOfWeek.value - 1]
    }

    // ------------------------------------------------------------------ 逐字符时间戳
    private data class Tok(val group: String?, val value: String)

    fun charSlots(timeFormat: String, startDt: LocalDateTime, addText: String, addTextPos: String): List<Slot> {
        val entry = Constants.formatEntry(timeFormat)
        val cleanFmt = entry.strftime
        // calendar.timegm(start_dt.timetuple()) = 把本地字段当 UTC 的 epoch 秒
        val u = LocalDateTime.of(
            LocalDate.of(startDt.year, startDt.monthValue, startDt.dayOfMonth),
            LocalTime.of(startDt.hour, startDt.minute, startDt.second)
        ).toEpochSecond(ZoneOffset.UTC)

        val txt = addText.trim()
        var tokens: List<Tok> = Regex("%[YmdHMS]|[^%]").findAll(cleanFmt).map { Tok(null, it.value) }.toList()

        fun addTextTokens(text: String, prefix: String): List<Tok> {
            val chars = text.toList()
            if (text.startsWith("星期") && chars.size >= 3) {
                return chars.take(2).map { Tok("${prefix}_label", it.toString()) } +
                        chars.drop(2).map { Tok("${prefix}_value", it.toString()) }
            }
            return chars.map { Tok(prefix, it.toString()) }
        }

        if (txt.isNotEmpty()) {
            val addChars = addTextTokens(txt, "add_text")
            when (addTextPos) {
                "时间戳开头" -> tokens = addChars + listOf(Tok(null, " ")) + tokens
                "时间戳末尾" -> tokens = tokens + listOf(Tok(null, " ")) + addChars
                "日期和时间之间" -> {
                    for (i in tokens.indices) {
                        if (tokens[i].value.startsWith("%H")) {
                            var j = i
                            while (j > 0 && tokens[j - 1].value == " ") j--
                            tokens = tokens.take(j) + listOf(Tok(null, " ")) + addChars +
                                    listOf(Tok(null, " ")) + tokens.drop(i)
                            break
                        }
                    }
                }
            }
        }

        val slots = ArrayList<Slot>()

        fun addStatic(ch: String, group: String? = null) {
            slots.add(Slot(null, if (ch == " ") "space" else "static", ch, null, group))
        }

        fun addDyn(exprTpl: String, ch0: String, group: String? = null) {
            slots.add(Slot(null, "dyn", ch0, exprTpl.replace("{U}", u.toString()), group))
        }

        for (tk in tokens) {
            if (tk.group != null) {
                addStatic(tk.value, tk.group)
                continue
            }
            when (tk.value) {
                "%Y" -> startDt.year.toString().padStart(4, '0').forEach { addStatic(it.toString(), "year") }
                "%m" -> String.format(Locale.ROOT, "%02d", startDt.monthValue).forEach { addStatic(it.toString(), "month") }
                "%d" -> String.format(Locale.ROOT, "%02d", startDt.dayOfMonth).forEach { addStatic(it.toString(), "day") }
                "%H" -> {
                    val h = String.format(Locale.ROOT, "%02d", startDt.hour)
                    addDyn("floor(mod(floor(({U}+t)/3600),24)/10)", h[0].toString(), "hour")
                    addDyn("mod(mod(floor(({U}+t)/3600),24),10)", h[1].toString(), "hour")
                }
                "%M" -> {
                    val m = String.format(Locale.ROOT, "%02d", startDt.minute)
                    addDyn("mod(floor(({U}+t)/600),6)", m[0].toString(), "minute")
                    addDyn("mod(floor(({U}+t)/60),10)", m[1].toString(), "minute")
                }
                "%S" -> {
                    val sec = String.format(Locale.ROOT, "%02d", startDt.second)
                    addDyn("mod(floor(({U}+t)/10),6)", sec[0].toString(), "second")
                    addDyn("mod(floor({U}+t),10)", sec[1].toString(), "second")
                }
                else -> addStatic(tk.value)
            }
        }

        for (i in 0 until slots.size - 1) {
            val slot = slots[i]
            if (slot.kind == "static" && (slot.char == "-" || slot.char == ":")) {
                val nextGroup = slots[i + 1].group
                if (!nextGroup.isNullOrEmpty()) slot.group = nextGroup
            }
        }
        for (i in 1 until slots.size) {
            val slot = slots[i]
            if (slot.kind == "static" && slot.char in listOf("年", "月", "日")) {
                val prevGroup = slots[i - 1].group
                if (!prevGroup.isNullOrEmpty()) slot.group = prevGroup
            }
        }

        var n = 0
        for (s in slots) {
            if (s.kind != "space") {
                n += 1
                s.idx = n
            }
        }
        return slots
    }

    // ------------------------------------------------------------------ 逐字符样式规则
    fun parseCharRules(raw: String): Map<Int, CharRule> {
        val rules = LinkedHashMap<Int, CharRule>()
        val text = raw.trim()
        if (text.isEmpty()) return rules
        for (partRaw in text.split(";")) {
            val part = partRaw.trim()
            if (part.isEmpty()) continue
            if (part.lowercase(Locale.ROOT) == "reset") return emptyMap()
            val m = Regex("^([\\d,\\-\\s]+?)\\s*=\\s*(.+)$").find(part) ?: continue
            val idxPart = m.groupValues[1].trim()
            var style = m.groupValues[2].trim()
            style = Constants.COLOR_NAME_MAP[style] ?: style
            var color: String? = null
            var size: Int? = null
            if (style.contains("@")) {
                val pos = style.indexOf('@')
                color = style.substring(0, pos).trim()
                val digits = style.substring(pos + 1).filter { it.isDigit() }
                if (digits.isNotEmpty()) size = max(8, digits.toIntOrNull() ?: 0)
            } else {
                color = style
            }
            val hexPart = if (color.startsWith("#")) color.substring(1) else color
            if (!Regex("^[0-9a-fA-F]{6}$").matches(hexPart)) continue
            val normColor = "#" + hexPart.lowercase(Locale.ROOT)
            for (pieceRaw in idxPart.split(",")) {
                val piece = pieceRaw.trim()
                val rangeMatch = Regex("^(\\d+)\\s*-\\s*(\\d+)$").find(piece)
                val idxList: List<Int> = when {
                    rangeMatch != null -> {
                        val a = rangeMatch.groupValues[1].toInt()
                        val b = rangeMatch.groupValues[2].toInt()
                        (minOf(a, b)..maxOf(a, b)).toList()
                    }
                    piece.isNotEmpty() && piece.all { it.isDigit() } -> listOf(piece.toInt())
                    else -> continue
                }
                for (i in idxList) {
                    val old = rules[i] ?: CharRule()
                    rules[i] = CharRule(
                        color = if (normColor.isNotEmpty()) normColor else old.color,
                        size = if (size != null) size else old.size
                    )
                }
            }
        }
        return rules
    }

    // ------------------------------------------------------------------ 颜色
    fun normalizeColor(raw: String?): String? {
        val s = (raw ?: "").trim()
        if (s.isEmpty()) return null
        Constants.COLOR_NAME_MAP[s]?.let { return it }
        if (s.startsWith("#")) {
            val h = s.substring(1)
            if ((h.length == 3 || h.length == 4) && h.all { it in "0123456789abcdefABCDEF" }) {
                return "#" + h.map { "$it$it" }.joinToString("")
            }
            if ((h.length == 6 || h.length == 8) && h.all { it in "0123456789abcdefABCDEF" }) {
                return "#" + h.lowercase(Locale.ROOT)
            }
            return null
        }
        if (Regex("^[A-Za-z][A-Za-z0-9]*$").matches(s)) return s.lowercase(Locale.ROOT)
        return null
    }

    fun contrastOutline(textColor: String?): String {
        val raw = textColor ?: ""
        var c = normalizeColor(raw.trim()) ?: raw.trim()
        c = c.trimStart('#')
        if (c.length == 3) c = c.map { "$it$it" }.joinToString("")
        if (!Regex("^[0-9a-fA-F]{6,8}$").matches(c)) {
            c = Constants.COLOR_NAME_HEX[raw.trim().lowercase(Locale.ROOT)] ?: "000000"
        }
        return try {
            val r = c.substring(0, 2).toInt(16)
            val g = c.substring(2, 4).toInt(16)
            val b = c.substring(4, 6).toInt(16)
            if (0.299 * r + 0.587 * g + 0.114 * b > 127) "black" else "white"
        } catch (_: Exception) {
            "black"
        }
    }

    fun resolveOutlineColor(outlineColorRaw: String?, textColor: String?): String {
        val raw = (outlineColorRaw ?: "").trim()
        if (raw.isEmpty() || raw == "自动" || raw == "auto" || raw == "AUTO") {
            return contrastOutline(textColor)
        }
        return normalizeColor(raw) ?: contrastOutline(textColor)
    }

    fun outlineWidth(widthStr: String, enableOutline: Boolean, scale: Double = 1.0): Int {
        if (!enableOutline) return 0
        val filtered = widthStr.filter { it.isDigit() || it == '-' }
        val w0 = filtered.toIntOrNull() ?: return 0
        val w = w0.coerceIn(0, 20)
        if (w <= 0 || scale == 1.0) return w
        return max(1, Math.rint(w * scale).toInt())
    }

    // ------------------------------------------------------------------ 裁剪拉伸
    fun cropScaleFilters(enable: Boolean, crop: List<Int>): List<String> {
        if (!enable) return emptyList()
        val (top, bottom, left, right) = crop
        if (top == 0 && bottom == 0 && left == 0 && right == 0) return emptyList()
        val wExpr = if (left != 0 || right != 0) "iw-${left + right}" else "iw"
        val hExpr = if (top != 0 || bottom != 0) "ih-${top + bottom}" else "ih"
        val outW = if (left + right != 0) "iw+${left + right}" else "iw"
        val outH = if (top + bottom != 0) "ih+${top + bottom}" else "ih"
        return listOf("crop=$wExpr:$hExpr:$left:$top", "scale=$outW:$outH")
    }

    fun scaleFactors(srcW: Int, srcH: Int, enable: Boolean, crop: List<Int>): Pair<Double, Double> {
        if (!enable) return Pair(1.0, 1.0)
        val (top, bottom, left, right) = crop
        if (top == 0 && bottom == 0 && left == 0 && right == 0) return Pair(1.0, 1.0)
        val croppedW = max(1, srcW - left - right)
        val croppedH = max(1, srcH - top - bottom)
        return Pair(srcW / croppedW.toDouble(), srcH / croppedH.toDouble())
    }

    fun fontSizeValue(fontSize: String): Int {
        val fs = fontSize.filter { it.isDigit() }.toIntOrNull() ?: 54
        return if (fs < 10) 40 else fs
    }

    fun scaledFontsize(fontSize: String, k: Double): Int =
        max(1, Math.rint(fontSizeValue(fontSize) * k).toInt())

    fun scaleRules(rules: Map<Int, CharRule>, k: Double): Map<Int, CharRule> {
        if (rules.isEmpty() || k == 1.0) return rules
        val out = LinkedHashMap<Int, CharRule>()
        for ((idx, rule) in rules) {
            val ns = rule.size?.let { max(1, Math.rint(it * k).toInt()) } ?: rule.size
            out[idx] = CharRule(color = rule.color, size = ns)
        }
        return out
    }

    fun parseOffset(raw: String, fallback: Int = 20): Int {
        val s = raw.filter { it.isDigit() || it == '-' }
        return s.toIntOrNull() ?: fallback
    }

    // ------------------------------------------------------------------ 逐字符 drawtext
    fun charWidth(slot: Slot, size: Int): Double {
        val ch = slot.char.ifEmpty { " " }
        val first = ch.codePointAt(0)
        return if (isEastAsianWide(first)) size.toDouble() else size / 2.0
    }

    private fun isEastAsianWide(cp: Int): Boolean {
        return when (cp) {
            in 0x1100..0x115F, in 0x2E80..0x303E, in 0x3041..0x33FF, in 0x3400..0x4DBF,
            in 0x4E00..0x9FFF, in 0xA000..0xA4CF, in 0xAC00..0xD7A3, in 0xF900..0xFAFF,
            in 0xFE30..0xFE4F, in 0xFF00..0xFF60, in 0xFFE0..0xFFE6,
            in 0x20000..0x3FFFD -> true
            else -> false
        }
    }

    fun escapeStaticChar(ch: String): String? {
        if (ch == "'" || ch == "\\" || ch == "%") return null
        return ch.replace(":", "\\:").replace(",", "\\,")
    }

    private fun fmt1(v: Double): String = BigDecimal(v).setScale(1, RoundingMode.HALF_EVEN).toPlainString()

    private fun round1(v: Double): Double = BigDecimal(v).setScale(1, RoundingMode.HALF_EVEN).toDouble()

    fun buildCharChain(
        slots: List<Slot>,
        rules: Map<Int, CharRule>,
        fontEscaped: String,
        baseSize: Int,
        baseColor: String,
        posChoice: String,
        xOff: Int,
        yOff: Int,
        outline: Pair<Int, String>? = null
    ): String {
        if (slots.isEmpty()) return ""

        fun slotSize(slot: Slot): Int {
            val idx = slot.idx
            if (idx != null) {
                val o = rules[idx]
                val sz = o?.size
                if (sz != null) return sz
            }
            return baseSize
        }

        var totalW = 0.0
        var lineH = baseSize
        for (s in slots) {
            val sz = slotSize(s)
            lineH = max(lineH, sz)
            totalW += charWidth(s, sz)
        }
        val W = round1(totalW)

        val xBase: String = when (posChoice) {
            "右上", "右下" -> "w-${fmtW(W)}-(${xOff})"
            "左上", "左下" -> "$xOff"
            else -> "(w-${fmtW(W)})/2+(${xOff})"
        }
        val yBase: String = when (posChoice) {
            "左下", "右下", "中下" -> "h-$lineH-(${yOff})"
            "正中" -> "(h-$lineH)/2+(${yOff})"
            else -> "$yOff"
        }
        val baseline = "$yBase+$lineH"

        val parts = ArrayList<String>()
        var cum = 0.0
        for (s in slots) {
            val sz = slotSize(s)
            if (s.kind == "space") {
                cum += charWidth(s, sz)
                continue
            }
            var color = baseColor
            val idx = s.idx
            if (idx != null) {
                val o = rules[idx]
                val oc = o?.color
                if (oc != null) color = oc
            }
            val xExpr = if (cum != 0.0) "${xBase}+${fmt1(cum)}" else xBase
            val textVal: String
            if (s.kind == "static") {
                val ch = escapeStaticChar(s.char)
                if (ch == null) {
                    cum += charWidth(s, sz)
                    continue
                }
                textVal = "text='${ch}'"
            } else {
                val expr = (s.expr ?: "").replace(",", "\\,")
                textVal = "text='%{eif\\:${expr}\\:d}'"
            }
            parts.add(
                "drawtext=fontfile='${fontEscaped}':" +
                        "${textVal}:" +
                        "x=${xExpr}:y=${baseline}:y_align=baseline:" +
                        "fontsize=${sz}:" +
                        "fontcolor='${color}'" +
                        (if (outline != null) ":borderw=${outline.first}:bordercolor='${outline.second}'" else "")
            )
            cum += charWidth(s, sz)
        }
        return parts.joinToString(",")
    }

    /** Python f"{W}" 对 float 的字符串形式：整数也带 .0 */
    private fun fmtW(w: Double): String = fmt1(w)

    /**
     * 与桌面版 build_drawtext_filter 对应。
     * 返回 null 表示字体未准备就绪(调用方应中止该文件)。
     */
    fun buildDrawtextFilter(
        params: Params,
        preparedFontPath: String?,
        filename: String = "",
        timeFormat: String? = null,
        startTime: String? = null,
        xOffset: String? = null,
        charRules: String? = null,
        sizeScale: Double = 1.0,
        xScale: Double = 1.0,
        yScale: Double = 1.0
    ): String? {
        if (!params.enableTimestamp) return ""
        val fmt = timeFormat ?: params.timeFormat
        val st = startTime ?: params.startTime
        val xo = xOffset ?: params.xOffset
        val cr = charRules ?: params.charRule

        val startDt = parseTimeOrDefault(st, fmt)
        val slots = charSlots(params.timeFormat, startDt, params.addText, params.addTextPos)
        var rules = parseCharRules(cr)

        var xOff = parseOffset(xo)
        var yOff = parseOffset(params.yOffset)
        var fontsize = fontSizeValue(params.fontSize)
        if (sizeScale != 1.0 || xScale != 1.0 || yScale != 1.0) {
            fontsize = scaledFontsize(params.fontSize, sizeScale)
            xOff = Math.rint(xOff * xScale).toInt()
            yOff = Math.rint(yOff * yScale).toInt()
            rules = scaleRules(rules, sizeScale)
        }
        if (preparedFontPath.isNullOrEmpty()) return null
        val fontEscaped = preparedFontPath.replace("\\", "/").replace(":", "\\:")
        var colorVal = params.fontColor.trim()
        if (!colorVal.startsWith("#") && !(colorVal.isNotEmpty() && colorVal.all { it.isLetterOrDigit() })) {
            colorVal = "#ffffff"
        }
        val ow = outlineWidth(params.outlineW, params.enableOutline, sizeScale)
        val outline = if (ow > 0) Pair(ow, resolveOutlineColor(params.outlineColor, colorVal)) else null
        return buildCharChain(
            slots, rules, fontEscaped, fontsize, colorVal,
            params.position, xOff, yOff,
            outline = outline
        )
    }

    // ------------------------------------------------------------------ 自动反色 filter_complex
    fun buildInvertFiltergraph(
        prefixParts: List<String>,
        slots: List<Slot>,
        rules: Map<Int, CharRule>,
        fontsize: Int,
        position: String,
        xOff: Int,
        yOff: Int,
        fontEscaped: String,
        vidW: Int,
        vidH: Int,
        outlineW: Int,
        previewW: Int? = null,
        static: Boolean = false
    ): String {
        val ow = outlineW.coerceIn(0, 20)
        val blackChain = buildCharChain(
            slots, rules, fontEscaped, fontsize, "black", position, xOff, yOff,
            outline = if (ow > 0) Pair(ow, "white") else null
        )
        val whiteChain = buildCharChain(
            slots, rules, fontEscaped, fontsize, "white", position, xOff, yOff,
            outline = if (ow > 0) Pair(ow, "black") else null
        )
        if (blackChain.isEmpty() || whiteChain.isEmpty()) return ""

        val prefix = if (prefixParts.isNotEmpty()) prefixParts.joinToString(",") else "null"

        fun slotSize(slot: Slot): Int {
            val idx = slot.idx
            if (idx != null) {
                val sz = rules[idx]?.size
                if (sz != null) return sz
            }
            return fontsize
        }

        var totalW = 0.0
        var lineH = fontsize
        for (s in slots) {
            val sz = slotSize(s)
            lineH = max(lineH, sz)
            totalW += charWidth(s, sz)
        }
        val W = round1(totalW)

        val xBase: Double = when (position) {
            "右上", "右下" -> vidW - W - xOff
            "左上", "左下" -> xOff.toDouble()
            else -> (vidW - W) / 2.0 + xOff
        }
        val yBase: Double = when (position) {
            "左下", "右下", "中下" -> vidH - lineH - yOff.toDouble()
            "正中" -> (vidH - lineH) / 2.0 + yOff
            else -> yOff.toDouble()
        }

        var cropY = max(0, yBase.toInt() - 6)
        var cropH = lineH + 16
        if (cropY + cropH > vidH) cropH = max(1, vidH - cropY)

        // 分组水平范围
        var cum = 0.0
        val groupSpans = ArrayList<Pair<Double, Double>>()
        var currentGroup: String? = null
        var groupStart = 0.0
        var groupEnd = 0.0
        var groupIndex = 0
        for (s in slots) {
            val sz = slotSize(s)
            val cw = charWidth(s, sz)
            if (s.kind == "space") {
                cum += cw
                continue
            }
            val group = if (!s.group.isNullOrEmpty()) s.group else "slot_${groupIndex}"
            if (group != currentGroup) {
                if (currentGroup != null) groupSpans.add(Pair(groupStart, groupEnd))
                currentGroup = group
                groupStart = cum
            }
            groupEnd = cum + cw
            cum += cw
            groupIndex += 1
        }
        if (currentGroup != null) groupSpans.add(Pair(groupStart, groupEnd))
        if (groupSpans.isEmpty()) return ""

        val cropX = max(0, xBase.toInt() - 1)
        val splitCount = groupSpans.size + 2
        val splitLabels = StringBuilder()
        for (i in groupSpans.indices) splitLabels.append("[luma_in$i]")
        splitLabels.append("[blank1][blank2]")

        val segments = ArrayList<String>()
        segments.add("[0:v]${prefix},format=rgb24,split=${splitCount}${splitLabels}")
        segments.add("[blank2]lut=r=0:g=0:b=0[mask_canvas0]")

        val debouncePrefix = if (static) "" else "tmix=frames=75,"
        var previousCanvas = "mask_canvas0"
        for ((gi, span) in groupSpans.withIndex()) {
            val start = span.first
            val end = span.second
            val groupX = max(0, (xBase + start).toInt() - 3)
            var groupW = max(1, (end - start).toInt() + 6)
            if (groupX + groupW > vidW) groupW = max(1, vidW - groupX)
            val sampleX = max(0.0, minOf((groupW - 1).toDouble(), (xBase + (start + end) / 2.0) - groupX))
            val sampleY = max(0.0, minOf((cropH - 1).toDouble(), (yBase + lineH / 2.0) - cropY))
            val geqExpr = "lum(${fmt1(sampleX)},${fmt1(sampleY)})"
            segments.add(
                "[luma_in${gi}]crop=${groupW}:${cropH}:${groupX}:${cropY}," +
                        "format=gray,gblur=sigma=40:sigmaV=15," +
                        "lut=y='if(lt(val,128),255,0)'[group_raw${gi}]"
            )
            segments.add("[group_raw${gi}]geq=lum='${geqExpr}'[group_q${gi}]")
            segments.add(
                "[group_q${gi}]${debouncePrefix}" +
                        "lut=y='if(gt(val,128),255,0)',format=rgb24[group_mask${gi}]"
            )
            segments.add(
                "[${previousCanvas}][group_mask${gi}]" +
                        "overlay=${groupX}:${cropY}[mask_canvas${gi + 1}]"
            )
            previousCanvas = "mask_canvas${gi + 1}"
        }

        segments.add("[${previousCanvas}]format=gray[mask_q]")
        segments.add("[mask_q]format=rgb24[mask_rgb]")
        segments.add("[blank1]split=2[blank_k][blank_w]")
        segments.add("[blank_k]${blackChain}[black_ver]")
        segments.add("[blank_w]${whiteChain}[white_ver]")
        segments.add("[black_ver][white_ver][mask_rgb]maskedmerge=planes=7,format=yuv420p[v1]")
        if (previewW != null) {
            segments.add("[v1]scale=${previewW}:-2[vout]")
        } else {
            segments.add("[v1]null[vout]")
        }
        return segments.joinToString(";")
    }

    // ------------------------------------------------------------------ 文件名 JK 规则 / 编码参数
    fun detectJkRule(filename: String): JkOverride? {
        val upper = filename.uppercase(Locale.ROOT)
        if (upper.contains("JK16")) {
            return JkOverride("JK16", "YYYY年MM月DD日 HH:MM:SS", "0", "1-4=#ffffff")
        }
        if (upper.contains("JK5")) {
            return JkOverride("JK5", "YYYY年MM月DD日 HH:MM:SS", "0", "6-7=#ffffff;12-14=#ffffff")
        }
        return null
    }

    /** 仅保留 CPU 预设：ultrafast / fast / medium。 */
    fun getEncoderParams(rawCodec: String, presetChoice: String): List<String> {
        val vcodec = if (rawCodec == "hevc" || rawCodec == "h265") "libx265" else "libx264"
        val preset = when {
            presetChoice.contains("ultrafast") -> "ultrafast"
            presetChoice.contains("fast") -> "fast"
            else -> "medium"
        }
        return listOf("-c:v", vcodec, "-preset", preset, "-crf", "26")
    }

    fun x264CompressPreset(speedPreset: String?): String {
        val sp = (speedPreset ?: "").lowercase(Locale.ROOT)
        return when {
            sp.contains("ultrafast") || sp.contains("fast") -> "fast"
            sp.contains("medium") -> "medium"
            else -> "medium"
        }
    }

    fun imageEncodeArgs(outExt: String): List<String> {
        val ext = outExt.lowercase(Locale.ROOT)
        return when (ext) {
            ".jpg", ".jpeg" -> listOf("-q:v", "2")
            ".webp" -> listOf("-quality", "90")
            else -> emptyList()
        }
    }

    fun imageQualitySteps(outExt: String): List<Int> {
        val ext = outExt.lowercase(Locale.ROOT)
        return if (ext == ".jpg" || ext == ".jpeg") {
            (2..30 step 2).toList() + 31
        } else {
            listOf(90, 80, 70, 60, 50, 40, 30, 20, 10)
        }
    }

    fun imageQualityArgs(outExt: String, q: Int): List<String> {
        val ext = outExt.lowercase(Locale.ROOT)
        return if (ext == ".jpg" || ext == ".jpeg") listOf("-q:v", q.toString())
        else listOf("-quality", q.toString())
    }

    fun fmtHms(seconds: Double): String {
        val total = max(0, Math.rint(seconds).toInt())
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return String.format(Locale.ROOT, "%02d:%02d:%02d", h, m, s)
    }

    /** 默认字体文件名排序：资源目录按字母序取第一个 .ttf（仅用于文档/测试）。 */
    fun mediaFilesRecursive(root: String, childrenOf: (String) -> List<String>): List<String> {
        val out = ArrayList<String>()
        fun walk(dir: String) {
            val names = try { childrenOf(dir).sorted() } catch (_: Exception) { emptyList() }
            for (name in names) {
                val full = if (dir.endsWith("/")) dir + name else "$dir/$name"
                if (extOf(name) in Constants.MEDIA_EXTENSIONS) out.add(full)
            }
        }
        walk(root)
        return out
    }
}