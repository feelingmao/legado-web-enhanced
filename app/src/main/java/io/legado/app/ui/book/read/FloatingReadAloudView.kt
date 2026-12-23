package io.legado.app.ui.book.read

import android.content.Context
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.SeekBar
import io.legado.app.R
import io.legado.app.constant.PreferKey
import io.legado.app.databinding.ViewFloatingReadAloudBinding
import io.legado.app.help.config.AppConfig
import io.legado.app.lib.dialogs.selector
import io.legado.app.lib.theme.bottomBackground
import io.legado.app.lib.theme.getPrimaryTextColor
import io.legado.app.model.ReadAloud
import io.legado.app.model.ReadBook
import io.legado.app.service.BaseReadAloudService
import io.legado.app.ui.widget.seekbar.SeekBarChangeListener
import io.legado.app.utils.ColorUtils
import io.legado.app.utils.activity
import io.legado.app.utils.getPrefBoolean
import io.legado.app.utils.getPrefInt
import io.legado.app.utils.putPrefBoolean
import io.legado.app.utils.putPrefInt
import io.legado.app.utils.toastOnUi

/**
 * 悬浮朗读控制台（阅读页内）
 * - 播放/暂停中：右侧显示「齿轮 + 播放球」悬浮组，整体可拖动并吸附左/右边缘（位置记忆）
 * - 轻点播放球 = 播放/暂停
 * - 轻点齿轮 = 弹出/收起完整朗读面板（默认收起）
 * - 面板顶部「缩小」按钮 = 回缩成悬浮组
 * - 面板已与阅读菜单解耦：菜单开合不再展开/收起面板
 * - 未播放且面板收起：屏幕无控件
 */
