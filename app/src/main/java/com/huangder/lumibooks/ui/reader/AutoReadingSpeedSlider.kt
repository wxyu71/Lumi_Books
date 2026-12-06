package com.huangder.lumibooks.ui.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.huangder.lumibooks.R
import com.huangder.lumibooks.ui.components.PillSlider
import com.huangder.lumibooks.ui.theme.AppType
import java.util.Locale

internal const val AutoReadingMinimumSpeed = 0.25f
internal const val AutoReadingMaximumSpeed = 12f

/** Pick a tier that includes the persisted speed and leaves room to increase it. */
internal fun autoReadingInitialSpeedLimit(speed: Float): Float = when {
    speed >= 6f -> 12f
    speed >= 3f -> 6f
    else -> 3f
}

/** Only a committed gesture may change its range. Hysteresis avoids bouncing at a boundary. */
internal fun autoReadingNextSpeedLimit(currentLimit: Float, committedSpeed: Float): Float = when {
    committedSpeed >= 6f -> 12f
    committedSpeed >= 3f -> if (currentLimit == 12f && committedSpeed > 4f) 12f else 6f
    committedSpeed <= 2f -> 3f
    currentLimit == 12f -> 6f
    else -> currentLimit
}

@Composable
internal fun AutoReadingSpeedSlider(
    initialSpeed: Float,
    contentColor: Color,
    enabled: Boolean,
    onSpeedChanged: (Float) -> Unit
) {
    val start = initialSpeed.coerceIn(AutoReadingMinimumSpeed, AutoReadingMaximumSpeed)
    var committed by remember(initialSpeed) { mutableFloatStateOf(start) }
    var preview by remember(initialSpeed) { mutableFloatStateOf(start) }
    var limit by remember(initialSpeed) { mutableFloatStateOf(autoReadingInitialSpeedLimit(start)) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.auto_reading_speed), color = contentColor,
                fontSize = AppType.Footnote, modifier = Modifier.weight(1f))
            Text(String.format(Locale.ROOT, "%.2fx", preview),
                color = contentColor.copy(alpha = 0.72f), fontSize = AppType.Caption)
        }
        PillSlider(
            value = preview,
            onValueChange = { value ->
                committed = value
                preview = value
                limit = autoReadingNextSpeedLimit(limit, value)
                onSpeedChanged(value)
            },
            onDragValueChange = { preview = it },
            onInteractionChange = { interacting ->
                if (!interacting) preview = committed
            },
            valueRange = AutoReadingMinimumSpeed..limit,
            step = 0.05f,
            enabled = enabled,
            trackHeight = 22.dp,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                .testTag("auto-reading-speed-slider")
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("0.25x", color = contentColor.copy(alpha = 0.72f),
                fontSize = AppType.Caption, modifier = Modifier.weight(1f))
            Text("${limit.toInt()}x", color = contentColor.copy(alpha = 0.72f),
                fontSize = AppType.Caption)
        }
    }
}
