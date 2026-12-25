package com.example.soundboard

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class ImportActivity : Activity() {
    private val editor = EditorCore()
    private var mediaPlayer: MediaPlayer? = null
    private var sourceUri: Uri? = null
    private var isEditingExisting = false
    private var playheadMs = 0
    private var lastSeekDispatchMs = 0L
    private var pendingExactSeekMs: Int? = null

    private lateinit var videoView: VideoView
    private lateinit var loadingSpinner: ProgressBar
    private lateinit var playOverlay: TextView
    private lateinit var timecodeBadge: TextView

    // Top bar
    private lateinit var topLeftButton: TextView
    private lateinit var topTitle: TextView
    private lateinit var topSubtitle: TextView
    private lateinit var topRightButton: TextView

    // Stage 1 (30s window selection for >1m videos)
    private lateinit var windowPanel: LinearLayout
    private lateinit var windowRangeText: TextView
    private lateinit var windowTotalBadge: TextView
    private lateinit var windowTimeline: WindowTimeline
    private lateinit var windowStartTick: TextView
    private lateinit var windowEndTick: TextView
    private lateinit var windowPreviewButton: TextView
    private lateinit var confirmWindowButton: TextView

    // Stage 2 (Fine trim & save)
    private lateinit var trimPanel: LinearLayout
    private lateinit var trimStartValue: TextView
    private lateinit var trimDurationBadge: TextView
    private lateinit var trimEndValue: TextView
    private lateinit var clipTimeline: ClipTimeline
    private lateinit var trimStartTick: TextView
    private lateinit var trimEndTick: TextView
    private lateinit var trimPreviewButton: TextView
    private lateinit var setStartHereButton: TextView
    private lateinit var setEndHereButton: TextView
    private lateinit var nameInput: EditText
    private lateinit var errorText: TextView
    private lateinit var saveButton: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null
    private val frameWorker = Executors.newSingleThreadExecutor()
    private val filmstripGeneration = AtomicInteger(0)
    private var loadedWindowFilmstrip = false
    private var loadedTrimRange: Pair<Int, Int>? = null
    private var backCallback: OnBackInvokedCallback? = null
    private var backCallbackRegistered = false

    private val playbackTicker = object : Runnable {
        override fun run() {
            if (editor.prepared) {
                if (editor.previewing) {
                    val pos = videoView.currentPosition.coerceIn(0, editor.duration)
                    playheadMs = pos
                    if (pos >= editor.previewEnd) {
                        editor.send(EditorCore.Action.PreviewEnded)
                        videoView.pause()
                        seekVideo(editor.previewStart, exact = true)
                        playheadMs = editor.previewStart
                        syncUi()
                    } else {
                        syncPlayheadUi()
                    }
                }
            }
            handler.postDelayed(this, 33L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val source = intent.data
        if (source == null) {
            finish()
            return
        }
        sourceUri = source
        val initialName = savedInstanceState?.getString(STATE_NAME)
            ?: intent.getStringExtra(NAME_EXTRA).orEmpty()
        isEditingExisting = !intent.getStringExtra(NAME_EXTRA).isNullOrEmpty()
        editor.send(EditorCore.Action.SetName(initialName))

        val restoredStep = savedInstanceState?.getString(STATE_STEP)?.let { wire ->
            EditorCore.Step.entries.firstOrNull { it.wireName == wire }
        }
        val restoredWindowStart = savedInstanceState?.takeIf { it.containsKey(STATE_WINDOW_START) }
            ?.getInt(STATE_WINDOW_START)
        val restoredStart = savedInstanceState?.takeIf { it.containsKey(STATE_START) }
            ?.getInt(STATE_START)
        val restoredEnd = savedInstanceState?.takeIf { it.containsKey(STATE_END) }
            ?.getInt(STATE_END)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG_MAIN)
            applySystemInsets()
        }

        root.addView(buildTopBar(), LinearLayout.LayoutParams(-1, -2))
        root.addView(buildDivider(), LinearLayout.LayoutParams(-1, dp(1)))
        root.addView(buildVideoViewport(restoredWindowStart, restoredStart, restoredEnd, restoredStep),
            LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(buildDivider(), LinearLayout.LayoutParams(-1, dp(1)))

        val controlsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG_MAIN)
            setPadding(dp(16), dp(14), dp(16), dp(18))
        }
        windowPanel = buildWindowPanel()
        trimPanel = buildTrimPanel(initialName)
        windowPanel.visibility = View.GONE
        trimPanel.visibility = View.GONE
        controlsContainer.addView(windowPanel, LinearLayout.LayoutParams(-1, -2))
        controlsContainer.addView(trimPanel, LinearLayout.LayoutParams(-1, -2))

        val scroll = ScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(controlsContainer, FrameLayout.LayoutParams(-1, -2))
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, -2))

        setContentView(root)
        syncTopBar()
        handler.post(playbackTicker)
        videoView.setVideoURI(source)
    }

    private fun buildTopBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(BG_MAIN)
        }
        topLeftButton = TextView(this).apply {
            textSize = 15f
            setTextColor(ACCENT)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minWidth = dp(76)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = rippleRounded(Color.TRANSPARENT, dp(10))
            setOnClickListener {
                if (editor.saving) return@setOnClickListener
                if (editor.requiresWindowSelection && editor.step == EditorCore.Step.TRIM) {
                    goBackToWindowSelection()
                } else {
                    finish()
                }
            }
        }
        val titleStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        topTitle = TextView(this).apply {
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        topSubtitle = TextView(this).apply {
            textSize = 12f
            setTextColor(TEXT_MUTED)
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        titleStack.addView(topTitle)
        titleStack.addView(topSubtitle)

        topRightButton = TextView(this).apply {
            setText(R.string.editor_cancel)
            textSize = 15f
            setTextColor(TEXT_MUTED)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minWidth = dp(76)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = rippleRounded(Color.TRANSPARENT, dp(10))
            visibility = View.INVISIBLE
            setOnClickListener {
                if (!editor.saving) finish()
            }
        }

        bar.addView(topLeftButton, LinearLayout.LayoutParams(-2, -2))
        bar.addView(titleStack, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(topRightButton, LinearLayout.LayoutParams(-2, -2))
        return bar
    }

    private fun buildVideoViewport(
        restoredWindowStart: Int?,
        restoredStart: Int?,
        restoredEnd: Int?,
        restoredStep: EditorCore.Step?,
    ): View {
        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            minimumHeight = dp(180)
        }
        videoView = VideoView(this).apply {
            setOnPreparedListener { player ->
                mediaPlayer = player
                val enabled = getSharedPreferences(MainActivity.SOUND_PREFS, MODE_PRIVATE)
                    .getBoolean(MainActivity.KEY_SOUND_ENABLED, true)
                val volume = if (enabled) 1f else 0f
                player.setVolume(volume, volume)
                player.isLooping = false

                val length = duration.coerceAtLeast(1)
                editor.send(
                    EditorCore.Action.Prepare(
                        duration = length,
                        start = restoredStart,
                        end = restoredEnd,
                        windowStart = restoredWindowStart,
                        step = restoredStep,
                    )
                )
                loadingSpinner.visibility = View.GONE
                playheadMs = editor.previewStart
                seekVideo(playheadMs, exact = true)
                syncUi()
                loadFilmstripIfNeeded()
            }
            setOnCompletionListener {
                if (editor.prepared && editor.previewing) {
                    editor.send(EditorCore.Action.PreviewEnded)
                    playheadMs = editor.previewStart
                    seekVideo(playheadMs, exact = true)
                    syncUi()
                }
            }
            setOnErrorListener { _, _, _ ->
                editor.send(EditorCore.Action.SourceFailed)
                Toast.makeText(this@ImportActivity, R.string.playback_error, Toast.LENGTH_SHORT).show()
                finish()
                true
            }
        }
        container.addView(videoView, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))

        playOverlay = TextView(this).apply {
            text = "▶"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(4), 0, 0, 0)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(150, 16, 17, 20))
                setStroke(dp(1), Color.argb(90, 255, 255, 255))
            }
            visibility = View.GONE
        }
        container.addView(playOverlay, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER))

        timecodeBadge = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                setColor(Color.argb(180, 16, 17, 20))
                cornerRadius = dp(8).toFloat()
            }
            visibility = View.GONE
        }
        container.addView(timecodeBadge, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(dp(12), dp(12), dp(12), dp(12))
        })

        loadingSpinner = ProgressBar(this).apply {
            indeterminateTintList = ColorStateList.valueOf(ACCENT)
        }
        container.addView(loadingSpinner, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        val togglePlayback = View.OnClickListener {
            if (editor.prepared && !editor.saving) togglePreviewPlayback()
        }
        container.setOnClickListener(togglePlayback)
        videoView.setOnClickListener(togglePlayback)
        videoView.contentDescription = getString(R.string.editor_toggle_preview_desc)

        return container
    }

    private fun buildWindowPanel(): LinearLayout {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Header row: window range + total duration pill
        val infoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val rangeStack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rangeStack.addView(TextView(this).apply {
            setText(R.string.editor_window_label)
            textSize = 11f
            letterSpacing = 0.08f
            setTextColor(TEXT_MUTED)
        })
        windowRangeText = TextView(this).apply {
            textSize = 18f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
        }
        rangeStack.addView(windowRangeText)

        windowTotalBadge = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(ACCENT)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = roundedBg(SURFACE, dp(8))
        }
        infoRow.addView(rangeStack, LinearLayout.LayoutParams(0, -2, 1f))
        infoRow.addView(windowTotalBadge, LinearLayout.LayoutParams(-2, -2))
        panel.addView(infoRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        // Full-video window timeline
        windowTimeline = WindowTimeline(this).apply {
            contentDescription = getString(R.string.editor_window_timeline_desc)
            onWindowChange = { newWindowStart ->
                if (editor.previewing) videoView.pause()
                editor.send(EditorCore.Action.SetWindowStart(newWindowStart))
                playheadMs = editor.windowStart
                seekVideoThrottled(editor.windowStart)
                syncUi()
            }
            onScrubEnd = {
                flushExactSeek()
            }
        }
        panel.addView(windowTimeline, LinearLayout.LayoutParams(-1, dp(64)))

        // Edge time ticks
        val ticks = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(2), dp(12), dp(10))
        }
        windowStartTick = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(TEXT_MUTED)
            setText(R.string.editor_zero_time)
        }
        windowEndTick = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(TEXT_MUTED)
            gravity = Gravity.END
        }
        ticks.addView(windowStartTick, LinearLayout.LayoutParams(0, -2, 1f))
        ticks.addView(windowEndTick, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(ticks)

        // Window transport row: -30s | -5s | Preview 30s | +5s | +30s
        val transport = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        transport.addView(createRepeatPill("−30s", getString(R.string.editor_shift_back_30s)) {
            shiftWindow(-30_000)
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) })
        transport.addView(createRepeatPill("−5s", getString(R.string.editor_shift_back_5s)) {
            shiftWindow(-5_000)
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) })

        windowPreviewButton = TextView(this).apply {
            setText(R.string.editor_preview)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = rippleRounded(SURFACE_ELEVATED, dp(10))
            setOnClickListener { togglePreviewPlayback() }
        }
        transport.addView(windowPreviewButton, LinearLayout.LayoutParams(0, dp(44), 1.6f).apply { marginEnd = dp(6) })

        transport.addView(createRepeatPill("+5s", getString(R.string.editor_shift_fwd_5s)) {
            shiftWindow(5_000)
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) })
        transport.addView(createRepeatPill("+30s", getString(R.string.editor_shift_fwd_30s)) {
            shiftWindow(30_000)
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        panel.addView(transport, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Tip
        panel.addView(TextView(this).apply {
            setText(R.string.editor_window_tip)
            textSize = 12f
            setTextColor(TEXT_MUTED)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        // Primary CTA
        confirmWindowButton = TextView(this).apply {
            setText(R.string.editor_confirm_window)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(BG_MAIN)
            gravity = Gravity.CENTER
            background = rippleRounded(ACCENT, dp(12))
            setOnClickListener {
                if (editor.saving) return@setOnClickListener
                videoView.pause()
                editor.send(EditorCore.Action.ConfirmWindow)
                playheadMs = editor.start
                seekVideo(playheadMs, exact = true)
                syncUi()
                loadFilmstripIfNeeded()
            }
        }
        panel.addView(confirmWindowButton, LinearLayout.LayoutParams(-1, dp(50)))
        return panel
    }

    private fun buildTrimPanel(initialName: String): LinearLayout {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Summary metrics bar: Start | Clip length pill | End
        val metricsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val startCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        startCol.addView(TextView(this).apply {
            setText(R.string.editor_start_label)
            textSize = 10f
            letterSpacing = 0.08f
            setTextColor(TEXT_MUTED)
        })
        trimStartValue = TextView(this).apply {
            textSize = 16f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
        }
        startCol.addView(trimStartValue)

        trimDurationBadge = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(ACCENT)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = roundedBg(SURFACE, dp(999))
        }

        val endCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        endCol.addView(TextView(this).apply {
            setText(R.string.editor_end_label)
            textSize = 10f
            letterSpacing = 0.08f
            gravity = Gravity.END
            setTextColor(TEXT_MUTED)
        })
        trimEndValue = TextView(this).apply {
            textSize = 16f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.END
            setTextColor(Color.WHITE)
        }
        endCol.addView(trimEndValue)

        metricsRow.addView(startCol, LinearLayout.LayoutParams(0, -2, 1f))
        metricsRow.addView(trimDurationBadge, LinearLayout.LayoutParams(-2, -2))
        metricsRow.addView(endCol, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(metricsRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        // Zoomed trim timeline
        clipTimeline = ClipTimeline(this).apply {
            contentDescription = getString(R.string.editor_trim_timeline_desc)
            onTrimChange = { startChanged, value ->
                if (editor.previewing) videoView.pause()
                if (startChanged) editor.send(EditorCore.Action.SetStart(value))
                else editor.send(EditorCore.Action.SetEnd(value))
                val target = if (startChanged) editor.start else (editor.end - 1).coerceAtLeast(editor.windowStart)
                playheadMs = target
                seekVideoThrottled(target)
                syncUi()
            }
            onPlayheadScrub = { targetMs ->
                if (editor.previewing) {
                    videoView.pause()
                    editor.send(EditorCore.Action.PreviewEnded)
                }
                playheadMs = targetMs
                seekVideoThrottled(targetMs)
                syncUi()
            }
            onScrubEnd = {
                flushExactSeek()
            }
        }
        panel.addView(clipTimeline, LinearLayout.LayoutParams(-1, dp(64)))

        // Edge ticks for trim window
        val ticks = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(28), dp(2), dp(28), dp(10))
        }
        trimStartTick = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(TEXT_MUTED)
        }
        trimEndTick = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(TEXT_MUTED)
            gravity = Gravity.END
        }
        ticks.addView(trimStartTick, LinearLayout.LayoutParams(0, -2, 1f))
        ticks.addView(trimEndTick, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(ticks)

        // Transport row: -5s | Preview selection | +5s
        val previewRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        previewRow.addView(createActionPill("−5s", getString(R.string.editor_rewind_5s)) {
            scrubPlayheadBy(-5_000)
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) })

        trimPreviewButton = TextView(this).apply {
            setText(R.string.editor_preview_selection)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = rippleRounded(SURFACE_ELEVATED, dp(10))
            setOnClickListener { togglePreviewPlayback() }
        }
        previewRow.addView(trimPreviewButton, LinearLayout.LayoutParams(0, dp(42), 2.2f).apply { marginEnd = dp(8) })

        previewRow.addView(createActionPill("+5s", getString(R.string.editor_forward_5s)) {
            scrubPlayheadBy(5_000)
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        panel.addView(previewRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        // Grouped Start / End fine-tune cards
        val fineCards = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val startCard = buildFineTuneCard(
            titleRes = R.string.editor_start_label,
            minusDesc = getString(R.string.editor_start_minus_desc),
            plusDesc = getString(R.string.editor_start_plus_desc),
            onMinus = { nudge(startChanged = true, deltaMs = -500) },
            onPlus = { nudge(startChanged = true, deltaMs = 500) },
            onSetHere = { setBoundaryAtPlayhead(isStart = true) },
        ) { setStartHereButton = it }

        val endCard = buildFineTuneCard(
            titleRes = R.string.editor_end_label,
            minusDesc = getString(R.string.editor_end_minus_desc),
            plusDesc = getString(R.string.editor_end_plus_desc),
            onMinus = { nudge(startChanged = false, deltaMs = -500) },
            onPlus = { nudge(startChanged = false, deltaMs = 500) },
            onSetHere = { setBoundaryAtPlayhead(isStart = false) },
        ) { setEndHereButton = it }

        fineCards.addView(startCard, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        fineCards.addView(endCard, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(fineCards, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        // Name input
        nameInput = EditText(this).apply {
            setHint(R.string.editor_move_name_hint)
            setText(initialName)
            tag = "moveName"
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(TEXT_MUTED)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = roundedBg(SURFACE, dp(12))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    editor.send(EditorCore.Action.SetName(s.toString()))
                    if (editor.error != null) {
                        editor.send(EditorCore.Action.ClearError)
                        syncError()
                    }
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        panel.addView(nameInput, LinearLayout.LayoutParams(-1, dp(48)))

        errorText = TextView(this).apply {
            textSize = 12f
            setTextColor(ERROR_RED)
            setPadding(dp(4), dp(4), dp(4), 0)
            visibility = View.GONE
        }
        panel.addView(errorText, LinearLayout.LayoutParams(-1, -2))

        panel.addView(TextView(this).apply {
            setText(R.string.editor_fast_trim_note)
            textSize = 11f
            setTextColor(TEXT_MUTED)
            setPadding(dp(4), dp(6), dp(4), dp(10))
        }, LinearLayout.LayoutParams(-1, -2))

        saveButton = TextView(this).apply {
            setText(R.string.editor_save_move)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(BG_MAIN)
            gravity = Gravity.CENTER
            background = rippleRounded(ACCENT, dp(12))
            setOnClickListener { startSave() }
        }
        panel.addView(saveButton, LinearLayout.LayoutParams(-1, dp(50)))

        return panel
    }

    private fun buildFineTuneCard(
        titleRes: Int,
        minusDesc: String,
        plusDesc: String,
        onMinus: () -> Unit,
        onPlus: () -> Unit,
        onSetHere: () -> Unit,
        bindSetHere: (TextView) -> Unit,
    ): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(SURFACE, dp(12))
            setPadding(dp(10), dp(8), dp(10), dp(10))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            setText(titleRes)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(TEXT_MUTED)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val setHere = TextView(this).apply {
            setText(R.string.editor_set_here)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ACCENT)
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = rippleRounded(Color.TRANSPARENT, dp(6))
            setOnClickListener { onSetHere() }
        }
        bindSetHere(setHere)
        header.addView(setHere, LinearLayout.LayoutParams(-2, -2))
        card.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(createRepeatPill("−0.5s", minusDesc, onMinus),
            LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(6) })
        buttons.addView(createRepeatPill("+0.5s", plusDesc, onPlus),
            LinearLayout.LayoutParams(0, dp(38), 1f))
        card.addView(buttons, LinearLayout.LayoutParams(-1, -2))
        return card
    }

    private fun createActionPill(label: String, description: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = description
            background = rippleRounded(SURFACE_ELEVATED, dp(10))
            setOnClickListener { onClick() }
        }

    private fun createRepeatPill(label: String, description: String, onStep: () -> Unit): View =
        RepeatPillButton(label, description, onStep)

    private inner class RepeatPillButton(
        label: String,
        description: String,
        private val onStep: () -> Unit,
    ) : TextView(this@ImportActivity) {
        init {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = description
            background = roundedBg(SURFACE_ELEVATED, dp(8))
            isClickable = true
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!isEnabled) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    alpha = 0.72f
                    stopRepeat()
                    onStep()
                    val runnable = object : Runnable {
                        override fun run() {
                            if (!isPressed) {
                                stopRepeat()
                                return
                            }
                            onStep()
                            handler.postDelayed(this, REPEAT_INTERVAL_MS)
                        }
                    }
                    isPressed = true
                    repeatRunnable = runnable
                    handler.postDelayed(runnable, REPEAT_DELAY_MS)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    alpha = 1f
                    isPressed = false
                    stopRepeat()
                    performClick()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    alpha = 1f
                    isPressed = false
                    stopRepeat()
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }

    private fun stopRepeat() {
        repeatRunnable?.let { handler.removeCallbacks(it) }
        repeatRunnable = null
    }

    private fun togglePreviewPlayback() {
        if (!editor.prepared || editor.saving) return
        editor.send(EditorCore.Action.TogglePreview)
        if (editor.previewing) {
            val startPos = if (playheadMs in editor.previewStart..(editor.previewEnd - 250)) {
                playheadMs
            } else {
                editor.previewStart
            }
            playheadMs = startPos
            seekVideo(startPos, exact = true)
            videoView.start()
        } else {
            videoView.pause()
            playheadMs = videoView.currentPosition.coerceIn(0, editor.duration)
        }
        syncUi()
    }

    private fun shiftWindow(deltaMs: Int) {
        if (!editor.prepared || editor.saving || editor.step != EditorCore.Step.SELECT_WINDOW) return
        if (editor.previewing) videoView.pause()
        editor.send(EditorCore.Action.SetWindowStart(editor.windowStart + deltaMs))
        playheadMs = editor.windowStart
        seekVideo(playheadMs, exact = true)
        syncUi()
    }

    private fun goBackToWindowSelection() {
        if (!editor.prepared || editor.saving) return
        videoView.pause()
        editor.send(EditorCore.Action.ChangeWindow)
        playheadMs = editor.windowStart
        seekVideo(playheadMs, exact = true)
        syncUi()
        loadFilmstripIfNeeded()
    }

    private fun nudge(startChanged: Boolean, deltaMs: Int) {
        if (!editor.prepared || editor.saving || editor.step != EditorCore.Step.TRIM) return
        if (editor.previewing) videoView.pause()
        if (startChanged) editor.send(EditorCore.Action.SetStart(editor.start + deltaMs))
        else editor.send(EditorCore.Action.SetEnd(editor.end + deltaMs))
        val target = if (startChanged) editor.start else (editor.end - 1).coerceAtLeast(editor.windowStart)
        playheadMs = target
        seekVideo(target, exact = true)
        syncUi()
    }

    private fun setBoundaryAtPlayhead(isStart: Boolean) {
        if (!editor.prepared || editor.saving || editor.step != EditorCore.Step.TRIM) return
        if (editor.previewing) videoView.pause()
        val pos = playheadMs.coerceIn(editor.windowStart, editor.windowEnd)
        if (isStart) editor.send(EditorCore.Action.SetStart(pos))
        else editor.send(EditorCore.Action.SetEnd(pos))
        val target = if (isStart) editor.start else (editor.end - 1).coerceAtLeast(editor.windowStart)
        playheadMs = target
        seekVideo(target, exact = true)
        syncUi()
    }

    private fun scrubPlayheadBy(deltaMs: Int) {
        if (!editor.prepared || editor.saving) return
        val current = if (editor.previewing) videoView.currentPosition else playheadMs
        val target = (current + deltaMs).coerceIn(editor.windowStart, editor.windowEnd)
        playheadMs = target
        seekVideo(target, exact = true)
        syncPlayheadUi()
    }

    private fun seekVideo(ms: Int, exact: Boolean) {
        val clamped = ms.coerceIn(0, editor.duration)
        val player = mediaPlayer
        if (player != null) {
            try {
                val mode = if (exact) MediaPlayer.SEEK_CLOSEST else MediaPlayer.SEEK_CLOSEST_SYNC
                player.seekTo(clamped.toLong(), mode)
                return
            } catch (_: IllegalStateException) {
                // Fall back to VideoView.seekTo if player is transitioning.
            }
        }
        videoView.seekTo(clamped)
    }

    private fun seekVideoThrottled(ms: Int) {
        val now = System.currentTimeMillis()
        pendingExactSeekMs = ms
        if (now - lastSeekDispatchMs >= 65L) {
            lastSeekDispatchMs = now
            seekVideo(ms, exact = false)
        }
    }

    private fun flushExactSeek() {
        val target = pendingExactSeekMs ?: return
        pendingExactSeekMs = null
        seekVideo(target, exact = true)
    }

    private fun startSave() {
        val source = sourceUri ?: return
        if (!editor.prepared || editor.saving) return
        editor.send(EditorCore.Action.Save)
        val request = editor.pendingSave
        if (request == null) {
            syncError()
            nameInput.requestFocus()
            return
        }
        videoView.pause()
        syncUi()
        Thread {
            val result = runCatching {
                SavedMoves.save(applicationContext, source, request.name, request.start, request.end)
            }
            runOnUiThread {
                if (!isDestroyed) {
                    editor.send(EditorCore.Action.SaveFinished(result.isSuccess))
                    if (editor.saved) {
                        finish()
                    } else {
                        syncUi()
                        Toast.makeText(this@ImportActivity, editor.error ?: getString(R.string.editor_save_error), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    private fun syncBackHandling() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val shouldIntercept = editor.saving || (editor.requiresWindowSelection && editor.step == EditorCore.Step.TRIM)
        if (shouldIntercept && !backCallbackRegistered) {
            val cb = backCallback ?: OnBackInvokedCallback {
                if (!editor.saving && editor.requiresWindowSelection && editor.step == EditorCore.Step.TRIM) {
                    goBackToWindowSelection()
                }
            }.also { backCallback = it }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
            backCallbackRegistered = true
        } else if (!shouldIntercept && backCallbackRegistered) {
            backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            backCallbackRegistered = false
        }
    }

    private fun syncTopBar() {
        if (editor.requiresWindowSelection) {
            topSubtitle.visibility = View.VISIBLE
            if (editor.step == EditorCore.Step.SELECT_WINDOW) {
                topTitle.setText(R.string.editor_title_window)
                topSubtitle.setText(R.string.editor_step_1)
                topLeftButton.setText(R.string.editor_cancel)
                topRightButton.visibility = View.INVISIBLE
            } else {
                topTitle.setText(if (isEditingExisting) R.string.editor_title_edit else R.string.editor_title_trim)
                topSubtitle.setText(R.string.editor_step_2)
                topLeftButton.setText(R.string.editor_back_window)
                topRightButton.visibility = View.VISIBLE
            }
        } else {
            topTitle.setText(if (isEditingExisting) R.string.editor_title_edit else R.string.editor_title_add)
            topSubtitle.visibility = View.GONE
            topLeftButton.setText(R.string.editor_cancel)
            topRightButton.visibility = View.INVISIBLE
        }
        syncBackHandling()
    }

    private fun syncUi() {
        syncTopBar()
        if (!editor.prepared) return

        val inWindowStep = editor.step == EditorCore.Step.SELECT_WINDOW
        windowPanel.visibility = if (inWindowStep) View.VISIBLE else View.GONE
        trimPanel.visibility = if (inWindowStep) View.GONE else View.VISIBLE

        playOverlay.visibility = if (editor.previewing) View.GONE else View.VISIBLE
        timecodeBadge.visibility = View.VISIBLE

        if (inWindowStep) {
            windowRangeText.text = String.format(
                java.util.Locale.US, "%s – %s",
                TimeFormat.minutesSeconds(editor.windowStart),
                TimeFormat.minutesSeconds(editor.windowEnd),
            )
            windowTotalBadge.text = String.format(
                java.util.Locale.US, "%s total",
                TimeFormat.minutesSeconds(editor.duration),
            )
            windowTimeline.duration = editor.duration
            windowTimeline.windowStart = editor.windowStart
            windowTimeline.windowDuration = EditorCore.WINDOW_DURATION_MS
            windowTimeline.playhead = playheadMs
            windowTimeline.invalidate()
            windowEndTick.text = TimeFormat.minutesSeconds(editor.duration)
            windowPreviewButton.setText(if (editor.previewing) R.string.editor_pause else R.string.editor_preview)
        } else {
            trimStartValue.text = TimeFormat.timecode(editor.start)
            trimEndValue.text = TimeFormat.timecode(editor.end)
            trimDurationBadge.text = TimeFormat.durationShort(editor.selectedDuration)

            clipTimeline.windowStart = editor.windowStart
            clipTimeline.windowEnd = editor.windowEnd
            clipTimeline.start = editor.start
            clipTimeline.end = editor.end
            clipTimeline.playhead = playheadMs
            clipTimeline.invalidate()

            trimStartTick.text = TimeFormat.minutesSeconds(editor.windowStart)
            trimEndTick.text = TimeFormat.minutesSeconds(editor.windowEnd)
            trimPreviewButton.setText(if (editor.previewing) R.string.editor_pause else R.string.editor_preview_selection)

            nameInput.isEnabled = !editor.saving
            saveButton.isEnabled = !editor.saving
            saveButton.alpha = if (editor.saving) 0.55f else 1f
            saveButton.setText(if (editor.saving) R.string.editor_saving else R.string.editor_save_move)
        }
        syncPlayheadUi()
        syncError()
    }

    private fun syncPlayheadUi() {
        if (!editor.prepared) return
        timecodeBadge.text = String.format(
            java.util.Locale.US, "%s / %s",
            TimeFormat.timecode(playheadMs),
            TimeFormat.minutesSeconds(editor.duration),
        )
        if (editor.step == EditorCore.Step.SELECT_WINDOW) {
            windowTimeline.playhead = playheadMs
            windowTimeline.invalidate()
        } else {
            clipTimeline.playhead = playheadMs
            clipTimeline.invalidate()
        }
    }

    private fun syncError() {
        val message = editor.error
        if (message.isNullOrEmpty()) {
            errorText.visibility = View.GONE
        } else {
            errorText.text = message
            errorText.visibility = View.VISIBLE
        }
    }

    private fun loadFilmstripIfNeeded() {
        val uri = sourceUri ?: return
        if (!editor.prepared) return
        if (editor.step == EditorCore.Step.SELECT_WINDOW) {
            if (loadedWindowFilmstrip) return
            loadedWindowFilmstrip = true
            extractFilmstrip(uri, 0, editor.duration, forWindow = true)
        } else {
            val range = editor.windowStart to editor.windowEnd
            if (loadedTrimRange == range) return
            loadedTrimRange = range
            clipTimeline.frames = emptyList()
            extractFilmstrip(uri, range.first, range.second, forWindow = false)
        }
    }

    private fun extractFilmstrip(uri: Uri, rangeStartMs: Int, rangeEndMs: Int, forWindow: Boolean) {
        val generation = filmstripGeneration.incrementAndGet()
        val count = 8
        val span = (rangeEndMs - rangeStartMs).coerceAtLeast(1)
        frameWorker.execute {
            val retriever = MediaMetadataRetriever()
            val frames = ArrayList<Bitmap>(count)
            try {
                retriever.setDataSource(this, uri)
                for (i in 0 until count) {
                    if (isDestroyed || filmstripGeneration.get() != generation) return@execute
                    val fraction = (i + 0.5) / count
                    val timeUs = (rangeStartMs + (span * fraction).toLong()) * 1000L
                    val frame = if (Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 140, 140)
                    } else {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                    if (frame != null) frames.add(frame)
                }
                if (frames.isNotEmpty() && !isDestroyed && filmstripGeneration.get() == generation) {
                    runOnUiThread {
                        if (!isDestroyed && filmstripGeneration.get() == generation) {
                            if (forWindow) windowTimeline.frames = frames
                            else clipTimeline.frames = frames
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("Damoves", "Could not extract filmstrip frames", e)
            } finally {
                retriever.release()
            }
        }
    }

    private fun buildDivider() = View(this).apply {
        setBackgroundColor(DIVIDER)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun roundedBg(color: Int, radiusPx: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx.toFloat()
    }

    private fun rippleRounded(fillColor: Int, radiusPx: Int) = RippleDrawable(
        ColorStateList.valueOf(0x33FFFFFF),
        roundedBg(fillColor, radiusPx),
        roundedBg(Color.WHITE, radiusPx),
    )

    override fun onSaveInstanceState(outState: Bundle) {
        if (editor.prepared) {
            outState.putString(STATE_STEP, editor.step.wireName)
            outState.putInt(STATE_WINDOW_START, editor.windowStart)
            outState.putInt(STATE_START, editor.start)
            outState.putInt(STATE_END, editor.end)
        }
        outState.putString(STATE_NAME, editor.name)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        stopRepeat()
        handler.removeCallbacksAndMessages(null)
        if (::videoView.isInitialized) videoView.stopPlayback()
        mediaPlayer = null
        super.onStop()
        if (!isChangingConfigurations && !editor.saving) finish()
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backCallbackRegistered) {
            backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            backCallbackRegistered = false
        }
        frameWorker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val VIDEO_EXTRA = "video"
        const val LOOP_EXTRA = "loop"
        const val NAME_EXTRA = "moveName"
        private const val STATE_STEP = "step"
        private const val STATE_WINDOW_START = "windowStart"
        private const val STATE_START = "start"
        private const val STATE_END = "end"
        private const val STATE_NAME = "name"
        private const val REPEAT_DELAY_MS = 380L
        private const val REPEAT_INTERVAL_MS = 110L

        private val BG_MAIN = Color.rgb(16, 17, 20)
        private val SURFACE = Color.rgb(29, 31, 37)
        private val SURFACE_ELEVATED = Color.rgb(42, 45, 55)
        private val DIVIDER = Color.rgb(43, 45, 52)
        private val ACCENT = Color.rgb(166, 180, 214)
        private val TEXT_MUTED = Color.rgb(154, 158, 170)
        private val ERROR_RED = Color.rgb(255, 114, 114)
    }
}