class FloatingReadAloudView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    private val binding = ViewFloatingReadAloudBinding.inflate(
        LayoutInflater.from(context), this, true
    )
    private val fabContainer = binding.fabContainer
    private var panelExpanded = false
    private val touchSlop by lazy { ViewConfiguration.get(context).scaledTouchSlop }
    private var downRawX = 0f
    private var downRawY = 0f
    private var downY = 0f
    private var grabLeft = 0
    private var grabTop = 0
    private var dragging = false
    private var containerLeftPx = 0
    private var containerTopPx = 0

    companion object {
        private const val KEY_FAB_LEFT = "fabFloatLeft"
        private const val KEY_FAB_TOP = "fabFloatTop"
        private const val FAB_W_DP = 52
        private const val FAB_H_DP = 100
    }

    init {
        isClickable = false
        clipChildren = false
        upColors()
        bindPlayControls()
        bindFabDrag()
        bindTimer()
        bindSpeechRate()
        bindEntryButtons()
        binding.tvMinPanel.setOnClickListener { togglePanel(false) }
        binding.swEdgeTts.setOnCheckedChangeListener { _, isChecked ->
            context.putPrefBoolean(PreferKey.edgeTtsEnabled, isChecked)
            // 关闭时若正在用 edge 音色朗读：暂停并提示，开回后再播即生效
            if (!isChecked && BaseReadAloudService.isPlay()
                && ReadAloud.httpTTS?.url?.startsWith("edge://", ignoreCase = true) == true
            ) {
                ReadAloud.pause(context)
                context.toastOnUi(R.string.edge_tts_turned_off_toast)
            }
        }
        upPanelControls()
    }

    /**
     * 面板已与菜单解耦，菜单开合不再影响面板；保留方法仅为兼容 Activity 调用。
     */
    fun onMenuStateChanged(showing: Boolean) {
        // no-op
    }

    /** 播放状态变化（LiveBus ALOUD_STATE）时调用 */
    fun upStates() {
        val playing = BaseReadAloudService.isPlay()
        // 悬浮组常驻（齿轮+播放球），仅面板展开时隐藏；未播放也可点播放球开始朗读
        fabContainer.visibility = if (panelExpanded) GONE else VISIBLE
        binding.panelReadAloud.visibility = if (panelExpanded) VISIBLE else GONE
        if (panelExpanded) upPanelSide()
        if (width > 0) applyContainerPosition()
        // 播放球/面板播放键图标：正在播=暂停图标，否则=播放图标
        val playIcon = if (playing) R.drawable.ic_pause_24dp else R.drawable.ic_play_24dp
        binding.fabPlay.setImageResource(playIcon)
        binding.btnPlay.setImageResource(playIcon)
    }

    /** 齿轮/面板缩小：展开或收起面板 */
    fun togglePanel(expand: Boolean? = null) {
        panelExpanded = expand ?: !panelExpanded
        if (panelExpanded) upPanelControls()
        upStates()
    }

    /** 定位悬浮组：读取记忆位置（默认右边缘垂直居中），夹取到屏幕内 */
    private fun applyContainerPosition() {
        val h = height
        val w = width
        if (w <= 0 || h <= 0) return
        val cw = (FAB_W_DP * context.resources.displayMetrics.density).toInt()
        val ch = (FAB_H_DP * context.resources.displayMetrics.density).toInt()
        val edge = context.getPrefInt(KEY_FAB_LEFT, 1)
        val savedTop = context.getPrefInt(KEY_FAB_TOP, -1)
        containerLeftPx = if (edge == 0) 0 else (w - cw).coerceAtLeast(0)
        containerTopPx = if (savedTop >= 0) savedTop else ((h - ch) / 2).coerceAtLeast(0)
        applyContainerLayoutParams()
    }

    private fun applyContainerLayoutParams() {
        val cw = (FAB_W_DP * context.resources.displayMetrics.density).toInt()
        val ch = (FAB_H_DP * context.resources.displayMetrics.density).toInt()
        val lp = fabContainer.layoutParams as LayoutParams
        lp.leftMargin = containerLeftPx.coerceIn(0, (width - cw).coerceAtLeast(0))
        lp.topMargin = containerTopPx.coerceIn(0, (height - ch).coerceAtLeast(0))
        fabContainer.layoutParams = lp
    }

    /**
     * 悬浮组触摸（统一在 container 上处理，子按钮不可点击）：
     * - 位移小于阈值：轻点 → 落在齿轮区=展开面板，落在播放球区=播放/暂停
     * - 位移大于阈值：自由拖动，松手吸附最近左/右边缘并记忆
     */
    private fun bindFabDrag() {
        fabContainer.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = e.rawX
                    downRawY = e.rawY
                    downY = e.y
                    dragging = false
                    val lp = v.layoutParams as LayoutParams
                    grabLeft = lp.leftMargin
                    grabTop = lp.topMargin
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downRawX
                    val dy = e.rawY - downRawY
                    if (dx * dx + dy * dy > touchSlop * touchSlop) {
                        dragging = true
                        containerLeftPx = grabLeft + dx.toInt()
                        containerTopPx = grabTop + dy.toInt()
                        applyContainerLayoutParams()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        snapContainerToEdge()
                    } else {
                        // 轻点：落在齿轮区（上半）=展开面板，落在播放球区（下半）=播放/暂停
                        if (downY < fabContainer.height / 2f) togglePanel(true) else togglePlayPause()
                    }
                    true
                }
                else -> false
            }
        }
    }

    /** 拖动悬浮组：自由移动，松手吸附最近左/右边缘并记忆位置 */
    private fun snapContainerToEdge() {
        if (width <= 0) return
        val cw = (FAB_W_DP * context.resources.displayMetrics.density).toInt()
        containerLeftPx = if (containerLeftPx < width / 2) 0 else (width - cw).coerceAtLeast(0)
        applyContainerLayoutParams()
        context.putPrefInt(KEY_FAB_LEFT, if (containerLeftPx == 0) 0 else 1)
        context.putPrefInt(KEY_FAB_TOP, containerTopPx)
    }

    /** 面板贴悬浮组同侧（左/右），垂直居中 */
    private fun upPanelSide() {
        val lp = binding.panelReadAloud.layoutParams as LayoutParams
        val edge = context.getPrefInt(KEY_FAB_LEFT, 1)
        val m = (context.resources.displayMetrics.density * 12).toInt()
        lp.gravity = Gravity.CENTER_VERTICAL or (if (edge == 0) Gravity.START else Gravity.END)
        lp.marginStart = if (edge == 0) m else 0
        lp.marginEnd = if (edge == 0) 0 else m
        binding.panelReadAloud.layoutParams = lp
    }

    private fun bindPlayControls() {
        binding.btnPlay.setOnClickListener { togglePlayPause() }
        binding.btnNext.setOnClickListener { ReadAloud.nextParagraph(context) }
        binding.btnPrev.setOnClickListener { ReadAloud.prevParagraph(context) }
        binding.btnStop.setOnClickListener {
            ReadAloud.stop(context)
            upStates()
        }
        binding.tvPrevChapter.setOnClickListener {
            ReadBook.moveToPrevChapter(upContent = true, toLast = false)
        }
        binding.tvNextChapter.setOnClickListener {
            ReadBook.moveToNextChapter(true)
        }
    }

    private fun bindTimer() {
        binding.btnTimer.setOnClickListener {
            val times = intArrayOf(0, 5, 10, 15, 30, 60, 90, 180)
            val timeKeys = times.map { context.getString(R.string.timer_m, it) }
            context.selector("设定时间", timeKeys) { _, index ->
                ReadAloud.setTimer(context, times[index])
            }
            upPanelControls()
        }
        binding.seekTimer.setOnSeekBarChangeListener(object : SeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                binding.tvTimer.text = context.getString(R.string.timer_m, progress)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                ReadAloud.setTimer(context, seekBar.progress)
            }
        })
    }

    private fun bindSpeechRate() {
        binding.cbFollowSys.setOnCheckedChangeListener { _, isChecked ->
            AppConfig.ttsFlowSys = isChecked
            val enabled = !isChecked
            binding.seekRate.isEnabled = enabled
            binding.btnRateMinus.isEnabled = enabled
            binding.btnRatePlus.isEnabled = enabled
            upPanelControls()
        }
        binding.btnRateMinus.setOnClickListener {
            binding.seekRate.progress = AppConfig.ttsSpeechRate - 1
        }
        binding.btnRatePlus.setOnClickListener {
            binding.seekRate.progress = AppConfig.ttsSpeechRate + 1
        }
        binding.seekRate.setOnSeekBarChangeListener(object : SeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                upRateText(progress)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                val progress = seekBar.progress
                AppConfig.ttsSpeechRate = progress
                upRateText(progress)
                if (!BaseReadAloudService.pause) {
                    ReadAloud.pause(context)
                    ReadAloud.resume(context)
                }
            }
        })
    }

    private fun bindEntryButtons() {
        val act = activity as? ReadBookActivity
        binding.tvCatalog.setOnClickListener { act?.openChapterList() }
        binding.tvSetting.setOnClickListener {
            act?.showReadAloudConfigDialog()
        }
        binding.tvBackground.setOnClickListener { act?.finish() }
    }

    /** 面板刷新：定时/语速/跟随系统/Edge 开关状态 */
    private fun upPanelControls() {
        binding.swEdgeTts.isChecked = context.getPrefBoolean(PreferKey.edgeTtsEnabled, true)
        binding.cbFollowSys.isChecked = AppConfig.ttsFlowSys
        val enabled = !AppConfig.ttsFlowSys
        binding.seekRate.isEnabled = enabled
        binding.btnRateMinus.isEnabled = enabled
        binding.btnRatePlus.isEnabled = enabled
        binding.seekRate.progress = AppConfig.ttsSpeechRate
        upRateText(AppConfig.ttsSpeechRate)
        binding.seekTimer.progress = BaseReadAloudService.timeMinute.takeIf { it > 0 }
            ?: AppConfig.ttsTimer
        binding.tvTimer.text = context.getString(
            R.string.timer_m,
            BaseReadAloudService.timeMinute.takeIf { it >= 0 } ?: 0
        )
    }

    private fun upRateText(value: Int) {
        binding.tvRateValue.text = ((value + 5) / 10f).toString()
    }

    /** 播放/暂停一步到位（播放球/面板按钮用） */
    private fun togglePlayPause() {
        when {
            !BaseReadAloudService.isRun -> {
                // 未播放：走菜单同款逻辑开始朗读（滚动翻页模式会精确定位到当前行）
                (activity as? ReadBookActivity)?.onClickReadAloud()
            }
            BaseReadAloudService.pause -> ReadAloud.resume(context)
            else -> ReadAloud.pause(context)
        }
        upStates()
    }

    private fun upColors() {
        val bg = context.bottomBackground
        val isLight = ColorUtils.isColorLight(bg)
        val textColor = context.getPrimaryTextColor(isLight)
        // 半透明底色：悬浮组 50% 透明，面板 80% 透明
        val bgFab = (bg and 0x00FFFFFF) or (0x80 shl 24)
        val bgPanel = (bg and 0x00FFFFFF) or (0xCC shl 24)
        binding.fabReadAloud.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bgFab)
        }
        binding.btnGear.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bgFab)
        }
        binding.panelReadAloud.background = GradientDrawable().apply {
            cornerRadius = context.resources.displayMetrics.density * 12
            setColor(bgPanel)
        }
        val textViews = listOf(
            binding.tvMinPanel,
            binding.tvPrevChapter, binding.tvNextChapter,
            binding.tvTimer, binding.tvRateValue,
            binding.tvCatalog, binding.tvSetting, binding.tvBackground,
            binding.cbFollowSys, binding.swEdgeTts
        )
        textViews.forEach { it.setTextColor(textColor) }
        listOf(
            binding.fabPlay, binding.ivGear,
            binding.btnPlay, binding.btnPrev, binding.btnNext, binding.btnStop,
            binding.btnTimer, binding.btnRateMinus, binding.btnRatePlus
        ).forEach { it.setColorFilter(textColor, PorterDuff.Mode.SRC_IN) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post { applyContainerPosition() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyContainerPosition()
    }
}
