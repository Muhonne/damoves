package com.example.soundboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

private object TimelinePalette {
    val trackBg = Color.rgb(29, 31, 37)
    val trackStroke = Color.rgb(54, 58, 70)
    val accent = Color.rgb(166, 180, 214)
    val handleGrip = Color.rgb(16, 17, 20)
    val scrim = Color.argb(182, 10, 11, 14)
    val playhead = Color.WHITE
    val playheadShadow = Color.argb(160, 0, 0, 0)
}

private fun drawFilmstrip(
    canvas: Canvas,
    trackRect: RectF,
    cornerRadius: Float,
    frames: List<Bitmap>,
    paint: Paint,
    clipPath: Path,
    srcRect: Rect,
    dstRect: RectF,
) {
    clipPath.reset()
    clipPath.addRoundRect(trackRect, cornerRadius, cornerRadius, Path.Direction.CW)
    canvas.save()
    canvas.clipPath(clipPath)

    paint.style = Paint.Style.FILL
    paint.color = TimelinePalette.trackBg
    canvas.drawRect(trackRect, paint)

    if (frames.isNotEmpty()) {
        val tileWidth = trackRect.width() / frames.size
        val tileHeight = trackRect.height()
        for (i in frames.indices) {
            val bmp = frames[i]
            if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) continue
            val tileLeft = trackRect.left + i * tileWidth
            dstRect.set(tileLeft, trackRect.top, tileLeft + tileWidth + 1f, trackRect.bottom)
            // Center-crop bitmap into tile
            val bmpRatio = bmp.width.toFloat() / bmp.height
            val tileRatio = tileWidth / tileHeight.coerceAtLeast(1f)
            if (bmpRatio > tileRatio) {
                val cropW = (bmp.height * tileRatio).toInt().coerceIn(1, bmp.width)
                val xOff = (bmp.width - cropW) / 2
                srcRect.set(xOff, 0, xOff + cropW, bmp.height)
            } else {
                val cropH = (bmp.width / tileRatio).toInt().coerceIn(1, bmp.height)
                val yOff = (bmp.height - cropH) / 2
                srcRect.set(0, yOff, bmp.width, yOff + cropH)
            }
            canvas.drawBitmap(bmp, srcRect, dstRect, null)
        }
    }
    canvas.restore()
}

/**
 * Full-video scrubber with a fixed 30s sliding window for videos longer than 1 minute.
 * Values are in milliseconds.
 */
class WindowTimeline(context: Context) : View(context) {
    var duration = EditorCore.WINDOW_DURATION_MS + 1
    var windowStart = 0
    var windowDuration = EditorCore.WINDOW_DURATION_MS
    var playhead = 0
    var frames: List<Bitmap> = emptyList()
        set(value) {
            field = value
            invalidate()
        }
    var onWindowChange: ((Int) -> Unit)? = null
    var onScrubEnd: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val hPad = 12f * density
    private val vPad = 6f * density
    private val corner = 8f * density
    private val borderWidth = 3f * density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackRect = RectF()
    private val windowRect = RectF()
    private val clipPath = Path()
    private val srcRect = Rect()
    private val dstRect = RectF()
    private var grabOffsetMs = 0

