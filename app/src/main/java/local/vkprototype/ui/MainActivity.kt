package local.vkprototype.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import local.vkprototype.playback.PlaybackProbeService

class MainActivity : ComponentActivity() {
    private val probeIntent by lazy { Intent(this, PlaybackProbeService::class.java) }
    private var service by mutableStateOf<PlaybackProbeService?>(null)
    private var bound = false
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = (binder as PlaybackProbeService.LocalBinder).service
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        bound = bindService(probeIntent, connection, Context.BIND_AUTO_CREATE)
        setContent {
            MusicScreen(service, lifecycle) {
                val owner = service ?: return@MusicScreen
                if (owner.foregroundActive) owner.stopProbe()
                else startForegroundService(probeIntent)
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) service?.stopProbe()
        if (bound) unbindService(connection)
        super.onDestroy()
    }
}
