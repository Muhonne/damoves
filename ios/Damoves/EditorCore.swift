import Foundation

// Screen decisions are independent of AVFoundation; milliseconds match Android.
struct ExportRequest {
    let name: String
    let start: Int
    let end: Int
}

struct EditorCore {
    static let longVideoThresholdMs = 60_000
    static let windowDurationMs = 30_000
    static let minSelectionMs = 500

    enum Step: String {
        case selectWindow
        case trim
    }

    enum Action {
        case prepare(duration: Int, start: Int? = nil, end: Int? = nil, windowStart: Int? = nil, step: Step? = nil)
        case sourceFailed
        case setWindowStart(Int)
        case confirmWindow
        case changeWindow
        case setStart(Int)
        case setEnd(Int)
        case setName(String)
        case togglePreview
        case previewEnded
        case save
        case saveFinished(Bool)
        case clearError
    }

    private(set) var duration = 1
    private(set) var step: Step = .trim
    private(set) var windowStart = 0
    private(set) var windowEnd = 1
    private(set) var start = 0
    private(set) var end = 1
    private(set) var name = ""
    private(set) var previewing = false
    private(set) var saving = false
    private(set) var saved = false
    private(set) var error: String?
    private(set) var sourceFailed = false
    private(set) var prepared = false
    private(set) var pendingSave: ExportRequest?

    var requiresWindowSelection: Bool { duration > Self.longVideoThresholdMs }
    var previewStart: Int { step == .selectWindow ? windowStart : start }
    var previewEnd: Int { step == .selectWindow ? windowEnd : end }
    var selectedDuration: Int { max(0, end - start) }

    private var minGap: Int {
        min(Self.minSelectionMs, max(1, windowEnd - windowStart))
    }

    mutating func send(_ action: Action) {
        switch action {
        case let .prepare(duration, start, end, windowStart, requestedStep):
            self.duration = max(1, duration)
            if self.duration > Self.longVideoThresholdMs {
                let maxWindowStart = self.duration - Self.windowDurationMs
                self.windowStart = min(max(0, windowStart ?? 0), maxWindowStart)
                self.windowEnd = self.windowStart + Self.windowDurationMs
                self.step = requestedStep ?? .selectWindow
            } else {
                self.windowStart = 0
                self.windowEnd = self.duration
                self.step = .trim
            }
            let gap = minGap
            let initialStart = start ?? self.windowStart
            let initialEnd = end ?? self.windowEnd
            self.start = min(max(self.windowStart, initialStart), self.windowEnd - gap)
            self.end = min(max(self.start + gap, initialEnd), self.windowEnd)
            previewing = false; sourceFailed = false; prepared = true; error = nil
        case .sourceFailed:
            previewing = false; sourceFailed = true; prepared = false; error = "Could not open this video."
        case .setWindowStart(let value):
            guard prepared && !saving && requiresWindowSelection && step == .selectWindow else { return }
            let maxWindowStart = duration - Self.windowDurationMs
            let clamped = min(max(0, value), maxWindowStart)
            let changed = clamped != windowStart
            windowStart = clamped
            windowEnd = clamped + Self.windowDurationMs
            if changed {
                start = windowStart
                end = windowEnd
            }
            previewing = false
        case .confirmWindow:
            guard prepared && !saving && step == .selectWindow else { return }
            let gap = minGap
            start = min(max(windowStart, start), windowEnd - gap)
            end = min(max(start + gap, end), windowEnd)
            step = .trim
            previewing = false
            error = nil
        case .changeWindow:
            guard prepared && !saving && requiresWindowSelection && step == .trim else { return }
            step = .selectWindow
            previewing = false
            error = nil
        case .setStart(let value):
            guard prepared && !saving && step == .trim else { return }
            start = min(max(windowStart, value), end - minGap)
            previewing = false
        case .setEnd(let value):
            guard prepared && !saving && step == .trim else { return }
            end = max(min(windowEnd, value), start + minGap)
            previewing = false
        case .setName(let value):
            guard !saving else { return }
            name = value
        case .togglePreview:
            if !saving && prepared { previewing.toggle() }
        case .previewEnded:
            previewing = false
        case .save:
            guard !saving && prepared && step == .trim else { return }
            let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else {
                error = "Enter a move name"; return
            }
            pendingSave = ExportRequest(name: trimmed, start: start, end: end)
            error = nil; previewing = false; saving = true; saved = false
        case .saveFinished(let success):
            guard saving else { return }
            saving = false; saved = success; pendingSave = nil
            if !success { error = "Could not save this video. Try an MP4 video." }
        case .clearError:
            error = nil
        }
    }
}
