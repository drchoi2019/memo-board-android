package com.chs.memoboard

import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    private lateinit var app: AppState
    private var netCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        app = AppState.get(this)
        setContent { MemoApp(app, window) }

        // Send waiting changes as soon as the network comes back.
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { app.requestSync(1500) }
        }
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(cb)
        netCallback = cb
    }

    override fun onResume() {
        super.onResume()
        app.requestSync()
    }

    override fun onPause() {
        app.editorFlush?.invoke()
        app.requestSync()
        super.onPause()
    }

    override fun onStop() {
        // Android silences the microphone of an app in the background.
        app.dictation.finish()
        super.onStop()
    }

    override fun onDestroy() {
        netCallback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        super.onDestroy()
    }
}
