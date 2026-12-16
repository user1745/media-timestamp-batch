package com.dongjianxue.tsbatch

import android.app.Activity
import android.app.Dialog
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** 相册中的一个图片或视频条目（来自 MediaStore，path 为 FFmpeg 可读取的真实文件路径）。 */
data class GalleryItem(
    val id: Long,
    val uri: Uri,
    val path: String,
    val name: String,
    val isVideo: Boolean,
    val durationMs: Long,
    val bucket: String,
    val dateModified: Long,
    val size: Long
) {
    val key: String get() = uri.toString()
}

/** 从 MediaStore 读取手机中全部支持的图片与视频，按修改时间倒序。 */
object GalleryLoader {
    fun load(context: Context): List<GalleryItem> {
        val out = ArrayList<GalleryItem>()
        queryImages(context, out)
        queryVideos(context, out)
        out.sortWith(compareByDescending<GalleryItem> { it.dateModified }.thenByDescending { it.size })
        return out
    }

    @Suppress("DEPRECATION")
    private fun queryImages(context: Context, out: MutableList<GalleryItem>) {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val cols = ArrayList<String>().apply {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.DATA)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            add(MediaStore.MediaColumns.SIZE)
            if (Build.VERSION.SDK_INT >= 29) add(MediaStore.MediaColumns.RELATIVE_PATH)
        }.toTypedArray()
        try {
            context.contentResolver.query(
                collection, cols, null, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val iId = c.getColumnIndex(MediaStore.MediaColumns._ID)
                val iName = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val iData = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                val iDate = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val iSize = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val iRel = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
                while (c.moveToNext()) {
                    val id = if (iId >= 0) c.getLong(iId) else continue
                    val name = (if (iName >= 0) c.getString(iName) else null) ?: continue
                    val data = if (iData >= 0) c.getString(iData) else null
                    val path = resolvePath(data, if (iRel >= 0) c.getString(iRel) else null, name) ?: continue
                    val ext = Core.extOf(name.ifEmpty { path })
                    if (ext !in Constants.IMAGE_EXTENSIONS) continue
                    if (!File(path).isFile) continue
                    val date = (if (iDate >= 0) c.getLong(iDate) else 0L) * 1000L
                    val size = if (iSize >= 0) c.getLong(iSize) else 0L
                    val uri = ContentUris.withAppendedId(collection, id)
                    val bucket = File(path).parentFile?.name ?: "其他"
                    out.add(GalleryItem(id, uri, path, name, false, 0L, bucket, date, size))
                }
            }
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun queryVideos(context: Context, out: MutableList<GalleryItem>) {
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val cols = ArrayList<String>().apply {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.DATA)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.Video.Media.DURATION)
            if (Build.VERSION.SDK_INT >= 29) add(MediaStore.MediaColumns.RELATIVE_PATH)
        }.toTypedArray()
        try {
            context.contentResolver.query(
                collection, cols, null, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                val iId = c.getColumnIndex(MediaStore.MediaColumns._ID)
                val iName = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val iData = c.getColumnIndex(MediaStore.MediaColumns.DATA)
                val iDate = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val iSize = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val iDur = c.getColumnIndex(MediaStore.Video.Media.DURATION)
                val iRel = if (Build.VERSION.SDK_INT >= 29) c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
                while (c.moveToNext()) {
                    val id = if (iId >= 0) c.getLong(iId) else continue
                    val name = (if (iName >= 0) c.getString(iName) else null) ?: continue
                    val data = if (iData >= 0) c.getString(iData) else null
                    val path = resolvePath(data, if (iRel >= 0) c.getString(iRel) else null, name) ?: continue
                    val ext = Core.extOf(name.ifEmpty { path })
                    if (ext !in Constants.VIDEO_EXTENSIONS) continue
                    if (!File(path).isFile) continue
                    val date = (if (iDate >= 0) c.getLong(iDate) else 0L) * 1000L
                    val size = if (iSize >= 0) c.getLong(iSize) else 0L
                    val dur = if (iDur >= 0) c.getLong(iDur) else 0L
                    val uri = ContentUris.withAppendedId(collection, id)
                    val bucket = File(path).parentFile?.name ?: "其他"
                    out.add(GalleryItem(id, uri, path, name, true, dur, bucket, date, size))
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun resolvePath(data: String?, relativePath: String?, name: String): String? {
        if (!data.isNullOrBlank()) return data
        if (!relativePath.isNullOrBlank()) {
            val root = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
            return "$root/${relativePath.trimStart('/').trimEnd('/')}/$name"
        }
        return null
    }
}

/** 相册缩略图异步加载器（带内存 LRU 缓存）。 */
private class ThumbnailLoader(private val context: Context) {
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).toInt().coerceAtLeast(8 * 1024 * 1024)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val executor = Executors.newFixedThreadPool(4)
    private val main = Handler(Looper.getMainLooper())
    private val loading = HashSet<String>()
    private val failed = HashSet<String>()
    @Volatile private var closed = false

    fun peek(item: GalleryItem): Bitmap? = cache.get(item.key)

    fun load(item: GalleryItem, sizePx: Int, onLoaded: (Bitmap?) -> Unit) {
        if (closed) return
        val key = item.key
        cache.get(key)?.let { onLoaded(it); return }
        if (failed.contains(key)) { onLoaded(null); return }
        synchronized(loading) {
            if (!loading.add(key)) return
        }
        executor.execute {
            val bmp = decode(item, sizePx)
            main.post {
                if (closed) return@post
                synchronized(loading) { loading.remove(key) }
                if (bmp != null) cache.put(key, bmp) else failed.add(key)
                onLoaded(bmp)
            }
        }
    }

    fun close() {
        closed = true
        executor.shutdownNow()
        main.removeCallbacksAndMessages(null)
    }

    private fun decode(item: GalleryItem, sizePx: Int): Bitmap? {
        val target = sizePx.coerceIn(128, 640)
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val b = context.contentResolver.loadThumbnail(item.uri, Size(target, target), null)
                if (b != null) return b
            } catch (_: Exception) {
            }
        }
        return try {
            if (item.isVideo) decodeVideo(item.path, target) else decodeImage(item.path, target)
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeImage(path: String, target: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > target * 2 || bounds.outHeight / sample > target * 2) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeFile(path, opts)
    }

    private fun decodeVideo(path: String, target: Int): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(path)
            val frame = if (Build.VERSION.SDK_INT >= 27) {
                mmr.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, target, target)
            } else {
                mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            if (frame == null) null else ThumbnailUtils.extractThumbnail(
                frame, target, target, ThumbnailUtils.OPTIONS_RECYCLE_INPUT
            )
        } catch (_: Exception) {
            null
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }
}

