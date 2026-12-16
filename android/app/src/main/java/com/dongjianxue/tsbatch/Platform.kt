package com.dongjianxue.tsbatch

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

/** 字体管理：内置两款字体解压 + 用户字体复制到纯 ASCII 的私有路径供 FFmpeg 使用。 */
object Fonts {
    data class BuiltinFont(val displayName: String, val path: String)

    private data class BuiltinDef(val displayName: String, val assetName: String, val fileName: String)

    private val BUILTIN_DEFS = listOf(
        BuiltinDef(
            displayName = "（0无短竖）凤凰点阵体VonwaonBitmap16px",
            assetName = "fonts/（0无短竖）凤凰点阵体VonwaonBitmap16px.ttf",
            fileName = "（0无短竖）凤凰点阵体VonwaonBitmap16px.ttf"
        ),
        BuiltinDef(
            displayName = "（0有短竖）凤凰点阵体VonwaonBitmap16px",
            assetName = "fonts/（0有短竖）凤凰点阵体VonwaonBitmap16px.ttf",
            fileName = "（0有短竖）凤凰点阵体VonwaonBitmap16px.ttf"
        )
    )

    private fun copyAssetIfNeeded(ctx: Context, assetName: String, dst: File) {
        if (dst.exists() && dst.length() > 0L) return
        dst.parentFile?.mkdirs()
        ctx.assets.open(assetName).use { ins ->
            dst.outputStream().use { out -> ins.copyTo(out) }
        }
    }

    @Synchronized
    private fun ensureBuiltins(ctx: Context): List<File> {
        val dir = File(ctx.filesDir, "fonts")
        if (!dir.exists()) dir.mkdirs()
        // 兼容覆盖安装：旧版单个 font.ttf 及其渲染缓存全部移除
        val legacy = File(dir, "font.ttf")
        if (legacy.exists()) {
            legacy.delete()
            File(dir, "font_render.ttf").delete()
        }
        val out = ArrayList<File>()
        for (def in BUILTIN_DEFS) {
            val dst = File(dir, def.fileName)
            copyAssetIfNeeded(ctx, def.assetName, dst)
            out.add(dst)
        }
        return out
    }

    /** 默认内置字体：（0无短竖）凤凰点阵体。 */
    fun ensureDefault(ctx: Context): String = ensureBuiltins(ctx).first().absolutePath

    /** 返回两款内置字体的显示名与私有目录中的实际路径。 */
    fun builtinFonts(ctx: Context): List<BuiltinFont> {
        val files = ensureBuiltins(ctx)
        return BUILTIN_DEFS.mapIndexed { i, def -> BuiltinFont(def.displayName, files[i].absolutePath) }
    }

    fun preparedTarget(ctx: Context, fontPath: String): String {
        val ext = Core.extOf(fontPath).ifEmpty { ".ttf" }
        return File(File(ctx.filesDir, "fonts"), "font_render$ext").absolutePath
    }

    /** 对应桌面版 _safe_copy_font：目标已存在且大小+mtime一致则跳过复制。 */
    fun prepare(ctx: Context, fontPath: String): String? {
        val dst = File(preparedTarget(ctx, fontPath))
        try {
            val src = File(fontPath)
            if (!src.exists() || src.isDirectory) return null
            if (dst.exists() && dst.length() == src.length() &&
                Math.abs(dst.lastModified() - src.lastModified()) < 1000L
            ) {
                return dst.absolutePath
            }
            dst.parentFile?.mkdirs()
            src.inputStream().use { ins -> dst.outputStream().use { out -> ins.copyTo(out) } }
            dst.setLastModified(src.lastModified())
            return dst.absolutePath
        } catch (_: Exception) {
            if (dst.exists() && dst.length() > 0) return dst.absolutePath
            return null
        }
    }
}

/** 应用启动：解压内置字体、确保内置 FFmpeg/ffprobe 可执行、初始化批处理引擎。 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Fonts.ensureDefault(this)
        Runner.init(this)
    }
}

/** 前台服务：批处理期间保活并显示进度通知；处理结束后停止前台并发送系统完成通知。 */
class BatchService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var wakeLock: PowerManager.WakeLock? = null
    private var startedForeground = false

    companion object {
        const val CHANNEL_ID = "tsbatch_processing"
        const val CHANNEL_DONE_ID = "tsbatch_result"
        const val NOTIFY_ID = 1001
        const val DONE_NOTIFY_ID = 1002
        @Volatile var running = false

        fun start(ctx: Context) {
            val intent = Intent(ctx, BatchService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, BatchService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(CHANNEL_ID, "批量处理", NotificationManager.IMPORTANCE_LOW)
            ch.description = "显示批量处理进度"
            nm.createNotificationChannel(ch)
        }
        if (nm.getNotificationChannel(CHANNEL_DONE_ID) == null) {
            val done = NotificationChannel(
                CHANNEL_DONE_ID,
                "处理完成通知",
                NotificationManager.IMPORTANCE_HIGH
            )
            done.description = "批量处理完成后通过系统通知提醒"
            done.enableVibration(true)
            done.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            nm.createNotificationChannel(done)
        }
        try {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tsbatch:processing")
            wakeLock?.acquire(6 * 60 * 60 * 1000L)
        } catch (_: Exception) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = true
        if (!startedForeground) {
            startedForeground = true
            startForeground(NOTIFY_ID, buildNotification("正在处理..."))
        }
        scope.launch {
            var sawProcessing = false
            var resultPosted = false
            Runner.state.collectLatest { st ->
                if (st.isProcessing) {
                    sawProcessing = true
                    val text = if (st.status.isNotBlank()) st.status else "正在处理..."
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFY_ID, buildNotification(text))
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    if (!resultPosted && (sawProcessing ||
                            st.status.contains("处理完成") ||
                            st.status.contains("处理已取消") ||
                            st.status.contains("未找到"))
                    ) {
                        resultPosted = true
                        postResultNotification(st.status)
                    }
                    running = false
                    try { wakeLock?.release() } catch (_: Exception) {}
                    wakeLock = null
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    /** 处理完成/失败后的系统通知：使用高优先级独立通知渠道，声音/震动/悬浮由系统设置接管。 */
    private fun postResultNotification(text: String) {
        try {
            val msg = text.trim().ifEmpty { "处理完成" }
            val pi = PendingIntent.getActivity(
                this, 1, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(this, CHANNEL_DONE_ID)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(msg)
                .setStyle(Notification.BigTextStyle().bigText(msg))
                .setPriority(Notification.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setOngoing(false)
                .setContentIntent(pi)
                .build()
            getSystemService(NotificationManager::class.java).notify(DONE_NOTIFY_ID, n)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        running = false
        try { wakeLock?.release() } catch (_: Exception) {}
        scope.cancel()
        super.onDestroy()
    }
}