// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import app.waywake.data.AlarmRepository
import app.waywake.data.NetworkMonitor
import app.waywake.data.geo.NominatimGeocoder
import app.waywake.data.geo.OfflineMapManager
import app.waywake.data.ski.SkiRepository
import org.osmdroid.config.Configuration
import java.io.File

class WayWakeApp : Application() {

    lateinit var repository: AlarmRepository
        private set

    lateinit var skiRepository: SkiRepository
        private set

    lateinit var networkMonitor: NetworkMonitor
        private set

    lateinit var offlineMapManager: OfflineMapManager
        private set

    override fun onCreate() {
        super.onCreate()
        repository = AlarmRepository(this)
        skiRepository = SkiRepository(this)
        networkMonitor = NetworkMonitor(this)
        offlineMapManager = OfflineMapManager(this)
        networkMonitor.start()
        NominatimGeocoder.initCache(filesDir)
        initOsmDroid()
        createNotificationChannels()
    }

    private fun initOsmDroid() {
        // Persistent tile cache in the internal files dir: unlike cacheDir,
        // Android will NOT evict it when storage runs low, so downloaded
        // offline maps survive.
        val baseDir = File(filesDir, "osmdroid")
        val tileDir = File(baseDir, "tiles")
        tileDir.mkdirs()
        Configuration.getInstance().apply {
            userAgentValue = "WayWakeAndroid/4.2 (+https://github.com/badoderso/WayWake)"
            osmdroidBasePath = baseDir
            osmdroidTileCache = tileDir
            // Tuned for smooth 120 Hz panning: a few more download/filesystem
            // threads with bounded queues plus a small in-memory tile cache and
            // a 256 MB on-disk cache that trims back to 192 MB.
            tileDownloadThreads = 4
            tileFileSystemThreads = 4
            tileDownloadMaxQueueSize = 40
            tileFileSystemMaxQueueSize = 40
            cacheMapTileCount = 16
            tileFileSystemCacheMaxBytes = 256L * 1024L * 1024L
            tileFileSystemCacheTrimBytes = 192L * 1024L * 1024L
            // Tiles stay valid for 30 days so offline maps keep working
            // without re-validation against the tile server.
            expirationExtendedDuration = 1000L * 60L * 60L * 24L * 30L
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
