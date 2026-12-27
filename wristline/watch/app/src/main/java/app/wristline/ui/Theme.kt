package app.wristline.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val Brass = Color(0xFFE8B04B)
val Paper = Color(0xFFF6F1E7)
val Slate = Color(0xFF2A303A)
val Dim = Color(0xFF4A5261)

@Composable
fun WristlineTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = ColorScheme(
        primary = Brass, onPrimary = Color(0xFF241A04), primaryContainer = Color(0xFF4A3812), onPrimaryContainer = Paper,
        surfaceContainer = Slate, surfaceContainerLow = Color(0xFF1D222A), surfaceContainerHigh = Color(0xFF363D49),
        onSurface = Paper, onSurfaceVariant = Color(0xFFB9BDC6), onBackground = Paper,
    ),
    content = content,
)

/** Sixty bezel ticks, [fraction] of them lit. The app's one decorative element. */
@Composable
fun BezelTicks(fraction: Float, modifier: Modifier = Modifier) = Canvas(modifier) {
    val outer = size.minDimension / 2 - 3.dp.toPx()
    repeat(60) { i ->
        val angle = (i * 6 - 90) * PI.toFloat() / 180
        val direction = Offset(cos(angle), sin(angle))
        val length = (if (i % 5 == 0) 9.dp else 5.dp).toPx()
        drawLine(
            if (i < fraction * 60) Brass else Dim, center + direction * outer, center + direction * (outer - length),
            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
        )
    }
}
