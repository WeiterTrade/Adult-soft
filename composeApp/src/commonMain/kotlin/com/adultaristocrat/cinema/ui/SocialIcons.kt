package com.adultaristocrat.cinema.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adultaristocrat.cinema.social.SocialLink

private val ORDER = listOf("Instagram", "X", "TikTok", "OnlyFans", "Fansly", "Telegram", "YouTube", "Facebook", "Сайт")

/** Не соцсети — не показываем (IMDb мог остаться в кэше старых версий) */
private val HIDDEN = setOf("IMDb")

/** Фирменный фон значка */
private fun brandBrush(network: String): Brush = when (network) {
    "Instagram" -> Brush.linearGradient(
        listOf(Color(0xFFFEDA75), Color(0xFFFA7E1E), Color(0xFFD62976), Color(0xFF962FBF), Color(0xFF4F5BD5)),
        start = Offset(0f, Float.POSITIVE_INFINITY), end = Offset(Float.POSITIVE_INFINITY, 0f),
    )
    "X", "TikTok" -> Brush.linearGradient(listOf(Color.Black, Color.Black))
    "YouTube" -> Brush.linearGradient(listOf(Color(0xFFFF0000), Color(0xFFFF0000)))
    "Facebook" -> Brush.linearGradient(listOf(Color(0xFF1877F2), Color(0xFF1877F2)))
    "Telegram" -> Brush.linearGradient(listOf(Color(0xFF37BBFE), Color(0xFF007DBB)), start = Offset(0f, 0f), end = Offset(0f, Float.POSITIVE_INFINITY))
    "OnlyFans" -> Brush.linearGradient(listOf(Color(0xFF00AFF0), Color(0xFF00AFF0)))
    "Fansly" -> Brush.linearGradient(listOf(Color(0xFF2699F7), Color(0xFF2699F7)))
    else -> Brush.linearGradient(listOf(Color(0xFF4A5A6A), Color(0xFF2E3A46)), start = Offset(0f, 0f), end = Offset(0f, Float.POSITIVE_INFINITY))
}

/** Ряд круглых значков соцсетей (как на сайтах-каталогах). Нажатие открывает ссылку. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SocialIconRow(links: List<SocialLink>, onOpen: (SocialLink) -> Unit, modifier: Modifier = Modifier) {
    val shown = links.filter { it.network !in HIDDEN }
    if (shown.isEmpty()) return
    val sorted = shown.sortedBy { ORDER.indexOf(it.network).let { i -> if (i < 0) ORDER.size else i } }
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        sorted.forEach { l -> SocialIconButton(l) { onOpen(l) } }
    }
}

/** Домен сети — для её собственного значка (favicon), который отдаёт сам сайт */
private fun iconDomain(link: SocialLink): String? = when (link.network) {
    "Instagram" -> "instagram.com"
    "X" -> "x.com"
    "TikTok" -> "tiktok.com"
    "YouTube" -> "youtube.com"
    "Facebook" -> "facebook.com"
    "Telegram" -> "telegram.org"
    "OnlyFans" -> "onlyfans.com"
    "Fansly" -> "fansly.com"
    else -> link.url.substringAfter("://", "").substringBefore('/').substringBefore('?').removePrefix("www.").takeIf { it.contains('.') }
}

/** Официальный значок сайта через сервис значков Google (тот же, что в результатах поиска) */
private fun iconUrl(link: SocialLink): String? =
    iconDomain(link)?.let { "https://www.google.com/s2/favicons?domain=$it&sz=128" }

@Composable
private fun SocialIconButton(link: SocialLink, onClick: () -> Unit) {
    val fv = rememberFocusVisual()
    // Официальный значок загружается из интернета; пока его нет (или нет сети) — рисованный
    val painter = rememberAsyncImagePainter(iconUrl(link))
    val painterState by painter.state.collectAsState()
    val official = painterState is AsyncImagePainter.State.Success &&
        painter.intrinsicSize.let { it.isSpecified && it.width >= 32f }
    Box(
        Modifier
            .size(46.dp)
            .border(if (fv.active) 2.dp else 0.dp, if (fv.active) AA.Red else Color.Transparent, CircleShape)
            .padding(if (fv.active) 3.dp else 0.dp)
            .clip(CircleShape)
            .then(if (official) Modifier.background(Color.White) else Modifier.background(brandBrush(link.network)))
            .then(if (!official && (link.network == "X" || link.network == "TikTok")) Modifier.border(1.dp, Color(0xFF3A3A3A), CircleShape) else Modifier)
            .clickable(interactionSource = fv.interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = link.network + " " + link.handle },
        contentAlignment = Alignment.Center,
    ) {
        val glyph = Color.White
        if (official) {
            Image(painter, null, contentScale = ContentScale.Fit, modifier = Modifier.size(28.dp))
        } else when (link.network) {
            "OnlyFans" -> Text("OF", color = glyph, fontSize = 15.sp, fontWeight = FontWeight.Black)
            "Fansly" -> Text("F", color = glyph, fontSize = 19.sp, fontWeight = FontWeight.Black)
            "TikTok" -> Box(Modifier.fillMaxSize().padding(12.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    translate(-size.width * 0.05f, -size.height * 0.04f) { drawGlyph("TikTok", Color(0xFF25F4EE)) }
                    translate(size.width * 0.05f, size.height * 0.04f) { drawGlyph("TikTok", Color(0xFFFE2C55)) }
                    drawGlyph("TikTok", glyph)
                }
            }
            else -> Canvas(Modifier.fillMaxSize().padding(12.dp)) { drawGlyph(link.network, glyph) }
        }
    }
}

private fun DrawScope.p(x: Float, y: Float) = Offset(size.width * x, size.height * y)

private fun DrawScope.drawGlyph(network: String, c: Color) {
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
            val tri = Path().apply {
                moveTo(size.width * 0.3f, size.height * 0.2f)
                lineTo(size.width * 0.84f, size.height * 0.5f)
                lineTo(size.width * 0.3f, size.height * 0.8f)
                close()
            }
            drawPath(tri, c)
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
            drawPath(plane, c)
        }
        else -> { // сайт — глобус
            drawCircle(c, s * 0.44f, p(0.5f, 0.5f), style = stroke)
            drawOval(c, p(0.32f, 0.06f), Size(s * 0.36f, s * 0.88f), style = stroke)
            drawLine(c, p(0.08f, 0.5f), p(0.92f, 0.5f), w, StrokeCap.Round)
        }
    }
}
