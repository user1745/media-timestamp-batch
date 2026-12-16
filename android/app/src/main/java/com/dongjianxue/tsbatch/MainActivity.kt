package com.dongjianxue.tsbatch

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.io.File
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val previewExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    // 控件
    private lateinit var inputSummaryTv: TextView
    private val selectedMedia = ArrayList<GalleryItem>()
    private lateinit var saveEt: EditText
    private lateinit var presetSpinner: Spinner
    private lateinit var compressSwitch: SwitchCompat
    private lateinit var targetMbEt: EditText

    private lateinit var fmtSpinner: Spinner
    private lateinit var startTimeEt: EditText
    private lateinit var positionSpinner: Spinner
    private lateinit var fontSizeEt: EditText
    private lateinit var fontColorSwatch: View
    private lateinit var fontColorEt: EditText
    private lateinit var fontFileEt: EditText
    private var selectedFontPath: String = ""
    private lateinit var xOffsetEt: EditText
    private lateinit var yOffsetEt: EditText
    private lateinit var addTextEt: EditText
    private lateinit var addTextPosSpinner: Spinner
    private lateinit var outlineWEt: EditText
    private lateinit var outlineColorSwatch: View
    private lateinit var outlineColorEt: EditText
    private lateinit var cropTopEt: EditText
    private lateinit var cropBottomEt: EditText
    private lateinit var cropLeftEt: EditText
    private lateinit var cropRightEt: EditText
    private lateinit var cropSwitch: SwitchCompat
    private lateinit var timestampSwitch: SwitchCompat
    private lateinit var invertSwitch: SwitchCompat
    private lateinit var outlineSwitch: SwitchCompat

    private lateinit var clearBtn: TextView
    private lateinit var cancelBtn: TextView
    private lateinit var pauseBtn: TextView
    private lateinit var startBtn: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var statusTv: TextView
    private lateinit var logTv: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var previewBox: FrameLayout
    private lateinit var previewImage: ImageView
    private lateinit var previewHint: TextView

    // 状态
    private var suppressEvents = false
    private var renderedLogCount = 0
    private var autoWeekdayText: String? = ""
    private var charRuleValue = ""
    private var jkSavedDefaults: Triple<String, String, String>? = null

    private var lastFmtPos = 0
    private var lastPositionPos = 1
    private var lastAddTextPos = 1

    private var interceptDialogActive = false
    private var interceptLastShownAt = 0L

    private data class SpinField(val view: LinearLayout, val edit: EditText)
    private data class SpinArrows(val wrapper: LinearLayout, val up: TextView, val down: TextView)
    private val spinRefs = HashMap<EditText, SpinArrows>()

    private var previewRunning = false
    private var previewPending = false
    private var previewAfterRunnable: Runnable? = null
    private var previewLastStart = 0L
    private var hasPreviewImage = false
    private var previewGen = 0
    private var previewBoxWidth = 0
    private var lastProcessing = false

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    private val logTokenRegex = Regex(
        "(?<path>[A-Za-z]:[\\\\/][^\\s'\"<>|]+" +
                "|/(?:storage|data|sdcard|system|mnt|cache)/[^\\s'\"<>|]+" +
                "|(?<![\\w./\\\\-])[\\w\\-]+\\.(?:mp4|mkv|avi|mov|flv|wmv|m4v|ts|webm|mpg|mpeg" +
                "|aac|mp3|wav|jpg|jpeg|png|bmp|json|csv|txt|log|bat|cmd|ps1|py|exe|ass|srt|vtt" +
                "|ttf|otf|ttc|ini|yaml|yml)\\b" +
                "|https?://[^\\s'\"<>|]+)" +
                "|(?<num>-?\\d+(?:\\.\\d+)?)"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        applyImmersiveFullscreen()
        initValuesAndListeners()

        lifecycleScope.launch { Runner.state.collect { onState(it) } }
        lifecycleScope.launch { Runner.preview.collect { onPreview(it) } }

        Runner.logStartupInfo()
        handler.postDelayed({
            if (!hasStoragePermission()) requestStoragePermission()
        }, 300)
        schedulePreviewRefresh(0)
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveFullscreen()
        if (!hasStoragePermission()) {
            // 返回应用时若仍未授权，给出一次提示（不强制打断）
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveFullscreen()
    }

    /** 沉浸式全屏：隐藏状态栏/导航栏，从屏幕边缘下滑时临时显示，随后自动隐藏。 */
    private fun applyImmersiveFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onDestroy() {
        previewGen++
        handler.removeCallbacksAndMessages(null)
        previewExecutor.shutdownNow()
        super.onDestroy()
    }

    // ================================================================ 工具
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun makeLabel(t: String): TextView = TextView(this).apply {
        text = t
        textSize = 11f
        setTextColor(Color.parseColor("#495057"))
        isSingleLine = true
        includeFontPadding = false
    }

    private fun makeEdit(value: String, inputType: Int = InputType.TYPE_CLASS_TEXT): EditText {
        return EditText(this).apply {
            setText(value)
            textSize = 12f
            setTextColor(Color.parseColor("#212529"))
            setBackgroundResource(R.drawable.edit_bg)
            setPadding(dp(6), dp(4), dp(6), dp(4))
            this.inputType = inputType
            isSingleLine = true
            includeFontPadding = false
            minimumHeight = 0
            minHeight = 0
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
    }

    private fun makeButton(text: String, bgRes: Int, textSizePx: Float = 11.5f, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = textSizePx
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundResource(bgRes)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            isClickable = true
            isFocusable = true
            includeFontPadding = false
            setOnClickListener { onClick() }
        }
    }

    /** 带上下三角调节按钮的数字输入框（对应桌面版 ttk.Spinbox）。 */
    private fun makeSpinBox(
        value: String,
        minVal: Int,
        maxVal: Int,
        inputType: Int,
        emptyBase: Int = 0,
        allowDecimal: Boolean = false
    ): SpinField {
        val edit = makeEdit(value, inputType).apply {
            setBackgroundResource(0)
            setPadding(dp(6), dp(4), dp(2), dp(4))
            isSingleLine = true
        }
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.edit_bg)
            minimumHeight = dp(31)
            setPadding(dp(1), dp(1), dp(2), dp(1))
            clipToOutline = true
        }
        wrapper.addView(edit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val arrowBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(2).toFloat()
            setColor(Color.parseColor("#f8f9fa"))
            setStroke(dp(1), Color.parseColor("#cbd3da"))
        }
        val arrowCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = arrowBg
            clipToOutline = true
        }
        val up = TextView(this).apply {
            text = "\u25B2"
            textSize = 7f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#0d6efd"))
            includeFontPadding = false
            isClickable = true
            isFocusable = false
        }
        val down = TextView(this).apply {
            text = "\u25BC"
            textSize = 7f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#0d6efd"))
            includeFontPadding = false
            isClickable = true
            isFocusable = false
        }
        val divider = View(this).apply { setBackgroundColor(Color.parseColor("#cbd3da")) }
        arrowCol.addView(up, LinearLayout.LayoutParams(dp(22), dp(13)))
        arrowCol.addView(divider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)))
        arrowCol.addView(down, LinearLayout.LayoutParams(dp(22), dp(13)))
        wrapper.addView(arrowCol, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val step = { delta: Int ->
            if (edit.isEnabled) applySpinStep(edit, minVal, maxVal, delta, emptyBase, allowDecimal)
        }
        bindSpinRepeater(up) { step(1) }
        bindSpinRepeater(down) { step(-1) }
        spinRefs[edit] = SpinArrows(wrapper, up, down)
        return SpinField(wrapper, edit)
    }

    /** 短按：单步调节；长按：持续连续调节，松开手指立即停止。 */
    private fun bindSpinRepeater(view: TextView, onStep: () -> Unit) {
        val repeatRunnable = object : Runnable {
            override fun run() {
                if (!view.isEnabled || !view.isPressed) return
                onStep()
                handler.postDelayed(this, 90)
            }
        }
        view.setOnClickListener {
            if (view.isEnabled) onStep()
        }
        view.setOnLongClickListener {
            if (!view.isEnabled) return@setOnLongClickListener false
            handler.removeCallbacks(repeatRunnable)
            onStep()
            handler.postDelayed(repeatRunnable, 90)
            true
        }
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(repeatRunnable)
                }
            }
            false
        }
    }

    private fun applySpinStep(
        edit: EditText, min: Int, max: Int, delta: Int, emptyBase: Int, allowDecimal: Boolean
    ) {
        val raw = edit.text.toString().trim()
        val nextText = if (allowDecimal) {
            val base = raw.toBigDecimalOrNull() ?: BigDecimal.valueOf(emptyBase.toLong())
            val next = base.add(BigDecimal.valueOf(delta.toLong()))
                .max(BigDecimal.valueOf(min.toLong()))
                .min(BigDecimal.valueOf(max.toLong()))
            next.stripTrailingZeros().toPlainString()
        } else {
            val base = raw.toIntOrNull() ?: emptyBase
            (base + delta).coerceIn(min, max).toString()
        }
        if (nextText == raw) return
        edit.setText(nextText)
        edit.setSelection(edit.text.length)
    }

    private fun setSpinFieldEnabled(et: EditText, enabled: Boolean) {
        et.isEnabled = enabled
        val refs = spinRefs[et]
        if (refs != null) {
            refs.wrapper.alpha = if (enabled) 1f else 0.45f
            refs.up.isEnabled = enabled
            refs.down.isEnabled = enabled
            val color = if (enabled) Color.parseColor("#0d6efd") else Color.parseColor("#9aa5b1")
            refs.up.setTextColor(color)
            refs.down.setTextColor(color)
        } else {
            et.alpha = if (enabled) 1f else 0.45f
        }
    }

    private fun makeSpinner(options: List<String>): Spinner {
        val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, options) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (convertView as? TextView) ?: TextView(this@MainActivity).apply {
                    textSize = 12f
                    setTextColor(Color.parseColor("#212529"))
                    setPadding(dp(6), dp(7), dp(6), dp(7))
                    isSingleLine = true
                    includeFontPadding = false
                }
                tv.text = getItem(position)
                return tv
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (convertView as? TextView) ?: TextView(this@MainActivity).apply {
                    textSize = 13f
                    setTextColor(Color.parseColor("#212529"))
                    setPadding(dp(10), dp(9), dp(10), dp(9))
                    isSingleLine = true
                }
                tv.text = getItem(position)
                tv.setBackgroundColor(Color.WHITE)
                return tv
            }
        }
        return Spinner(this).apply {
            this.adapter = adapter
            setBackgroundResource(R.drawable.spinner_bg)
            setPadding(dp(2), 0, dp(2), 0)
            minimumHeight = 0
        }
    }

    private fun fieldPair(labelText: String, field: View): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val lab = makeLabel(labelText)
        row.addView(lab, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(4) })
        row.addView(field, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun rowOf(left: View, right: View): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(10)
        })
        row.addView(right, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun addRow(parent: LinearLayout, child: View, topMarginDp: Int = 3) {
        parent.addView(child, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(topMarginDp) })
    }

    private fun makeCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.card_bg)
            setPadding(dp(8), dp(6), dp(8), dp(8))
        }
    }

    private fun addCardTitle(card: LinearLayout, title: String) {
        val tv = TextView(this).apply {
            text = title
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#0d47a1"))
            includeFontPadding = false
            setPadding(0, 0, 0, dp(2))
        }
        card.addView(tv)
    }

    private fun makeColorField(initial: String): Triple<LinearLayout, View, EditText> {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val swatch = View(this)
        val swLp = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(4) }
        box.addView(swatch, swLp)
        val et = makeEdit(initial)
        box.addView(et, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return Triple(box, swatch, et)
    }

    private fun makeToggle(text: String): SwitchCompat {
        return SwitchCompat(this).apply {
            this.text = text
            textSize = 11.5f
            setTextColor(Color.parseColor("#343a40"))
            includeFontPadding = false
            minHeight = 0
            minimumHeight = 0
            setPadding(0, dp(1), 0, dp(1))
        }
    }

    private fun colorSwatchDrawable(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(3).toFloat()
            setColor(color)
            setStroke(dp(1), Color.parseColor("#adb5bd"))
        }
    }

    // ================================================================ 界面构建
    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#f0f2f5"))
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        root.addView(content, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT
        ).apply { weight = 1f })

        // ------------------------- 左栏 -------------------------
        val leftPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(leftPane, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.18f))

        val scroll = ScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(dp(8), dp(6), dp(4), 0)
            clipToPadding = false
        }
        leftPane.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0
        ).apply { weight = 1f })

        val cards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, dp(4), 0) }
        scroll.addView(cards, FrameLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // ---- 卡片 1：路径与编码设置 ----
        val pathCard = makeCard()
        addCardTitle(pathCard, "🖼  素材与编码设置")

        // 相册素材（点击按钮从相册多选图片/视频）
        inputSummaryTv = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#212529"))
            setBackgroundResource(R.drawable.edit_bg)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            text = "未选择（点击右侧「选择相册」）"
        }
        val inputBrowseRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        inputBrowseRow.addView(inputSummaryTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val inputGalleryBtn = makeButton("选择相册", R.drawable.btn_primary_bg) { openGalleryPicker() }
        inputBrowseRow.addView(inputGalleryBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(4) })
        addRow(pathCard, fieldPair("相册素材:", inputBrowseRow), 3)

        // 保存目录
        saveEt = makeEdit("")
        val saveBrowseRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        saveBrowseRow.addView(saveEt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val saveBtn = makeButton("浏览", R.drawable.btn_primary_bg) { pickSaveDir() }
        saveBtn.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val saveBtnWidth = saveBtn.measuredWidth.coerceAtLeast(dp(48))
        saveBrowseRow.addView(saveBtn, LinearLayout.LayoutParams(
            saveBtnWidth, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(4) })
        val saveGoBtn = makeButton("前往", R.drawable.btn_primary_bg) { openSaveDir() }
        saveBrowseRow.addView(saveGoBtn, LinearLayout.LayoutParams(
            saveBtnWidth, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(4) })
        // 选择相册按钮总长 = 浏览 + 按钮间距 + 前往，使两行右侧对齐
        inputGalleryBtn.layoutParams = LinearLayout.LayoutParams(
            saveBtnWidth + dp(4) + saveBtnWidth,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(4) }
        addRow(pathCard, fieldPair("保存目录:", saveBrowseRow), 4)

        // 编码速度
        presetSpinner = makeSpinner(Constants.PRESET_OPTIONS)
        addRow(pathCard, fieldPair("编码速度:", presetSpinner), 4)

        // 二次压缩
        compressSwitch = makeToggle("启用目标体积二次压缩 (≤MB):")
        val targetMbSpinField = makeSpinBox(
            "15", 1, 2000,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            emptyBase = 15, allowDecimal = true
        )
        targetMbEt = targetMbSpinField.edit
        val targetMbSpin = targetMbSpinField.view
        val compressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        compressRow.addView(compressSwitch, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) })
        compressRow.addView(targetMbSpin, LinearLayout.LayoutParams(dp(82), LinearLayout.LayoutParams.WRAP_CONTENT))
        addRow(pathCard, fieldPair("二次压缩:", compressRow), 4)
        cards.addView(pathCard, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(6) })

        // ---- 卡片 2：参数及控制 ----
        val paramCard = makeCard()
        addCardTitle(paramCard, "📑  参数及控制")

        fmtSpinner = makeSpinner(Constants.TIMESTAMP_FORMATS.map { it.display })
        startTimeEt = makeEdit("")
        addRow(paramCard, rowOf(fieldPair("时间戳格式:", fmtSpinner), fieldPair("起始时间:", startTimeEt)), 2)

        positionSpinner = makeSpinner(Constants.POSITION_OPTIONS)
        val fontSizeSpin = makeSpinBox("49", 10, 300, InputType.TYPE_CLASS_NUMBER, emptyBase = 49)
        fontSizeEt = fontSizeSpin.edit
        addRow(paramCard, rowOf(fieldPair("显示位置:", positionSpinner), fieldPair("字体大小:", fontSizeSpin.view)), 4)

        val (fontColorBox, fSwatch, fEt) = makeColorField("#ffffff")
        fontColorSwatch = fSwatch
        fontColorEt = fEt
        fSwatch.setOnClickListener { onColorSwatchClick(true) }

        fontFileEt = makeEdit("")
        fontFileEt.isFocusable = false
        fontFileEt.isClickable = true
        fontFileEt.setOnClickListener { pickFontFile() }
        val fontFileRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fontFileRow.addView(fontFileEt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val fontBrowseBtn = makeButton("浏览", R.drawable.btn_primary_bg) { pickFontFile() }
        fontFileRow.addView(fontBrowseBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(4) })
        addRow(paramCard, rowOf(fieldPair("字体颜色:", fontColorBox), fieldPair("字体文件:", fontFileRow)), 4)

        val xOffsetSpin = makeSpinBox("50", -1000, 1000, InputType.TYPE_CLASS_TEXT, emptyBase = 50)
        val yOffsetSpin = makeSpinBox("56", -1000, 1000, InputType.TYPE_CLASS_TEXT, emptyBase = 56)
        xOffsetEt = xOffsetSpin.edit
        yOffsetEt = yOffsetSpin.edit
        addRow(paramCard, rowOf(fieldPair("X偏移(px):", xOffsetSpin.view), fieldPair("Y偏移(px):", yOffsetSpin.view)), 4)

        addTextEt = makeEdit("")
        addTextPosSpinner = makeSpinner(Constants.ADD_TEXT_POS_OPTIONS)
        addRow(paramCard, rowOf(fieldPair("添加文字:", addTextEt), fieldPair("文字位置:", addTextPosSpinner)), 4)

        val outlineSpin = makeSpinBox("2", 0, 20, InputType.TYPE_CLASS_NUMBER, emptyBase = 2)
        outlineWEt = outlineSpin.edit
        val (outlineColorBox, oSwatch, oEt) = makeColorField("自动")
        outlineColorSwatch = oSwatch
        outlineColorEt = oEt
        oSwatch.setOnClickListener { onColorSwatchClick(false) }
        addRow(paramCard, rowOf(fieldPair("描边(px):", outlineSpin.view), fieldPair("描边颜色:", outlineColorBox)), 4)

        val cropTopSpin = makeSpinBox("0", 0, 4000, InputType.TYPE_CLASS_NUMBER)
        val cropBottomSpin = makeSpinBox("0", 0, 4000, InputType.TYPE_CLASS_NUMBER)
        cropTopEt = cropTopSpin.edit
        cropBottomEt = cropBottomSpin.edit
        addRow(paramCard, rowOf(fieldPair("裁剪上(px):", cropTopSpin.view), fieldPair("裁剪下(px):", cropBottomSpin.view)), 4)

        val cropLeftSpin = makeSpinBox("0", 0, 4000, InputType.TYPE_CLASS_NUMBER)
        val cropRightSpin = makeSpinBox("0", 0, 4000, InputType.TYPE_CLASS_NUMBER)
        cropLeftEt = cropLeftSpin.edit
        cropRightEt = cropRightSpin.edit
        addRow(paramCard, rowOf(fieldPair("裁剪左(px):", cropLeftSpin.view), fieldPair("裁剪右(px):", cropRightSpin.view)), 4)

        // 四个总开关 2x2
        cropSwitch = makeToggle("启用裁剪拉伸")
        timestampSwitch = makeToggle("启用动态时间戳")
        invertSwitch = makeToggle("启用字体自动反色")
        outlineSwitch = makeToggle("启用字体描边")
        val swRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        swRow1.addView(cropSwitch, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        swRow1.addView(timestampSwitch, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val swRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        swRow2.addView(invertSwitch, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        swRow2.addView(outlineSwitch, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addRow(paramCard, swRow1, 6)
        addRow(paramCard, swRow2, 4)

        cards.addView(paramCard, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // ------------------------- 操作按钮行（固定） -------------------------
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(4), dp(8), dp(2))
        }
        clearBtn = makeButton("⌫  清空", R.drawable.btn_gray_bg, 12f) { clearWorkspace() }
        cancelBtn = makeButton("✖  取消", R.drawable.btn_red_bg, 12f) { onCancelClicked() }
        pauseBtn = makeButton("⏸  暂停", R.drawable.btn_red_bg, 12f) { onPauseClicked() }
        startBtn = makeButton("▶  开始", R.drawable.btn_green_bg, 12f) { startProcessing() }
        val btnLp = { m: Int -> LinearLayout.LayoutParams(0, dp(32), 1f).apply { marginStart = dp(m); marginEnd = dp(m) } }
        cancelBtn.isEnabled = false
        pauseBtn.isEnabled = false
        actionRow.addView(clearBtn, btnLp(2))
        actionRow.addView(cancelBtn, btnLp(3))
        actionRow.addView(pauseBtn, btnLp(3))
        actionRow.addView(startBtn, btnLp(2))
        leftPane.addView(actionRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // 进度行
        val progRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(0), dp(10), dp(2))
        }
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        statusTv = TextView(this).apply {
            text = "就绪"
            textSize = 11f
            setTextColor(Color.parseColor("#0d47a1"))
            isSingleLine = true
            gravity = Gravity.END
            setPadding(dp(8), 0, 0, 0)
        }
        progRow.addView(progressBar, LinearLayout.LayoutParams(0, dp(14), 1f))
        progRow.addView(statusTv, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        leftPane.addView(progRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // 日志区
        val logContainer = FrameLayout(this).apply {
            setPadding(dp(8), dp(0), dp(8), dp(6))
        }
        logScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#1e1e1e"))
            overScrollMode = View.OVER_SCROLL_ALWAYS
            isVerticalScrollBarEnabled = true
        }
        logTv = TextView(this).apply {
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#d4d4d4"))
            setLineSpacing(0f, 0.95f)
            setPadding(dp(6), dp(4), dp(32), dp(4))
            includeFontPadding = false
        }
        logScroll.addView(logTv, FrameLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        logContainer.addView(logScroll, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        // 黑色日志窗口右上角：一键复制全部日志
        val copyLogBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_copy_log)
            setBackgroundResource(R.drawable.log_copy_btn_bg)
            setPadding(dp(5), dp(5), dp(5), dp(5))
            contentDescription = "复制全部日志"
            isClickable = true
            isFocusable = true
            setOnClickListener { copyAllLogs() }
        }
        logContainer.addView(copyLogBtn, FrameLayout.LayoutParams(dp(26), dp(26)).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = dp(5)
            marginEnd = dp(16)
        })
        leftPane.addView(logContainer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(104)
        ))

        // 分隔线
        val divider = View(this).apply { setBackgroundColor(Color.parseColor("#d0d7de")) }
        content.addView(divider, LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT))

        // ------------------------- 右栏：预览 -------------------------
        val rightPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        content.addView(rightPane, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))

        val previewHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pvTitle = TextView(this).apply {
            text = "\uD83D\uDDBC  效果预览"
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#0d47a1"))
            includeFontPadding = false
        }
        val pvTip = TextView(this).apply {
            text = "修改参数自动刷新预览"
            textSize = 10.5f
            setTextColor(Color.parseColor("#6c757d"))
            includeFontPadding = false
        }
        previewHeader.addView(pvTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        previewHeader.addView(pvTip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        rightPane.addView(previewHeader, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val previewCard = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.card_bg)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        previewBox = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.preview_bg)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                val w = r - l
                if (w > 0 && w != previewBoxWidth) {
                    previewBoxWidth = w
                    schedulePreviewRefresh()
                }
            }
        }
        previewImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
        }
        previewHint = TextView(this).apply {
            text = "请点击「选择相册」\n选择要处理的图片或视频\n\n修改参数后此处将自动刷新"
            textSize = 12f
            setTextColor(Color.parseColor("#aeb6c2"))
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        previewBox.addView(previewImage, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        previewBox.addView(previewHint, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        previewCard.addView(previewBox, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        rightPane.addView(previewCard, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0
        ).apply { weight = 1f; topMargin = dp(6) })

        return root
    }

    // ================================================================ 初始化与监听
    private fun initValuesAndListeners() {
        suppressEvents = true

        presetSpinner.setSelection(0)
        compressSwitch.isChecked = true
        targetMbEt.setText("15")

        fmtSpinner.setSelection(0)
        lastFmtPos = 0
        startTimeEt.setText(
            LocalDateTime.now().format(
                DateTimeFormatter.ofPattern(Constants.TIMESTAMP_FORMATS[0].parsePattern, Locale.ROOT)
            )
        )
        positionSpinner.setSelection(Constants.POSITION_OPTIONS.indexOf("左上"))
        lastPositionPos = Constants.POSITION_OPTIONS.indexOf("左上")
        fontSizeEt.setText("49")

        fontColorEt.setText("#ffffff")
        selectedFontPath = Fonts.ensureDefault(this)
        fontFileEt.setText(File(selectedFontPath).name)

        xOffsetEt.setText("50")
        yOffsetEt.setText("56")
        addTextEt.setText("")
        addTextPosSpinner.setSelection(Constants.ADD_TEXT_POS_OPTIONS.indexOf("日期和时间之间"))
        lastAddTextPos = Constants.ADD_TEXT_POS_OPTIONS.indexOf("日期和时间之间")

        outlineWEt.setText("2")
        outlineColorEt.setText("自动")
        cropTopEt.setText("0")
        cropBottomEt.setText("0")
        cropLeftEt.setText("0")
        cropRightEt.setText("0")
        cropSwitch.isChecked = true
        timestampSwitch.isChecked = true
        invertSwitch.isChecked = true
        outlineSwitch.isChecked = true

        suppressEvents = false

        // 自动星期文字
        autoWeekdayText = ""
        updateAutoWeekdayText()
        refreshSwatches()
        syncDependentStates()

        // ---- 监听 ----
        saveEt.addTextChangedListener(simpleWatcher { onParamEdited() })
        targetMbEt.addTextChangedListener(simpleWatcher { onParamEdited() })
        fontSizeEt.addTextChangedListener(simpleWatcher { onParamEdited() })
        xOffsetEt.addTextChangedListener(simpleWatcher { onParamEdited() })
        yOffsetEt.addTextChangedListener(simpleWatcher { onParamEdited() })
        outlineWEt.addTextChangedListener(simpleWatcher {
            refreshSwatches()
            onParamEdited()
        })
        cropTopEt.addTextChangedListener(simpleWatcher { onParamEdited() })
        cropBottomEt.addTextChangedListener(simpleWatcher { onParamEdited() })
        cropLeftEt.addTextChangedListener(simpleWatcher { onParamEdited() })
        cropRightEt.addTextChangedListener(simpleWatcher { onParamEdited() })

        fontColorEt.addTextChangedListener(simpleWatcher {
            refreshSwatches()
            onParamEdited()
        })
        outlineColorEt.addTextChangedListener(simpleWatcher {
            refreshSwatches()
            onParamEdited()
        })
        fontFileEt.addTextChangedListener(simpleWatcher { onParamEdited() })

        startTimeEt.addTextChangedListener(simpleWatcher {
            updateAutoWeekdayText()
            onParamEdited()
        })
        addTextEt.addTextChangedListener(simpleWatcher {
            val current = addTextEt.text.toString().trim()
            if (current != autoWeekdayText) {
                autoWeekdayText = if (current.isEmpty()) "" else null
            }
            onParamEdited()
        })

        presetSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!suppressEvents) onParamEdited()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        fmtSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position == lastFmtPos) return
                lastFmtPos = position
                if (suppressEvents) return
                onTimeFormatChanged()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        positionSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position == lastPositionPos) return
                lastPositionPos = position
                if (suppressEvents) return
                onParamEdited()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        addTextPosSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position == lastAddTextPos) return
                lastAddTextPos = position
                if (suppressEvents) return
                onParamEdited()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val switchListener = { _: android.widget.CompoundButton, _: Boolean ->
            if (!suppressEvents) {
                syncDependentStates()
                refreshSwatches()
                onParamEdited()
            }
        }
        compressSwitch.setOnCheckedChangeListener(switchListener)
        cropSwitch.setOnCheckedChangeListener(switchListener)
        timestampSwitch.setOnCheckedChangeListener(switchListener)
        invertSwitch.setOnCheckedChangeListener(switchListener)
        outlineSwitch.setOnCheckedChangeListener(switchListener)
    }

    private fun simpleWatcher(after: () -> Unit): TextWatcher {
        return object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (suppressEvents) return
                after()
            }
        }
    }

    private fun syncDependentStates() {
        val cropEnabled = cropSwitch.isChecked
        for (et in listOf(cropTopEt, cropBottomEt, cropLeftEt, cropRightEt)) {
            setSpinFieldEnabled(et, cropEnabled)
        }
        val ol = outlineSwitch.isChecked
        setSpinFieldEnabled(outlineWEt, ol)
        outlineColorEt.isEnabled = ol
        outlineColorEt.alpha = if (ol) 1f else 0.45f
        outlineColorSwatch.alpha = if (ol) 1f else 0.45f
        setSpinFieldEnabled(targetMbEt, compressSwitch.isChecked)
    }

    private fun parseSwatchColor(raw: String?, fallback: Int): Int {
        val norm = Core.normalizeColor(raw ?: "") ?: (raw ?: "").trim().lowercase(Locale.ROOT)
        try {
            if (norm.startsWith("#")) {
                val h = norm.substring(1)
                if (h.length == 6) return Color.parseColor("#$h")
                if (h.length == 8) return Color.parseColor("#" + h.substring(6, 8) + h.substring(0, 6))
                if (h.length == 3) return Color.parseColor("#$h$h")
            } else {
                val hx = Constants.COLOR_NAME_HEX[norm] ?: return fallback
                return Color.parseColor(hx)
            }
        } catch (_: Exception) {
        }
        return fallback
    }

    private fun refreshSwatches() {
        val fontColor = parseSwatchColor(fontColorEt.text.toString().trim().ifEmpty { "#ffffff" }, Color.WHITE)
        fontColorSwatch.background = colorSwatchDrawable(fontColor)
        if (outlineSwitch.isChecked) {
            val textColor = fontColorEt.text.toString().trim().ifEmpty { "#ffffff" }
            val resolved = Core.resolveOutlineColor(outlineColorEt.text.toString(), textColor)
            val oc = parseSwatchColor(resolved, Color.BLACK)
            outlineColorSwatch.background = colorSwatchDrawable(oc)
        } else {
            outlineColorSwatch.background = colorSwatchDrawable(Color.parseColor("#dee2e6"))
        }
    }

    // ================================================================ 参数快照
    private fun parseCropOne(et: EditText): Int {
        val v = et.text.toString().filter { it.isDigit() || it == '-' }.toIntOrNull() ?: 0
        return v.coerceIn(0, 4000)
    }

    private fun currentTimeFormat(): String =
        Constants.TIMESTAMP_FORMATS[fmtSpinner.selectedItemPosition.coerceIn(0, Constants.TIMESTAMP_FORMATS.size - 1)].display

    private fun currentParams(): Params {
        val crop = listOf(
            parseCropOne(cropTopEt), parseCropOne(cropBottomEt),
            parseCropOne(cropLeftEt), parseCropOne(cropRightEt)
        )
        return Params(
            enableCropScale = cropSwitch.isChecked,
            crop = crop,
            enableTimestamp = timestampSwitch.isChecked,
            enableOutline = outlineSwitch.isChecked,
            enableCompress = compressSwitch.isChecked,
            targetMb = targetMbEt.text.toString().trim().ifEmpty { "15" },
            preset = Constants.PRESET_OPTIONS.getOrElse(presetSpinner.selectedItemPosition) { Constants.PRESET_ULTRAFAST },
            timeFormat = currentTimeFormat(),
            startTime = startTimeEt.text.toString().trim(),
            position = Constants.POSITION_OPTIONS.getOrElse(positionSpinner.selectedItemPosition) { "左上" },
            fontColor = fontColorEt.text.toString().trim(),
            fontFile = selectedFontPath,
            fontSize = fontSizeEt.text.toString().trim(),
            xOffset = xOffsetEt.text.toString().trim(),
            yOffset = yOffsetEt.text.toString().trim(),
            addText = addTextEt.text.toString().trim(),
            addTextPos = Constants.ADD_TEXT_POS_OPTIONS.getOrElse(addTextPosSpinner.selectedItemPosition) { "日期和时间之间" },
            outlineW = outlineWEt.text.toString().trim(),
            outlineColor = outlineColorEt.text.toString().trim(),
            charRule = charRuleValue,
            autoInvert = invertSwitch.isChecked
        )
    }

    // ================================================================ 自动星期 / 格式切换 / JK
    private fun updateAutoWeekdayText() {
        val current = addTextEt.text.toString().trim()
        if (current.isNotEmpty() && autoWeekdayText != current && autoWeekdayText != "") return
        val fmt = currentTimeFormat()
        val start = startTimeEt.text.toString().trim()
        val wd = Core.autoWeekdayText(start, fmt)
        suppressEvents = true
        addTextEt.setText(wd)
        suppressEvents = false
        autoWeekdayText = wd
    }

    private fun onTimeFormatChanged() {
        val newFmt = currentTimeFormat()
        val cur = startTimeEt.text.toString().trim()
        val reformatted = Core.reformatStartTime(cur, newFmt)
        if (reformatted != null) {
            suppressEvents = true
            startTimeEt.setText(reformatted)
            suppressEvents = false
        }
        updateAutoWeekdayText()
        onParamEdited()
    }

    /** 对应桌面版 _apply_jk_to_ui：文件名含 JK16/JK5 时临时覆盖格式/X偏移/字符规则。 */
    private fun applyJkToUi(filename: String) {
        val jk = Core.detectJkRule(filename)
        if (jk != null) {
            if (jkSavedDefaults == null) {
                jkSavedDefaults = Triple(currentTimeFormat(), xOffsetEt.text.toString(), charRuleValue)
            }
            val oldFmt = jkSavedDefaults!!.first
            val cur = startTimeEt.text.toString().trim()
            suppressEvents = true
            val newIdx = Constants.TIMESTAMP_FORMATS.indexOfFirst { it.display == jk.timeFormat }
            if (newIdx >= 0) {
                fmtSpinner.setSelection(newIdx)
                lastFmtPos = newIdx
            }
            xOffsetEt.setText(jk.xOffset)
            charRuleValue = jk.charRules
            val dt = Core.parseTimeStrict(cur, oldFmt)
            if (dt != null) startTimeEt.setText(Core.formatTime(dt, jk.timeFormat))
            suppressEvents = false
        } else {
            val saved = jkSavedDefaults
            if (saved != null) {
                suppressEvents = true
                val idx = Constants.TIMESTAMP_FORMATS.indexOfFirst { it.display == saved.first }
                if (idx >= 0) {
                    fmtSpinner.setSelection(idx)
                    lastFmtPos = idx
                }
                xOffsetEt.setText(saved.second)
                charRuleValue = saved.third
                suppressEvents = false
                jkSavedDefaults = null
            }
        }
    }

    // ================================================================ 参数变更门控与预览调度
    private fun onParamEdited() {
        if (suppressEvents) return
        if (gateDuringProcessing()) return
        schedulePreviewRefresh()
    }

    /** 处理中修改参数拦截：返回 true 表示本次变更被忽略（对应桌面 _gate_during_processing）。 */
    private fun gateDuringProcessing(): Boolean {
        val st = Runner.state.value
        if (!st.isProcessing || st.cancelRequested) return false
        val now = SystemClock.elapsedRealtime()
        if (interceptDialogActive) return true
        if ((now - interceptLastShownAt) / 1000.0 < Constants.INTERCEPT_COOLDOWN_S) return true
        interceptDialogActive = true
        interceptLastShownAt = now
        AlertDialog.Builder(this)
            .setTitle("正在处理中")
            .setMessage(
                "您刚刚调整了一个正在运行任务的参数。\n\n" +
                        "此时重新渲染会与正在运行的处理线程产生资源冲突，" +
                        "本次参数改动已被忽略，当前任务将继续执行。\n\n" +
                        "若确需按新参数重新处理，请先点击“取消”结束本次任务，" +
                        "再调整参数并重新开始。"
            )
            .setPositiveButton("确定", null)
            .setOnDismissListener { interceptDialogActive = false }
            .show()
        return true
    }

    private fun clearActivePreviewSource() {
        Runner.activePreviewSource = null
        Runner.activePreviewInput = null
    }

    private fun getPreviewSource(): String? {
        val act = Runner.activePreviewSource
        if (act != null && File(act).isFile) return act
        val first = selectedMedia.firstOrNull()?.path ?: return null
        if (File(first).isFile && Core.extOf(first) in Constants.MEDIA_EXTENSIONS) return first
        return null
    }

    private fun findFirstMedia(dir: File): File? {
        val children = try { dir.listFiles() } catch (_: Exception) { null } ?: return null
        val sorted = children.sortedBy { it.name }
        for (c in sorted) {
            if (c.isFile && Core.extOf(c.name) in Constants.MEDIA_EXTENSIONS) return c
        }
        for (c in sorted) {
            if (c.isDirectory) {
                val hit = findFirstMedia(c)
                if (hit != null) return hit
            }
        }
        return null
    }

    private fun previewWidth(): Int {
        val w = if (previewBoxWidth > 0) previewBoxWidth - dp(8) else dp(446)
        return w.coerceIn(200, 1080)
    }

    private fun schedulePreviewRefresh(delay: Long? = null) {
        if (Runner.state.value.isProcessing) return
        previewAfterRunnable?.let { handler.removeCallbacks(it) }
        previewAfterRunnable = null
        if (delay == null) {
            if (previewRunning) {
                previewPending = true
                return
            }
            val waitMs = Constants.PREVIEW_THROTTLE_MS - (SystemClock.elapsedRealtime() - previewLastStart)
            postPreviewDelayed(maxOf(0L, waitMs))
        } else {
            postPreviewDelayed(delay)
        }
    }

    private fun postPreviewDelayed(delayMs: Long) {
        val r = Runnable {
            previewAfterRunnable = null
            refreshPreview()
        }
        previewAfterRunnable = r
        handler.postDelayed(r, delayMs)
    }

    private fun refreshPreview() {
        if (previewRunning) {
            previewPending = true
            return
        }
        if (Runner.state.value.isProcessing) return
        val ffmpegFile = File(Runner.engine.ffmpeg)
        if (!ffmpegFile.exists()) {
            Runner.setPreview(PreviewState.Tip("未找到可用的 FFmpeg，无法预览"))
            return
        }
        val src = getPreviewSource()
        if (src == null) {
            Runner.setPreview(PreviewState.Tip("请点击「选择相册」选择要处理的图片或视频"))
            return
        }
        runCatching { applyJkToUi(Core.baseName(src)) }
        val params = currentParams()
        val width = previewWidth()
        val gen = ++previewGen
        previewRunning = true
        previewLastStart = SystemClock.elapsedRealtime()
        // 只有"还没有任何画面"时才显示占位文字
        if (!hasPreviewImage) Runner.setPreview(PreviewState.Loading)
        previewExecutor.execute {
            val (bmp, err) = Runner.engine.renderPreview(params, src, width)
            handler.post {
                previewRunning = false
                if (gen == previewGen) {
                    if (bmp != null) {
                        Runner.setPreview(PreviewState.Image(bmp))
                    } else {
                        Runner.setPreview(PreviewState.Error(err ?: "渲染失败"))
                    }
                }
                if (previewPending) {
                    previewPending = false
                    schedulePreviewRefresh()
                }
            }
        }
    }

    private fun onPreview(state: PreviewState) {
        when (state) {
            is PreviewState.Tip -> {
                hasPreviewImage = false
                previewImage.setImageDrawable(null)
                previewImage.visibility = View.GONE
                previewHint.text = state.text
                previewHint.visibility = View.VISIBLE
            }
            is PreviewState.Loading -> {
                if (!hasPreviewImage) {
                    previewImage.visibility = View.GONE
                    previewHint.text = "预览刷新中..."
                    previewHint.visibility = View.VISIBLE
                }
            }
            is PreviewState.Image -> {
                hasPreviewImage = true
                previewImage.setImageBitmap(state.bitmap)
                previewImage.visibility = View.VISIBLE
                previewHint.visibility = View.GONE
            }
            is PreviewState.Error -> {
                hasPreviewImage = false
                previewImage.setImageDrawable(null)
                previewImage.visibility = View.GONE
                previewHint.text = "预览渲染失败:\n" + state.text
                previewHint.visibility = View.VISIBLE
            }
        }
    }

    // ================================================================ 状态 / 日志渲染
    private fun onState(st: RunState) {
        progressBar.progress = st.progress
        statusTv.text = st.status

        startBtn.isEnabled = !st.isProcessing
        cancelBtn.isEnabled = st.isProcessing
        pauseBtn.isEnabled = st.isProcessing
        pauseBtn.text = if (st.pauseRequested) "▶  继续" else "⏸  暂停"
        pauseBtn.setBackgroundResource(if (st.pauseRequested) R.drawable.btn_green_bg else R.drawable.btn_red_bg)

        if (st.logs.size < renderedLogCount) {
            logTv.text = ""
            renderedLogCount = 0
        }
        if (st.logs.size > renderedLogCount) {
            for (i in renderedLogCount until st.logs.size) appendLog(st.logs[i])
            renderedLogCount = st.logs.size
        }

        if (lastProcessing && !st.isProcessing) {
            // 批处理结束：自动把预览切到最后一个处理文件
            schedulePreviewRefresh(0)
        }
        lastProcessing = st.isProcessing
    }

    private fun appendLog(item: LogItem) {
        val sb = SpannableStringBuilder()
        sb.append("[${item.time}] ")
        sb.setSpan(
            ForegroundColorSpan(Color.parseColor("#6a9955")), 0, sb.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        val lvlColor = when (item.level) {
            "SUCCESS" -> Color.parseColor("#4ec9b0")
            "WARNING" -> Color.parseColor("#cca700")
            "ERROR" -> Color.parseColor("#f14c4c")
            else -> Color.parseColor("#569cd6")
        }
        val lvlStart = sb.length
        sb.append("[${item.level}] ")
        sb.setSpan(ForegroundColorSpan(lvlColor), lvlStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(StyleSpan(Typeface.BOLD), lvlStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        val body = item.msg
        var pos = 0
        for (m in logTokenRegex.findAll(body)) {
            if (m.range.first > pos) sb.append(body, pos, m.range.first)
            val segStart = sb.length
            sb.append(m.value)
            val color = if (m.groups["num"] != null) Color.parseColor("#b5cea8") else Color.parseColor("#ce9178")
            sb.setSpan(ForegroundColorSpan(color), segStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            pos = m.range.last + 1
        }
        if (pos < body.length) sb.append(body, pos, body.length)
        sb.append("\n")
        logTv.append(sb)
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun copyAllLogs() {
        val content = logTv.text?.toString() ?: ""
        if (content.isBlank()) {
            Toast.makeText(this, "当前没有日志可复制", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("日志", content))
            Toast.makeText(this, "已复制全部日志", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "复制失败：${e.message ?: e.toString()}", Toast.LENGTH_SHORT).show()
        }
    }

    // ================================================================ 按钮动作
    private fun onPauseClicked() {
        val st = Runner.state.value
        if (!st.isProcessing) return
        if (!st.pauseRequested) Runner.pause() else Runner.resume()
    }

    private fun onCancelClicked() {
        if (!Runner.state.value.isProcessing) return
        Runner.cancel()
        AlertDialog.Builder(this)
            .setTitle("已取消本次任务")
            .setMessage(
                "任务已成功取消，您可以重新调整参数后再开始处理。\n\n" +
                        "如需确认取消结果，请前往保存目录查看对应子目录是否已被清理。"
            )
            .setPositiveButton("确定", null)
            .show()
    }

    private fun clearWorkspace() {
        if (Runner.state.value.isProcessing) {
            warn("提示", "处理视频当中，请任务结束或取消后方可执行清空操作！")
            return
        }
        suppressEvents = true
        selectedMedia.clear()
        Runner.resetNormalCompleted()
        updateInputSummary()
        saveEt.setText("")
        suppressEvents = false
        clearActivePreviewSource()
        previewGen++
        previewAfterRunnable?.let { handler.removeCallbacks(it) }
        previewAfterRunnable = null
        previewPending = false
        Runner.clearLogs()
        renderedLogCount = 0
        logTv.text = ""
        hasPreviewImage = false
        Runner.setPreview(
            PreviewState.Tip("请点击「选择相册」\n选择要处理的图片或视频\n\n修改参数后此处将自动刷新")
        )
    }

    private fun startProcessing() {
        if (!ensureStorageReady()) return
        val saveDir = saveEt.text.toString().trim()
        if (selectedMedia.isEmpty()) {
            warn("提示", "请先点击「选择相册」选择要处理的图片或视频！")
            return
        }
        val files = selectedMedia.map { it.path }.filter { it.isNotBlank() && File(it).isFile }
        if (files.isEmpty()) {
            warn("提示", "所选素材已不存在或无法读取，请重新点击「选择相册」选择！")
            return
        }
        if (saveDir.isEmpty()) {
            warn("提示", "请指定保存目录！")
            return
        }
        if (!File(Runner.engine.ffmpeg).exists()) {
            warn("提示", "未找到可用的 FFmpeg，无法开始处理！\n\n内置 FFmpeg 资源缺失，请重新安装应用。")
            return
        }
        val params = currentParams()
        if (params.enableTimestamp) {
            val err = Runner.prepareFont(params)
            if (err != null) {
                warn("字体错误", err)
                return
            }
        }
        // 若当前素材是图片/视频文件但尚未应用 JK 规则，与桌面版一致由 worker 按文件名逐文件覆盖
        Runner.start(params, files, saveDir)
        BatchService.start(this)
    }

    private fun warn(title: String, msg: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("确定", null)
            .show()
    }

    // ================================================================ 存储权限
    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    } catch (_: Exception) {
                    }
                }
            }
        } else {
            permLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                permLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        }
    }

    private fun ensureStorageReady(): Boolean {
        if (hasStoragePermission()) return true
        AlertDialog.Builder(this)
            .setTitle("需要文件访问权限")
            .setMessage("本工具需要「所有文件访问权限」才能读取相册中的全部图片/视频，并写入保存目录。请前往设置授权后返回。")
            .setPositiveButton("去授权") { _, _ -> requestStoragePermission() }
            .setNegativeButton("取消", null)
            .show()
        return false
    }

    // ================================================================ 文件选择
    private enum class PickMode { INPUT_FILE, INPUT_DIR, SAVE_DIR, FONT_FILE }

    private fun updateInputSummary() {
        if (!::inputSummaryTv.isInitialized) return
        if (selectedMedia.isEmpty()) {
            inputSummaryTv.text = "未选择（点击右侧「选择相册」）"
            inputSummaryTv.setTextColor(Color.parseColor("#6c757d"))
        } else {
            val imgCount = selectedMedia.count { !it.isVideo }
            val vidCount = selectedMedia.size - imgCount
            inputSummaryTv.setTextColor(Color.parseColor("#212529"))
            inputSummaryTv.text = if (selectedMedia.size == 1) {
                val m = selectedMedia[0]
                "${m.name}（${if (m.isVideo) "视频" else "图片"}）"
            } else {
                "已选 ${selectedMedia.size} 项（图片 $imgCount · 视频 $vidCount）：${selectedMedia[0].name} 等"
            }
        }
    }

    private fun openGalleryPicker() {
        if (!ensureStorageReady()) return
        if (Runner.state.value.isProcessing) {
            warn("提示", "正在处理中，请等待任务结束或取消后再重新选择素材！")
            return
        }
        // 上一批素材正常处理完成后，再次打开相册不勾选旧素材；
        // 未处理、暂停或取消的任务仍保留上次勾选。
        val initialSelected = if (Runner.state.value.normalCompleted) emptyList() else selectedMedia
        GalleryPicker.show(this, initialSelected) { picked ->
            selectedMedia.clear()
            selectedMedia.addAll(picked)
            Runner.resetNormalCompleted()
            updateInputSummary()
            if (picked.isNotEmpty() && saveEt.text.toString().trim().isEmpty()) {
                suppressEvents = true
                val defaultOut = File(Environment.getExternalStorageDirectory(), "Download/时间戳输出")
                saveEt.setText(defaultOut.absolutePath)
                suppressEvents = false
            }
            if (picked.isNotEmpty()) applyJkToUi(picked.first().name)
            clearActivePreviewSource()
            schedulePreviewRefresh()
        }
    }

    private fun pickSaveDir() {
        if (!ensureStorageReady()) return
        val start = pickerStartDir(saveEt.text.toString().trim(), wantFile = false)
        showFilePicker("选择保存目录", PickMode.SAVE_DIR, start) { picked ->
            suppressEvents = true
            saveEt.setText(picked)
            suppressEvents = false
        }
    }

    private fun openSaveDir() {
        if (!ensureStorageReady()) return
        val raw = saveEt.text.toString().trim()
        if (raw.isEmpty()) {
            warn("提示", "请先指定保存目录！")
            return
        }
        val dir = File(raw)
        if (!dir.exists()) {
            val created = try { dir.mkdirs() || dir.isDirectory } catch (_: Exception) { false }
            if (!created) {
                warn("提示", "保存目录不存在且创建失败：\n${dir.absolutePath}")
                return
            }
        }
        if (!dir.isDirectory) {
            warn("提示", "保存目录路径不是文件夹：\n${dir.absolutePath}")
            return
        }
        val path = try { dir.canonicalPath } catch (_: Exception) { dir.absolutePath }

        // 1) 小米 / 红米内置「文件管理」：直接定位到目标目录
        try {
            val miuiUri = Uri.parse("content://com.android.fileexplorer.myprovider" + Uri.encode(path, "/"))
            val miuiIntent = Intent("miui.intent.action.OPEN").apply {
                setClassName(
                    "com.android.fileexplorer",
                    "com.android.fileexplorer.activity.FileActivity"
                )
                setDataAndType(miuiUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(miuiIntent)
            return
        } catch (_: Exception) {
        }

        // 2) 其他安卓设备：用系统 DocumentsUI 打开目录
        try {
            val extRoot = Environment.getExternalStorageDirectory().canonicalPath.trimEnd('/')
            if (path == extRoot || path.startsWith("$extRoot/")) {
                val rel = if (path == extRoot) "" else path.removePrefix("$extRoot/")
                val docId = "primary:" + rel.replace(File.separatorChar, '/')
                val docUri = DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", docId
                )
                val generic = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                for (pkg in listOf("com.google.android.documentsui", "com.android.documentsui")) {
                    try {
                        startActivity(Intent(generic).setPackage(pkg))
                        return
                    } catch (_: Exception) {
                    }
                }
                startActivity(generic)
                return
            }
        } catch (_: Exception) {
        }
        warn("提示", "无法打开系统文件管理器，请手动前往：\n$path")
    }

    private fun pickFontFile() {
        val builtins = Fonts.builtinFonts(this)
        val labels = builtins.map { "内置：${File(it.path).name}" } + "从手机存储选择字体..."
        AlertDialog.Builder(this)
            .setTitle("选择字体文件")
            .setItems(labels.toTypedArray()) { _, which ->
                if (which < builtins.size) {
                    suppressEvents = true
                    selectedFontPath = builtins[which].path
                    fontFileEt.setText(File(selectedFontPath).name)
                    suppressEvents = false
                    onParamEdited()
                } else {
                    browseExternalFontFile()
                }
            }
            .show()
    }

    private fun browseExternalFontFile() {
        if (!ensureStorageReady()) return
        val start = pickerStartDir(selectedFontPath, wantFile = true)
        showFilePicker("选择字体文件", PickMode.FONT_FILE, start) { picked ->
            suppressEvents = true
            selectedFontPath = picked
            fontFileEt.setText(File(picked).name)
            suppressEvents = false
            onParamEdited()
        }
    }

    private fun pickerStartDir(currentPath: String, wantFile: Boolean): File {
        val extRoot = Environment.getExternalStorageDirectory()
        if (currentPath.isNotEmpty()) {
            val f = File(currentPath)
            if (f.isDirectory) return f
            if (f.isFile) return f.parentFile ?: extRoot
        }
        val dl = File(extRoot, "Download")
        return if (dl.isDirectory) dl else extRoot
    }

    /**
     * 内置文件浏览器（依赖「所有文件访问权限」，拿到真实文件系统路径供 FFmpeg 使用）。
     */
    private fun showFilePicker(title: String, mode: PickMode, startDir: File, onPicked: (String) -> Unit) {
        var curDir: File = if (startDir.isDirectory) startDir else Environment.getExternalStorageDirectory()

        val listView = android.widget.ListView(this)
        val pathTv = TextView(this).apply {
            textSize = 11.5f
            setTextColor(Color.parseColor("#0d47a1"))
            setPadding(dp(12), dp(8), dp(12), dp(4))
            isSingleLine = true
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(pathTv, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        container.addView(listView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(300)
        ))

        val entries = ArrayList<Pair<String, File>>()
        var adapter: ArrayAdapter<String>? = null
        var dialog: AlertDialog? = null

        fun refresh() {
            pathTv.text = curDir.absolutePath
            entries.clear()
            val parent = curDir.parentFile
            if (parent != null) entries.add("⬆ 上级目录" to parent)
            val children = try { curDir.listFiles() } catch (_: Exception) { null } ?: emptyArray()
            val dirs = children.filter { it.isDirectory && !it.isHidden }.sortedBy { it.name.lowercase(Locale.ROOT) }
            val files = children.filter { it.isFile && !it.isHidden }.sortedBy { it.name.lowercase(Locale.ROOT) }
            for (d in dirs) entries.add("📁 ${d.name}" to d)
            for (f in files) {
                val ext = Core.extOf(f.name)
                val ok = when (mode) {
                    PickMode.INPUT_FILE -> ext in Constants.MEDIA_EXTENSIONS
                    PickMode.FONT_FILE -> ext in setOf(".ttf", ".otf", ".ttc")
                    else -> false
                }
                if (ok) entries.add("📄 ${f.name}" to f)
            }
            val labels = entries.map { it.first }
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_list_item_1, labels).apply {
                notifyDataSetChanged()
            }
            listView.adapter = adapter
        }

        listView.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            if (position !in entries.indices) return@OnItemClickListener
            val target = entries[position].second
            if (target.isDirectory) {
                curDir = target
                refresh()
            } else {
                if (mode == PickMode.INPUT_FILE || mode == PickMode.FONT_FILE) {
                    dialog?.dismiss()
                    onPicked(target.absolutePath)
                }
            }
        }
        refresh()

        val builder = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(container)
            .setNegativeButton("取消", null)
        if (mode == PickMode.INPUT_DIR || mode == PickMode.SAVE_DIR) {
            builder.setPositiveButton("选择当前文件夹") { _, _ ->
                onPicked(curDir.absolutePath)
            }
        }
        dialog = builder.create()
        dialog?.show()
    }

    // ================================================================ 颜色选择
    private fun onColorSwatchClick(isFontColor: Boolean) {
        val st = Runner.state.value
        if (st.isProcessing && !st.cancelRequested) {
            if (gateDuringProcessing()) return
        }
        if (!isFontColor && !outlineSwitch.isChecked) return
        val initial = if (isFontColor) {
            fontColorEt.text.toString().trim()
        } else {
            val raw = outlineColorEt.text.toString().trim()
            if (raw.isEmpty() || raw == "自动") "自动" else raw
        }
        showColorDialog(initial, allowAuto = !isFontColor) { picked ->
            suppressEvents = true
            if (isFontColor) fontColorEt.setText(picked) else outlineColorEt.setText(picked)
            suppressEvents = false
            refreshSwatches()
            onParamEdited()
        }
    }

    private fun showColorDialog(initial: String, allowAuto: Boolean, onPick: (String) -> Unit) {
        val hexEt = makeEdit(if (initial == "自动") "#000000" else initial)
        val presets = listOf(
            "#ffffff", "#000000", "#ff0000", "#00ff00", "#0000ff", "#ffff00",
            "#808080", "#ff8000", "#8000ff", "#00ffff", "#ff00ff", "自动"
        )
        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, 0)
        }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
        wrap.addView(hexEt, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var row: LinearLayout? = null
        var colCount = 0
        for (p in presets) {
            if (p == "自动" && !allowAuto) continue
            if (colCount % 6 == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                rows.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) })
            }
            val chip = TextView(this).apply {
                text = if (p == "自动") "自动" else ""
                if (p == "自动") {
                    textSize = 12f
                    setTextColor(Color.parseColor("#212529"))
                    gravity = Gravity.CENTER
                    setBackgroundColor(Color.parseColor("#e9ecef"))
                } else {
                    background = colorSwatchDrawable(parseSwatchColor(p, Color.WHITE))
                }
                setOnClickListener {
                    if (p == "自动") hexEt.setText("自动") else hexEt.setText(p)
                }
            }
            row?.addView(chip, LinearLayout.LayoutParams(0, dp(30), 1f).apply {
                marginEnd = dp(4)
            })
            colCount++
        }
        wrap.addView(rows, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        AlertDialog.Builder(this)
            .setTitle("选择颜色")
            .setView(wrap)
            .setPositiveButton("确定") { _, _ ->
                val v = hexEt.text.toString().trim().ifEmpty { "#ffffff" }
                onPick(v)
            }
            .setNegativeButton("取消", null)
            .show()
    }
}