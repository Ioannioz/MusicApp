package com.example.myapplication.activites

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import androidx.core.content.ContextCompat
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Toast
import com.example.myapplication.util.ToastHelper
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.myapplication.R
import com.example.myapplication.adapter.QueueAdapter
import com.example.myapplication.adapter.QueueListItem
import com.example.myapplication.databinding.ActivityPlayerBinding
import com.example.myapplication.model.PlaylistManager
import com.example.myapplication.model.Song
import com.example.myapplication.service.AudioService
import com.frolo.waveformseekbar.WaveformSeekBar
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import java.util.Locale
import kotlin.random.Random

class PlayerActivity : AppCompatActivity() {
    private var audioService: AudioService? = null
    private var isBound = false
    private val player: ExoPlayer? get() = audioService?.player

    private lateinit var binding: ActivityPlayerBinding
    private var songList: List<Song> = mutableListOf()
    private var currentIndex = 0
    private var wasPlayingBeforeTracking = false
    private val handle = Handler(Looper.getMainLooper())

    private lateinit var queueBehavior: BottomSheetBehavior<LinearLayout>
    private var targetTopSpacerPx = 0
    private var isUserScrubbingPlayerMini = false
    private var queueAdapter: QueueAdapter? = null

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            updatePlayPauseButtonOnIcon()
            if (playbackState == Player.STATE_READY) {
                player?.let { p ->
                    binding.textDuration.text = formatTime((p.duration / 1000).toInt())
                    updateAllProgressViews(p.currentPosition, p.duration)
                }
                handle.postDelayed(updateRunnable, 0)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updatePlayPauseButtonOnIcon()
            updatePlayerMiniPlayerUI()
            handle.removeCallbacks(updateRunnable)
            if (isPlaying) {
                handle.post(updateRunnable)
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            updatePlayPauseButtonOnIcon()
            updateRepeatShuffleIcons()
            audioService?.getCurrentSong()?.let { updateUI(it) }
            refreshEmbeddedQueueData()
            updatePlayerMiniPlayerUI()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            updatePlayPauseButtonOnIcon()
            updateRepeatShuffleIcons()
            audioService?.getCurrentSong()?.let { updateUI(it) }
            refreshEmbeddedQueueData()
            updatePlayerMiniPlayerUI()
        }

        override fun onPlayerError(error: PlaybackException) {
            ToastHelper.showToast(this@PlayerActivity, "Error playing song: ${error.message}")
        }
    }

    private val stateListener = {
        runOnUiThread {
            updatePlayPauseButtonOnIcon()
            updateRepeatShuffleIcons()
            audioService?.getCurrentSong()?.let { updateUI(it) }
            refreshEmbeddedQueueData()
            updatePlayerMiniPlayerUI()

            if (player?.isPlaying == true) {
                handle.removeCallbacks(updateRunnable)
                handle.post(updateRunnable)
            }
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as AudioService.AudioBinder
            val srv = binder.getService()
            audioService = srv
            isBound = true

            srv.player?.addListener(playerListener)
            srv.addStateChangeListener(stateListener)

            val currentSong = srv.getCurrentSong()
            val isPlayingOrPrepared = srv.player?.let { it.playbackState != Player.STATE_IDLE } == true

            if (songList.isEmpty() && srv.getActiveList().isNotEmpty()) {
                songList = srv.getActiveList()
                currentIndex = srv.currentIndex
            } else if (songList.isEmpty() && srv.songList.isNotEmpty()) {
                songList = srv.songList
                currentIndex = srv.currentIndex
            }

            val targetSong = if (currentIndex in songList.indices) songList[currentIndex] else null
            val isSameSongPlaying = isPlayingOrPrepared && currentSong != null && targetSong != null && currentSong.id == targetSong.id

            if (!isSameSongPlaying && songList.isNotEmpty()) {
                srv.playNewList(songList, currentIndex)
            }

            val activeSong = srv.getCurrentSong() ?: targetSong
            if (activeSong != null) {
                updateUI(activeSong)
            }

            updatePlayPauseButtonOnIcon()
            updateRepeatShuffleIcons()
            refreshEmbeddedQueueData()
            updatePlayerMiniPlayerUI()

            srv.player?.let { p ->
                if (p.duration > 0) {
                    updateAllProgressViews(p.currentPosition, p.duration)
                }
            }

            handle.removeCallbacks(updateRunnable)
            handle.post(updateRunnable)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            audioService?.removeStateChangeListener(stateListener)
            audioService?.player?.removeListener(playerListener)
            audioService = null
            isBound = false
        }
    }

    private val updateRunnable = object : Runnable {
        override fun run() {
            player?.let { p ->
                val currentPosition = p.currentPosition
                val duration = p.duration
                if (duration > 0 && !isUserScrubbingPlayerMini) {
                    updateAllProgressViews(currentPosition, duration)
                }
                if (p.isPlaying) {
                    handle.postDelayed(this, 30)
                }
            }
        }
    }

