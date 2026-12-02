package com.example.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.example.MainActivity
import com.example.R
import com.example.data.preferences.ThemeMode
import com.example.data.repository.WfoRepository
import com.example.service.PunchActionReceiver
import com.example.ui.components.DashboardCalculations
import com.example.ui.components.HeaderScene
import com.example.ui.theme.DarkInk
import com.example.ui.theme.DarkMuted
import com.example.ui.theme.DarkOnAction
import com.example.ui.theme.DarkPresentDeep
import com.example.ui.theme.DarkProgress
import com.example.ui.theme.DarkTrackEmpty
import com.example.ui.theme.LightInk
import com.example.ui.theme.LightMuted
import com.example.ui.theme.LightOnAction
import com.example.ui.theme.LightPresentDeep
import com.example.ui.theme.LightProgress
import com.example.ui.theme.LightTrackEmpty
import com.example.ui.viewmodel.WfoUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class WfoAppWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_BOUNDARY_REFRESH,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                val pendingResult = goAsync()
                updateAllWidgets(context, pendingResult = pendingResult)
            }
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        updateAllWidgets(context, appWidgetManager, appWidgetIds, pendingResult)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pendingResult = goAsync()
        updateAllWidgets(context, appWidgetManager, intArrayOf(appWidgetId), pendingResult)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        val pendingResult = goAsync()
        updateAllWidgets(context, pendingResult = pendingResult)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        cancelBoundaryRefresh(context.applicationContext)
    }

    companion object {
        const val ACTION_BOUNDARY_REFRESH = "com.aistudio.wfotracker.ACTION_WIDGET_BOUNDARY_REFRESH"
        private const val REQUEST_CODE_OPEN_APP = 0
        private const val REQUEST_CODE_PUNCH_OUT = 201
        private const val REQUEST_CODE_PUNCH_IN = 202
        private const val REQUEST_CODE_BOUNDARY_ALARM = 203
        private const val REQUEST_CODE_FIX_PUNCH_OUT = 204

        fun updateAllWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager? = null,
            widgetIds: IntArray? = null,
            pendingResult: PendingResult? = null
        ) {
            val appContext = context.applicationContext
            val manager = appWidgetManager ?: AppWidgetManager.getInstance(appContext)
            if (manager == null) {
                pendingResult?.finish()
                return
            }
            val ids = widgetIds ?: manager.getAppWidgetIds(
                ComponentName(appContext, WfoAppWidgetProvider::class.java)
            )
            if (ids.isEmpty()) {
                cancelBoundaryRefresh(appContext)
                pendingResult?.finish()
                return
            }

            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val repository = WfoRepository(appContext)
                    val settings = repository.settingsFlow.first()
                    val logs = repository.allLogs.first()
                    val leaves = repository.allLeaves.first()

                    val nowCal = Calendar.getInstance()
                    val monthState = WfoUiState(
                        settings = settings,
                        logs = logs,
                        leaves = leaves,
                        dashboardNavYear = nowCal.get(Calendar.YEAR),
                        dashboardNavMonth = nowCal.get(Calendar.MONTH)
                    )
                    val validDays = monthState.validDaysThisMonth
                    val requiredDays = monthState.requiredDaysThisMonth
                    val goalMet = requiredDays <= 0 || validDays >= requiredDays

                    val activeStart = settings.activePunchStartMillis
                    val isPunchedIn = activeStart != null && activeStart > 0L
                    val isStaleSession = repository.isStaleSession(activeStart)

                    val systemDark = (appContext.resources.configuration.uiMode and
                        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                    val isDark = when (settings.themeMode) {
                        ThemeMode.LIGHT -> false
                        ThemeMode.DARK -> true
                        ThemeMode.SYSTEM -> systemDark
                    }

                    val scene = DashboardCalculations.selectHeaderScene(
                        isDark = isDark,
                        hourOfDay = nowCal.get(Calendar.HOUR_OF_DAY)
                    )
                    val sceneDrawableRes = when (scene) {
                        HeaderScene.MORNING -> R.drawable.widget_scene_morning
                        HeaderScene.AFTERNOON -> R.drawable.widget_scene_afternoon
                        HeaderScene.EVENING -> R.drawable.widget_scene_evening
                        HeaderScene.NIGHT -> R.drawable.widget_scene_night
                    }

                    val renderModel = WidgetRenderModel(
                        isDark = isDark,
                        sceneDrawableRes = sceneDrawableRes,
                        validDays = validDays,
                        requiredDays = requiredDays,
                        goalMet = goalMet,
                        isPunchedIn = isPunchedIn,
                        isStaleSession = isStaleSession,
                        gpsVerificationEnabled = settings.gpsVerificationEnabled,
                        activeStartMillis = activeStart,
                        minHours = settings.minHours
                    )

                    val fullBarBitmap = renderProgressBarBitmap(
                        widthPx = 480,
                        heightPx = 16,
                        validDays = validDays,
                        requiredDays = requiredDays,
                        progressColor = renderModel.progressColor,
                        trackEmptyColor = renderModel.trackEmptyColor
                    )
                    val compactBarBitmap = renderProgressBarBitmap(
                        widthPx = 300,
                        heightPx = 16,
                        validDays = validDays,
                        requiredDays = requiredDays,
                        progressColor = renderModel.progressColor,
                        trackEmptyColor = renderModel.trackEmptyColor
                    )

                    for (id in ids) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val compactViews = buildCompactViews(appContext, renderModel, compactBarBitmap)
                            val fullViews = buildFullViews(appContext, renderModel, fullBarBitmap)
                            val responsiveViews = RemoteViews(
                                mapOf(
                                    SizeF(110f, 50f) to compactViews,
                                    SizeF(200f, 110f) to fullViews
                                )
                            )
                            manager.updateAppWidget(id, responsiveViews)
                        } else {
                            val options = manager.getAppWidgetOptions(id)
                            val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
                            val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
                            val useCompact = (minHeight in 1 until 110) || (minWidth in 1 until 200)
                            val views = if (useCompact) {
                                buildCompactViews(appContext, renderModel, compactBarBitmap)
                            } else {
                                buildFullViews(appContext, renderModel, fullBarBitmap)
                            }
                            manager.updateAppWidget(id, views)
                        }
                    }

                    scheduleNextBoundaryRefresh(appContext, settings.themeMode, nowCal)
                } catch (_: Exception) {
                } finally {
                    pendingResult?.finish()
                }
            }
        }

        private fun buildFullViews(
            context: Context,
            model: WidgetRenderModel,
            barBitmap: Bitmap
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_wfo_tracker)
            bindCommonChrome(context, views, model, barBitmap)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                views.setImageViewResource(R.id.widget_scene_image, model.sceneDrawableRes)
                views.setImageViewResource(
                    R.id.widget_scene_scrim,
                    if (model.isDark) R.drawable.widget_scene_blend_dark else R.drawable.widget_scene_blend_light
                )
                views.setImageViewResource(
                    R.id.widget_border_overlay,
                    if (model.isDark) R.drawable.widget_border_dark else R.drawable.widget_border_light
                )
            }

            if (model.isPunchedIn && model.activeStartMillis != null) {
                val startMillis = model.activeStartMillis
                val targetMillis = startMillis + (model.minHours * 3600 * 1000L).toLong()
                val targetTimeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(targetMillis))
                val baseRealtime = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - startMillis)

                views.setViewVisibility(R.id.widget_status_label, View.GONE)
                views.setViewVisibility(R.id.widget_chronometer, View.VISIBLE)
                views.setTextColor(R.id.widget_chronometer, model.inkColor)
                views.setChronometer(R.id.widget_chronometer, baseRealtime, null, true)

                views.setViewVisibility(R.id.widget_target_departure, View.VISIBLE)
                views.setTextColor(R.id.widget_target_departure, model.mutedColor)
                views.setTextViewText(
                    R.id.widget_target_departure,
                    context.getString(R.string.widget_target_departure, targetTimeStr)
                )
            } else {
                views.setChronometer(R.id.widget_chronometer, SystemClock.elapsedRealtime(), null, false)
                views.setViewVisibility(R.id.widget_chronometer, View.GONE)
                views.setViewVisibility(R.id.widget_target_departure, View.GONE)
                views.setViewVisibility(R.id.widget_status_label, View.VISIBLE)

                if (model.goalMet) {
                    views.setTextViewText(R.id.widget_status_label, context.getString(R.string.widget_goal_met))
                    views.setTextColor(R.id.widget_status_label, model.presentDeepColor)
                } else {
                    views.setTextViewText(R.id.widget_status_label, context.getString(R.string.widget_office_days_label))
                    views.setTextColor(R.id.widget_status_label, model.mutedColor)
                }
            }

            return views
        }

        private fun buildCompactViews(
            context: Context,
            model: WidgetRenderModel,
            barBitmap: Bitmap
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_wfo_tracker_compact)
            bindCommonChrome(context, views, model, barBitmap)

            if (model.isPunchedIn && model.activeStartMillis != null) {
                val baseRealtime = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - model.activeStartMillis)
                views.setViewVisibility(R.id.widget_status_label, View.GONE)
                views.setViewVisibility(R.id.widget_chronometer, View.VISIBLE)
                views.setTextColor(R.id.widget_chronometer, model.inkColor)
                views.setChronometer(R.id.widget_chronometer, baseRealtime, null, true)
            } else {
                views.setChronometer(R.id.widget_chronometer, SystemClock.elapsedRealtime(), null, false)
                views.setViewVisibility(R.id.widget_chronometer, View.GONE)
                if (model.goalMet) {
                    views.setViewVisibility(R.id.widget_status_label, View.VISIBLE)
                    views.setTextViewText(R.id.widget_status_label, context.getString(R.string.widget_goal_met))
                    views.setTextColor(R.id.widget_status_label, model.presentDeepColor)
                } else {
                    views.setViewVisibility(R.id.widget_status_label, View.GONE)
                }
            }

            return views
        }

        private fun bindCommonChrome(
            context: Context,
            views: RemoteViews,
            model: WidgetRenderModel,
            barBitmap: Bitmap
        ) {
            views.setInt(
                R.id.widget_root,
                "setBackgroundResource",
                if (model.isDark) R.drawable.widget_bg_dark else R.drawable.widget_bg_light
            )

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                REQUEST_CODE_OPEN_APP,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

            val daysText = context.getString(R.string.widget_days_progress, model.validDays, model.requiredDays)
            views.setTextViewText(R.id.widget_days_count, daysText)
            views.setTextColor(R.id.widget_days_count, model.inkColor)

            views.setImageViewBitmap(R.id.widget_progress_bar, barBitmap)
            views.setContentDescription(
                R.id.widget_progress_bar,
                context.getString(
                    R.string.widget_progress_content_description,
                    model.validDays,
                    model.requiredDays
                )
            )

            views.setInt(
                R.id.widget_action_btn,
                "setBackgroundResource",
                if (model.isDark) R.drawable.widget_button_bg_dark else R.drawable.widget_button_bg_light
            )
            views.setTextColor(R.id.widget_action_btn, model.onActionColor)

            if (model.isPunchedIn && model.isStaleSession) {
                views.setTextViewText(R.id.widget_action_btn, context.getString(R.string.widget_action_fix_punch_out))
                val fixIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val fixPendingIntent = PendingIntent.getActivity(
                    context,
                    REQUEST_CODE_FIX_PUNCH_OUT,
                    fixIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_action_btn, fixPendingIntent)
            } else if (model.isPunchedIn) {
                views.setTextViewText(R.id.widget_action_btn, context.getString(R.string.widget_action_punch_out))
                val punchOutIntent = Intent(context, PunchActionReceiver::class.java).apply {
                    action = PunchActionReceiver.ACTION_WIDGET_PUNCH_OUT
                }
                val punchOutPendingIntent = PendingIntent.getBroadcast(
                    context,
                    REQUEST_CODE_PUNCH_OUT,
                    punchOutIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_action_btn, punchOutPendingIntent)
            } else {
                views.setTextViewText(R.id.widget_action_btn, context.getString(R.string.widget_action_punch_in))
                val punchInPendingIntent = if (model.gpsVerificationEnabled) {
                    val punchInActivityIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra("request_punch_in", true)
                    }
                    PendingIntent.getActivity(
                        context,
                        REQUEST_CODE_PUNCH_IN,
                        punchInActivityIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                } else {
                    val punchInIntent = Intent(context, PunchActionReceiver::class.java).apply {
                        action = PunchActionReceiver.ACTION_WIDGET_PUNCH_IN
                    }
                    PendingIntent.getBroadcast(
                        context,
                        REQUEST_CODE_PUNCH_IN,
                        punchInIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                }
                views.setOnClickPendingIntent(R.id.widget_action_btn, punchInPendingIntent)
            }
        }

        internal fun renderProgressBarBitmap(
            widthPx: Int,
            heightPx: Int,
            validDays: Int,
            requiredDays: Int,
            progressColor: Int,
            trackEmptyColor: Int
        ): Bitmap {
            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
            }
            val h = heightPx.toFloat()
            val w = widthPx.toFloat()
            val radius = h / 2f

            when {
                requiredDays <= 0 -> {
                    paint.color = progressColor
                    canvas.drawRoundRect(0f, 0f, w, h, radius, radius, paint)
                }
                requiredDays > 24 -> {
                    paint.color = trackEmptyColor
                    canvas.drawRoundRect(0f, 0f, w, h, radius, radius, paint)
                    val fraction = (validDays.toFloat() / requiredDays.toFloat()).coerceIn(0f, 1f)
                    if (fraction > 0f) {
                        val fillWidth = (w * fraction).coerceIn(h, w)
                        paint.color = progressColor
                        canvas.drawRoundRect(0f, 0f, fillWidth, h, radius, radius, paint)
                    }
                }
                else -> {
                    val gapPx = if (requiredDays <= 16) 6f else 4f
                    val totalGap = gapPx * (requiredDays - 1)
                    val segWidth = ((w - totalGap) / requiredDays).coerceAtLeast(2f)
                    val segRadius = minOf(radius, segWidth / 2f)
                    for (index in 0 until requiredDays) {
                        val left = index * (segWidth + gapPx)
                        val right = if (index == requiredDays - 1) w else (left + segWidth)
                        paint.color = if (index < validDays) progressColor else trackEmptyColor
                        canvas.drawRoundRect(left, 0f, right, h, segRadius, segRadius, paint)
                    }
                }
            }
            return bitmap
        }

        internal fun computeNextBoundaryMillis(themeMode: ThemeMode, now: Calendar): Long {
            val boundaryHours = if (themeMode == ThemeMode.DARK) {
                intArrayOf(0)
            } else {
                intArrayOf(0, 5, 12, 17)
            }
            val nowMillis = now.timeInMillis

            for (hour in boundaryHours) {
                if (hour == 0) continue
                val candidate = (now.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, hour)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 2)
                    set(Calendar.MILLISECOND, 0)
                }
                if (candidate.timeInMillis > nowMillis) {
                    return candidate.timeInMillis
                }
            }

            // Otherwise schedule next midnight (+2s)
            return (now.clone() as Calendar).apply {
                add(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 2)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }

        private fun boundaryPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, WfoAppWidgetProvider::class.java).apply {
                action = ACTION_BOUNDARY_REFRESH
            }
            return PendingIntent.getBroadcast(
                context,
                REQUEST_CODE_BOUNDARY_ALARM,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun scheduleNextBoundaryRefresh(
            context: Context,
            themeMode: ThemeMode,
            now: Calendar
        ) {
            try {
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val triggerAtMillis = computeNextBoundaryMillis(themeMode, now)
                alarmManager.set(AlarmManager.RTC, triggerAtMillis, boundaryPendingIntent(context))
            } catch (_: Exception) {
            }
        }

        private fun cancelBoundaryRefresh(context: Context) {
            try {
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                alarmManager.cancel(boundaryPendingIntent(context))
            } catch (_: Exception) {
            }
        }
    }

    private data class WidgetRenderModel(
        val isDark: Boolean,
        val sceneDrawableRes: Int,
        val validDays: Int,
        val requiredDays: Int,
        val goalMet: Boolean,
        val isPunchedIn: Boolean,
        val isStaleSession: Boolean,
        val gpsVerificationEnabled: Boolean,
        val activeStartMillis: Long?,
        val minHours: Double
    ) {
        val inkColor: Int = (if (isDark) DarkInk else LightInk).toArgb()
        val mutedColor: Int = (if (isDark) DarkMuted else LightMuted).toArgb()
        val presentDeepColor: Int = (if (isDark) DarkPresentDeep else LightPresentDeep).toArgb()
        val progressColor: Int = (if (isDark) DarkProgress else LightProgress).toArgb()
        val trackEmptyColor: Int = (if (isDark) DarkTrackEmpty else LightTrackEmpty).toArgb()
        val onActionColor: Int = (if (isDark) DarkOnAction else LightOnAction).toArgb()
    }
}
