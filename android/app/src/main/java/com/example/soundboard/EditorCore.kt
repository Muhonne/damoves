package com.example.soundboard

data class ExportRequest(val name: String, val start: Int, val end: Int)

/** Editor decisions independent of VideoView and the storage implementation. */
class EditorCore {
    enum class Step(val wireName: String) {
        SELECT_WINDOW("selectWindow"),
        TRIM("trim"),
    }

    sealed interface Action {
        data class Prepare(
            val duration: Int,
            val start: Int? = null,
            val end: Int? = null,
            val windowStart: Int? = null,
            val step: Step? = null,
        ) : Action
        data object SourceFailed : Action
        data class SetWindowStart(val value: Int) : Action
        data object ConfirmWindow : Action
        data object ChangeWindow : Action
        data class SetStart(val value: Int) : Action
        data class SetEnd(val value: Int) : Action
        data class SetName(val value: String) : Action
        data object TogglePreview : Action
        data object PreviewEnded : Action
        data object Save : Action
        data class SaveFinished(val success: Boolean) : Action
        data object ClearError : Action
    }

    var duration = 1; private set
    var step = Step.TRIM; private set
    var windowStart = 0; private set
    var windowEnd = 1; private set
    var start = 0; private set
    var end = 1; private set
    var name = ""; private set
    var previewing = false; private set
    var saving = false; private set
    var saved = false; private set
    var error: String? = null; private set
    var sourceFailed = false; private set
    var prepared = false; private set
    var pendingSave: ExportRequest? = null; private set

    val requiresWindowSelection: Boolean get() = duration > LONG_VIDEO_THRESHOLD_MS
    val previewStart: Int get() = if (step == Step.SELECT_WINDOW) windowStart else start
    val previewEnd: Int get() = if (step == Step.SELECT_WINDOW) windowEnd else end
    val selectedDuration: Int get() = (end - start).coerceAtLeast(0)

    private val minGap: Int get() = minOf(MIN_SELECTION_MS, (windowEnd - windowStart).coerceAtLeast(1))

    fun send(action: Action) {
        when (action) {
            is Action.Prepare -> {
                duration = action.duration.coerceAtLeast(1)
                if (duration > LONG_VIDEO_THRESHOLD_MS) {
                    val maxWindowStart = duration - WINDOW_DURATION_MS
                    windowStart = (action.windowStart ?: 0).coerceIn(0, maxWindowStart)
                    windowEnd = windowStart + WINDOW_DURATION_MS
                    step = action.step ?: Step.SELECT_WINDOW
                } else {
                    windowStart = 0
                    windowEnd = duration
                    step = Step.TRIM
                }
                val gap = minGap
                val initialStart = action.start ?: windowStart
                val initialEnd = action.end ?: windowEnd
                start = initialStart.coerceIn(windowStart, windowEnd - gap)
                end = initialEnd.coerceIn(start + gap, windowEnd)
                previewing = false; sourceFailed = false; prepared = true; error = null
            }
            Action.SourceFailed -> {
                previewing = false; sourceFailed = true; prepared = false; error = "Could not open this video."
            }
            is Action.SetWindowStart -> {
                if (!prepared || saving || !requiresWindowSelection || step != Step.SELECT_WINDOW) return
                val maxWindowStart = duration - WINDOW_DURATION_MS
                val clamped = action.value.coerceIn(0, maxWindowStart)
                val changed = clamped != windowStart
                windowStart = clamped
                windowEnd = clamped + WINDOW_DURATION_MS
                if (changed) {
                    start = windowStart
                    end = windowEnd
                }
                previewing = false
            }
            Action.ConfirmWindow -> {
                if (!prepared || saving || step != Step.SELECT_WINDOW) return
                val gap = minGap
                start = start.coerceIn(windowStart, windowEnd - gap)
                end = end.coerceIn(start + gap, windowEnd)
                step = Step.TRIM
                previewing = false
                error = null
            }
            Action.ChangeWindow -> {
                if (!prepared || saving || !requiresWindowSelection || step != Step.TRIM) return
                step = Step.SELECT_WINDOW
                previewing = false
                error = null
            }
            is Action.SetStart -> {
                if (!prepared || saving || step != Step.TRIM) return
                start = action.value.coerceIn(windowStart, end - minGap)
                previewing = false
            }
            is Action.SetEnd -> {
                if (!prepared || saving || step != Step.TRIM) return
                end = action.value.coerceIn(start + minGap, windowEnd)
                previewing = false
            }
            is Action.SetName -> {
                if (!saving) name = action.value
            }
            Action.TogglePreview -> if (!saving && prepared) { previewing = !previewing }
            Action.PreviewEnded -> previewing = false
            Action.Save -> {
                if (!saving && prepared && step == Step.TRIM) {
                    if (name.trim().isEmpty()) error = "Enter a move name"
                    else {
                        pendingSave = ExportRequest(name.trim(), start, end)
                        error = null; previewing = false; saving = true; saved = false
                    }
                }
            }
            is Action.SaveFinished -> if (saving) {
                saving = false; saved = action.success; pendingSave = null
                if (!action.success) error = "Could not save this video. Try an MP4 video."
            }
            Action.ClearError -> error = null
        }
    }

    companion object {
        const val LONG_VIDEO_THRESHOLD_MS = 60_000
        const val WINDOW_DURATION_MS = 30_000
        const val MIN_SELECTION_MS = 500
    }
}
