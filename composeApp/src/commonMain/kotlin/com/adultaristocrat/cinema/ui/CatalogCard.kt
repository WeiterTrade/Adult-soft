package com.adultaristocrat.cinema.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.adultaristocrat.cinema.api.BaseItem
import com.adultaristocrat.cinema.api.JellyfinApi

/**
 * Карточка вида «Каталог»: обложка слева, справа название, страна, год, рейтинг,
 * жанры и начало описания.
 */
@Composable
fun CatalogCard(
    item: BaseItem,
    api: JellyfinApi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val ui = LocalUi.current
    val fv = rememberFocusVisual()
    val shape = RoundedCornerShape(12.dp)
    val posterW = if (ui.isPhone) 72.dp else if (ui.isTv) 96.dp else 110.dp
    val posterH = posterW / AA.POSTER_RATIO
    Row(
        modifier
            .fillMaxWidth()
            .padding(3.dp)
            .clip(shape)
            .background(if (fv.active) AA.Selector else Color(0xE0101010))
            .border(if (fv.active) 2.dp else 1.dp, if (fv.active) AA.Red else AA.BorderDark, shape)
            .aaClickable(fv, onClick, onLongClick)
            .padding(8.dp),
    ) {
        Box(
            Modifier.size(posterW, posterH).clip(RoundedCornerShape(8.dp)).background(AA.SurfaceHigh),
        ) {
            val url = api.posterUrl(item, 360)
            if (url != null) {
                AsyncImage(url, item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            val pct = item.userData?.playedPercentage
            if (pct != null && pct > 0 && pct < 100) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66000000))) {
                    Box(Modifier.fillMaxWidth((pct / 100.0).toFloat()).height(3.dp).background(AA.Red))
                }
            }
            if (item.userData?.played == true && !item.isSeries) {
                Icon(
                    Icons.Rounded.CheckCircle, "Просмотрено", tint = AA.Green,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(18.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).height(posterH), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    item.seriesName.takeIf { item.isEpisode } ?: item.name ?: "",
                    color = if (fv.active) AA.RedHover else AA.Text,
                    fontWeight = FontWeight.Bold,
                    style = if (ui.isPhone) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                item.communityRating?.takeIf { it > 0f }?.let {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFC107), modifier = Modifier.size(14.dp).padding(top = 2.dp))
                    Text(formatRating(it), color = AA.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            item.originalTitle?.takeIf { it.isNotBlank() && it != item.name }?.let {
                Text(it, color = AA.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Страна с флагом и год
            val country = item.productionLocations.firstNotNullOfOrNull { Countries.find(it) }
            val countryText = country?.ru ?: item.productionLocations.firstOrNull()
            if (countryText != null || item.yearLabel != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (country != null) {
                        AsyncImage(
                            country.flagUrl, country.ru, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(16.dp, 11.dp).clip(RoundedCornerShape(2.dp)),
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        listOfNotNull(countryText, item.yearLabel).joinToString("  •  "),
                        color = AA.TextDim, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (item.genres.isNotEmpty()) {
                Text(
                    item.genres.joinToString(", "),
                    color = AA.RedHover, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            val overview = item.overview?.replace(Regex("<[^>]*>"), "")?.trim()
            if (!overview.isNullOrEmpty() && !ui.isPhone) {
                Text(
                    overview,
                    color = Color(0xFFC8C8C8), fontSize = if (ui.isPhone) 12.sp else 13.sp,
                    lineHeight = if (ui.isPhone) 15.sp else 17.sp,
                    maxLines = if (ui.isPhone) 3 else 4, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