    private fun updateAllProgressViews(currentPosition: Long, duration: Long) {
        if (duration <= 0) return
        val ratio = (currentPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

        binding.waveformSeekBar.setProgressInPercentage(ratio)
        binding.textElapsed.text = formatTime((currentPosition / 1000).toInt())
        binding.textDuration.text = formatTime((duration / 1000).toInt())

        if (!isUserScrubbingPlayerMini) {
            binding.playerMiniSeekBar.progress = (ratio * 1000).toInt()
            val seconds = (currentPosition / 1000).toInt()
            val minutes = seconds / 60
            val secs = seconds % 60
            binding.playerMiniTextElapsed.text = String.format(Locale.getDefault(), "%d:%02d", minutes, secs)
        }
    }

    private fun formatTime(seconds: Int): String {
        val minutes = seconds / 60
        val secs = seconds % 60
        return String.format(Locale.getDefault(), "%d:%02d", minutes, secs)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableEdgeToEdge()

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.miniPlayerLayoutPlayer.updateLayoutParams<CoordinatorLayout.LayoutParams> {
                topMargin = systemBars.top
            }
            val density = resources.displayMetrics.density
            targetTopSpacerPx = systemBars.top + (72 * density).toInt()
            insets
        }

        @Suppress("UNCHECKED_CAST", "DEPRECATION")
        val songs = intent.getSerializableExtra("songList") as? List<Song>
        currentIndex = intent.getIntExtra("position", 0)

        if (songs != null && songs.isNotEmpty()) {
            songList = songs
        }
        binding.waveformSeekBar.setWaveProgressColor(getColor(R.color.white))
        binding.waveformSeekBar.setWaveform(createWaveform())
        setupControls()
        setupEmbeddedQueueSheet()

        val serviceIntent = Intent(this, AudioService::class.java)
        startService(serviceIntent)
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE)

