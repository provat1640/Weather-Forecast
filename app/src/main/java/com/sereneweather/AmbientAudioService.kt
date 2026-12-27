package com.sereneweather

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import kotlin.math.PI
import kotlin.math.sin

class AmbientAudioService : Service() {
    companion object {
        const val ACTION_RESUME = "com.sereneweather.action.RESUME_AUDIO"
        const val ACTION_PAUSE = "com.sereneweather.action.PAUSE_AUDIO"
        const val ACTION_STOP = "com.sereneweather.action.STOP_AUDIO"
        const val ACTION_SET_SOUND = "com.sereneweather.action.SET_SOUND"
        const val EXTRA_SOUND = "sound_profile"
        private const val CHANNEL_ID = "zen_playback"
        private const val NOTIFICATION_ID = 42
        private const val PREFS = "zen_playback"
        private const val KEY_SOUND = "sound"
        private const val KEY_RESUME = "resume"

        fun command(context: android.content.Context, action: String, sound: String? = null) {
            val intent = Intent(context, AmbientAudioService::class.java).setAction(action)
            if (sound != null) intent.putExtra(EXTRA_SOUND, sound)
            if (action == ACTION_SET_SOUND || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) context.startService(intent)
            else context.startForegroundService(intent)
        }
    }

    inner class LocalBinder : Binder() {
        fun service() = this@AmbientAudioService
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var audioManager: AudioManager
    private lateinit var mediaSession: MediaSession
    private var focusRequest: AudioFocusRequest? = null
    private var stateListener: ((Boolean, String) -> Unit)? = null
    @Volatile private var soundscape = "Forest"
    @Volatile private var playing = false
    @Volatile private var wantsPlayback = false
    @Volatile private var workerActive = false
    private var audioTrack: AudioTrack? = null
    private var worker: Thread? = null

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                audioTrack?.setVolume(1f)
                if (wantsPlayback) startOutput()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> audioTrack?.setVolume(.2f)
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pauseOutput(userInitiated = false)
            AudioManager.AUDIOFOCUS_LOSS -> {
                wantsPlayback = false
                persistState()
                stopPlayback()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
        soundscape = preferences.getString(KEY_SOUND, "Forest") ?: "Forest"
        wantsPlayback = preferences.getBoolean(KEY_RESUME, false)
        createNotificationChannel()
        mediaSession = MediaSession(this, "SereinZen").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resumePlayback(soundscape)
                override fun onPause() = pauseOutput(userInitiated = true)
                override fun onStop() = stopPlayback()
            })
            isActive = true
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RESUME -> resumePlayback(intent.getStringExtra(EXTRA_SOUND) ?: soundscape)
            ACTION_PAUSE -> if (audioTrack != null || wantsPlayback) pauseOutput(userInitiated = true) else stopSelf(startId)
            ACTION_STOP -> stopPlayback()
            ACTION_SET_SOUND -> {
                soundscape = intent.getStringExtra(EXTRA_SOUND) ?: soundscape
                persistState()
                publishState()
                if (playing || wantsPlayback || audioTrack != null) updateNotification() else stopSelf(startId)
            }
            null -> if (wantsPlayback) resumePlayback(soundscape) else stopSelf(startId)
        }
        return if (wantsPlayback) START_STICKY else START_NOT_STICKY
    }

    fun setStateListener(listener: ((Boolean, String) -> Unit)?) {
        stateListener = listener
        listener?.invoke(playing, soundscape)
    }

    private fun resumePlayback(sound: String) {
        soundscape = sound
        wantsPlayback = true
        persistState()
        startForeground(NOTIFICATION_ID, buildNotification())
        if (!requestAudioFocus()) {
            wantsPlayback = false
            persistState()
            playing = false
            updateNotification()
            publishState()
            return
        }
        startOutput()
    }

    private fun requestAudioFocus(): Boolean {
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(audioAttributes)
            .setOnAudioFocusChangeListener(focusListener, mainHandler)
            .build()
            .also { focusRequest = it }
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun startOutput() {
        val track = audioTrack ?: createAudioTrack() ?: run {
            wantsPlayback = false
            persistState()
            abandonAudioFocus()
            publishState()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        audioTrack = track
        if (worker?.isAlive != true) startWorker(track)
        runCatching { track.play() }
        playing = true
        updatePlaybackState()
        updateNotification()
        publishState()
    }

    private fun createAudioTrack(): AudioTrack? {
        val sampleRate = 22_050
        val minBytes = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(audioAttributes)
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(minBytes, 4096))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: return null
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            return null
        }
        return track
    }

    private fun startWorker(track: AudioTrack) {
        workerActive = true
        worker = Thread {
            val sampleRate = 22_050
            val block = ShortArray(1024)
            var sample = 0L
            val roots = doubleArrayOf(110.0, 130.81, 98.0, 116.54)
            while (workerActive) {
                if (!playing) {
                    try {
                        Thread.sleep(80)
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                }
                val chord = roots[((sample / (sampleRate * 24L)) % roots.size).toInt()]
                for (i in block.indices) {
                    val t = sample.toDouble() / sampleRate
                    val mode = soundscape
                    val slowBreath = .72 + .28 * sin(2 * PI * t / if (mode == "Ocean") 17.0 else 11.0)
                    val padLevel = if (mode == "Rain") .07 else .20
                    val airLevel = when (mode) { "Rain" -> .075; "Ocean" -> .045; else -> .018 }
                    val pad = sin(2 * PI * chord * t) * padLevel + sin(2 * PI * chord * 1.5 * t) * padLevel * .38 + sin(2 * PI * chord * 2.0 * t) * padLevel * .17
                    val air = (Math.random() - .5) * airLevel
                    block[i] = ((pad * slowBreath + air) * Short.MAX_VALUE).toInt().toShort()
                    sample++
                }
                val result = runCatching { track.write(block, 0, block.size) }.getOrDefault(AudioTrack.ERROR_INVALID_OPERATION)
                if (result < 0) {
                    mainHandler.post { if (audioTrack === track) handleAudioFailure() }
                    break
                }
            }
        }.also { it.name = "SereinAmbientAudio"; it.start() }
    }

    private fun pauseOutput(userInitiated: Boolean) {
        if (userInitiated) {
            wantsPlayback = false
            persistState()
            abandonAudioFocus()
        }
        playing = false
        runCatching { audioTrack?.pause() }
        updatePlaybackState()
        updateNotification()
        publishState()
    }

    private fun stopPlayback() {
        wantsPlayback = false
        playing = false
        workerActive = false
        val track = audioTrack
        runCatching { track?.pause(); track?.flush(); track?.stop() }
        worker?.interrupt()
        if (worker !== Thread.currentThread()) runCatching { worker?.join(400) }
        worker = null
        runCatching { track?.release() }
        audioTrack = null
        persistState()
        abandonAudioFocus()
        updatePlaybackState()
        publishState()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun handleAudioFailure() {
        wantsPlayback = false
        stopPlayback()
    }

    private fun abandonAudioFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private fun persistState() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_SOUND, soundscape)
            .putBoolean(KEY_RESUME, wantsPlayback)
            .apply()
    }

    private fun publishState() {
        stateListener?.invoke(playing, soundscape)
    }

    private fun updatePlaybackState() {
        val state = if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val action = if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY
        mediaSession.setPlaybackState(PlaybackState.Builder().setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (playing) 1f else 0f).setActions(action or PlaybackState.ACTION_STOP).build())
        mediaSession.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Quiet $soundscape").build())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Zen playback", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Playback controls for Serein's ambient audio"
                }
            )
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val action = if (playing) ACTION_PAUSE else ACTION_RESUME
        val actionTitle = if (playing) "Pause" else "Resume"
        val actionIcon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val actionIntent = servicePendingIntent(action, 101)
        val stopIntent = servicePendingIntent(ACTION_STOP, 102)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Serein · Quiet $soundscape")
            .setContentText(if (playing) "Ambient audio is playing" else "Ambient audio is paused")
            .setContentIntent(openIntent)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(actionIcon, actionTitle, actionIntent).build())
            .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent).build())
            .setStyle(Notification.MediaStyle().setMediaSession(mediaSession.sessionToken).setShowActionsInCompactView(0, 1))
            .build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int) = PendingIntent.getService(
        this,
        requestCode,
        Intent(this, AmbientAudioService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun updateNotification() {
        if (playing || wantsPlayback || audioTrack != null) {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
        }
    }

    override fun onDestroy() {
        workerActive = false
        playing = false
        val track = audioTrack
        runCatching { track?.pause(); track?.flush(); track?.stop() }
        worker?.interrupt()
        if (worker !== Thread.currentThread()) runCatching { worker?.join(400) }
        runCatching { track?.release() }
        audioTrack = null
        worker = null
        abandonAudioFocus()
        mediaSession.release()
        super.onDestroy()
    }
}