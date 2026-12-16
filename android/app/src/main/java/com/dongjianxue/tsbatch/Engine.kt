package com.dongjianxue.tsbatch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.Locale
import java.util.concurrent.TimeUnit

/** 一次命令执行的输出摘要 */
data class ProcResult(
    val returnCode: Int,
    val tailLines: List<String>,
    val output: String
)

/** FFmpeg/FFprobe 调用、探测、压缩、预览渲染（不依赖 UI）。 */
class Engine(val ctx: Context) {

    val ffmpeg: String = File(ctx.applicationInfo.nativeLibraryDir, "libffmpeg.so").absolutePath
    val ffprobe: String = File(ctx.applicationInfo.nativeLibraryDir, "libffprobe.so").absolutePath
    val cacheDir: File = ctx.cacheDir

    private val origPath: String = runCatching {
        ctx.applicationInfo.nativeLibraryDir + "/libffmpeg.so.orig"
    }.getOrDefault("")

    fun nativeReady(): Boolean = File(ffmpeg).exists() || File(origPath).exists()

    init {
        // 兼容两种情况：APK 安装时已解压 libffmpeg.so（legacy packaging），
        // 或系统按 .so.orig 保留原始文件。App.onCreate 会负责补齐。
        runCatching { File(ffmpeg).setExecutable(true, false) }
        runCatching { File(ffprobe).setExecutable(true, false) }
    }

    // ---------------------------------------------------------------- 基础进程调用
    /** 阻塞执行命令并捕获合并输出(stdout+stderr)。 */
    fun capture(cmd: List<String>, timeoutMs: Long = 15_000): String {
        var proc: Process? = null
        return try {
            val pb = ProcessBuilder(cmd)
            pb.directory(cacheDir)
            pb.redirectErrorStream(true)
            proc = pb.start()
            val sb = StringBuilder()
            val reader = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
            val readerThread = Thread {
                try {
                    var line = reader.readLine()
                    while (line != null) {
                        sb.append(line).append('\n')
                        line = reader.readLine()
                    }
                } catch (_: Exception) {
                }
            }
            readerThread.start()
            if (timeoutMs > 0) {
                if (!proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                    proc.destroyForcibly()
                }
            } else {
                proc.waitFor()
            }
            readerThread.join(1000)
            sb.toString()
        } catch (e: Exception) {
            "ERROR: ${e.message}"
        } finally {
            try { proc?.destroyForcibly() } catch (_: Exception) {}
        }
    }

    /** 流式执行 ffmpeg，读取日志行、保留最后 20 行、支持取消强杀。 */
    fun runStreaming(
        cmd: List<String>,
        logCollector: MutableList<String>,
        onLine: ((String) -> Unit)? = null,
        shouldStop: () -> Boolean = { false }
    ): Int {
        var proc: Process? = null
        try {
            val pb = ProcessBuilder(cmd)
            pb.directory(cacheDir)
            pb.redirectErrorStream(true)
            proc = pb.start()
            val reader = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
            while (true) {
                if (shouldStop()) {
                    try { proc.destroyForcibly() } catch (_: Exception) {}
                    break
                }
                // 用 available() + readLine 组合阻塞等待；无数据时短暂休眠避免忙等
                val line: String? = try {
                    if (reader.ready()) reader.readLine() else null
                } catch (_: Exception) { null }
                if (line == null) {
                    if (!proc.isAlive) {
                        // 进程结束后把残余输出读完
                        try {
                            var rest = reader.readLine()
                            while (rest != null) {
                                handleLine(rest, logCollector, onLine)
                                rest = reader.readLine()
                            }
                        } catch (_: Exception) {}
                        break
                    }
                    Thread.sleep(15)
                    continue
                }
                handleLine(line, logCollector, onLine)
            }
            return try {
                proc.waitFor()
                proc.exitValue()
            } catch (_: Exception) { -1 }
        } catch (e: Exception) {
            logCollector.add("ERROR: ${e.message}")
            return -1
        } finally {
            try { proc?.destroyForcibly() } catch (_: Exception) {}
        }
    }

    private fun handleLine(raw: String, collector: MutableList<String>, onLine: ((String) -> Unit)?) {
        val s = raw.trim()
        if (s.isEmpty()) return
        collector.add(s)
        if (collector.size > 20) collector.removeAt(0)
        try { onLine?.invoke(s) } catch (_: Exception) {}
    }