        com.example.myapplication.model.ThemeManager.addThemeChangeListener(themeChangeListener)
        applyAppTheme(com.example.myapplication.model.ThemeManager.getSelectedTheme(this))
    }

    private fun setupEmbeddedQueueSheet() {
        val sheet = binding.embeddedQueueSheet
        queueBehavior = BottomSheetBehavior.from(sheet)
        queueBehavior.peekHeight = 140
        queueBehavior.isHideable = false
        queueBehavior.state = BottomSheetBehavior.STATE_COLLAPSED

        binding.recyclerViewQueue.layoutManager = LinearLayoutManager(this)

        val queueItemTouchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            override fun getMovementFlags(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                val pos = viewHolder.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return makeMovementFlags(0, 0)

                val item = queueAdapter?.items?.getOrNull(pos)
                if (item !is QueueListItem.SongItem || queueAdapter?.isPlayingSong(item.song) == true) {
                    return makeMovementFlags(0, 0)
                }

                val dragFlags = ItemTouchHelper.UP or ItemTouchHelper.DOWN
                val swipeFlags = ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
                return makeMovementFlags(dragFlags, swipeFlags)
            }

            override fun canDropOver(
                recyclerView: RecyclerView,
                current: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                if (target.itemViewType != QueueAdapter.TYPE_SONG) return false
                val targetPos = target.bindingAdapterPosition
                if (targetPos == RecyclerView.NO_POSITION) return false

                val targetItem = queueAdapter?.items?.getOrNull(targetPos)
                if (targetItem is QueueListItem.SongItem && queueAdapter?.isPlayingSong(targetItem.song) == true) {
                    return false
                }

                return true
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val fromPos = viewHolder.bindingAdapterPosition
                val toPos = target.bindingAdapterPosition
                if (fromPos != RecyclerView.NO_POSITION && toPos != RecyclerView.NO_POSITION && fromPos != toPos) {
                    val fromItem = queueAdapter?.items?.getOrNull(fromPos)
                    val toItem = queueAdapter?.items?.getOrNull(toPos)
                    if (fromItem is QueueListItem.SongItem && toItem is QueueListItem.SongItem) {
                        if (queueAdapter?.isPlayingSong(fromItem.song) == false && queueAdapter?.isPlayingSong(toItem.song) == false) {
                            queueAdapter?.moveItem(fromPos, toPos)
                            return true
                        }
                    }
                }
                return false
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val pos = viewHolder.bindingAdapterPosition
                val item = queueAdapter?.items?.getOrNull(pos)
                if (item is QueueListItem.SongItem && pos != RecyclerView.NO_POSITION) {
                    val songToRemove = item.song
                    val srv = audioService
                    if (srv != null) {
                        val removedFromUserQueue = srv.userQueue.removeIf { it.id == songToRemove.id }
                        if (!removedFromUserQueue) {
                            (srv.songList as? MutableList)?.removeAll { it.id == songToRemove.id }
                            (srv.shuffledList as? MutableList)?.removeAll { it.id == songToRemove.id }
                        }
                        ToastHelper.showToast(this@PlayerActivity, "Removed \"${songToRemove.title ?: "Song"}\" from queue")
                        refreshEmbeddedQueueData()
                    }
                }
            }

            override fun onChildDraw(
                c: Canvas,
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE) {
                    val itemView = viewHolder.itemView
                    val itemWidth = itemView.width.toFloat()
                    val threshold40 = itemWidth * 0.40f
                    val absDX = Math.abs(dX)
                    val isPastThreshold = absDX >= threshold40

                    val theme = com.example.myapplication.model.ThemeManager.getSelectedTheme(this@PlayerActivity)
                    val themeCardColor = Color.parseColor(theme.cardColorHex)
                    val themeAccentColor = Color.parseColor(theme.accentColorHex)

                    val preThresholdColor = androidx.core.graphics.ColorUtils.blendARGB(themeCardColor, themeAccentColor, 0.25f)
                    val backgroundColor = if (isPastThreshold) Color.parseColor("#FF5252") else preThresholdColor

                    val deleteIcon = ContextCompat.getDrawable(this@PlayerActivity, R.drawable.baseline_delete_24)
                    val paint = Paint().apply {
                        color = backgroundColor
                    }

                    if (dX > 0) {
                        val background = RectF(
                            itemView.left.toFloat(),
                            itemView.top.toFloat(),
                            itemView.left.toFloat() + dX,
                            itemView.bottom.toFloat()
                        )
                        c.drawRect(background, paint)

                        deleteIcon?.let { icon ->
                            val margin = (itemView.height - icon.intrinsicHeight) / 2
                            val iconTop = itemView.top + margin
                            val iconBottom = iconTop + icon.intrinsicHeight
                            val iconLeft = itemView.left + margin
                            val iconRight = itemView.left + margin + icon.intrinsicWidth
                            icon.setBounds(iconLeft, iconTop, iconRight, iconBottom)
                            icon.draw(c)
                        }
                    } else if (dX < 0) {
                        val background = RectF(
                            itemView.right.toFloat() + dX,
                            itemView.top.toFloat(),
                            itemView.right.toFloat(),
                            itemView.bottom.toFloat()
                        )
                        c.drawRect(background, paint)

                        deleteIcon?.let { icon ->
                            val margin = (itemView.height - icon.intrinsicHeight) / 2
                            val iconTop = itemView.top + margin
                            val iconBottom = iconTop + icon.intrinsicHeight
                            val iconRight = itemView.right - margin
                            val iconLeft = itemView.right - margin - icon.intrinsicWidth
                            icon.setBounds(iconLeft, iconTop, iconRight, iconBottom)
                            icon.draw(c)
                        }
                    }
                }
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                updateQueueFromAdapter()
            }
        })
        queueItemTouchHelper.attachToRecyclerView(binding.recyclerViewQueue)

        binding.playerMiniBtnPrev.setOnClickListener {
            playPrevious()
        }

        binding.playerMiniBtnPlay.setOnClickListener {
            togglePlayPause()
        }

        binding.playerMiniBtnNext.setOnClickListener {
            playNext()
        }

        binding.playerMiniSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    player?.let { p ->
                        val duration = p.duration
                        if (duration > 0) {
                            val seekMs = (progress.toFloat() / 1000f * duration).toLong()
                            val progressRatio = progress.toFloat() / 1000f
                            binding.waveformSeekBar.setProgressInPercentage(progressRatio)
                            val seconds = (seekMs / 1000).toInt()
                            val minutes = seconds / 60
                            val secs = seconds % 60
                            binding.playerMiniTextElapsed.text = String.format(Locale.getDefault(), "%d:%02d", minutes, secs)
                            binding.textElapsed.text = String.format(Locale.getDefault(), "%d:%02d", minutes, secs)
                        }
                    }
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserScrubbingPlayerMini = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                player?.let { p ->
                    val duration = p.duration
                    if (duration > 0 && seekBar != null) {
                        val targetMs = (seekBar.progress.toFloat() / 1000f * duration).toLong()
                        p.seekTo(targetMs)
                        val progressRatio = seekBar.progress.toFloat() / 1000f
                        binding.waveformSeekBar.setProgressInPercentage(progressRatio)
                        binding.textElapsed.text = formatTime((targetMs / 1000).toInt())
                    }
                }
                handle.postDelayed({
                    isUserScrubbingPlayerMini = false
                }, 200)
            }
        })

        queueBehavior.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(bottomSheet: View, newState: Int) {
                if (newState == BottomSheetBehavior.STATE_EXPANDED) {
                    binding.miniPlayerLayoutPlayer.visibility = View.VISIBLE
                    binding.miniPlayerLayoutPlayer.alpha = 1.0f
                    updatePlayerMiniPlayerUI()
                    refreshEmbeddedQueueData()
                } else if (newState == BottomSheetBehavior.STATE_COLLAPSED) {
                    binding.miniPlayerLayoutPlayer.visibility = View.GONE
                    refreshEmbeddedQueueData()
                }
            }

            override fun onSlide(bottomSheet: View, slideOffset: Float) {
                val clampedOffset = slideOffset.coerceIn(0f, 1f)

                if (targetTopSpacerPx > 0) {
                    val spacerHeight = (targetTopSpacerPx * clampedOffset).toInt()
                    if (binding.sheetTopSpacer.height != spacerHeight) {
                        binding.sheetTopSpacer.updateLayoutParams<LinearLayout.LayoutParams> {
                            height = spacerHeight
                        }
                    }
                }

                if (clampedOffset > 0.7f) {
                    binding.miniPlayerLayoutPlayer.visibility = View.VISIBLE
                    binding.miniPlayerLayoutPlayer.alpha = (clampedOffset - 0.7f) / 0.3f
                    updatePlayerMiniPlayerUI()
                } else {
                    binding.miniPlayerLayoutPlayer.visibility = View.GONE
                }
            }
        })

        refreshEmbeddedQueueData()
    }

    private fun updatePlayerMiniPlayerUI() {
        val srv = audioService ?: return
        val currentSong = srv.getCurrentSong() ?: return
        val p = srv.player

        val newTitle = currentSong.title ?: "Unknown Song"
        if (binding.playerMiniTitle.text != newTitle) {
            binding.playerMiniTitle.text = newTitle
            binding.playerMiniTitle.isSelected = true
        } else if (!binding.playerMiniTitle.isSelected) {
            binding.playerMiniTitle.isSelected = true
        }
        binding.playerMiniArtist.text = currentSong.artist ?: "Unknown Artist"

        val isPlaying = p?.let { it.isPlaying || (it.playWhenReady && it.playbackState != Player.STATE_ENDED) } == true
        binding.playerMiniBtnPlay.setImageResource(
            if (isPlaying) R.drawable.baseline_pause_24 else R.drawable.baseline_play_arrow_24
        )

        if (p != null && p.duration > 0 && !isUserScrubbingPlayerMini) {
            updateAllProgressViews(p.currentPosition, p.duration)
        }

        Glide.with(this)
            .load(currentSong.getAlbumArtTarget(this))
            .centerCrop()
            .placeholder(R.drawable.baseline_music_note_24)
            .error(R.drawable.baseline_music_note_24)
            .into(binding.playerMiniAlbumArt)
    }

    private fun refreshEmbeddedQueueData() {
        val srv = audioService ?: return
        val activeList = srv.getActiveList()
        val currentSong = srv.getCurrentSong()

        val sourceName = intent.getStringExtra("playlistName") ?: "Device Files"
        val queueItems = mutableListOf<QueueListItem>()
        var totalSongsCount = 0

        // 1. Now Playing Section (YouTube Music Style)
        if (currentSong != null) {
            queueItems.add(QueueListItem.DividerItem("Now Playing"))
            queueItems.add(QueueListItem.SongItem(currentSong))
            totalSongsCount++
        }

        // 2. User Queue (Manually added songs)
        if (srv.userQueue.isNotEmpty()) {
            queueItems.add(QueueListItem.DividerItem("From User Queue"))
            srv.userQueue.forEach {
                queueItems.add(QueueListItem.SongItem(it))
                totalSongsCount++
            }
        }

        // 3. Up Next Section
        if (activeList.isNotEmpty() && srv.currentIndex in activeList.indices) {
            queueItems.add(QueueListItem.DividerItem("Up Next • $sourceName"))
            val currIdx = srv.currentIndex

            for (i in (currIdx + 1) until activeList.size) {
                queueItems.add(QueueListItem.SongItem(activeList[i]))
                totalSongsCount++
            }

            for (i in 0 until currIdx) {
                queueItems.add(QueueListItem.SongItem(activeList[i]))
                totalSongsCount++
            }
        } else if (activeList.isNotEmpty()) {
            queueItems.add(QueueListItem.DividerItem("Up Next • $sourceName"))
            activeList.forEach {
                if (it.id != currentSong?.id) {
                    queueItems.add(QueueListItem.SongItem(it))
                    totalSongsCount++
                }
            }
        }

        binding.textQueueCount.text = if (totalSongsCount == 1) "1 Song" else "$totalSongsCount Songs"

        if (queueAdapter == null) {
            queueAdapter = QueueAdapter(queueItems, currentSong?.id, object : QueueAdapter.OnQueueItemClickListener {
                override fun onQueueItemClick(song: Song) {
                    queueBehavior.state = BottomSheetBehavior.STATE_COLLAPSED
                    val targetIndex = activeList.indexOfFirst { it.id == song.id }
                    if (targetIndex != -1) {
                        srv.playSongAtIndex(targetIndex)
                        updateUI(song)
                    } else {
                        srv.playSingleSong(song)
                        updateUI(song)
                    }
                    refreshEmbeddedQueueData()
                }
            })
            binding.recyclerViewQueue.adapter = queueAdapter
        } else {
            queueAdapter?.updateData(queueItems, currentSong?.id)
        }
    }

    private fun updateQueueFromAdapter() {
        val adapter = queueAdapter ?: return
        val srv = audioService ?: return
        val items = adapter.items

        val userQueueSongs = mutableListOf<Song>()
        val activeSongs = mutableListOf<Song>()

        var foundDivider = false
        for (item in items) {
            if (item is QueueListItem.DividerItem) {
                foundDivider = true
                continue
            }
            if (item is QueueListItem.SongItem) {
                if (srv.userQueue.isNotEmpty() && !foundDivider) {
                    userQueueSongs.add(item.song)
                } else {
                    activeSongs.add(item.song)
                }
            }
        }

        if (srv.userQueue.isNotEmpty()) {
            srv.userQueue.clear()
            srv.userQueue.addAll(userQueueSongs)
        }

        if (activeSongs.isNotEmpty()) {
            val currentSong = srv.getCurrentSong()
            if (srv.isShuffle && srv.shuffledList.isNotEmpty()) {
                srv.shuffledList.clear()
                srv.shuffledList.addAll(activeSongs)
                if (currentSong != null) {
                    val newIdx = srv.shuffledList.indexOfFirst { it.id == currentSong.id }
                    if (newIdx != -1) {
                        srv.currentIndex = newIdx
                    }
                }
            } else if (srv.songList.isNotEmpty()) {
                (srv.songList as? MutableList)?.let { list ->
                    list.clear()
                    list.addAll(activeSongs)
                }
                if (currentSong != null) {
                    val newIdx = srv.songList.indexOfFirst { it.id == currentSong.id }
                    if (newIdx != -1) {
                        srv.currentIndex = newIdx
                    }
                }
            }
        }
    }

    private fun setupControls() {
        binding.apply {
            backBtn.setOnClickListener { finish() }
            btnLyricsContainer.setOnClickListener { showLyricsDialog() }
            btnLyrics.setOnClickListener { showLyricsDialog() }
            favBtn.setOnClickListener {
                val song = audioService?.getCurrentSong() ?: songList.getOrNull(currentIndex) ?: return@setOnClickListener
                val isLiked = PlaylistManager.toggleLikeSong(this@PlayerActivity, song.id)
                updateFavoriteButton(song)
                val msg = if (isLiked) "Added to Favorites" else "Removed from Favorites"
                ToastHelper.showToast(this@PlayerActivity, msg)
            }
            buttonPlay.setOnClickListener { togglePlayPause() }
            buttonNext.setOnClickListener { playNext() }
            buttonPrev.setOnClickListener { playPrevious() }
            ButtonSuffle.setOnClickListener { toggleShuffle() }
            buttonRepeat.setOnClickListener { toggleRepeat() }
            waveformSeekBar.setCallback(object : WaveformSeekBar.Callback {
                override fun onProgressChanged(
                    seekBar: WaveformSeekBar?,
                    percent: Float,
                    fromUser: Boolean
                ) {
                    if (fromUser) {
                        player?.let { p ->
                            val duration = p.duration
                            if (duration > 0) {
                                val seekpos = (percent * duration).toLong()
                                p.seekTo(seekpos)
                                binding.playerMiniSeekBar.progress = (percent * 1000).toInt()
                                val seconds = (seekpos / 1000).toInt()
                                val minutes = seconds / 60
                                val secs = seconds % 60
                                binding.playerMiniTextElapsed.text = String.format(Locale.getDefault(), "%d:%02d", minutes, secs)
                                textElapsed.text = formatTime((seekpos / 1000).toInt())
                            }
                        }
                    }
                }

                override fun onStartTrackingTouch(seekBar: WaveformSeekBar?) {
                    wasPlayingBeforeTracking = player?.isPlaying == true
                    player?.pause()
                    handle.removeCallbacks(updateRunnable)
                    updatePlayPauseButtonOnIcon()
                }

                override fun onStopTrackingTouch(seekBar: WaveformSeekBar?) {
                    if (wasPlayingBeforeTracking) {
                        player?.play()
                        handle.postDelayed(updateRunnable, 0)
                    }
                    updatePlayPauseButtonOnIcon()
                }
            })
        }
    }

    private fun togglePlayPause() {
        audioService?.togglePlayPause()
        updatePlayPauseButtonOnIcon()
        updatePlayerMiniPlayerUI()
        refreshEmbeddedQueueData()

        handle.removeCallbacks(updateRunnable)
        if (player?.isPlaying == true) {
            handle.post(updateRunnable)
        }
    }

    private fun toggleRepeat() {
        audioService?.toggleRepeat()
        updateRepeatShuffleIcons()
    }

    private fun toggleShuffle() {
        audioService?.toggleShuffle()
        updateRepeatShuffleIcons()
        refreshEmbeddedQueueData()
        updatePlayerMiniPlayerUI()
    }

    private fun updateRepeatShuffleIcons() {
        val srv = audioService ?: return
        val theme = com.example.myapplication.model.ThemeManager.getSelectedTheme(this)
        val accentColor = android.graphics.Color.parseColor(theme.accentColorHex)
        val isLightAccent = theme.accentColorHex.equals("#FFFFFF", ignoreCase = true) || theme.accentColorHex.equals("#DBD8E3", ignoreCase = true)
        val activeIconTint = if (isLightAccent) android.graphics.Color.BLACK else android.graphics.Color.WHITE

        if (srv.isRepeat) {
            binding.buttonRepeat.setBackgroundResource(R.drawable.circle_white_bg)
            binding.buttonRepeat.backgroundTintList = android.content.res.ColorStateList.valueOf(accentColor)
            binding.buttonRepeat.setColorFilter(activeIconTint, PorterDuff.Mode.SRC_IN)
        } else {
            binding.buttonRepeat.background = null
            binding.buttonRepeat.clearColorFilter()
        }

        if (srv.isShuffle) {
            binding.ButtonSuffle.setBackgroundResource(R.drawable.circle_white_bg)
            binding.ButtonSuffle.backgroundTintList = android.content.res.ColorStateList.valueOf(accentColor)
            binding.ButtonSuffle.setColorFilter(activeIconTint, PorterDuff.Mode.SRC_IN)
        } else {
            binding.ButtonSuffle.background = null
            binding.ButtonSuffle.clearColorFilter()
        }
    }

    private fun updateUI(song: Song) {
        val newTitle = song.title ?: ""
        if (binding.textTitle1.text != newTitle) {
            binding.textTitle1.text = newTitle
            binding.textTitle1.isSelected = true
        }
        binding.textArtist.text = song.artist ?: ""
        title = song.title

        updateFavoriteButton(song)

        val albumArtTarget = song.getAlbumArtTarget(this)

        Glide.with(this)
            .asBitmap()
            .load(albumArtTarget)
            .centerCrop()
            .placeholder(R.drawable.baseline_music_note_24)
            .error(R.drawable.baseline_music_note_24)
            .into(binding.imageAlbumArtPlayer)

        updatePlayerMiniPlayerUI()
    }

    private fun updateFavoriteButton(song: Song) {
        val isLiked = PlaylistManager.isSongLiked(this, song.id)
        if (isLiked) {
            binding.favBtn.setImageResource(R.drawable.baseline_favorite_24)
            binding.favBtn.setColorFilter(android.graphics.Color.WHITE, PorterDuff.Mode.SRC_IN)
        } else {
            binding.favBtn.setImageResource(R.drawable.baseline_favorite_border_24)
            binding.favBtn.setColorFilter(android.graphics.Color.WHITE, PorterDuff.Mode.SRC_IN)
        }
    }

    private fun createWaveform(): IntArray {
        val random = Random(System.currentTimeMillis())
        return IntArray(120) { 5 + random.nextInt(50) }
    }

    private fun updatePlayPauseButtonOnIcon() {
        val isPlaying = player?.let { it.isPlaying || (it.playWhenReady && it.playbackState != Player.STATE_ENDED) } == true
        binding.buttonPlay.setImageResource(
            if (isPlaying) R.drawable.baseline_pause_24 else R.drawable.baseline_play_arrow_24
        )
        updatePlayerMiniPlayerUI()
    }

    private fun playNext() {
        audioService?.playNext()
        audioService?.getCurrentSong()?.let { updateUI(it) }
        refreshEmbeddedQueueData()
        updatePlayerMiniPlayerUI()
    }

    override fun onResume() {
        super.onResume()
        if (isBound) {
            audioService?.player?.let { p ->
                if (p.duration > 0) {
                    updateAllProgressViews(p.currentPosition, p.duration)
                }
            }
            handle.removeCallbacks(updateRunnable)
            handle.post(updateRunnable)
        }
    }

    private fun playPrevious() {
        audioService?.playPrevious()
        audioService?.getCurrentSong()?.let { updateUI(it) }
        refreshEmbeddedQueueData()
        updatePlayerMiniPlayerUI()
    }

    private val themeChangeListener: (com.example.myapplication.model.AppTheme) -> Unit = { theme ->
        runOnUiThread {
            applyAppTheme(theme)
        }
    }

    private fun applyAppTheme(theme: com.example.myapplication.model.AppTheme) {
        val bgColor = android.graphics.Color.parseColor(theme.bgColorHex)
        val cardColor = android.graphics.Color.parseColor(theme.cardColorHex)
        val accentColor = android.graphics.Color.parseColor(theme.accentColorHex)

        val isLightAccent = theme.accentColorHex.equals("#FFFFFF", ignoreCase = true) || theme.accentColorHex.equals("#DBD8E3", ignoreCase = true)
        val playIconTint = if (isLightAccent) android.graphics.Color.BLACK else android.graphics.Color.WHITE

        binding.PlayerRoot.setBackgroundColor(bgColor)
        binding.miniPlayerLayoutPlayer.setBackgroundColor(cardColor)
        binding.embeddedQueueSheet.setBackgroundColor(cardColor)
        binding.waveformSeekBar.setWaveProgressColor(accentColor)

        binding.btnLyrics.setTextColor(accentColor)
        binding.imgLyricsArrow.setColorFilter(accentColor)
        binding.buttonPlay.backgroundTintList = android.content.res.ColorStateList.valueOf(accentColor)
        binding.buttonPlay.setColorFilter(playIconTint)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.statusBarColor = bgColor
            window.navigationBarColor = bgColor
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        @Suppress("UNCHECKED_CAST", "DEPRECATION")
        val songs = intent.getSerializableExtra("songList") as? List<Song>
        val pos = intent.getIntExtra("position", 0)
        if (songs != null && songs.isNotEmpty()) {
            songList = songs
            currentIndex = pos
            audioService?.getCurrentSong()?.let { updateUI(it) }
            refreshEmbeddedQueueData()
            updatePlayerMiniPlayerUI()
        }
    }

    private fun showLyricsDialog() {
        val currentSong = audioService?.getCurrentSong() ?: songList.getOrNull(currentIndex) ?: return
        val title = currentSong.title ?: "Unknown Song"
        val artist = currentSong.artist ?: "Unknown Artist"

        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.dialog_lyrics, null)

        dialog.setContentView(view)
        dialog.behavior.isDraggable = false
        dialog.setCanceledOnTouchOutside(true)

        val titleText = view.findViewById<android.widget.TextView>(R.id.textLyricsTitle)
        val artistText = view.findViewById<android.widget.TextView>(R.id.textLyricsArtist)
        val progressBar = view.findViewById<android.widget.ProgressBar>(R.id.progressLyricsLoading)
        val timingControls = view.findViewById<android.widget.LinearLayout>(R.id.layoutTimingControls)
        val btnMinus = view.findViewById<android.widget.Button>(R.id.btnOffsetMinus)
        val btnPlus = view.findViewById<android.widget.Button>(R.id.btnOffsetPlus)
        val textOffset = view.findViewById<android.widget.TextView>(R.id.textOffsetValue)

        val recyclerLive = view.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recyclerLiveLyrics)
        val scrollFixed = view.findViewById<android.widget.ScrollView>(R.id.scrollFixedLyrics)
        val textFixed = view.findViewById<android.widget.TextView>(R.id.textFixedLyricsContent)

        val btnModeLive = view.findViewById<android.widget.Button>(R.id.btnModeLive)
        val btnModeFixed = view.findViewById<android.widget.Button>(R.id.btnModeFixed)

        titleText.text = title
        artistText.text = artist

        val currentTheme = com.example.myapplication.model.ThemeManager.getSelectedTheme(this)
        val accentColor = Color.parseColor(currentTheme.accentColorHex)
        progressBar.indeterminateTintList = android.content.res.ColorStateList.valueOf(accentColor)

        com.example.myapplication.util.DialogThemeHelper.stylePrimaryButton(btnModeLive, this)
        com.example.myapplication.util.DialogThemeHelper.styleSecondaryButton(btnModeFixed, this)
        com.example.myapplication.util.DialogThemeHelper.styleSecondaryButton(btnMinus, this)
        com.example.myapplication.util.DialogThemeHelper.styleSecondaryButton(btnPlus, this)
        com.example.myapplication.util.DialogThemeHelper.styleDialogView(view, this)
        com.example.myapplication.util.DialogThemeHelper.removeDialogWindowBorders(dialog)

        val lrcPrefs = getSharedPreferences("lrc_offset_prefs", Context.MODE_PRIVATE)
        var userOffsetMs = lrcPrefs.getLong("offset_${currentSong.id}", 0L)

        val updateOffsetText = {
            val sec = userOffsetMs / 1000.0
            textOffset.text = String.format(Locale.getDefault(), "Offset: %+.1fs", sec)
        }
        updateOffsetText()

        btnMinus.setOnClickListener {
            userOffsetMs -= 500L
            lrcPrefs.edit().putLong("offset_${currentSong.id}", userOffsetMs).apply()
            updateOffsetText()
        }

        btnPlus.setOnClickListener {
            userOffsetMs += 500L
            lrcPrefs.edit().putLong("offset_${currentSong.id}", userOffsetMs).apply()
            updateOffsetText()
        }

        val lrcLines = mutableListOf<com.example.myapplication.adapter.LrcLine>()
        val lrcAdapter = com.example.myapplication.adapter.SyncedLrcAdapter(lrcLines, currentTheme.accentColorHex) { line ->
            player?.seekTo((line.timeMs + userOffsetMs).coerceAtLeast(0L))
        }

        recyclerLive.layoutManager = LinearLayoutManager(this)
        (recyclerLive.itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)?.supportsChangeAnimations = false
        recyclerLive.adapter = lrcAdapter

        var isLiveMode = true
        val switchMode = { live: Boolean ->
            isLiveMode = live
            if (live) {
                recyclerLive.visibility = android.view.View.VISIBLE
                scrollFixed.visibility = android.view.View.GONE
                timingControls.visibility = android.view.View.VISIBLE
                com.example.myapplication.util.DialogThemeHelper.stylePrimaryButton(btnModeLive, this)
                com.example.myapplication.util.DialogThemeHelper.styleSecondaryButton(btnModeFixed, this)
            } else {
                recyclerLive.visibility = android.view.View.GONE
                scrollFixed.visibility = android.view.View.VISIBLE
                timingControls.visibility = android.view.View.GONE
                com.example.myapplication.util.DialogThemeHelper.styleSecondaryButton(btnModeLive, this)
                com.example.myapplication.util.DialogThemeHelper.stylePrimaryButton(btnModeFixed, this)
            }
        }

        btnModeLive.setOnClickListener { switchMode(true) }
        btnModeFixed.setOnClickListener { switchMode(false) }

        val syncHandler = Handler(Looper.getMainLooper())
        val syncRunnable = object : Runnable {
            override fun run() {
                if (isLiveMode && player?.isPlaying == true && lrcLines.isNotEmpty()) {
                    val currentPos = player?.currentPosition ?: 0L
                    val targetTime = currentPos - userOffsetMs
                    val activeIdx = lrcLines.indexOfLast { it.timeMs <= targetTime }
                    if (lrcAdapter.setActiveIndex(activeIdx) && activeIdx >= 0) {
                        val centerScroller = object : androidx.recyclerview.widget.LinearSmoothScroller(this@PlayerActivity) {
                            override fun calculateDtToFit(viewStart: Int, viewEnd: Int, boxStart: Int, boxEnd: Int, snapPreference: Int): Int {
                                return (boxStart + (boxEnd - boxStart) / 2) - (viewStart + (viewEnd - viewStart) / 2)
                            }
                            override fun calculateSpeedPerPixel(displayMetrics: android.util.DisplayMetrics): Float {
                                return 120f / displayMetrics.densityDpi
                            }
                        }
                        centerScroller.targetPosition = activeIdx
                        recyclerLive.layoutManager?.startSmoothScroll(centerScroller)
                    }
                }
                syncHandler.postDelayed(this, 150)
            }
        }

        dialog.setOnDismissListener {
            syncHandler.removeCallbacks(syncRunnable)
        }

        progressBar.visibility = android.view.View.VISIBLE
        dialog.show()

        Thread {
            val (parsedLines, plainText) = fetchSyncedAndPlainLyrics(title, artist)
            runOnUiThread {
                progressBar.visibility = android.view.View.GONE
                textFixed.text = if (!plainText.isNullOrEmpty()) plainText else "No lyrics found online for this song."

                if (parsedLines.isNotEmpty()) {
                    lrcLines.clear()
                    lrcLines.addAll(parsedLines)
                    lrcAdapter.updateData(lrcLines, currentTheme.accentColorHex)
                    switchMode(true)
                    syncHandler.post(syncRunnable)
                } else {
                    switchMode(false)
                }
            }
        }.start()
    }

    private fun fetchSyncedAndPlainLyrics(title: String, artist: String): Pair<List<com.example.myapplication.adapter.LrcLine>, String?> {
        try {
            val cleanTitle = title.replace(Regex("(?i)\\(.*?\\)|\\[.*?\\]"), "").trim()
            val cleanArtist = if (artist.contains(",")) artist.substringBefore(",") else artist.trim()

            val encodedArtist = java.net.URLEncoder.encode(cleanArtist, "UTF-8")
            val encodedTitle = java.net.URLEncoder.encode(cleanTitle, "UTF-8")

            // Source 1: LRCLIB API
            try {
                val lrclibUrl = "https://lrclib.net/api/get?artist_name=$encodedArtist&track_name=$encodedTitle"
                val conn = java.net.URL(lrclibUrl).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                conn.requestMethod = "GET"

                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().readText()
                    val jsonObj = org.json.JSONObject(body)
                    val syncedStr = jsonObj.optString("syncedLyrics", "")
                    val plainStr = jsonObj.optString("plainLyrics", "")

                    val parsed = parseLrcString(syncedStr)
                    if (parsed.isNotEmpty()) {
                        val plain = if (plainStr.isNotEmpty()) plainStr else parsed.joinToString("\n") { it.text }
                        return Pair(parsed, plain)
                    }
                    if (plainStr.isNotEmpty()) {
                        return Pair(emptyList(), plainStr)
                    }
                }
            } catch (_: Exception) {}

            // Source 2: Lyrics.ovh API
            try {
                val ovhUrl = "https://api.lyrics.ovh/v1/$encodedArtist/$encodedTitle"
                val conn = java.net.URL(ovhUrl).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                conn.requestMethod = "GET"

                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().readText()
                    val jsonObj = org.json.JSONObject(body)
                    val lyrics = jsonObj.optString("lyrics", "")
                    if (lyrics.isNotEmpty()) {
                        val parsed = parseLrcString(lyrics)
                        return Pair(parsed, lyrics.trim())
                    }
                }
            } catch (_: Exception) {}
        } catch (_: Exception) {}

        return Pair(emptyList(), null)
    }

    private fun parseLrcString(lrcText: String): List<com.example.myapplication.adapter.LrcLine> {
        if (lrcText.isEmpty()) return emptyList()
        val rawList = mutableListOf<com.example.myapplication.adapter.LrcLine>()
        val regex = Regex("\\[(\\d+):(\\d+(?:\\.\\d+)?)\\](.*)")

        lrcText.lines().forEach { line ->
            val match = regex.find(line.trim())
            if (match != null) {
                val mins = match.groupValues[1].toLongOrNull() ?: 0L
                val secs = match.groupValues[2].toDoubleOrNull() ?: 0.0
                val text = match.groupValues[3].trim()
                val totalMs = (mins * 60 * 1000) + (secs * 1000).toLong()
                if (text.isNotEmpty()) {
                    rawList.add(com.example.myapplication.adapter.LrcLine(totalMs, text))
                }
            }
        }
        val sorted = rawList.sortedBy { it.timeMs }
        if (sorted.isEmpty()) return emptyList()

        val result = mutableListOf<com.example.myapplication.adapter.LrcLine>()

        // Insert intro beat note only if song intro is longer than 8 seconds
        if (sorted.first().timeMs > 8000L) {
            result.add(com.example.myapplication.adapter.LrcLine(0L, "♪ ♫ ♪", isInstrumentalBeat = true))
        }

        for (i in 0 until sorted.size - 1) {
            val current = sorted[i]
            val next = sorted[i + 1]
            result.add(current)
            // Insert instrumental note ONLY during long 10+ second gaps or solos
            if ((next.timeMs - current.timeMs) > 10000L) {
                val beatTime = current.timeMs + 3000L
                result.add(com.example.myapplication.adapter.LrcLine(beatTime, "♪ ♫ ♪", isInstrumentalBeat = true))
            }
        }
        result.add(sorted.last())
        return result
    }

    override fun onDestroy() {
        super.onDestroy()
        com.example.myapplication.model.ThemeManager.removeThemeChangeListener(themeChangeListener)
        handle.removeCallbacks(updateRunnable)
        if (isBound) {
            audioService?.removeStateChangeListener(stateListener)
            audioService?.player?.removeListener(playerListener)
            unbindService(serviceConnection)
            isBound = false
        }
    }
}