    override fun onDraw(canvas: Canvas) {
        val safeDuration = duration.coerceAtLeast(1)
        val safeWindow = windowDuration.coerceAtMost(safeDuration)
        trackRect.set(hPad, vPad, (width - hPad).coerceAtLeast(hPad + 1f), (height - vPad).coerceAtLeast(vPad + 1f))
        val span = trackRect.width().coerceAtLeast(1f)

        drawFilmstrip(canvas, trackRect, corner, frames, paint, clipPath, srcRect, dstRect)

        val winLeft = trackRect.left + span * windowStart / safeDuration
        val winRight = trackRect.left + span * (windowStart + safeWindow).coerceAtMost(safeDuration) / safeDuration
        windowRect.set(winLeft, trackRect.top, winRight.coerceAtLeast(winLeft + 12f * density), trackRect.bottom)

        // Dim regions outside the 30s window
        clipPath.reset()
        clipPath.addRoundRect(trackRect, corner, corner, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)
        paint.style = Paint.Style.FILL
        paint.color = TimelinePalette.scrim
        if (windowRect.left > trackRect.left) {
            canvas.drawRect(trackRect.left, trackRect.top, windowRect.left, trackRect.bottom, paint)
        }
        if (windowRect.right < trackRect.right) {
            canvas.drawRect(windowRect.right, trackRect.top, trackRect.right, trackRect.bottom, paint)
        }
        canvas.restore()

        // Track subtle outline
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f * density
        paint.color = TimelinePalette.trackStroke
        canvas.drawRoundRect(trackRect, corner, corner, paint)

        // 30s window frame highlight
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = borderWidth
        paint.color = TimelinePalette.accent
        canvas.drawRoundRect(windowRect, corner, corner, paint)

        // Side grip bars inside the 30s window so it clearly looks draggable
        val gripW = 6f * density
        if (windowRect.width() > gripW * 4f) {
            paint.style = Paint.Style.FILL
            paint.color = TimelinePalette.accent
            val gripH = windowRect.height() * 0.44f
            val gripTop = windowRect.centerY() - gripH / 2f
            canvas.drawRoundRect(
                windowRect.left + 4f * density, gripTop,
                windowRect.left + 4f * density + 3f * density, gripTop + gripH,
                2f * density, 2f * density, paint
            )
            canvas.drawRoundRect(
                windowRect.right - 7f * density, gripTop,
                windowRect.right - 4f * density, gripTop + gripH,
                2f * density, 2f * density, paint
            )
        }

        // Playhead line
        val clampedPlayhead = playhead.coerceIn(0, safeDuration)
        val px = trackRect.left + span * clampedPlayhead / safeDuration
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 4.5f * density
        paint.color = TimelinePalette.playheadShadow
        canvas.drawLine(px, trackRect.top - 2f * density, px, trackRect.bottom + 2f * density, paint)
        paint.strokeWidth = 2.5f * density
        paint.color = TimelinePalette.playhead
        canvas.drawLine(px, trackRect.top - 2f * density, px, trackRect.bottom + 2f * density, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val safeDuration = duration.coerceAtLeast(1)
        val safeWindow = windowDuration.coerceAtMost(safeDuration)
        val maxStart = (safeDuration - safeWindow).coerceAtLeast(0)
        val span = (width - hPad * 2).coerceAtLeast(1f)
        val touchMs = (((event.x - hPad) / span) * safeDuration).toInt().coerceIn(0, safeDuration)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val slopMs = ((12f * density / span) * safeDuration).toInt()
                if (touchMs in (windowStart - slopMs)..(windowStart + safeWindow + slopMs)) {
                    grabOffsetMs = touchMs - windowStart
                } else {
                    val centered = (touchMs - safeWindow / 2).coerceIn(0, maxStart)
                    grabOffsetMs = touchMs - centered
                    if (centered != windowStart) {
                        windowStart = centered
                        invalidate()
                        onWindowChange?.invoke(windowStart)
                    }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val target = (touchMs - grabOffsetMs).coerceIn(0, maxStart)
                if (target != windowStart) {
                    windowStart = target
                    invalidate()
                    onWindowChange?.invoke(windowStart)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                performClick()
                onScrubEnd?.invoke()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                onScrubEnd?.invoke()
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

/**
 * Zoomed filmstrip trim timeline covering [windowStart, windowEnd] with draggable
 * start/end bracket handles and interactive playhead scrubbing. Values are in milliseconds.
 */
class ClipTimeline(context: Context) : View(context) {
    var windowStart = 0
    var windowEnd = 1
    var start = 0
    var end = 1
    var playhead = 0
    var minSelectionMs = EditorCore.MIN_SELECTION_MS
    var frames: List<Bitmap> = emptyList()
        set(value) {
            field = value
            invalidate()
        }
    var onTrimChange: ((startChanged: Boolean, value: Int) -> Unit)? = null
    var onPlayheadScrub: ((Int) -> Unit)? = null
    var onScrubEnd: (() -> Unit)? = null

    private enum class DragTarget { START, END, PLAYHEAD }

    private val density = resources.displayMetrics.density
    private val handleW = 16f * density
    private val hPad = 12f * density + handleW
    private val vPad = 8f * density
    private val corner = 8f * density
    private val railHeight = 3f * density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackRect = RectF()
    private val handleRect = RectF()
    private val clipPath = Path()
    private val srcRect = Rect()
    private val dstRect = RectF()
    private var dragTarget: DragTarget = DragTarget.START

    private fun msToX(ms: Int): Float {
        val windowSpan = (windowEnd - windowStart).coerceAtLeast(1)
        val fraction = (ms - windowStart).toFloat() / windowSpan
        return trackRect.left + trackRect.width() * fraction.coerceIn(0f, 1f)
    }

    private fun xToMs(x: Float): Int {
        val span = (width - hPad * 2).coerceAtLeast(1f)
        val fraction = ((x - hPad) / span).coerceIn(0f, 1f)
        return windowStart + (fraction * (windowEnd - windowStart).coerceAtLeast(1)).toInt()
    }

    override fun onDraw(canvas: Canvas) {
        trackRect.set(hPad, vPad, (width - hPad).coerceAtLeast(hPad + 1f), (height - vPad).coerceAtLeast(vPad + 1f))

        drawFilmstrip(canvas, trackRect, corner, frames, paint, clipPath, srcRect, dstRect)

        val startX = msToX(start)
        val endX = msToX(end)

        // Dim trimmed-out areas
        clipPath.reset()
        clipPath.addRoundRect(trackRect, corner, corner, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)
        paint.style = Paint.Style.FILL
        paint.color = TimelinePalette.scrim
        if (startX > trackRect.left) {
            canvas.drawRect(trackRect.left, trackRect.top, startX, trackRect.bottom, paint)
        }
        if (endX < trackRect.right) {
            canvas.drawRect(endX, trackRect.top, trackRect.right, trackRect.bottom, paint)
        }
        canvas.restore()

        // Track subtle outline
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f * density
        paint.color = TimelinePalette.trackStroke
        canvas.drawRoundRect(trackRect, corner, corner, paint)

        // Top and bottom active selection rails
        paint.style = Paint.Style.FILL
        paint.color = TimelinePalette.accent
        canvas.drawRect(startX, trackRect.top, endX, trackRect.top + railHeight, paint)
        canvas.drawRect(startX, trackRect.bottom - railHeight, endX, trackRect.bottom, paint)

        // Start handle (left bracket)
        handleRect.set(startX - handleW, trackRect.top, startX, trackRect.bottom)
        drawHandle(canvas, handleRect, leftSide = true)

        // End handle (right bracket)
        handleRect.set(endX, trackRect.top, endX + handleW, trackRect.bottom)
        drawHandle(canvas, handleRect, leftSide = false)

        // Playhead indicator
        val px = msToX(playhead.coerceIn(windowStart, windowEnd))
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 4.5f * density
        paint.color = TimelinePalette.playheadShadow
        canvas.drawLine(px, trackRect.top - 4f * density, px, trackRect.bottom + 4f * density, paint)
        paint.strokeWidth = 2.5f * density
        paint.color = TimelinePalette.playhead
        canvas.drawLine(px, trackRect.top - 4f * density, px, trackRect.bottom + 4f * density, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(px, trackRect.top - 4f * density, 3.5f * density, paint)
    }

    private fun drawHandle(canvas: Canvas, rect: RectF, leftSide: Boolean) {
        paint.style = Paint.Style.FILL
        paint.color = TimelinePalette.accent
        val r = 6f * density
        val radii = if (leftSide) {
            floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        } else {
            floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
        }
        clipPath.reset()
        clipPath.addRoundRect(rect, radii, Path.Direction.CW)
        canvas.drawPath(clipPath, paint)

        // Tactile vertical grip pill in handle center
        paint.color = TimelinePalette.handleGrip
        val gripW = 2.5f * density
        val gripH = rect.height() * 0.42f
        val cx = rect.centerX()
        val cy = rect.centerY()
        canvas.drawRoundRect(
            cx - gripW / 2f, cy - gripH / 2f,
            cx + gripW / 2f, cy + gripH / 2f,
            gripW / 2f, gripW / 2f, paint
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        trackRect.set(hPad, vPad, (width - hPad).coerceAtLeast(hPad + 1f), (height - vPad).coerceAtLeast(vPad + 1f))
        val value = xToMs(event.x)
        val minGap = minOf(minSelectionMs, (windowEnd - windowStart).coerceAtLeast(1))

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val startHandleCenter = msToX(start) - handleW / 2f
                val endHandleCenter = msToX(end) + handleW / 2f
                val distStart = abs(event.x - startHandleCenter)
                val distEnd = abs(event.x - endHandleCenter)
                val handleHitRadius = 30f * density
                dragTarget = when {
                    distStart <= handleHitRadius && distStart <= distEnd -> DragTarget.START
                    distEnd <= handleHitRadius -> DragTarget.END
                    event.x > msToX(start) + 12f * density && event.x < msToX(end) - 12f * density -> DragTarget.PLAYHEAD
                    distStart <= distEnd -> DragTarget.START
                    else -> DragTarget.END
                }
            }
            MotionEvent.ACTION_MOVE -> Unit
            MotionEvent.ACTION_UP -> {
                performClick()
                onScrubEnd?.invoke()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                onScrubEnd?.invoke()
                return true
            }
            else -> return false
        }

        when (dragTarget) {
            DragTarget.START -> {
                val clamped = value.coerceIn(windowStart, end - minGap)
                start = clamped
                playhead = clamped
                invalidate()
                onTrimChange?.invoke(true, clamped)
            }
            DragTarget.END -> {
                val clamped = value.coerceIn(start + minGap, windowEnd)
                end = clamped
                playhead = clamped
                invalidate()
                onTrimChange?.invoke(false, clamped)
            }
            DragTarget.PLAYHEAD -> {
                val clamped = value.coerceIn(start, end)
                playhead = clamped
                invalidate()
                onPlayheadScrub?.invoke(clamped)
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
