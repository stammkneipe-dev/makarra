package dev.stammkneipe.makarra.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.rememberAmbientModeManager

/**
 * The watch face of the workout (issue #169). Opening it starts the foreground service that binds
 * the exercise, asks for the heart-rate permission the recorder needs, and shows the open set.
 * The workout itself starts on the phone; this screen only mirrors it.
 */
class WatchActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestHeartRatePermission()
        WorkoutService.start(this)
        val controller = WearSessionStore.controller(this)
        val outbox = WatchOutbox.create(this)
        // A snapshot may already be waiting (the listener service stored it); bind it at once,
        // the service's collector takes every later one.
        setContent {
            CompositionLocalProvider(LocalAmbientModeManager provides rememberAmbientModeManager()) {
                WorkoutScreen(controller, outbox)
            }
        }
    }

    /**
     * The runtime permission heart rate needs on this API level; without it the recorder refuses
     * and the phone records instead.
     */
    private fun requestHeartRatePermission() {
        val permission =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                PERMISSION_READ_HEART_RATE
            } else {
                Manifest.permission.BODY_SENSORS
            }
        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(permission), REQUEST_HEART_RATE)
        }
    }

    private companion object {
        const val PERMISSION_READ_HEART_RATE = "android.permission.health.READ_HEART_RATE"
        const val REQUEST_HEART_RATE = 7
    }
}
