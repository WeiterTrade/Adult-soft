package com.adultaristocrat.cinema.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.adultaristocrat.cinema.AppConfig
import com.adultaristocrat.cinema.AppState
import com.adultaristocrat.cinema.AppTab
import com.adultaristocrat.cinema.Route
import com.adultaristocrat.cinema.ui.screens.HomeMode
import com.adultaristocrat.cinema.ui.screens.HomeModel
import kotlinx.coroutines.delay

/*
 * Вид «Каталог»: верхняя панель (☰, название раздела, поиск, фильтр) и выдвижное меню слева
 * с разделами, жанрами и вкладками — как в классических приложениях-каталогах. Цвета — приложения.
 */

private fun homeModel(state: AppState): HomeModel = state.model(state.homeRoute()) { HomeModel(state) }

@Composable
fun CatalogShell(state: AppState, route: Route, content: @Composable () -> Unit) {
    val focusManager = LocalFocusManager.current
    val rootScreen = route is Route.Tab
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            if (rootScreen) CatalogTopBar(state, route as Route.Tab)
            Box(
                Modifier.weight(1f).fillMaxWidth().onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when {
                        e.key == Key.Menu -> { state.drawerOpen = !state.drawerOpen; true }
                        // Пульт: «влево» у левого края экрана открывает меню
                        rootScreen && e.key == Key.DirectionLeft -> {
                            if (!focusManager.moveFocus(FocusDirection.Left)) state.drawerOpen = true
                            true
                        }
                        else -> false
                    }
                },
            ) { content() }
        }
        CatalogDrawer(state)
    }
}

