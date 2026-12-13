package com.adultaristocrat.cinema.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adultaristocrat.cinema.social.SocialLink

private val ORDER = listOf("Instagram", "X", "TikTok", "OnlyFans", "Fansly", "Telegram", "YouTube", "Facebook", "IMDb", "Сайт")

/** Ряд круглых значков соцсетей (как на сайтах-каталогах). Нажатие открывает ссылку. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SocialIconRow(links: List<SocialLink>, onOpen: (SocialLink) -> Unit, modifier: Modifier = Modifier) {
    if (links.isEmpty()) return
    val sorted = links.sortedBy { ORDER.indexOf(it.network).let { i -> if (i < 0) ORDER.size else i } }
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        sorted.forEach { l -> SocialIconButton(l) { onOpen(l) } }
    }
}

@Composable
private fun SocialIconButton(link: SocialLink, onClick: () -> Unit) {
    val fv = rememberFocusVisual()
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (fv.active) AA.Selector else AA.SurfaceHigher)
            .border(if (fv.active) 2.dp else 1.dp, if (fv.active) AA.Red else AA.BorderDark, CircleShape)
            .clickable(interactionSource = fv.interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = link.network + " " + link.handle },
        contentAlignment = Alignment.Center,
    ) {
        val glyph = Color.White
        when (link.network) {
            "IMDb" -> Text("IMDb", color = glyph, fontSize = 11.sp, fontWeight = FontWeight.Black)
            "OnlyFans" -> Text("OF", color = glyph, fontSize = 15.sp, fontWeight = FontWeight.Black)
            "Fansly" -> Text("F", color = glyph, fontSize = 18.sp, fontWeight = FontWeight.Black)
            else -> Canvas(Modifier.fillMaxSize().padding(11.dp)) { drawGlyph(link.network, glyph, AA.SurfaceHigher) }
        }
    }
}

private fun DrawScope.p(x: Float, y: Float) = Offset(size.width * x, size.height * y)

private fun DrawScope.drawGlyph(network: String, c: Color, bg: Color) {
    val s = size.minDimension
    val w = s * 0.09f
    val stroke = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (network) {
        "Instagram" -> {
            drawRoundRect(c, p(0.06f, 0.06f), Size(s * 0.88f, s * 0.88f), CornerRadius(s * 0.26f), style = stroke)
            drawCircle(c, s * 0.2f, p(0.5f, 0.5f), style = stroke)
            drawCircle(c, s * 0.06f, p(0.74f, 0.26f))
        }
        "X" -> {
            drawLine(c, p(0.14f, 0.12f), p(0.86f, 0.88f), s * 0.13f, StrokeCap.Round)
            drawLine(c, p(0.86f, 0.12f), p(0.14f, 0.88f), s * 0.07f, StrokeCap.Round)
        }
        "TikTok" -> {
            drawCircle(c, s * 0.17f, p(0.36f, 0.7f), style = stroke)
            drawLine(c, p(0.53f, 0.7f), p(0.53f, 0.08f), w, StrokeCap.Round)
            val flag = Path().apply {
                moveTo(size.width * 0.53f, size.height * 0.08f)
                quadraticTo(size.width * 0.6f, size.height * 0.32f, size.width * 0.86f, size.height * 0.34f)
            }
            drawPath(flag, c, style = stroke)
        }
        "YouTube" -> {
            drawRoundRect(c, p(0.02f, 0.18f), Size(s * 0.96f, s * 0.64f), CornerRadius(s * 0.18f))
            val tri = Path().apply {
                moveTo(size.width * 0.41f, size.height * 0.36f)
                lineTo(size.width * 0.66f, size.height * 0.5f)
                lineTo(size.width * 0.41f, size.height * 0.64f)
                close()
            }
            drawPath(tri, bg)
        }
        "Facebook" -> {
            val f = Path().apply {
                moveTo(size.width * 0.5f, size.height * 0.95f)
                lineTo(size.width * 0.5f, size.height * 0.32f)
                quadraticTo(size.width * 0.5f, size.height * 0.08f, size.width * 0.76f, size.height * 0.08f)
            }
            drawPath(f, c, style = Stroke(width = s * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(c, p(0.3f, 0.45f), p(0.72f, 0.45f), s * 0.11f, StrokeCap.Round)
        }
        "Telegram" -> {
            val plane = Path().apply {
                moveTo(size.width * 0.06f, size.height * 0.46f)
                lineTo(size.width * 0.92f, size.height * 0.14f)
                lineTo(size.width * 0.74f, size.height * 0.86f)
                lineTo(size.width * 0.44f, size.height * 0.62f)
                close()
            }
            drawPath(plane, c, style = stroke)
            drawLine(c, p(0.44f, 0.62f), p(0.92f, 0.14f), w, StrokeCap.Round)
        }
        else -> { // сайт — глобус
            drawCircle(c, s * 0.44f, p(0.5f, 0.5f), style = stroke)
            drawOval(c, p(0.32f, 0.06f), Size(s * 0.36f, s * 0.88f), style = stroke)
            drawLine(c, p(0.08f, 0.5f), p(0.92f, 0.5f), w, StrokeCap.Round)
        }
    }
}
