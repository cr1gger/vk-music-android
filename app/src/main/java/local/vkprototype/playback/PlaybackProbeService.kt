package local.vkprototype.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import local.vkprototype.R
import local.vkprototype.ui.MainActivity
import local.vkprototype.vkweb.VkPlayerCommand
import local.vkprototype.vkweb.VkPlayerControls
import local.vkprototype.vkweb.VkWebSession

internal class PlaybackProbeService : Service() {
    inner class LocalBinder : Binder() {
        val service: PlaybackProbeService get() = this@PlaybackProbeService
    }

    private val binder = LocalBinder()
    private val handler = Handler(Looper.getMainLooper())
    private var mediaSession: MediaSession? = null
    private var controls: VkPlayerControls? = null
    private val refreshControls = object : Runnable {
        override fun run() {
            val owner = mediaSession ?: return
            val web = session
            if (web != null) {
                web.readControls { result ->
                    if (mediaSession === owner && session === web) updateControls(owner, result)
                }
            } else {
                updateControls(owner, null)
            }
            handler.postDelayed(this, 1_000)
        }
    }

    private var webContext: MutableContextWrapper? = null
    var session by mutableStateOf<VkWebSession?>(null)
        private set
    var foregroundActive by mutableStateOf(false)
        private set

    override fun onBind(intent: Intent?) = binder

    fun attach(host: FrameLayout) {
        val view = session ?: VkWebSession(
            MutableContextWrapper(host.context).also { webContext = it },
            onRendererGone = ::stopProbe,
        ).also {
            session = it
            it.openCollection()
        }
        if (view.parent === host) return
        (view.parent as? ViewGroup)?.removeView(view)
        webContext?.baseContext = host.context
        host.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    fun detach(host: FrameLayout) {
        val view = session ?: return
        if (view.parent !== host) return
        host.removeView(view)
        webContext?.baseContext = applicationContext
    }

    fun discardSession() {
        session?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.close()
        }
        session = null
        webContext = null
    }

    fun stopProbe() {
        releaseMediaSession()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        foregroundActive = false
    }

    override fun onDestroy() {
        releaseMediaSession()
        discardSession()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            VkPlayerCommand.PLAY.name -> dispatch(VkPlayerCommand.PLAY)
            VkPlayerCommand.PAUSE.name -> dispatch(VkPlayerCommand.PAUSE)
            VkPlayerCommand.PREVIOUS.name -> dispatch(VkPlayerCommand.PREVIOUS)
            VkPlayerCommand.NEXT.name -> dispatch(VkPlayerCommand.NEXT)
            else -> startProbe()
        }
        return START_NOT_STICKY
    }

    private fun dispatch(command: VkPlayerCommand) {
        if (mediaSession == null) return
        session?.sendPlayerCommand(command, onResult = {})
    }

    private fun startProbe() {
        if (foregroundActive) return
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.playback_probe_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val owner = MediaSession(this, CHANNEL_ID).apply {
            setSessionActivity(openApp())
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = dispatch(VkPlayerCommand.PLAY)
                override fun onPause() = dispatch(VkPlayerCommand.PAUSE)
                override fun onSkipToPrevious() = dispatch(VkPlayerCommand.PREVIOUS)
                override fun onSkipToNext() = dispatch(VkPlayerCommand.NEXT)
            }, handler)
            isActive = true
        }
        mediaSession = owner
        startForeground(NOTIFICATION_ID, notification(owner, null))
        foregroundActive = true
        handler.post(refreshControls)
    }

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

    private fun notification(owner: MediaSession, state: VkPlayerControls?): Notification {
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.playback_probe_channel))
            .setContentIntent(openApp())
            .setOngoing(true)

        fun action(command: VkPlayerCommand, title: Int, icon: Int) {
            val intent = Intent(this, PlaybackProbeService::class.java).setAction(command.name)
            val click = PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            val action = Notification.Action.Builder(Icon.createWithResource(this, icon), getString(title), click)
            builder.addAction(action.build())
        }

        var actions = 0
        if (state?.canGoPrevious == true) {
            action(VkPlayerCommand.PREVIOUS, R.string.previous, android.R.drawable.ic_media_previous)
            actions++
        }
        if (state?.canPause == true) {
            action(VkPlayerCommand.PAUSE, R.string.pause_playback, android.R.drawable.ic_media_pause)
            actions++
        } else if (state?.canPlay == true) {
            action(VkPlayerCommand.PLAY, R.string.resume_playback, android.R.drawable.ic_media_play)
            actions++
        }
        if (state?.canGoNext == true) {
            action(VkPlayerCommand.NEXT, R.string.next, android.R.drawable.ic_media_next)
            actions++
        }
        val style = Notification.MediaStyle().setMediaSession(owner.sessionToken)
        if (actions > 0) style.setShowActionsInCompactView(*IntArray(actions) { it })
        return builder.setStyle(style).build()
    }

    private fun updateControls(owner: MediaSession, state: VkPlayerControls?) {
        if (state == controls) return
        controls = state
        var actions = 0L
        if (state?.canPlay == true) actions = actions or PlaybackState.ACTION_PLAY
        if (state?.canPause == true) actions = actions or PlaybackState.ACTION_PAUSE
        if (state?.canGoPrevious == true) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (state?.canGoNext == true) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        val playback = when {
            state?.canPause == true -> PlaybackState.STATE_PLAYING
            state?.canPlay == true -> PlaybackState.STATE_PAUSED
            else -> PlaybackState.STATE_NONE
        }
        owner.setPlaybackState(PlaybackState.Builder()
            .setActions(actions)
            .setState(playback, PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                if (playback == PlaybackState.STATE_PLAYING) 1f else 0f)
            .build())
        startForeground(NOTIFICATION_ID, notification(owner, state))
    }

    private fun releaseMediaSession() {
        handler.removeCallbacks(refreshControls)
        mediaSession?.release()
        mediaSession = null
        controls = null
    }

    private companion object {
        const val CHANNEL_ID = "playback_probe"
        const val NOTIFICATION_ID = 1
    }
}
