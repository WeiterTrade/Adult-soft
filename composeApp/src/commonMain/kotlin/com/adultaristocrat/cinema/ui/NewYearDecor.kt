package com.adultaristocrat.cinema.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.adultaristocrat.cinema.AppState
import com.adultaristocrat.cinema.NewYear
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val Gold = Color(0xFFE8C463)
private val GoldDeep = Color(0xFFB8892E)

/** Праздничное оформление сейчас включено (13 декабря – 15 января по местному времени) */
@Composable
fun newYearSeason(): Boolean = LocalAppState.current?.holiday?.season == true

/** Новогодний колпак: красный, с белой опушкой и помпоном. Рисуется поверх логотипа или кнопки. */
@Composable
fun SantaHat(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        // Колпак нарисован в системе 300×220 и растягивается под размер
        val sx = size.width / 300f
        val sy = size.height / 220f
        fun p(x: Float, y: Float) = Offset(x * sx, y * sy)
        val cone = Path().apply {
            moveTo(40 * sx, 170 * sy)
            cubicTo(60 * sx, 95 * sy, 110 * sx, 35 * sy, 175 * sx, 28 * sy)
            cubicTo(225 * sx, 24 * sy, 262 * sx, 52 * sy, 270 * sx, 98 * sy)
            cubicTo(258 * sx, 80 * sy, 236 * sx, 70 * sy, 214 * sx, 76 * sy)
            cubicTo(232 * sx, 100 * sy, 240 * sx, 135 * sy, 250 * sx, 170 * sy)
            close()
        }
        drawPath(
            cone,
            Brush.linearGradient(listOf(Color(0xFFFF4A3D), Color(0xFFC40F12), Color(0xFF6E0006)), p(40f, 30f), p(260f, 180f)),
        )
        drawLine(Color(0x55FF9A8A), p(92f, 118f), p(196f, 48f), strokeWidth = 7 * sx, cap = StrokeCap.Round)
        val fur = Brush.radialGradient(listOf(Color.White, Color(0xFFEEF1F6), Color(0xFFC9CFDA)), p(120f, 165f), 180 * sx)
        drawRoundRect(fur, p(22f, 152f), Size(250 * sx, 50 * sy), CornerRadius(25 * sx, 25 * sy))
        listOf(45f, 80f, 120f, 160f, 200f, 240f).forEach { x -> drawCircle(Color.White, 9.5f * sx, p(x, 158f)) }
        drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFD5DAE3)), p(266f, 100f), 30 * sx), 24 * sx, p(272f, 108f))
    }
}

/** Логотип с колпаком: колпак «надет» на корону */
@Composable
fun HatOverlay(logoSize: Dp) {
    SantaHat(
        Modifier
            .offset(x = logoSize * 0.24f, y = -logoSize * 0.1f)
            .size(width = logoSize * 0.56f, height = logoSize * 0.56f * 220f / 300f)
            .rotate(8f),
    )
}

/**
 * Еловая ветка с тёплыми огоньками и шарами, провисает дугами вдоль верха экрана.
 * Огоньки мягко мерцают по очереди.
 */
