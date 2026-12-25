# User flows

How Damoves behaves from the dancer's side, screen by screen. The [README](../README.md) covers setup and building; this file covers what each interaction does and what happens at the edges.

## Browse and search moves

1. The app opens on a three-column grid of rounded cards, each showing a frame from the clip with the move name wrapped over a dark bottom gradient scrim.
2. Type in the search box to filter by name. Matching is partial and case-insensitive, a clear button (`✕`) resets the query in one tap, and the query survives rotation.
3. The header, sound toggle, and search box stay fixed; the grid scrolls beneath them, with enough padding that the last row clears the floating dice.
4. When the library is empty, a centered prompt invites you to import your first clip; when a search matches nothing, an empty state offers **Clear search**.

## Play a move from a tile

1. Tap a tile. The clip opens full screen, keeping its aspect ratio, with a subtle move-name pill at the top that fades out automatically.
2. Tap the video to close it early.
3. If you let it run, a tile selection closes itself when the clip finishes.
4. On Android, pressing Back or Home stops playback and returns to the grid. On iOS, leaving the app stops and closes playback.

## Play a random move with the dice

1. Tap the floating dice button to loop a random move from the **full** library. The dice ignores the current search filter.
2. A subtle top pill shows the chosen move name and `↻ Looping` before fading out, and the same move repeats until you close it. Tap the video or leave the app; on Android, Back also closes it.

## Add a move from a gallery clip

Reached from **+ Add clip**. The system gallery/document picker supplies the video, so the app needs no broad gallery permission.

1. **Pick a clip.** The picker opens the video directly in the clip editor. If a clip cannot be played, an error is shown and the editor closes.
2. **Step 1 of 2 — Choose a 30s section (videos longer than 1 minute).**
   - Videos strictly longer than 1 minute open on a full-video filmstrip with a bright 30-second sliding frame and live playhead.
   - Drag the 30-second frame (or tap anywhere on the filmstrip to center it), or shift it with **−30s**, **−5s**, **+5s**, and **+30s** (press and hold to repeat).
   - Tap the video or **Preview** to watch the 30-second section; tap **Trim this 30s clip →** when your move is inside the window.
   - Videos 1 minute or shorter skip straight to fine trimming.
3. **Step 2 of 2 — Fine-tune and save.**
   - The timeline zooms into the selected 30-second window (or the whole clip if ≤1 minute) with filmstrip frames, dimmed trimmed-out edges, bracket start/end handles, and a draggable white playhead.
   - Above the timeline, live metrics show **Start**, the selected **clip length** (e.g. `6.5 s`), and **End**.
   - **Tap the video** or **Preview selection** to play or pause; preview plays through **End** and resets to **Start**.
   - **−5s** and **+5s** move the playhead five seconds within the active window.
   - Grouped **START** and **END** cards offer **−0.5s** / **+0.5s** buttons (press and hold to repeat) and **Set here** to snap that boundary straight to the current playhead.
   - For videos over 1 minute, tap **‹ 30s** (or Back on Android 13+) to return to Step 1 and adjust the 30-second section.
4. **Name and save.** Type a move name, then tap **Save move**. While the trim is written, inputs disable and the button reads `Saving…`.

The selection cannot be inverted: the start stays at least 0.5 seconds (or the full clip if shorter than 0.5s) below the end, and both stay inside the active window.

### What saving does

- The selected range is exported to a private MP4 using passthrough, without re-encoding.
- On Android the start snaps back to the preceding video keyframe. On iOS AVFoundation determines the exact passthrough boundaries. The result can include extra footage before the selected start.
- Export depends on the source codecs; MP4 with H.264 video and AAC audio is the safe choice.
- The original video is never modified or moved.
- A move that fails to save reports `Could not save this video. Try an MP4 video.` and leaves you in the importer.

### After saving

The importer closes and the new move joins the grid, search, and dice selections, available offline like bundled moves. It is stored privately in the app: uninstalling Damoves removes imported moves.

## Manage imported clips

1. Press and hold an imported tile to open its options. Bundled moves shipped in the app do not respond, because they cannot be changed or removed.
2. **Edit clip** re-opens that clip in the importer with its current name filled in, so you can adjust the range and save again.
3. **Delete** asks for confirmation, then removes the clip and its name from the app.

Editing works on the app's own trimmed copy, not the original gallery video: the app keeps no link back to the source file. Saving from the editor always writes a new move, so a re-trim leaves the earlier one in place until you delete it. Deleting an imported clip never touches the original video, which stays where it is.

## Sound

- The header toggle mutes or unmutes playback and is labelled `Sound on` / `Sound off`.
- The choice persists across launches and applies to the next clip played.
- Playback still respects the choice when the app is restarted.

## Leaving the importer

- Cancel or leaving the app stops preview playback and discards the import, while a save already in progress is allowed to finish. On Android, Back steps back from trim to the 30-second selector for long videos, or closes the importer from Step 1 / short clips.
- Rotating the device keeps the active step, 30-second window, chosen range, and typed name.

## Edge cases

- A clip that cannot be opened, prepared, or played shows a playback error and closes the player.
- Trimmed imports live in app-private storage; clearing the app's data or uninstalling removes them.
- Bundled moves stay in the app package and are unaffected by imports.
