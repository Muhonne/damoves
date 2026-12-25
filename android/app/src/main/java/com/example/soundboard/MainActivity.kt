package com.example.soundboard

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.*
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var allMoves: List<Move>
    private var moves = emptyList<Move>()
    private lateinit var browse: BrowseCore
    private val navigation = NavigationCore()
    private val adapter = MoveAdapter()
    private lateinit var searchInput: EditText
    private lateinit var clearSearchButton: TextView
    private lateinit var gridView: GridView
    private lateinit var emptyState: LinearLayout
    private lateinit var emptyTitle: TextView
    private lateinit var emptySubtitle: TextView
    private lateinit var emptyCta: TextView
    private lateinit var diceButton: ImageButton
    private val thumbnails = mutableMapOf<Move, Bitmap>()
    private val thumbnailWorker = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences(SOUND_PREFS, MODE_PRIVATE)
        browse = BrowseCore(soundPreferences = object : SoundPreferences {
            override fun load() = preferences.getBoolean(KEY_SOUND_ENABLED, true)
            override fun save(enabled: Boolean) { preferences.edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply() }
        })
        allMoves = discoverMoves(resources) + SavedMoves.load(this)
        updateBrowseMoves()
        val root = FrameLayout(this).apply {
            setBackgroundColor(BG_MAIN)
            applySystemInsets()
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val headerSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(12))
            setBackgroundColor(BG_MAIN)
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            setText(R.string.app_name)
            textSize = 22f
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, dp(48), 1f))

        val addClipButton = TextView(this).apply {
            setText(R.string.add_clip)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ACCENT)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rippleRounded(SURFACE_ELEVATED, dp(10))
            setOnClickListener { openVideoPicker() }
        }
        header.addView(addClipButton, LinearLayout.LayoutParams(-2, dp(36)).apply {
            marginEnd = dp(10)
        })

        val toggle = Switch(this).apply {
            isChecked = browse.soundEnabled
            setText(if (isChecked) R.string.sound_on else R.string.sound_off)
            setOnCheckedChangeListener { _, enabled ->
                browse.send(BrowseCore.Action.SetSound(enabled))
                setText(if (enabled) R.string.sound_on else R.string.sound_off)
            }
            textSize = 13f
            minHeight = dp(48)
            switchPadding = dp(8)
            setTextColor(Color.rgb(190, 193, 202))
        }
        header.addView(toggle, LinearLayout.LayoutParams(-2, -2))

        // Search row with inline clear button
        val searchBox = FrameLayout(this).apply {
            background = roundedBackground(SURFACE)
        }
        val search = EditText(this).apply {
            hint = getString(R.string.search_hint)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setSingleLine()
            textSize = 16f
            setTextColor(Color.WHITE)
            setHintTextColor(TEXT_MUTED)
            background = null
            setPadding(dp(16), 0, dp(44), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val query = s.toString()
                    browse.send(BrowseCore.Action.Search(query))
                    refreshVisibleMoves()
                    adapter.notifyDataSetChanged()
                    syncEmptyState()
                    clearSearchButton.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        clearSearchButton = TextView(this).apply {
            text = "✕"
            textSize = 15f
            setTextColor(TEXT_MUTED)
            gravity = Gravity.CENTER
            contentDescription = getString(R.string.clear_search)
            visibility = View.GONE
            setOnClickListener { search.setText("") }
        }
        searchBox.addView(search, FrameLayout.LayoutParams(-1, -1))
        searchBox.addView(clearSearchButton, FrameLayout.LayoutParams(dp(44), -1, Gravity.END or Gravity.CENTER_VERTICAL))

        headerSection.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        headerSection.addView(searchBox, LinearLayout.LayoutParams(-1, dp(44)))
        content.addView(headerSection, LinearLayout.LayoutParams(-1, -2))
        content.addView(View(this).apply {
            setBackgroundColor(DIVIDER)
        }, LinearLayout.LayoutParams(-1, dp(1)))

        gridView = GridView(this).apply {
            numColumns = 3
            horizontalSpacing = dp(12)
            verticalSpacing = dp(12)
            clipToPadding = false
            setPadding(dp(16), dp(12), dp(16), dp(88))
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                browse.send(BrowseCore.Action.Open(allMoves.indexOf(moves[position]).toString()))
                playChoice()
            }
            setOnItemLongClickListener { _, _, position, _ ->
                val move = moves[position]
                if (move.uri != null) showMoveOptions(move)
                true
            }
        }

        emptyState = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(88))
            visibility = View.GONE
        }
        emptyTitle = TextView(this).apply {
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        emptySubtitle = TextView(this).apply {
            textSize = 14f
            setTextColor(TEXT_MUTED)
            gravity = Gravity.CENTER
        }
        emptyCta = TextView(this).apply {
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(BG_MAIN)
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = rippleRounded(ACCENT, dp(12))
        }
        emptyState.addView(emptyTitle, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(8) })
        emptyState.addView(emptySubtitle, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(20) })
        emptyState.addView(emptyCta, LinearLayout.LayoutParams(-2, -2))

        val gridContainer = FrameLayout(this).apply {
            clipChildren = true
            addView(gridView, FrameLayout.LayoutParams(-1, -1))
            addView(emptyState, FrameLayout.LayoutParams(-1, -1))
        }
        content.addView(gridContainer, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(content, FrameLayout.LayoutParams(-1, -1))

        diceButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_dice)
            contentDescription = getString(R.string.play_random_move)
            val circle = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ACCENT)
            }
            background = RippleDrawable(ColorStateList.valueOf(0x33000000), circle, null)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            elevation = dp(6).toFloat()
            setOnClickListener { browse.send(BrowseCore.Action.RollDice); playChoice() }
        }
        root.addView(diceButton, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
            setMargins(dp(16), dp(16), dp(16), dp(16))
        })
        setContentView(root)
        searchInput = search
        search.setText(savedInstanceState?.getString("query").orEmpty())
        syncEmptyState()
        loadThumbnails()
    }

    private fun openVideoPicker() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "video/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }, 100)
    }

    private fun syncEmptyState() {
        if (!::emptyState.isInitialized) return
        val hasLibrary = allMoves.isNotEmpty()
        diceButton.visibility = if (hasLibrary) View.VISIBLE else View.GONE
        if (moves.isNotEmpty()) {
            emptyState.visibility = View.GONE
            gridView.visibility = View.VISIBLE
            return
        }
        gridView.visibility = View.GONE
        emptyState.visibility = View.VISIBLE
        if (!hasLibrary) {
            emptyTitle.setText(R.string.empty_library_title)
            emptySubtitle.setText(R.string.empty_library_subtitle)
            emptyCta.setText(R.string.empty_library_cta)
            emptyCta.setOnClickListener { openVideoPicker() }
        } else {
            emptyTitle.setText(R.string.empty_search_title)
            emptySubtitle.setText(R.string.empty_search_subtitle)
            emptyCta.setText(R.string.clear_search)
            emptyCta.setOnClickListener { searchInput.setText("") }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::searchInput.isInitialized) reloadMoves()
    }

    private fun reloadMoves() {
        allMoves = discoverMoves(resources) + SavedMoves.load(this)
        val valid = allMoves.toSet()
        thumbnails.keys.retainAll(valid)
        updateBrowseMoves()
        adapter.notifyDataSetChanged()
        syncEmptyState()
        loadThumbnails()
    }

    private fun updateBrowseMoves() {
        browse.send(BrowseCore.Action.ReplaceMoves(allMoves.mapIndexed { index, move -> BrowseMove(index.toString(), move.name, move.uri != null) }))
        refreshVisibleMoves()
    }

    private fun refreshVisibleMoves() {
        moves = browse.visibleMoves.mapNotNull { it.id.toIntOrNull()?.let(allMoves::getOrNull) }
    }

    private fun playChoice() {
        val choice = browse.choice ?: return
        val move = choice.id.toIntOrNull()?.let(allMoves::getOrNull) ?: return
        openMove(move, loop = choice.loop)
    }

    @Deprecated("Platform callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 101 || requestCode == 102) navigation.send(NavigationCore.Action.Close)
        if (requestCode == 100 && resultCode == RESULT_OK && data?.data != null && navigation.screen == NavigationCore.Screen.BROWSE) {
            navigation.send(NavigationCore.Action.OpenEditor)
            startActivityForResult(Intent(this, ImportActivity::class.java).setData(data.data)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), 102)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("query", searchInput.text.toString())
        super.onSaveInstanceState(outState)
    }

    private fun openMove(move: Move, loop: Boolean = false) {
        if (navigation.screen != NavigationCore.Screen.BROWSE) return
        navigation.send(NavigationCore.Action.OpenPlayer)
        startActivityForResult(Intent(this, PlayerActivity::class.java)
            .putExtra("uri", move.uri)
            .putExtra(PlayerActivity.VIDEO_EXTRA, move.videoResId)
            .putExtra(PlayerActivity.LOOP_EXTRA, loop)
            .putExtra(PlayerActivity.NAME_EXTRA, move.name), 101)
    }

    private fun showMoveOptions(move: Move) {
        val uri = move.uri ?: return
        AlertDialog.Builder(this)
            .setTitle(move.name)
            .setItems(arrayOf("Edit clip", "Delete")) { _, option ->
                when (option) {
                    0 -> {
                        if (navigation.screen == NavigationCore.Screen.BROWSE) {
                            navigation.send(NavigationCore.Action.OpenEditor)
                            startActivityForResult(Intent(this, ImportActivity::class.java)
                                .setData(android.net.Uri.parse(uri))
                                .putExtra(ImportActivity.NAME_EXTRA, move.name), 102)
                        }
                    }
                    1 -> confirmDelete(move)
                }
            }
            .show()
    }

    private fun confirmDelete(move: Move) {
        browse.send(BrowseCore.Action.RequestDelete(allMoves.indexOf(move).toString()))
        if (browse.pendingDelete == null) return
        AlertDialog.Builder(this)
            .setTitle(move.name)
            .setMessage("Delete this clip? The original video stays where it is.")
            .setNegativeButton("Cancel") { _, _ -> browse.send(BrowseCore.Action.CancelDelete) }
            .setOnCancelListener { browse.send(BrowseCore.Action.CancelDelete) }
            .setPositiveButton("Delete") { _, _ ->
                browse.send(BrowseCore.Action.ConfirmDelete)
                if (browse.deleting) deleteMove(move)
            }
            .show()
    }

    private fun deleteMove(move: Move) {
        val uri = move.uri ?: return
        val deleted = SavedMoves.delete(this, uri)
        browse.send(BrowseCore.Action.DeleteFinished(deleted))
        Toast.makeText(this,
            if (deleted) "Clip deleted" else "Could not delete this clip",
            Toast.LENGTH_SHORT).show()
        reloadMoves()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun roundedBackground(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(12).toFloat()
    }

    private fun rippleRounded(fillColor: Int, radiusPx: Int) = RippleDrawable(
        ColorStateList.valueOf(0x33FFFFFF),
        GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = radiusPx.toFloat()
        },
        GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = radiusPx.toFloat()
        },
    )

    private fun loadThumbnails() {
        val pending = allMoves.filterNot { thumbnails.containsKey(it) }
        if (pending.isEmpty()) return
        thumbnailWorker.execute {
            for (move in pending) {
                if (Thread.currentThread().isInterrupted) break
                val retriever = MediaMetadataRetriever()
                try {
                    if (move.uri != null) retriever.setDataSource(this, android.net.Uri.parse(move.uri))
                    else resources.openRawResourceFd(move.videoResId).use { descriptor ->
                        retriever.setDataSource(descriptor.fileDescriptor, descriptor.startOffset, descriptor.length)
                    }
                    val frame = if (Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 360, 640)
                    } else {
                        retriever.getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                    if (frame != null) runOnUiThread {
                        if (!isDestroyed) {
                            thumbnails[move] = frame
                            adapter.notifyDataSetChanged()
                        }
                    }
                } catch (exception: Exception) {
                    Log.w("Damoves", "Cannot load thumbnail for ${move.name}", exception)
                } finally {
                    retriever.release()
                }
            }
        }
    }

    override fun onDestroy() {
        thumbnailWorker.shutdownNow()
        super.onDestroy()
    }

    private inner class MoveAdapter : BaseAdapter() {
        override fun getCount() = moves.size
        override fun getItem(position: Int) = moves[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val tile = convertView as? FrameLayout ?: object : FrameLayout(this@MainActivity) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val width = View.MeasureSpec.getSize(widthMeasureSpec)
                    super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(
                        (width * 12f / 9f).toInt(), View.MeasureSpec.EXACTLY))
                }
            }.apply {
                background = roundedBackground(SURFACE)
                clipToOutline = true
                addView(ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(Color.rgb(37, 40, 48))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, FrameLayout.LayoutParams(-1, -1))
                addView(TextView(context).apply {
                    gravity = Gravity.BOTTOM
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    setShadowLayer(4f, 0f, 1f, Color.argb(180, 0, 0, 0))
                    setPadding(dp(10), dp(22), dp(10), dp(9))
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(
                            Color.TRANSPARENT,
                            Color.argb(185, 16, 17, 20),
                            Color.argb(235, 16, 17, 20),
                        )
                    )
                }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            }
            val move = getItem(position)
            (tile.getChildAt(0) as ImageView).setImageBitmap(thumbnails[move])
            (tile.getChildAt(1) as TextView).text = move.name
            return tile
        }
    }

    companion object {
        const val SOUND_PREFS = "soundboard"
        const val KEY_SOUND_ENABLED = "sound_enabled"
        private val BG_MAIN = Color.rgb(16, 17, 20)
        private val SURFACE = Color.rgb(29, 31, 37)
        private val SURFACE_ELEVATED = Color.rgb(42, 45, 55)
        private val DIVIDER = Color.rgb(43, 45, 52)
        private val ACCENT = Color.rgb(166, 180, 214)
        private val TEXT_MUTED = Color.rgb(154, 158, 170)
    }
}