    // ---------------------------------------------------------------- 探测
    fun detectVideoCodec(filePath: String): String {
        try {
            val out = capture(
                listOf(
                    ffprobe, "-v", "error", "-select_streams", "v:0",
                    "-show_entries", "stream=codec_name",
                    "-of", "default=noprint_wrappers=1:nokey=1", filePath
                ), 10_000
            ).trim().lowercase(Locale.ROOT)
            if (out.isNotEmpty()) return out.lineSequence().first().trim()
        } catch (_: Exception) {}
        try {
            val out = capture(listOf(ffmpeg, "-i", filePath), 10_000)
            for (line in out.lines()) {
                if (line.contains("Stream #") && line.contains("Video:")) {
                    val part = line.substringAfter("Video:").trim().split(Regex("\\s+")).firstOrNull()
                    if (!part.isNullOrEmpty()) return part.trim(',').lowercase(Locale.ROOT)
                }
            }
        } catch (_: Exception) {}
        return "h264"
    }

    private val sizeCache = HashMap<String, Triple<Long, Long, Pair<Int, Int>>>()

    fun probeSize(filePath: String): Pair<Int, Int> {
        val f = File(filePath)
        val key = f.absolutePath.lowercase(Locale.ROOT)
        val nowMtime = f.lastModified()
        val nowSize = f.length()
        synchronized(sizeCache) {
            val hit = sizeCache[key]
            if (hit != null && hit.first == nowMtime && hit.second == nowSize) return hit.third
        }
        val size = probeSizeUncached(filePath)
        synchronized(sizeCache) { sizeCache[key] = Triple(nowMtime, nowSize, size) }
        return size
    }

    private fun probeSizeUncached(filePath: String): Pair<Int, Int> {
        try {
            val out = capture(
                listOf(
                    ffprobe, "-v", "error", "-select_streams", "v:0",
                    "-show_entries", "stream=width,height", "-of", "csv=p=0", filePath
                ), 10_000
            ).trim()
            val firstLine = out.lines().firstOrNull()?.trim() ?: ""
            val parts = firstLine.split(",")
            if (parts.size >= 2) {
                val w = parts[0].trim().toIntOrNull()
                val h = parts[1].trim().toIntOrNull()
                if (w != null && h != null && w > 0 && h > 0) return Pair(w, h)
            }
        } catch (_: Exception) {}
        try {
            val out = capture(listOf(ffmpeg, "-i", filePath), 10_000)
            val re = Regex("(\\d{2,5})x(\\d{2,5})")
            for (line in out.lines()) {
                if (line.contains("Video:")) {
                    val m = re.find(line)
                    if (m != null) return Pair(m.groupValues[1].toInt(), m.groupValues[2].toInt())
                }
            }
        } catch (_: Exception) {}
        return Pair(1920, 1080)
    }

    fun probeDuration(filePath: String): Double {
        try {
            val out = capture(
                listOf(
                    ffprobe, "-v", "error", "-show_entries", "format=duration",
                    "-of", "default=noprint_wrappers=1:nokey=1", filePath
                ), 10_000
            ).trim()
            val v = out.lines().firstOrNull()?.trim()?.toDoubleOrNull()
            if (v != null) return v
        } catch (_: Exception) {}
        try {
            val out = capture(listOf(ffmpeg, "-i", filePath), 10_000)
            val m = Regex("Duration:\\s+(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d+)").find(out)
            if (m != null) {
                return (m.groupValues[1].toInt() * 3600 + m.groupValues[2].toInt() * 60 +
                        m.groupValues[3].toInt() + m.groupValues[4].toInt() * 0.1)
            }
        } catch (_: Exception) {}
        return 0.0
    }

    fun probeHasAudio(filePath: String): Boolean {
        try {
            val out = capture(
                listOf(
                    ffprobe, "-v", "error", "-select_streams", "a:0",
                    "-show_entries", "stream=codec_name",
                    "-of", "default=noprint_wrappers=1:nokey=1", filePath
                ), 5_000
            ).trim()
            return out.isNotEmpty()
        } catch (_: Exception) {
            return true
        }
    }