/** 类似微信的相册多选界面：缩略图网格 + 相册筛选 + 按选择顺序编号。 */
object GalleryPicker {
    fun show(activity: Activity, initialSelected: List<GalleryItem>, onConfirm: (List<GalleryItem>) -> Unit) {
        if (activity.isFinishing) return
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val selected = LinkedHashMap<String, GalleryItem>()
        for (it in initialSelected) selected[it.key] = it

        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val closed = AtomicBoolean(false)

        val bgBar = Color.parseColor("#1b1e23")
        val bgMain = Color.parseColor("#111418")

        // ---- 顶部栏：取消 / 相册筛选 / 完成 ----
        val topBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(bgBar)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        val cancelTv = TextView(activity).apply {
            text = "取消"
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        topBar.addView(cancelTv)
        val galleryTitle = TextView(activity).apply {
            text = "选择图片和视频"
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(6), 0, dp(10), 0)
        }
        topBar.addView(galleryTitle)

        val albumSpinner = Spinner(activity).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(6).toFloat()
                setColor(Color.parseColor("#262b33"))
                setStroke(dp(1), Color.parseColor("#3a414b"))
            }
            setPadding(dp(8), 0, dp(4), 0)
            minimumHeight = 0
        }
        topBar.addView(albumSpinner, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val doneBgSel = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(6).toFloat()
            setColor(Color.parseColor("#0d6efd"))
        }
        val doneBgDis = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(6).toFloat()
            setColor(Color.parseColor("#3a3f47"))
        }
        val doneTv = TextView(activity).apply {
            text = "完成"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(7), dp(16), dp(7))
            isClickable = true
        }
        topBar.addView(doneTv, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8) })

        // ---- 主体：加载中 / 空提示 / 网格 ----
        val content = FrameLayout(activity).apply { setBackgroundColor(bgMain) }

        val loadingBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val progress = ProgressBar(activity).apply { isIndeterminate = true }
        loadingBox.addView(progress)
        val loadingTv = TextView(activity).apply {
            text = "正在读取相册..."
            textSize = 14f
            setTextColor(Color.parseColor("#aab2bd"))
            setPadding(0, dp(10), 0, 0)
        }
        loadingBox.addView(loadingTv)
        content.addView(loadingBox, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
        ))

        val emptyTv = TextView(activity).apply {
            text = "相册中暂无可处理的图片或视频"
            textSize = 15f
            setTextColor(Color.parseColor("#aab2bd"))
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        content.addView(emptyTv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER
        ))

        val metrics = activity.resources.displayMetrics
        val cols = 5
        val spacing = dp(3)
        val gridPad = dp(3)
        val cellSize = ((metrics.widthPixels - gridPad * 2 - spacing * (cols - 1)) / cols).coerceAtLeast(dp(80))
        val gridView = GridView(activity).apply {
            numColumns = cols
            horizontalSpacing = spacing
            verticalSpacing = spacing
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            setPadding(gridPad, gridPad, gridPad, gridPad)
            setBackgroundColor(bgMain)
            selector = ColorDrawable(Color.TRANSPARENT)
            visibility = View.GONE
        }
        content.addView(gridView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))

        // ---- 底部状态栏 ----
        val bottomBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(bgBar)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val summaryTv = TextView(activity).apply {
            text = "已选 0 项"
            textSize = 13f
            setTextColor(Color.WHITE)
        }
        bottomBar.addView(summaryTv)
        val hintTv = TextView(activity).apply {
            text = "点击缩略图多选，再次点击取消 · 按修改时间倒序"
            textSize = 11.5f
            setTextColor(Color.parseColor("#8b93a0"))
            gravity = Gravity.END
            isSingleLine = true
        }
        bottomBar.addView(hintTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgMain)
        }
        root.addView(topBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(content, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        root.addView(bottomBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val loader = ThumbnailLoader(activity.applicationContext)
        val adapter = MediaAdapter(activity, loader, cellSize, selected)
        gridView.adapter = adapter

        fun updateSelectionUi() {
            adapter.setSelection(selected)
            val n = selected.size
            val imgCount = selected.values.count { !it.isVideo }
            val vidCount = n - imgCount
            summaryTv.text = if (n == 0) "已选 0 项" else "已选 $n 项（图片 $imgCount · 视频 $vidCount）"
            doneTv.text = if (n > 0) "完成($n)" else "完成"
            doneTv.isEnabled = n > 0
            doneTv.setTextColor(if (n > 0) Color.WHITE else Color.parseColor("#7a828c"))
            doneTv.background = if (n > 0) doneBgSel else doneBgDis
        }
        updateSelectionUi()

        gridView.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            val item = adapter.getItem(position) ?: return@OnItemClickListener
            if (selected.containsKey(item.key)) selected.remove(item.key) else selected[item.key] = item
            updateSelectionUi()
        }

        doneTv.setOnClickListener {
            if (selected.isEmpty()) return@setOnClickListener
            onConfirm(selected.values.toList())
            dialog.dismiss()
        }

        dialog.setContentView(root)
        dialog.setOnDismissListener {
            closed.set(true)
            loader.close()
        }

        // 相册筛选
        var allItems: List<GalleryItem> = emptyList()
        var buckets: List<Pair<String, Int>> = emptyList()
        fun applyAlbumFilter(pos: Int) {
            val filtered = if (pos <= 0) allItems else {
                val name = buckets.getOrNull(pos - 1)?.first
                allItems.filter { it.bucket == name }
            }
            adapter.items = filtered
            gridView.setSelection(0)
            if (allItems.isEmpty()) {
                emptyTv.visibility = View.VISIBLE
                gridView.visibility = View.GONE
            } else if (filtered.isEmpty()) {
                emptyTv.text = "该相册中没有可处理的图片或视频"
                emptyTv.visibility = View.VISIBLE
                gridView.visibility = View.GONE
            } else {
                emptyTv.text = "相册中暂无可处理的图片或视频"
                emptyTv.visibility = View.GONE
                gridView.visibility = View.VISIBLE
            }
        }
        albumSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (allItems.isNotEmpty()) applyAlbumFilter(position)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        dialog.show()
        dialog.window?.apply {
            setLayout(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(bgMain))
            addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            if (Build.VERSION.SDK_INT >= 28) {
                attributes = attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            WindowCompat.setDecorFitsSystemWindows(this, false)
            val controller = WindowInsetsControllerCompat(this, decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }

        Thread({
            val loaded = try { GalleryLoader.load(activity.applicationContext) } catch (_: Exception) { emptyList() }
            activity.runOnUiThread {
                if (closed.get() || !dialog.isShowing || activity.isFinishing) return@runOnUiThread
                allItems = loaded
                loadingBox.visibility = View.GONE
                if (loaded.isEmpty()) {
                    emptyTv.visibility = View.VISIBLE
                    albumSpinner.visibility = View.GONE
                    return@runOnUiThread
                }
                val groups = loaded.groupBy { it.bucket }.map { (k, v) -> k to v.size }
                    .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
                buckets = groups
                val labels = ArrayList<String>()
                labels.add("全部相册 (${loaded.size})")
                // 相册名较长时截断，避免下拉框被撑得过宽
                for ((name, count) in groups) {
                    labels.add("$name ($count)")
                }
                val spAdapter = object : ArrayAdapter<String>(activity, android.R.layout.simple_spinner_item, labels) {
                    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                        val tv = (convertView as? TextView) ?: TextView(activity).apply {
                            textSize = 13.5f
                            setTextColor(Color.WHITE)
                            isSingleLine = true
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setPadding(dp(4), dp(6), dp(4), dp(6))
                            includeFontPadding = false
                        }
                        tv.text = "${getItem(position)}  ▾"
                        return tv
                    }

                    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                        val tv = (convertView as? TextView) ?: TextView(activity).apply {
                            textSize = 14f
                            setTextColor(Color.WHITE)
                            isSingleLine = true
                            setPadding(dp(14), dp(10), dp(14), dp(10))
                        }
                        tv.text = getItem(position)
                        tv.setBackgroundColor(Color.parseColor("#262b33"))
                        return tv
                    }
                }
                albumSpinner.setPopupBackgroundDrawable(ColorDrawable(Color.parseColor("#262b33")))
                albumSpinner.adapter = spAdapter
                applyAlbumFilter(0)
            }
        }, "gallery-loader").start()
    }

    private class MediaAdapter(
        private val ctx: Context,
        private val loader: ThumbnailLoader,
        private val cellSize: Int,
        private val selectedMap: LinkedHashMap<String, GalleryItem>
    ) : BaseAdapter() {
        private val density = ctx.resources.displayMetrics.density
        private fun dp(v: Int): Int = (v * density).toInt()

        var items: List<GalleryItem> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }
        private var selectedKeys: Set<String> = emptySet()
        private var orderMap: Map<String, Int> = emptyMap()

        private val badgeUnBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#66000000"))
            setStroke(dp(2), Color.WHITE)
        }
        private val badgeSelBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#0d6efd"))
            setStroke(dp(1), Color.WHITE)
        }
        private val durationBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(4).toFloat()
            setColor(Color.parseColor("#99000000"))
        }

        fun setSelection(selected: LinkedHashMap<String, GalleryItem>) {
            selectedKeys = selected.keys.toSet()
            val map = HashMap<String, Int>()
            var i = 1
            for (k in selected.keys) map[k] = i++
            orderMap = map
            notifyDataSetChanged()
        }

        override fun getCount(): Int = items.size
        override fun getItem(position: Int): GalleryItem? = items.getOrNull(position)
        override fun getItemId(position: Int): Long = position.toLong()

        private class Holder(
            val image: ImageView,
            val placeholder: TextView,
            val badge: TextView,
            val duration: TextView
        ) {
            var key: String = ""
        }

        private fun createView(): View {
            val root = FrameLayout(ctx).apply {
                layoutParams = AbsListView.LayoutParams(
                    AbsListView.LayoutParams.MATCH_PARENT, cellSize
                )
                setBackgroundColor(Color.parseColor("#20242a"))
            }
            val image = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                visibility = View.GONE
            }
            root.addView(image, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
            val placeholder = TextView(ctx).apply {
                textSize = 28f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#59616e"))
            }
            root.addView(placeholder, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
            val badge = TextView(ctx).apply {
                gravity = Gravity.CENTER
                textSize = 12f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(Color.WHITE)
                includeFontPadding = false
            }
            root.addView(badge, FrameLayout.LayoutParams(dp(24), dp(24)).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = dp(6)
                marginEnd = dp(6)
            })
            val duration = TextView(ctx).apply {
                textSize = 10f
                setTextColor(Color.WHITE)
                includeFontPadding = false
                setPadding(dp(5), dp(2), dp(5), dp(2))
                background = durationBg
                visibility = View.GONE
            }
            root.addView(duration, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                bottomMargin = dp(6)
                marginEnd = dp(6)
            })
            root.tag = Holder(image, placeholder, badge, duration)
            return root
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val root = convertView ?: createView()
            val holder = root.tag as Holder
            val item = items[position]
            holder.key = item.key
            holder.image.setImageDrawable(null)
            holder.image.visibility = View.GONE
            holder.placeholder.text = if (item.isVideo) "\uD83C\uDFAC" else "\uD83D\uDDBC"
            holder.placeholder.visibility = View.VISIBLE

            val order = orderMap[item.key]
            if (order != null) {
                holder.badge.text = order.toString()
                holder.badge.background = badgeSelBg
            } else {
                holder.badge.text = ""
                holder.badge.background = badgeUnBg
            }

            if (item.isVideo) {
                holder.duration.visibility = View.VISIBLE
                holder.duration.text = formatDuration(item.durationMs)
            } else {
                holder.duration.visibility = View.GONE
            }

            val showBitmap = { bmp: Bitmap? ->
                if (holder.key == item.key && bmp != null) {
                    holder.image.setImageBitmap(bmp)
                    holder.image.visibility = View.VISIBLE
                    holder.placeholder.visibility = View.GONE
                }
            }
            val cached = loader.peek(item)
            if (cached != null) showBitmap(cached) else loader.load(item, cellSize) { showBitmap(it) }
            return root
        }
    }

    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(java.util.Locale.ROOT, "%02d:%02d", m, s)
    }
}