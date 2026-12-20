// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import app.waywake.data.AlarmRepository
import app.waywake.data.SkiRepository
import org.osmdroid.config.Configuration
import java.io.File

class WayWakeApp : Application() {

    lateinit var repository: AlarmRepository
        private set

    lateinit var skiRepository: SkiRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = AlarmRepository(this)
        skiRepository = SkiRepository(this)
        initOsmDroid()
        createNotificationChannels()
    }

    private fun initOsmDroid() {
        val baseDir = File(cacheDir, "osmdroid")
        val tileDir = File(baseDir, "tiles")
        tileDir.mkdirs()
        Configuration.getInstance().apply {
            userAgentValue = "WayWake/4.0"
            osmdroidBasePath = baseDir
            osmdroidTileCache = tileDir
            // Tuned for smooth 120 Hz panning: a few more download/filesystem
            // threads with bounded queues plus a small in-memory tile cache and
            // a 128 MB on-disk cache that trims back to 96 MB.
            tileDownloadThreads = 4
            tileFileSystemThreads = 4
            tileDownloadMaxQueueSize = 40
            tileFileSystemMaxQueueSize = 40
            cacheMapTileCount = 16
            tileFileSystemCacheMaxBytes = 128L * 1024L * 1024L
            tileFileSystemCacheTrimBytes = 96L * 1024L * 1024L
        }
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val tracking = NotificationChannel(
            CHANNEL_TRACKING,
            "GPS-Überwachung",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Zeigt an, dass WayWake aktiv deinen Standort prüft."
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        val gentle = NotificationChannel(
            CHANNEL_GENTLE_ALERT,
            "Vorwarnungen & Hinweise",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Sanfte Hinweise für äußere Vorwarn-Radien."
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val wake = NotificationChannel(
            CHANNEL_WAKE_ALARM,
            "Weck-Alarm (Vollbild)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Lauter Weck-Alarm bei Erreichen des Zielbereichs."
            setBypassDnd(true)
            enableVibration(false) // AlarmAudioEngine steuert Vibration & Lautstärke selbst
            setSound(null, null)   // AlarmAudioEngine spielt USAGE_ALARM-Loop mit Crescendo
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannels(listOf(tracking, gentle, wake))
    }

    companion object {
        const val CHANNEL_TRACKING = "waywake_tracking"
        const val CHANNEL_GENTLE_ALERT = "waywake_gentle"
        const val CHANNEL_WAKE_ALARM = "waywake_wake_alarm"

        const val NOTIF_ID_TRACKING = 1001
        const val NOTIF_ID_ALARM = 2001
        const val NOTIF_ID_GENTLE_BASE = 2100

        fun from(context: Context): WayWakeApp = context.applicationContext as WayWakeApp
    }
}
