package com.dongjianxue.tsbatch

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LogItem(val time: String, val level: String, val msg: String)

data class RunState(
    val isProcessing: Boolean = false,
    val pauseRequested: Boolean = false,
    val cancelRequested: Boolean = false,
    val status: String = "就绪",
    val progress: Int = 0,
    val logs: List<LogItem> = emptyList(),
    val logVersion: Int = 0,
    /** 最近一次任务是否正常处理完当前选择（未被取消/中止）。 */
    val normalCompleted: Boolean = false
)

sealed class PreviewState {
    data class Tip(val text: String) : PreviewState()
    object Loading : PreviewState()
    data class Image(val bitmap: Bitmap) : PreviewState()
    data class Error(val text: String) : PreviewState()
}

/** 批处理控制器：状态流 + 批量处理线程 + 暂停/取消控制（对照桌面版 batch_worker 等）。 */
object Runner {
    lateinit var ctx: Context
        private set
    lateinit var engine: Engine
        private set

    private val _state = MutableStateFlow(RunState())
    val state: StateFlow<RunState> = _state.asStateFlow()

    private val _preview = MutableStateFlow<PreviewState>(
        PreviewState.Tip("请点击「选择相册」\n选择要处理的图片或视频\n\n修改参数后此处将自动刷新")
    )
    val preview: StateFlow<PreviewState> = _preview.asStateFlow()

    @Volatile private var stopRequested = false
    @Volatile private var pauseRequested = false
    @Volatile private var cancelRequested = false
    private val resumeLock = Object()
    private var resumeFlag = true