@Composable
private fun CatalogTopBar(state: AppState, route: Route.Tab) {
    val ui = LocalUi.current
    val home = if (route.tab == AppTab.HOME) homeModel(state) else null
    val title = when {
        home != null -> when (val m = home.mode) {
            HomeMode.Latest -> "Новинки"
            HomeMode.All -> "Все фильмы"
            is HomeMode.Library -> home.views.firstOrNull { it.id == m.id }?.name ?: "Библиотека"
            HomeMode.Offline -> "Офлайн-библиотека"
        }
        else -> route.tab.title
    }
    val subtitle = home?.filter?.genres?.takeIf { it.isNotEmpty() }?.sorted()?.joinToString(", ") ?: AppConfig.APP_NAME
    Column(Modifier.fillMaxWidth().background(Color(0xF20E0E0E))) {
        Row(
            Modifier.fillMaxWidth().height(if (ui.isPhone) 58.dp else 66.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarIcon(Icons.Rounded.Menu, "Меню") { state.drawerOpen = true }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title, color = AA.Text, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(subtitle, color = AA.TextDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (home != null) {
                BarIcon(Icons.Rounded.FilterList, "Фильтр", active = home.filter.isActive) { home.openFilter() }
            }
            if (route.tab != AppTab.SEARCH) BarIcon(Icons.Rounded.Search, "Поиск") { state.openTab(AppTab.SEARCH) }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(AA.BorderDark))
    }
}

/** Кнопка-значок верхней панели */
@Composable
fun BarIcon(icon: ImageVector, label: String, size: Dp = 46.dp, active: Boolean = false, onClick: () -> Unit) {
    val fv = rememberFocusVisual()
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(if (fv.active) AA.Selector else Color.Transparent)
            .border(if (fv.active) 2.dp else 0.dp, if (fv.active) AA.Red else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(interactionSource = fv.interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = if (active) AA.RedBright else AA.Text, modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
private fun CatalogDrawer(state: AppState) {
    val open = state.drawerOpen
    AnimatedVisibility(open, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.fillMaxSize().background(Color(0xB3000000))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { state.drawerOpen = false },
        )
    }
    AnimatedVisibility(open, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
        DrawerPanel(state)
    }
}

@Composable
private fun DrawerPanel(state: AppState) {
    val ui = LocalUi.current
    val home = homeModel(state)
    val route = state.current
    val onHome = route is Route.Tab && route.tab == AppTab.HOME
    val tab = (route as? Route.Tab)?.tab
    var genresOpen by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { firstFocus.requestFocus() }
    }
    if (genresOpen) LaunchedEffect(home.mode) { home.loadSideGenres() }

    fun close() { state.drawerOpen = false }
    fun section(m: HomeMode) {
        state.openTab(AppTab.HOME)
        home.select(m)
        close()
    }
    fun goTab(t: AppTab) {
        state.openTab(t)
        close()
    }

    LazyColumn(
        Modifier
            .width(if (ui.isPhone) 280.dp else 320.dp)
            .fillMaxHeight()
            .background(Color(0xFF0D0D0D))
            .border(1.dp, AA.BorderDark)
            // Пульт: «вправо» закрывает меню и возвращает к фильмам
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) { close(); true } else false
            },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "head") {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(40.dp)
                Spacer(Modifier.width(12.dp))
                Text(AppConfig.APP_NAME.uppercase(), style = brandStyle(16), maxLines = 1)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(AA.BorderDark))
        }
        if (!state.offlineMode) {
            item(key = "continue") {
                DrawerItem("Продолжить просмотр", Icons.Rounded.PlayArrow, false, Modifier.focusRequester(firstFocus)) { goTab(AppTab.CONTINUE) }
            }
            item(key = "latest") {
                DrawerItem("Новинки", Icons.Rounded.NewReleases, onHome && home.mode == HomeMode.Latest) { section(HomeMode.Latest) }
            }
            item(key = "all") {
                DrawerItem("Все фильмы", Icons.Rounded.Movie, onHome && home.mode == HomeMode.All) { section(HomeMode.All) }
            }
            items(home.views, key = { "v:" + it.id }) { v ->
                DrawerItem(v.name ?: "", Icons.Rounded.VideoLibrary, onHome && home.mode == HomeMode.Library(v.id)) {
                    section(HomeMode.Library(v.id))
                }
            }
        } else {
            item(key = "offline") {
                DrawerItem("Офлайн-библиотека", Icons.Rounded.FolderShared, onHome, Modifier.focusRequester(firstFocus)) { section(HomeMode.Offline) }
            }
        }
        // Жанры раскрываются списком
        item(key = "genres") {
            DrawerItem(
                "Жанры", Icons.Rounded.Category, false,
                trailing = if (genresOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            ) { genresOpen = !genresOpen }
        }
        if (genresOpen) {
            item(key = "g-all") {
                DrawerItem("Все жанры", null, onHome && home.filter.genres.isEmpty(), indent = true) {
                    state.openTab(AppTab.HOME); home.selectGenre(null); close()
                }
            }
            val genres = home.sideGenres
            if (genres == null) {
                item(key = "g-loading") { Text("Загрузка…", color = AA.TextDim, modifier = Modifier.padding(start = 56.dp, top = 8.dp, bottom = 8.dp)) }
            } else {
                items(genres, key = { "g:$it" }) { g ->
                    DrawerItem(g, null, onHome && home.filter.genres == setOf(g), indent = true) {
                        state.openTab(AppTab.HOME); home.selectGenre(g); close()
                    }
                }
            }
        }
        item(key = "div1") { DrawerDivider() }
        if (!state.offlineMode) {
            item(key = "random") { DrawerItem("Случайное", Icons.Rounded.Shuffle, tab == AppTab.RANDOM) { goTab(AppTab.RANDOM) } }
            item(key = "collections") { DrawerItem("Коллекции", Icons.Rounded.ViewList, tab == AppTab.COLLECTIONS) { goTab(AppTab.COLLECTIONS) } }
            item(key = "favorites") { DrawerItem("Избранное", Icons.Rounded.Bookmarks, tab == AppTab.FAVORITES) { goTab(AppTab.FAVORITES) } }
        }
        item(key = "history") { DrawerItem("История", Icons.Rounded.History, tab == AppTab.HISTORY) { goTab(AppTab.HISTORY) } }
        item(key = "div2") { DrawerDivider() }
        item(key = "search") { DrawerItem("Поиск", Icons.Rounded.Search, tab == AppTab.SEARCH) { goTab(AppTab.SEARCH) } }
        if (state.platform.fileStore != null && !state.offlineMode) {
            item(key = "download") {
                DrawerItem(if (state.downloads.running) "Скачивание библиотеки…" else "Скачать библиотеку", Icons.Rounded.Download, false) {
                    state.showDownloads = true; close()
                }
            }
        }
        item(key = "settings") { DrawerItem("Настройки", Icons.Rounded.Settings, tab == AppTab.SETTINGS) { goTab(AppTab.SETTINGS) } }
        item(key = "bottom") { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun DrawerDivider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(AA.BorderDark))
}

@Composable
private fun DrawerItem(
    text: String,
    icon: ImageVector?,
    selected: Boolean,
    modifier: Modifier = Modifier,
    indent: Boolean = false,
    trailing: ImageVector? = null,
    onClick: () -> Unit,
) {
    val fv = rememberFocusVisual()
    Row(
        modifier
            .fillMaxWidth()
            .height(if (indent) 44.dp else 54.dp)
            .background(
                when {
                    selected -> AA.Red
                    fv.active -> AA.Selector
                    else -> Color.Transparent
                }
            )
            .border(if (fv.active) 2.dp else 0.dp, if (fv.active) AA.Text else Color.Transparent)
            .clickable(interactionSource = fv.interaction, indication = null, onClick = onClick)
            .padding(start = if (indent) 56.dp else 18.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = AA.Text, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(18.dp))
        }
        Text(
            text,
            color = if (fv.active && !selected) AA.RedHover else AA.Text,
            style = if (indent) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
            fontWeight = if (indent) FontWeight.Normal else FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) Icon(trailing, null, tint = AA.TextDim, modifier = Modifier.size(22.dp))
    }
}