@Composable
fun NewYearGarland(modifier: Modifier = Modifier, span: Dp = 240.dp) {
    val t by rememberInfiniteTransition().animateFloat(
        0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing), RepeatMode.Restart),
    )
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val top = h * 0.12f
        val sag = h * 0.38f
        val n = maxOf(1, (w / span.toPx()).toInt())
        val step = w / n
        fun yAt(x: Float): Float {
            val k = ((x / step).toInt()).coerceAtMost(n - 1)
            val tt = (x - k * step) / step
            return top + sag * 4 * tt * (1 - tt)
        }
        // Хвоя: короткие зелёные иголки вдоль дуги (одинаковые при каждой перерисовке)
        val rnd = Random(7)
        val greens = listOf(Color(0xFF0F4D22), Color(0xFF176B30), Color(0xFF0B3A1A), Color(0xFF1F7A3A))
        val needle = 2.2.dp.toPx()
        var x = 0f
        val dx = 3.dp.toPx()
        while (x <= w) {
            val y = yAt(x)
            repeat(3) {
                val a = rnd.nextDouble(0.0, 2 * PI)
                val len = rnd.nextDouble(4.0, 8.5).toFloat() * density
                drawLine(
                    greens[rnd.nextInt(greens.size)], Offset(x, y),
                    Offset(x + (cos(a) * len).toFloat(), y + (sin(a) * len * 0.75).toFloat()),
                    strokeWidth = needle, cap = StrokeCap.Round,
                )
            }
            x += dx
        }
        // Шары под крючками
        for (k in 1 until n) {
            val hx = k * step
            val len = h * 0.34f
            val r = h * 0.13f
            val c = if (k % 2 == 0) Color(0xFFD4AF37) else Color(0xFFCC0000)
            drawLine(GoldDeep, Offset(hx, top), Offset(hx, top + len), strokeWidth = 1.dp.toPx())
            drawCircle(Brush.radialGradient(listOf(Color.White, c, Color.Black), Offset(hx - r * 0.35f, top + len + r * 0.65f), r * 2.2f), r, Offset(hx, top + len + r))
        }
        // Огоньки: тёплые, изредка красные
        val gap = 22.dp.toPx()
        var i = 0
        x = gap / 2
        while (x < w) {
            val y = yAt(x)
            val phase = ((t + i * 0.37f) % 1f)
            val b = 0.55f + 0.45f * sin(phase * 2 * PI).toFloat().coerceAtLeast(-1f)
            val c = if (i % 5 == 3) Color(0xFFFF4A3A) else Color(0xFFFFE7A8)
            val r = 2.6.dp.toPx()
            drawCircle(c.copy(alpha = 0.22f * b), r * 3.2f, Offset(x, y))
            drawCircle(c.copy(alpha = 0.6f + 0.4f * b), r, Offset(x, y))
            drawCircle(Color.White.copy(alpha = 0.8f * b), r * 0.4f, Offset(x - r * 0.25f, y - r * 0.25f))
            x += gap
            i++
        }
    }
}

/** Ветка с огоньками и (31 декабря и 1–15 января) надпись — вверху приложения */
@Composable
fun NewYearTop(state: AppState) {
    val h = state.holiday
    if (!h.season) return
    val ui = LocalUi.current
    Column(Modifier.fillMaxWidth()) {
        NewYearGarland(
            Modifier.fillMaxWidth().height(if (ui.isPhone) 26.dp else 32.dp),
            span = if (ui.isPhone) 170.dp else 260.dp,
        )
        h.banner?.let { NewYearBanner(it) }
    }
}

@Composable
private fun NewYearBanner(text: String) {
    val ui = LocalUi.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ui.hPad, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF2A0000), Color(0xFF5A0000), Color(0xFF2A0000))))
            .border(1.dp, GoldDeep, RoundedCornerShape(12.dp))
            .padding(vertical = if (ui.isPhone) 5.dp else 7.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("✦", color = Gold, fontSize = if (ui.isPhone) 13.sp else 16.sp)
        Spacer(Modifier.size(10.dp))
        Text(
            text.uppercase(),
            color = Color(0xFFF5E3A3),
            fontWeight = FontWeight.ExtraBold,
            fontSize = if (ui.isPhone) 14.sp else 18.sp,
            letterSpacing = 1.5.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(10.dp))
        Text("✦", color = Gold, fontSize = if (ui.isPhone) 13.sp else 16.sp)
    }
}

/** Окно-поздравление 1 января (появляется поверх всего, даже во время фильма) */
@Composable
fun NewYearGreeting(year: Int, onClose: () -> Unit) {
    val ui = LocalUi.current
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF3A0000), Color(0xFF120000))))
                .border(1.5.dp, GoldDeep, RoundedCornerShape(22.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            NewYearGarland(Modifier.fillMaxWidth().height(34.dp), span = 150.dp)
            Box(Modifier.padding(top = 18.dp)) {
                Logo(if (ui.isPhone) 96.dp else 120.dp)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "С Новым $year годом!",
                color = Gold, fontWeight = FontWeight.ExtraBold,
                fontSize = if (ui.isPhone) 26.sp else 32.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                NewYear.greetingText(year),
                color = Color(0xFFEDE3D0), fontSize = if (ui.isPhone) 15.sp else 17.sp,
                lineHeight = if (ui.isPhone) 21.sp else 24.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 26.dp),
            )
            Spacer(Modifier.height(20.dp))
            AAButton("Спасибо!", null, onClose, Modifier.focusRequester(focus))
            Spacer(Modifier.height(22.dp))
        }
    }
    LaunchedEffect(Unit) {
        delay(200)
        runCatching { focus.requestFocus() }
    }
}
