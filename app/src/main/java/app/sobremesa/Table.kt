package app.sobremesa

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A Spanish kitchen: tile blue, porcelain, lemon. Tomato only for problems. */
object Tone {
    val Azul = Color(0xFF17329B)
    val Noche = Color(0xFF0E2174)
    val Porcelain = Color(0xFFF1F5FF)
    val Sky = Color(0xFFBCCBFF)
    val Lemon = Color(0xFFFFD84A)
    val Tomato = Color(0xFFFFA08A)
}

@OptIn(ExperimentalTextApi::class)
private fun cut(w: Int) = Font(R.font.bricolage, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val Bricolage = FontFamily(cut(400), cut(500), cut(700), cut(800))

/** The checked tablecloth: two sets of translucent stripes that get lighter where they cross. */
fun Modifier.tablecloth(check: Dp = 26.dp) = drawBehind {
    drawRect(Tone.Noche)
    val s = check.toPx()
    val stripe = Tone.Sky.copy(alpha = .10f)
    var x = (size.width / 2 - s / 2) % (2 * s) - 2 * s
    while (x < size.width) { drawRect(stripe, Offset(x, 0f), Size(s, size.height)); x += 2 * s }
    var y = 0f
    while (y < size.height) { drawRect(stripe, Offset(0f, y), Size(size.width, s)); y += 2 * s }
}

/**
 * The plate, seen from above. It fills up while people talk and empties when a summary is served,
 * so you can see that the app is listening. Its rim follows the voices, a few times a second and without an
 * animation in between: redrawing the screen 120 times a second cost more than everything else together.
 */
@Composable
fun Plate(fill: Float, level: State<Float>, busy: Boolean, size: Dp, modifier: Modifier = Modifier, label: String? = null, onClick: (() -> Unit)? = null) {
    val full by animateFloatAsState(fill.coerceIn(0f, 1f), tween(200), label = "fill")
    val turn = if (busy) rememberInfiniteTransition(label = "busy").animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "turn").value else 0f
    val tap = if (onClick != null) Modifier.clip(CircleShape).clickable(remember { MutableInteractionSource() }, androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick) else Modifier
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sound = sqrt(level.value.coerceIn(0f, 1f)) // Read here, so that only the drawing is done again.
            val r = this.size.minDimension / 2
            val plate = r * .80f
            if (sound > .02f) {
                drawCircle(Tone.Lemon.copy(alpha = .22f), plate + (r - plate) * sound)
                drawCircle(Tone.Lemon.copy(alpha = .30f), plate + (r - plate) * sound * .5f)
            }
            drawCircle(Tone.Porcelain, plate)
            drawCircle(Tone.Azul, plate * .93f, style = Stroke(plate * .025f))
            drawCircle(Color(0xFFDCE5FF), plate * .74f)
            if (full > .01f) {
                val base = plate * .72f * sqrt(full)
                val wave = Path()
                for (i in 0..72) {
                    val a = i / 72f * 2 * PI.toFloat()
                    val d = base * (1 + .035f * sin(5 * a + turn * 2) + .02f * cos(3 * a - turn))
                    val p = Offset(center.x + d * cos(a), center.y + d * sin(a))
                    if (i == 0) wave.moveTo(p.x, p.y) else wave.lineTo(p.x, p.y)
                }
                wave.close()
                drawPath(wave, Tone.Lemon)
            }
        }
        Box(Modifier.fillMaxSize(.80f).then(tap), contentAlignment = Alignment.Center) {
            if (label != null) Text(label, color = Tone.Noche, fontFamily = Bricolage, fontWeight = FontWeight.Bold, fontSize = (size.value / 8.5f).sp)
        }
    }
}