    // ---------------------------------------------------------------- 预览渲染
    /**
     * 用当前全部参数渲染一帧"实际效果"预览图(对照桌面版 _preview_worker)。
     * 返回 (bitmap, errorText)。成功时 bitmap 非空。
     */
    fun renderPreview(params: Params, srcFile: String, previewW: Int): Pair<Bitmap?, String?> {
        try {
            val isImage = Core.isImageFile(srcFile)
            val prefixParts = Core.cropScaleFilters(params.enableCropScale, params.crop).toMutableList()
            val (srcW, srcH) = if (File(srcFile).exists()) probeSize(srcFile) else Pair(1920, 1080)
            val (kx, ky) = Core.scaleFactors(srcW, srcH, params.enableCropScale, params.crop)

            var xOff = Core.parseOffset(params.xOffset)
            var yOff = Core.parseOffset(params.yOffset)
            val fontParsed = params.fontSize.filter { it.isDigit() }.toIntOrNull() ?: 54
            var rules = Core.parseCharRules(params.charRule)
            var outlineW = Core.outlineWidth(params.outlineW, params.enableOutline, 1.0)
            if (kx != 1.0 || ky != 1.0) {
                xOff = Math.rint(xOff * kx).toInt()
                yOff = Math.rint(yOff * ky).toInt()
                rules = Core.scaleRules(rules, kx)
                if (outlineW > 0) outlineW = maxOf(1, Math.rint(outlineW * kx).toInt())
            }
            val startDt = Core.parseTimeOrDefault(params.startTime, params.timeFormat)
            val addText = params.addText.trim()
            val slots = Core.charSlots(params.timeFormat, startDt, addText, params.addTextPos)

            prefixParts.add("setpts=PTS-STARTPTS")
            val outPng = File(cacheDir, "preview.png")
            runCatching { if (outPng.exists()) outPng.delete() }

            val useInvert = params.enableTimestamp && params.autoInvert && slots.isNotEmpty()
            val cmd = mutableListOf<String>()

            if (useInvert) {
                val fontPrepared = Fonts.prepare(ctx, params.fontFile)
                    ?: Fonts.preparedTarget(ctx, params.fontFile)
                val fontEscaped = fontPrepared.replace("\\", "/").replace(":", "\\:")
                var vidW = srcW
                var vidH = srcH
                val scaleRe = Regex("scale=(\\d+):(\\d+)")
                for (p in prefixParts) {
                    val m = scaleRe.find(p)
                    if (m != null) {
                        vidW = m.groupValues[1].toInt()
                        vidH = m.groupValues[2].toInt()
                        break
                    }
                }
                val fontsize = Core.scaledFontsize(fontParsed.toString(), kx)
                val graph = Core.buildInvertFiltergraph(
                    prefixParts = prefixParts,
                    slots = slots,
                    rules = rules,
                    fontsize = fontsize,
                    position = params.position,
                    xOff = xOff,
                    yOff = yOff,
                    fontEscaped = fontEscaped,
                    vidW = vidW,
                    vidH = vidH,
                    outlineW = outlineW,
                    previewW = previewW,
                    static = isImage
                )
                if (graph.isEmpty()) return Pair(null, "渲染失败")
                cmd.add(ffmpeg); cmd.add("-y")
                if (isImage) {
                    cmd.addAll(listOf("-i", srcFile))
                } else {
                    cmd.addAll(listOf("-ss", "0", "-i", srcFile))
                }
                cmd.addAll(
                    listOf(
                        "-an", "-sn", "-dn", "-frames:v", "1",
                        "-filter_complex", graph, "-map", "[vout]",
                        "-compression_level", "1", outPng.absolutePath
                    )
                )
            } else {
                val filterParts = prefixParts.toMutableList()
                val fontFile = File(params.fontFile)
                if (params.enableTimestamp && params.fontFile.isNotBlank() && fontFile.exists() && slots.isNotEmpty()) {
                    try {
                        val fontPrepared = Fonts.prepare(ctx, params.fontFile)
                        if (fontPrepared != null) {
                            val fontEscaped = fontPrepared.replace("\\", "/").replace(":", "\\:")
                            val fontsize = Core.scaledFontsize(fontParsed.toString(), kx)
                            var colorVal = params.fontColor.trim()
                            if (!colorVal.startsWith("#") && !(colorVal.isNotEmpty() && colorVal.all { it.isLetterOrDigit() })) {
                                colorVal = "#ffffff"
                            }
                            val outlineTextColor = params.fontColor.trim().ifEmpty { "#ffffff" }
                            val outline = if (outlineW > 0) {
                                Pair(outlineW, Core.resolveOutlineColor(params.outlineColor, outlineTextColor))
                            } else null
                            val chain = Core.buildCharChain(
                                slots, rules, fontEscaped, fontsize, colorVal,
                                params.position, xOff, yOff, outline
                            )
                            if (chain.isNotEmpty()) filterParts.add(chain)
                        }
                    } catch (_: Exception) {
                    }
                }
                filterParts.add("scale=${previewW}:-2")
                val filterStr = filterParts.joinToString(",")
                cmd.add(ffmpeg); cmd.add("-y")
                if (isImage) {
                    cmd.addAll(listOf("-i", srcFile))
                } else {
                    cmd.addAll(listOf("-ss", "0", "-i", srcFile))
                }
                cmd.addAll(
                    listOf(
                        "-an", "-sn", "-dn", "-frames:v", "1", "-vf", filterStr,
                        "-compression_level", "1", outPng.absolutePath
                    )
                )
            }

            val tail = ArrayList<String>()
            val rc = runStreaming(cmd, tail)
            if (rc == 0 && outPng.exists() && outPng.length() > 0) {
                val bmp = BitmapFactory.decodeFile(outPng.absolutePath)
                if (bmp != null) return Pair(bmp, null)
                return Pair(null, "渲染失败")
            }
            val errLine = tail.lastOrNull { it.isNotBlank() } ?: "渲染失败"
            return Pair(null, errLine)
        } catch (e: Exception) {
            return Pair(null, e.message ?: "渲染失败")
        }
    }
}