    @Volatile var preparedFontPath: String? = null
    @Volatile var activePreviewSource: String? = null
    @Volatile var activePreviewInput: String? = null

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.ROOT)

    fun init(context: Context) {
        ctx = context.applicationContext
        engine = Engine(ctx)
        try {
            File(engine.ffmpeg).setExecutable(true, false)
            File(engine.ffprobe).setExecutable(true, false)
        } catch (_: Exception) {
        }
    }

    fun setPreview(state: PreviewState) {
        _preview.value = state
    }

    // ---------------------------------------------------------------- 日志 / 状态
    fun log(msg: String, level: String = "INFO") {
        val item = LogItem(timeFmt.format(Date()), level, msg)
        _state.update { it.copy(logs = it.logs + item, logVersion = it.logVersion + 1) }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList(), logVersion = it.logVersion + 1) }
    }

    fun setStatus(s: String) {
        _state.update { it.copy(status = s) }
    }

    fun setProgress(p: Int) {
        _state.update { it.copy(progress = p.coerceIn(0, 100)) }
    }

    // ---------------------------------------------------------------- 字体准备
    /** 对应桌面版 _prepare_font_file；返回 null 表示成功，否则返回错误文案。 */
    fun prepareFont(params: Params): String? {
        val fontPath = params.fontFile.trim()
        if (fontPath.isEmpty()) {
            val msg = "未选择字体文件！请点击“字体文件”旁的“浏览”按钮选择字体后再处理。"
            log("  └─ ⚠️ $msg", "ERROR")
            return msg
        }
        if (!File(fontPath).exists()) {
            val msg = "所选字体文件不存在或无法访问：\n$fontPath\n\n请重新点击“浏览”选择有效的字体文件。"
            log("  └─ ⚠️ $msg", "ERROR")
            return msg
        }
        val dst = Fonts.prepare(ctx, fontPath)
        if (dst == null) {
            val msg = "字体文件复制失败或无法访问！"
            log("  └─ ⚠️ $msg", "ERROR")
            return msg
        }
        preparedFontPath = dst
        log("  └─ 时间戳字体已准备: $fontPath", "INFO")
        log("  └─ 实际渲染字体路径: $dst", "INFO")
        return null
    }

    // ---------------------------------------------------------------- 启动 / 暂停 / 继续 / 取消
    fun start(params: Params, inputPath: String, saveDir: String) {
        startInternal(params, saveDir, inputPath, null)
    }

    /** 从相册选择的多个图片/视频文件启动批处理。 */
    fun start(params: Params, inputFiles: List<String>, saveDir: String) {
        startInternal(params, saveDir, "", inputFiles.toList())
    }

    private fun startInternal(
        params: Params,
        saveDir: String,
        inputPath: String,
        explicitFiles: List<String>?
    ) {
        if (_state.value.isProcessing) return
        stopRequested = false
        pauseRequested = false
        cancelRequested = false
        setResumeFlag(true)
        _state.update {
            it.copy(
                isProcessing = true, pauseRequested = false, cancelRequested = false,
                progress = 0, status = "准备中...", normalCompleted = false
            )
        }
        Thread({ batchWorker(params, inputPath, explicitFiles, saveDir) }, "tsbatch-worker").start()
    }

    fun pause() {
        val st = _state.value
        if (st.isProcessing && !pauseRequested) {
            pauseRequested = true
            stopRequested = true
            setResumeFlag(false)
            _state.update { it.copy(pauseRequested = true, status = "已暂停，等待继续...") }
            log("收到暂停指令，当前文件停止后可继续处理...", "WARNING")
        }
    }

    fun resume() {
        val st = _state.value
        if (st.isProcessing && pauseRequested && !cancelRequested) {
            pauseRequested = false
            stopRequested = false
            setResumeFlag(true)
            _state.update { it.copy(pauseRequested = false) }
            log("继续处理视频...", "INFO")
        }
    }

    fun cancel() {
        if (_state.value.isProcessing) {
            cancelRequested = true
            stopRequested = true
            setResumeFlag(true)
            _state.update { it.copy(cancelRequested = true, status = "正在取消...") }
            log("收到取消指令，正在删除当前未完成的视频...", "WARNING")
        }
    }

    private fun setResumeFlag(v: Boolean) {
        synchronized(resumeLock) {
            resumeFlag = v
            if (v) resumeLock.notifyAll()
        }
    }

    private fun waitResume() {
        synchronized(resumeLock) {
            while (!resumeFlag) {
                try {
                    resumeLock.wait()
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
    }

    fun resetNormalCompleted() {
        if (_state.value.normalCompleted) {
            _state.update { it.copy(normalCompleted = false) }
        }
    }

    private fun finishProcessing(status: String, completed: Boolean = false) {
        stopRequested = false
        pauseRequested = false
        cancelRequested = false
        setResumeFlag(true)
        _state.update {
            it.copy(
                isProcessing = false, pauseRequested = false, cancelRequested = false,
                status = status, normalCompleted = completed
            )
        }
    }

    // ---------------------------------------------------------------- 文件列表
    fun getFileList(inputPath: String): List<String> {
        val f = File(inputPath)
        val out = ArrayList<String>()
        if (f.isFile) {
            if (Core.extOf(inputPath) in Constants.MEDIA_EXTENSIONS) out.add(f.absolutePath)
        } else if (f.isDirectory) {
            walkMedia(f, out)
        }
        return out
    }

    private fun walkMedia(dir: File, out: MutableList<String>) {
        val children = try { dir.listFiles() } catch (_: Exception) { null } ?: return
        val dirs = ArrayList<File>()
        val files = ArrayList<File>()
        for (c in children) {
            if (c.isDirectory) dirs.add(c) else files.add(c)
        }
        dirs.sortBy { it.name }
        files.sortBy { it.name }
        for (c in files) {
            if (Core.extOf(c.name) in Constants.MEDIA_EXTENSIONS) out.add(c.absolutePath)
        }
        for (d in dirs) walkMedia(d, out)
    }

    private fun siblingNames(srcFile: String): List<String> {
        return try {
            File(srcFile).parentFile?.list()?.toList() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun deleteRecursively(f: File) {
        try {
            if (f.isDirectory) f.deleteRecursively() else f.delete()
        } catch (_: Exception) {
        }
    }

    private fun moveReplace(src: File, dst: File) {
        try {
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            dst.delete()
            if (!src.renameTo(dst)) throw RuntimeException("move failed")
        }
    }

    private fun parseDurationLine(line: String): Double? {
        val m = Regex("Duration:\\s+(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d+)").find(line) ?: return null
        return try {
            m.groupValues[1].toInt() * 3600 + m.groupValues[2].toInt() * 60 +
                    m.groupValues[3].toInt() + m.groupValues[4].toInt() * 0.1
        } catch (_: Exception) {
            null
        }
    }

    // ---------------------------------------------------------------- 批处理主循环
    private fun batchWorker(
        params: Params,
        inputPath: String,
        explicitFiles: List<String>?,
        saveDir: String
    ) {
        log("=== 开始查找视频/图片文件 ===", "INFO")
        val fileList = if (explicitFiles != null) {
            explicitFiles.filter { it.isNotBlank() && File(it).isFile }
        } else {
            getFileList(inputPath)
        }
        val totalFiles = fileList.size
        if (totalFiles == 0) {
            log("未找到符合条件的视频/图片文件！", "WARNING")
            finishProcessing("未找到视频/图片文件")
            return
        }
        log("共找到 $totalFiles 个待处理文件（视频/图片）。", "INFO")

        var currentSubDir: String? = null

        // 暖机 ffmpeg/ffprobe
        val t0 = System.nanoTime()
        var warmed = 0
        var ffmpegVersion = ""
        try {
            val out = engine.capture(listOf(engine.ffmpeg, "-hide_banner", "-version"), 5000)
            warmed += 1
            ffmpegVersion = out.trim().lines().firstOrNull()?.trim() ?: ""
        } catch (_: Exception) {
        }
        try {
            if (File(engine.ffprobe).exists()) {
                engine.capture(listOf(engine.ffprobe, "-hide_banner", "-version"), 5000)
                warmed += 1
            }
        } catch (_: Exception) {
        }
        try {
            if (warmed > 0) {
                val ms = (System.nanoTime() - t0) / 1_000_000
                log("  └─ ${if (warmed == 2) "ffmpeg/ffprobe" else "ffmpeg"} 暖机完成 (${ms}ms)", "INFO")
            }
            if (ffmpegVersion.isNotEmpty()) log("  └─ 实际调用: $ffmpegVersion", "INFO")
        } catch (_: Exception) {
        }

        var successCount = 0
        var failedCount = 0

        val targetDir = File(saveDir)
        try { targetDir.mkdirs() } catch (_: Exception) {}

        var idx = 0
        fileLoop@ while (idx < totalFiles) {
            if (cancelRequested) {
                log("批量处理过程已取消！", "WARNING")
                break
            }
            if (pauseRequested) {
                setStatus("已暂停，等待继续...")
                waitResume()
                if (cancelRequested) break
                continue
            }

            val srcFile = fileList[idx]
            val displayIdx = idx + 1
            activePreviewSource = srcFile
            activePreviewInput = inputPath

            setStatus("处理中: $displayIdx/$totalFiles")
            setProgress(((idx.toDouble() / totalFiles) * 100).toInt())

            val filename = Core.baseName(srcFile)
            val nameWithoutExt = Core.stemOf(filename)
            val srcIsImage = Core.isImageFile(srcFile)

            val relDir: String = if (File(inputPath).isDirectory) {
                val rootPath = File(inputPath).absolutePath.trimEnd('/')
                val parentPath = File(srcFile).parentFile?.absolutePath?.trimEnd('/') ?: ""
                when {
                    parentPath == rootPath -> ""
                    parentPath.startsWith("$rootPath/") -> parentPath.substring(rootPath.length + 1)
                    else -> ""
                }
            } else ""
            val subDir = if (relDir.isNotEmpty()) {
                File(File(targetDir, relDir), nameWithoutExt)
            } else {
                File(targetDir, nameWithoutExt)
            }
            try { subDir.mkdirs() } catch (_: Exception) {}
            currentSubDir = subDir.absolutePath

            var outExt = ".mp4"
            var outFile: File
            var tempFile: File
            if (srcIsImage) {
                outExt = Core.imageOutputExt(filename)
                var outStem = nameWithoutExt
                if (Core.hasSiblingVideo(srcFile, nameWithoutExt, siblingNames(srcFile))) {
                    outStem = "${nameWithoutExt}_img"
                    log("  └─ 同目录存在同名视频，为避免与视频封面重名，图片输出命名为: $outStem$outExt", "INFO")
                }
                outFile = File(subDir, "$outStem$outExt")
                tempFile = File(subDir, "${outStem}_tmp$outExt")
                if (File(srcFile).absolutePath == outFile.absolutePath) {
                    outFile = File(subDir, "${outStem}_edited$outExt")
                    tempFile = File(subDir, "${outStem}_edited_tmp$outExt")
                }
            } else {
                outFile = File(subDir, "$nameWithoutExt.mp4")
                tempFile = File(subDir, "${nameWithoutExt}_tmp.mp4")
                if (File(srcFile).absolutePath == outFile.absolutePath) {
                    outFile = File(subDir, "${nameWithoutExt}_cropped.mp4")
                    tempFile = File(subDir, "${nameWithoutExt}_cropped_tmp.mp4")
                }
            }

            log("[$displayIdx/$totalFiles] 正在处理: $filename" + if (srcIsImage) " [图片]" else "", "INFO")

            // 文件名特殊规则: JK16/JK5 局部覆盖参数
            val jk = Core.detectJkRule(filename)
            val curTimeFormat: String
            val curXOff: String
            val curCharRules: String
            val curStartTime: String
            if (jk != null) {
                curTimeFormat = jk.timeFormat
                curXOff = jk.xOffset
                curCharRules = jk.charRules
                curStartTime = try {
                    val oldDt = Core.parseTimeStrict(params.startTime, params.timeFormat)
                        ?: throw RuntimeException("bad start time")
                    Core.formatTime(oldDt, jk.timeFormat)
                } catch (_: Exception) {
                    params.startTime
                }
                if (jk.name == "JK16") {
                    log("  └─ 检测到JK16: 年份数字固定白色(不参与反色), 格式=YYYY年MM月DD日 HH:MM:SS, X偏移=0", "INFO")
                } else {
                    log("  └─ 检测到JK5: 月份和星期固定白色(不参与反色), 格式=YYYY年MM月DD日 HH:MM:SS, X偏移=0", "INFO")
                }
            } else {
                curTimeFormat = params.timeFormat
                curXOff = params.xOffset
                curCharRules = params.charRule
                curStartTime = params.startTime
            }

            var keepSubDir = false
            try {
                // 编码参数(仅视频)
                var rawCodec = ""
                var encoderArgs: List<String> = emptyList()
                if (!srcIsImage) {
                    rawCodec = engine.detectVideoCodec(srcFile)
                    encoderArgs = Core.getEncoderParams(rawCodec, params.preset)
                }

                val cropEnabled = params.enableCropScale
                val crop = params.crop
                val prefixParts = Core.cropScaleFilters(cropEnabled, crop)
                val hasCrop = crop.any { it != 0 }
                val (kx, ky) = if (cropEnabled && hasCrop) {
                    val (sw, sh) = engine.probeSize(srcFile)
                    Core.scaleFactors(sw, sh, true, crop)
                } else Pair(1.0, 1.0)
                if (kx != 1.0 || ky != 1.0) {
                    log(
                        "  └─ 字号/偏移按输出比例换算: x${String.format(Locale.US, "%.3f", kx)} y${String.format(Locale.US, "%.3f", ky)} " +
                                "(与预览一致, 保证裁剪拉伸前后时间戳相对大小位置不变)", "INFO"
                    )
                }
                if (cropEnabled) {
                    if (hasCrop) {
                        log(
                            "  └─ 已执行裁剪拉伸: 上${crop[0]} 下${crop[1]} 左${crop[2]} 右${crop[3]} px, 裁剪后沿裁剪方向拉伸回原分辨率",
                            "INFO"
                        )
                    } else {
                        log("  └─ 裁剪拉伸: 四边裁剪均为 0 (不裁剪), 保持原始分辨率与比例", "INFO")
                    }
                }

                val useInvert = params.enableTimestamp && params.autoInvert
                var filterStr = ""
                var filterComplex = ""

                if (useInvert) {
                    val prepared = preparedFontPath
                    if (prepared.isNullOrEmpty()) {
                        log("=== 因时间戳字体问题中止批处理，请修正字体后再试 ===", "ERROR")
                        finishProcessing("已中止：时间戳字体无效")
                        return
                    }
                    val startDt = Core.parseTimeOrDefault(curStartTime, curTimeFormat)
                    val slots = Core.charSlots(params.timeFormat, startDt, params.addText.trim(), params.addTextPos)
                    var rules = Core.parseCharRules(curCharRules)
                    var xOff = Core.parseOffset(curXOff)
                    var yOff = Core.parseOffset(params.yOffset)
                    val fontsize = Core.scaledFontsize(params.fontSize, kx)
                    xOff = Math.rint(xOff * kx).toInt()
                    yOff = Math.rint(yOff * ky).toInt()
                    rules = Core.scaleRules(rules, kx)
                    val fontEscaped = prepared.replace("\\", "/").replace(":", "\\:")
                    val (pw, ph) = engine.probeSize(srcFile)
                    var vidW = pw
                    var vidH = ph
                    val scaleRe = Regex("scale=(\\d+):(\\d+)")
                    for (p in prefixParts) {
                        val m = scaleRe.find(p)
                        if (m != null) {
                            vidW = m.groupValues[1].toInt()
                            vidH = m.groupValues[2].toInt()
                            break
                        }
                    }
                    filterComplex = Core.buildInvertFiltergraph(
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
                        outlineW = Core.outlineWidth(params.outlineW, params.enableOutline, kx),
                        previewW = null,
                        static = srcIsImage
                    )
                    if (filterComplex.isEmpty()) {
                        log("=== 自动反色滤镜构建失败, 中止批处理 ===", "ERROR")
                        finishProcessing("已中止：反色滤镜无效")
                        return
                    }
                    if (srcIsImage) {
                        log("  └─ 已叠加自动反色时间戳水印 (图片单帧按画面亮度判定: 暗底白字/浅底黑字, 整组同色, 非黑即白)", "INFO")
                    } else {
                        log("  └─ 已叠加自动反色动态时间戳水印 (逐帧动态+消抖: 暗底白字/浅底黑字, 整字同色, 非黑即白)", "INFO")
                    }
                } else {
                    val drawtextStr = Core.buildDrawtextFilter(
                        params = params,
                        preparedFontPath = preparedFontPath,
                        filename = filename,
                        timeFormat = curTimeFormat,
                        startTime = curStartTime,
                        xOffset = curXOff,
                        charRules = curCharRules,
                        sizeScale = kx,
                        xScale = kx,
                        yScale = ky
                    )
                    if (drawtextStr == null) {
                        log("=== 因时间戳字体问题中止批处理，请修正字体后再试 ===", "ERROR")
                        finishProcessing("已中止：时间戳字体无效")
                        return
                    }
                    val filterParts = prefixParts.toMutableList()
                    if (drawtextStr.isNotEmpty()) {
                        filterParts.add(drawtextStr)
                        if (srcIsImage) {
                            log("  └─ 已叠加时间戳水印 (图片为静止时间戳, 显示起始时间)", "INFO")
                        } else {
                            log("  └─ 已叠加动态时间戳水印", "INFO")
                        }
                    }
                    filterStr = filterParts.joinToString(",")
                }

                if (srcIsImage) {
                    log("  └─ 图片输入: 保持原格式输出 ($outExt), 不适用视频编码速度/二次两趟编码", "INFO")
                } else {
                    log("  └─ 识别原始编码: $rawCodec -> 参数配置: ${encoderArgs.joinToString(" ")}", "INFO")
                }

                val cmd = mutableListOf(engine.ffmpeg, "-y", "-i", srcFile)
                if (filterComplex.isNotEmpty()) {
                    cmd.addAll(listOf("-filter_complex", filterComplex, "-map", "[vout]"))
                } else if (filterStr.isNotEmpty()) {
                    cmd.addAll(listOf("-vf", filterStr))
                }
                if (srcIsImage) {
                    cmd.addAll(listOf("-frames:v", "1", "-update", "1"))
                    cmd.addAll(Core.imageEncodeArgs(outExt))
                    cmd.add(tempFile.absolutePath)
                } else {
                    cmd.addAll(encoderArgs)
                    cmd.addAll(listOf("-c:a", "aac", "-b:a", "96k", tempFile.absolutePath))
                }

                val lastErrorLines = ArrayList<String>()
                var srcDuration: Double? = null
                val rc = engine.runStreaming(cmd, lastErrorLines, onLine = { lineStr ->
                    if (srcDuration == null && lineStr.contains("Duration:")) {
                        val d = parseDurationLine(lineStr)
                        if (d != null) srcDuration = d
                    }
                    if (lineStr.contains("time=")) {
                        val m = Regex("time=(\\d{2}:\\d{2}:\\d{2}\\.\\d+)").find(lineStr)
                        if (m != null) {
                            val tStr = m.groupValues[1].substringBefore('.')
                            setStatus("处理中: $displayIdx/$totalFiles ($tStr)")
                        }
                    }
                }, shouldStop = { stopRequested })

                if (stopRequested) {
                    log("  └─ 已终止该文件处理: $filename", "WARNING")
                    deleteQuietly(tempFile)
                    deleteQuietly(outFile)
                    if (cancelRequested) {
                        keepSubDir = true
                        break@fileLoop
                    }
                    keepSubDir = true
                    stopRequested = false
                    setStatus("已暂停，等待继续...")
                    waitResume()
                    if (cancelRequested) {
                        keepSubDir = true
                        break@fileLoop
                    }
                    continue@fileLoop
                }

                if (srcDuration == null) {
                    for (err in lastErrorLines) {
                        val d = parseDurationLine(err)
                        if (d != null) {
                            srcDuration = d
                            break
                        }
                    }
                }

                if (rc == 0) {
                    var compressed = false
                    if (tempFile.exists()) {
                        if (!stopRequested) {
                            val tMb = params.targetMb.trim().toDoubleOrNull() ?: 15.0
                            compressed = if (srcIsImage) {
                                compressImageToTargetSize(tempFile, outFile, params.enableCompress, tMb, "  └─ ")
                            } else {
                                compressToTargetSize(
                                    tempFile, outFile, params.enableCompress, tMb, "  └─ ",
                                    srcDuration, params.preset
                                )
                            }
                        }
                    }
                    if (compressed) {
                        deleteQuietly(tempFile)
                        successCount += 1
                        log("  └─ ${if (srcIsImage) "图片压缩成功" else "二次压缩成功"}: ${outFile.absolutePath}", "SUCCESS")
                    } else if (tempFile.exists() && !stopRequested) {
                        try {
                            moveReplace(tempFile, outFile)
                            successCount += 1
                            when {
                                srcIsImage -> log("  └─ 图片处理成功: ${outFile.absolutePath}", "SUCCESS")
                                !params.enableCompress -> log("  └─ 处理成功(保持原画质): ${outFile.absolutePath}", "SUCCESS")
                                else -> log("  └─ 处理成功: ${outFile.absolutePath}", "SUCCESS")
                            }
                        } catch (_: Exception) {
                            failedCount += 1
                            log("  └─ 无法移动临时文件至输出路径", "ERROR")
                        }
                    } else if (tempFile.exists() && stopRequested) {
                        deleteQuietly(tempFile)
                        if (cancelRequested) {
                            keepSubDir = true
                            currentSubDir = subDir.absolutePath
                            break@fileLoop
                        }
                        keepSubDir = true
                        currentSubDir = subDir.absolutePath
                        continue@fileLoop
                    } else {
                        failedCount += 1
                        log("  └─ 临时文件不存在", "ERROR")
                    }

                    if (!srcIsImage && successCount > 0 && outFile.exists()) {
                        val cover = exportCoverImage(outFile)
                        if (cover != null) {
                            log("  └─ 封面截图已输出: $cover", "SUCCESS")
                        } else {
                            log("  └─ 封面截图输出失败，但视频处理已成功", "WARNING")
                        }
                    }
                } else {
                    failedCount += 1
                    val errSummary = lastErrorLines.lastOrNull() ?: "未知错误"
                    log("  └─ 处理失败 (错误码 $rc): $errSummary", "ERROR")
                }
            } catch (e: Exception) {
                failedCount += 1
                log("  └─ 发生异常: ${e.message ?: e.toString()}", "ERROR")
            } finally {
                if (!keepSubDir) currentSubDir = null
            }

            idx += 1
        }

        if (cancelRequested && currentSubDir != null) {
            val sd = currentSubDir
            currentSubDir = null
            val df = File(sd)
            if (df.isDirectory) {
                try {
                    df.deleteRecursively()
                    log("已清理未完成的子目录: $sd", "INFO")
                } catch (e: Exception) {
                    log("清理子目录失败: $sd (${e.message})", "WARNING")
                }
            }
        }

        val wasCanceled = cancelRequested
        setProgress(100)
        var summary = "处理完成！成功: $successCount，失败: $failedCount"
        if (wasCanceled) summary = "处理已取消！已完成: $successCount，失败: $failedCount"
        log("=== $summary ===", if (failedCount == 0) "SUCCESS" else "WARNING")
        finishProcessing(summary, completed = !wasCanceled)
    }

    private fun deleteQuietly(f: File) {
        try {
            if (f.exists()) f.delete()
        } catch (_: Exception) {
        }
    }

    // ---------------------------------------------------------------- 图片压缩
    private fun compressImageToTargetSize(
        srcFile: File, outFile: File, enableCompress: Boolean,
        targetMb: Double, logPrefix: String
    ): Boolean {
        if (!enableCompress) return false
        val fileSizeMb = srcFile.length() / 1048576.0
        if (fileSizeMb <= targetMb * 1.05) {
            log(
                logPrefix + "图片体积 (" + String.format(Locale.US, "%.2f", fileSizeMb) +
                        "MB) 已在目标体积 (≤" + String.format(Locale.US, "%.1f", targetMb) + "MB) 范围内, 无需二次压缩",
                "INFO"
            )
            return false
        }
        val ext = Core.extOf(outFile.name)
        if (ext !in Constants.LOSSY_IMAGE_EXTENSIONS) {
            log(
                logPrefix + "图片体积 (" + String.format(Locale.US, "%.2f", fileSizeMb) +
                        "MB) 超出目标 (≤" + String.format(Locale.US, "%.1f", targetMb) +
                        "MB), 但 ${ext.ifEmpty { "该格式" }} 为无损格式, 不适用降质二次压缩, 已跳过",
                "INFO"
            )
            return false
        }

        val qualities = Core.imageQualitySteps(ext)
        log(
            logPrefix + "图片体积 (" + String.format(Locale.US, "%.2f", fileSizeMb) +
                    "MB) 超出目标 (≤" + String.format(Locale.US, "%.1f", targetMb) + "MB), 开始逐级降质压缩...",
            "INFO"
        )
        val tmpName = Core.stemOf(outFile.name) + "_qtry" + Core.extOf(outFile.name)
        val tmpTry = File(outFile.parentFile, tmpName)
        var compressed = false
        for (q in qualities) {
            if (stopRequested) break
            val cmd = mutableListOf(
                engine.ffmpeg, "-y", "-i", srcFile.absolutePath,
                "-frames:v", "1", "-update", "1"
            )
            cmd.addAll(Core.imageQualityArgs(ext, q))
            cmd.add(tmpTry.absolutePath)
            val out = engine.capture(cmd, 0)
            if (!tmpTry.exists()) continue
            val curMb = tmpTry.length() / 1048576.0
            if (curMb <= targetMb) {
                try {
                    moveReplace(tmpTry, outFile)
                    compressed = true
                } catch (e: Exception) {
                    log(logPrefix + "图片压缩结果写入失败: ${e.message}", "ERROR")
                }
                log(
                    logPrefix + "图片压缩完成: 质量档位 $q, " +
                            String.format(Locale.US, "%.2f", curMb) + "MB", "SUCCESS"
                )
                break
            }
            log(
                logPrefix + "质量档位 $q: " + String.format(Locale.US, "%.2f", curMb) +
                        "MB, 仍超目标, 继续降质...", "INFO"
            )
        }
        deleteQuietly(tmpTry)
        if (!compressed && !stopRequested) {
            log(logPrefix + "已降至最低质量仍超过目标体积, 保留原图输出", "WARNING")
        }
        return compressed
    }

    // ---------------------------------------------------------------- 视频二次压缩
    private fun cleanupPasslog(passlogPrefix: String) {
        for (suffix in listOf("-0.log", "-0.log.mbtree")) {
            deleteQuietly(File(passlogPrefix + suffix))
        }
    }

    private fun compressToTargetSize(
        srcFile: File, outFile: File, enableCompress: Boolean,
        targetMbIn: Double, logPrefix: String, durationIn: Double?, speedPreset: String?
    ): Boolean {
        if (!enableCompress) return false
        val targetMb = targetMbIn
        val fileSizeMb = srcFile.length() / 1048576.0
        if (fileSizeMb <= targetMb * 1.05) {
            log(
                logPrefix + "文件体积 (" + String.format(Locale.US, "%.1f", fileSizeMb) +
                        "MB) 已在目标体积 (≤" + String.format(Locale.US, "%.1f", targetMb) +
                        "MB) 范围内, 无需二次压缩", "INFO"
            )
            return false
        }
        var duration = durationIn ?: 0.0
        if (duration <= 0.0) duration = engine.probeDuration(srcFile.absolutePath)
        if (duration <= 0.0) {
            log(logPrefix + "无法探测视频时长, 跳过压缩", "WARNING")
            return false
        }
        val hasAudio = engine.probeHasAudio(srcFile.absolutePath)
        val audioKbps = if (hasAudio) 96 else 0
        val totalKbits = targetMb * 8192 * 0.97
        val videoKbps = maxOf(80, (totalKbits / duration).toInt() - audioKbps)
        val durStr = Core.fmtHms(duration)
        log(
            logPrefix + "开始二次压缩: 时长" + String.format(Locale.US, "%.0f", duration) +
                    "s, 目标≤" + String.format(Locale.US, "%.1f", targetMb) + "MB (视频码率${videoKbps}kbps" +
                    (if (hasAudio) " + 音频96kbps" else " 无音频") + ")", "INFO"
        )
        val passlogPrefix = File(ctx.cacheDir, "ffmpeg2pass").absolutePath
        val devnull = "/dev/null"
        if (stopRequested) return false
        val x264Preset = Core.x264CompressPreset(speedPreset)

        // Pass 1
        val cmd1 = listOf(
            engine.ffmpeg, "-y", "-i", srcFile.absolutePath,
            "-c:v", "libx264", "-preset", x264Preset,
            "-b:v", "${videoKbps}k",
            "-pass", "1", "-passlogfile", passlogPrefix,
            "-an", "-f", "mp4", devnull
        )
        setStatus("压缩分析中" + if (durStr.isNotEmpty()) " / $durStr" else "")
        log(logPrefix + "压缩分析中: 正在统计复杂度...", "INFO")
        val lines1 = ArrayList<String>()
        val rc1 = engine.runStreaming(cmd1, lines1, onLine = { s ->
            if (s.contains("time=")) {
                val m = Regex("time=(\\d{2}:\\d{2}:\\d{2})").find(s)
                if (m != null) {
                    val cur = m.groupValues[1]
                    setStatus("压缩分析中: $cur" + if (durStr.isNotEmpty()) " / $durStr" else "")
                }
            }
        }, shouldStop = { stopRequested })
        if (stopRequested) {
            cleanupPasslog(passlogPrefix)
            return false
        }
        if (rc1 != 0) {
            val tail = lines1.lastOrNull() ?: "未知"
            cleanupPasslog(passlogPrefix)
            log(logPrefix + "Pass 1 失败 (err $rc1): $tail", "ERROR")
            return false
        }
        log(logPrefix + "分析完成, 开始压缩...", "INFO")

        // Pass 2
        val cmd2 = mutableListOf(
            engine.ffmpeg, "-y", "-i", srcFile.absolutePath,
            "-c:v", "libx264", "-preset", x264Preset,
            "-b:v", "${videoKbps}k",
            "-pass", "2", "-passlogfile", passlogPrefix
        )
        if (hasAudio) {
            cmd2.addAll(listOf("-c:a", "aac", "-b:a", "${audioKbps}k"))
        } else {
            cmd2.add("-an")
        }
        cmd2.add(outFile.absolutePath)
        val lines2 = ArrayList<String>()
        val rc2 = engine.runStreaming(cmd2, lines2, onLine = { s ->
            if (s.contains("time=")) {
                val m = Regex("time=(\\d{2}:\\d{2}:\\d{2}\\.\\d+)").find(s)
                if (m != null) {
                    val tStr = m.groupValues[1].substringBefore('.')
                    setStatus("压缩中: $tStr" + if (durStr.isNotEmpty()) " / $durStr" else "")
                }
            }
        }, shouldStop = { stopRequested })
        cleanupPasslog(passlogPrefix)

        if (rc2 == 0 && outFile.exists()) {
            val finalMb = outFile.length() / 1048576.0
            log(logPrefix + "压缩完成: " + String.format(Locale.US, "%.1f", finalMb) + "MB", "SUCCESS")
            return true
        }
        val tail2 = lines2.lastOrNull() ?: "未知"
        log(logPrefix + "压缩失败 (err $rc2): $tail2", "ERROR")
        deleteQuietly(outFile)
        return false
    }

    // ---------------------------------------------------------------- 封面导出
    private fun exportCoverImage(videoFile: File): String? {
        val coverFile = File(videoFile.parentFile, Core.stemOf(videoFile.name) + ".jpg")
        if (coverFile.exists()) {
            coverFile.delete()
            if (coverFile.exists()) return null
        }
        val cmd = listOf(
            engine.ffmpeg, "-y", "-i", videoFile.absolutePath,
            "-map", "0:v:0", "-frames:v", "1", "-q:v", "2", "-an",
            coverFile.absolutePath
        )
        return try {
            engine.capture(cmd, 0)
            if (coverFile.exists() && coverFile.length() > 0) coverFile.absolutePath else null
        } catch (_: Exception) {
            null
        }
    }

    // ---------------------------------------------------------------- 启动环境自检
    fun logStartupInfo() {
        Thread {
            try {
                log("  └─ FFmpeg: 内置(随 APK 打包)", "INFO")
                val ff = engine.capture(listOf(engine.ffmpeg, "-hide_banner", "-version"), 8000)
                val first = ff.trim().lines().firstOrNull()?.trim() ?: ""
                if (first.isNotEmpty()) log("  └─ 实际调用: $first", "INFO")
                log("  └─ 字体: 内置(随 APK 打包)", "INFO")
                log("  └─ 默认字体: ${Fonts.ensureDefault(ctx)}", "INFO")
            } catch (_: Exception) {
            }
        }.apply { isDaemon = true }.start()
    }
}