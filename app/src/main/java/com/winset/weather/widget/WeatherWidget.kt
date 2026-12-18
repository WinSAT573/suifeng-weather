package com.winset.weather.widget

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.LocalContext
import androidx.glance.GlanceModifier
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.winset.weather.MainActivity
import com.winset.weather.R
import com.winset.weather.data.Store
import com.winset.weather.ui.fmtTemp
import com.winset.weather.ui.warningColor

class WeatherWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = Store(context)
        val stationId = store.currentStationId ?: store.savedCities().firstOrNull()?.id
        val bundle = stationId?.let { store.readCache(it) }
        val fahrenheit = store.useFahrenheit
        provideContent {
            WidgetContent(
                city = bundle?.station?.name ?: "随风天气",
                temp = fmtTemp(bundle?.now?.temp, fahrenheit),
                condition = bundle?.now?.condition ?: "打开查看天气",
                highLow = bundle?.daily?.firstOrNull()?.let {
                    "最高 ${fmtTemp(it.high, fahrenheit)} · 最低 ${fmtTemp(it.low, fahrenheit)}"
                } ?: "",
                warning = bundle?.warnings?.firstOrNull()?.let { "${it.type}${it.level}预警" },
                warningLevel = bundle?.warnings?.firstOrNull()?.level ?: "",
            )
        }
    }
}

@OptIn(ExperimentalGlanceApi::class)
@Composable
private fun WidgetContent(
    city: String,
    temp: String,
    condition: String,
    highLow: String,
    warning: String?,
    warningLevel: String,
) {
    val context = LocalContext.current
    Box(
        GlanceModifier
            .fillMaxSize()
            .cornerRadius(24.dp)
            // Opaque deep blue-grey: the old 80%-alpha fill let the launcher
            // show through during the open transition (white block at right).
            .background(Color(0xFF2C4258))
            .clickable(
                actionStartActivity(
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    },
                    actionParametersOf(),
                    // Expand-from-widget feel (scale + fade) instead of the
                    // OEM slide-in that dragged a white block across.
                    // Glance has no access to the widget's on-screen bounds,
                    // so a true bounds-anchored scale-up is up to the
                    // launcher; this custom animation is the fallback.
                    ActivityOptions.makeCustomAnimation(
                        context,
                        R.anim.weather_open_enter,
                        R.anim.weather_open_exit,
                    ).toBundle(),
                )
            )
            .padding(16.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    city,
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
                if (warning != null) {
                    Spacer(GlanceModifier.width(8.dp))
                    Row(
                        GlanceModifier
                            .cornerRadius(8.dp)
                            .background(Color.White.copy(alpha = 0.16f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            GlanceModifier
                                .width(7.dp).height(7.dp)
                                .cornerRadius(4.dp)
                                .background(warningColor(warningLevel))
                        ) {}
                        Spacer(GlanceModifier.width(5.dp))
                        Text(
                            warning,
                            style = TextStyle(
                                color = ColorProvider(Color.White),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                        )
                    }
                }
            }
            Spacer(GlanceModifier.height(4.dp))
            Text(
                temp,
                style = TextStyle(
                    color = ColorProvider(Color.White),
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Normal,
                ),
            )
            Text(
                condition,
                style = TextStyle(color = ColorProvider(Color.White.copy(alpha = 0.85f)), fontSize = 14.sp),
            )
            if (highLow.isNotBlank()) {
                Text(
                    highLow,
                    style = TextStyle(color = ColorProvider(Color.White.copy(alpha = 0.65f)), fontSize = 12.sp),
                )
            }
        }
    }
}

class WeatherWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WeatherWidget()
}
