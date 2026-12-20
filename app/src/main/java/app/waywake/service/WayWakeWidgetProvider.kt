// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.waywake.WayWakeApp
import app.waywake.R
import app.waywake.engine.AlarmScheduleController
import app.waywake.model.formatDistance
import app.waywake.ui.MainActivity

/**
 * Home-screen widget: shows how many presets are active plus the live
 * distance to the nearest active preset, and toggles between
 * "all enabled presets paused" and "restore last active presets".
 */
class WayWakeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { id -> updateWidget(context, appWidgetManager, id) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_WIDGET_TOGGLE -> {
                togglePresets(context)
                requestUpdate(context)
            }
            AlarmScheduleController.ACTION_WIDGET_REFRESH -> {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(
                    ComponentName(context, WayWakeWidgetProvider::class.java)
                )
                ids.forEach { id -> updateWidget(context, manager, id) }
            }
            else -> super.onReceive(context, intent)
        }
    }

    private fun togglePresets(context: Context) {
        val repo = WayWakeApp.from(context).repository
        val enabled = repo.presets.value.filter { it.isEnabled }

        if (enabled.isNotEmpty()) {
            repo.saveLastActiveIds(enabled.map { it.id }.toSet())
            repo.disableAllPresets()
        } else {
            val savedIds = repo.getLastActiveIds()
            val existingIds = repo.presets.value.map { it.id }.toSet()
            val restoreIds = when {
                savedIds.any { it in existingIds } -> savedIds.intersect(existingIds)
                repo.presets.value.isNotEmpty() -> setOf(repo.presets.value.first().id)
                else -> emptySet()
            }
            restoreIds.forEach { id -> repo.togglePreset(id, enabled = true) }
        }

        AlarmScheduleController.sync(context)
    }

    private fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val app = WayWakeApp.from(context)
        val repo = app.repository
        val enabled = repo.presets.value.filter { it.isEnabled }
        val activeCount = enabled.size
        val skiActive = app.skiRepository.config.value.isEnabled
        val isActive = activeCount > 0 || skiActive
        val distances = repo.liveState.value.distancesByPresetId

        val views = RemoteViews(context.packageName, R.layout.widget_waywake)

        val subtitle = when {
            activeCount > 0 && skiActive -> {
                val nearest = enabled.mapNotNull { distances[it.id] }.minOrNull()
                if (nearest != null) {
                    "$activeCount aktiv + Ski • ${formatDistance(nearest)}"
                } else {
                    "$activeCount aktiv + Ski"
                }
            }
            activeCount > 0 -> {
                val nearest = enabled.mapNotNull { distances[it.id] }.minOrNull()
                if (nearest != null) {
                    "$activeCount aktiv • ${formatDistance(nearest)}"
                } else {
                    "$activeCount aktiv"
                }
            }
            skiActive -> "Ski-Modus aktiv"
            else -> "Pausiert"
        }
        views.setTextViewText(R.id.widget_subtitle, subtitle)
        views.setTextViewText(
            R.id.widget_toggle_btn,
            if (isActive) "Aus" else "An"
        )
        views.setTextColor(
            R.id.widget_dot,
            if (isActive) COLOR_ACTIVE else COLOR_PAUSED
        )
        views.setTextColor(
            R.id.widget_toggle_btn,
            if (isActive) COLOR_TOGGLE_OFF else COLOR_TOGGLE_ON
        )

        val openAppIntent = Intent(context, MainActivity::class.java)
        views.setOnClickPendingIntent(
            R.id.widget_container,
            PendingIntent.getActivity(
                context,
                REQ_OPEN_APP,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        val toggleIntent = Intent(context, WayWakeWidgetProvider::class.java)
            .setAction(ACTION_WIDGET_TOGGLE)
        views.setOnClickPendingIntent(
            R.id.widget_toggle_btn,
            PendingIntent.getBroadcast(
                context,
                REQ_TOGGLE,
                toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        manager.updateAppWidget(widgetId, views)
    }

    companion object {
        const val ACTION_WIDGET_TOGGLE = "app.waywake.WIDGET_TOGGLE"

        private const val REQ_OPEN_APP = 4001
        private const val REQ_TOGGLE = 4002

        private val COLOR_ACTIVE = 0xFF4ADE80.toInt()
        private val COLOR_PAUSED = 0xFF6B6B72.toInt()
        private val COLOR_TOGGLE_ON = 0xFF4ADE80.toInt()
        private val COLOR_TOGGLE_OFF = 0xFFFF8A80.toInt()

        fun requestUpdate(context: Context) {
            try {
                context.sendBroadcast(
                    Intent(AlarmScheduleController.ACTION_WIDGET_REFRESH)
                        .setPackage(context.packageName)
                )
            } catch (_: Exception) {
            }
        }
    }
}
