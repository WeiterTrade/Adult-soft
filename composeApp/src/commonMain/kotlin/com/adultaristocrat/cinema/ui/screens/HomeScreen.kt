package com.adultaristocrat.cinema.ui.screens

import com.adultaristocrat.cinema.AppConfig
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.FilterListOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import com.adultaristocrat.cinema.ui.AA
import com.adultaristocrat.cinema.ui.aaClickable
import com.adultaristocrat.cinema.ui.rememberFocusVisual
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.adultaristocrat.cinema.AppState
import com.adultaristocrat.cinema.Route
import com.adultaristocrat.cinema.api.BaseItem
import com.adultaristocrat.cinema.api.ItemFilter
import com.adultaristocrat.cinema.api.ItemsResult
import com.adultaristocrat.cinema.ui.Countries
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.adultaristocrat.cinema.ui.AAChip
import com.adultaristocrat.cinema.ui.GridModel
import com.adultaristocrat.cinema.ui.LocalUi
import com.adultaristocrat.cinema.ui.PagedGrid
import com.adultaristocrat.cinema.ui.SectionTitle
import com.adultaristocrat.cinema.ui.WideCard
import kotlinx.coroutines.launch

/** Что показывать на главной */
sealed class HomeMode {
    data object All : HomeMode()
    data object Latest : HomeMode()
    data class Library(val id: String) : HomeMode()
    /** Фильмы из сетевых папок */
    data object Offline : HomeMode()
}

class HomeModel(private val state: AppState) {
    private val api = state.api
    var views by mutableStateOf<List<BaseItem>>(emptyList())
    var collections by mutableStateOf<List<BaseItem>>(emptyList())
    var mode by mutableStateOf<HomeMode>(if (state.offlineMode) HomeMode.Offline else HomeMode.Latest)
    var filter by mutableStateOf(ItemFilter())
    /** Что реально есть в разделе: жанры, годы, страны (null — загружается) */
    var facets by mutableStateOf<FilterFacets?>(null)
    var showFilter by mutableStateOf(false)

    // Лёгкий список фильмов текущего раздела — для фильтра по странам и списков годов/стран
    private val indexLock = Mutex()
    private var index: List<BaseItem>? = null
    private var indexMode: HomeMode? = null

    private fun sortOf(m: HomeMode): Pair<String, String> = when (m) {
        HomeMode.All -> "ProductionYear,PremiereDate,SortName" to "Descending"
        else -> "DateCreated,SortName" to "Descending"
    }

    private suspend fun index(): List<BaseItem> = indexLock.withLock {
        val m = mode
        val cached = index
        if (cached != null && indexMode == m) return@withLock cached
        val (sortBy, order) = sortOf(m)
        val list: List<BaseItem> = when (m) {
            HomeMode.Offline -> state.offline.items()
            HomeMode.All, HomeMode.Latest -> api.facetIndex(null, sortBy, order)
            is HomeMode.Library -> api.facetIndex(m.id, sortBy, order)
        }
        index = list
        indexMode = m
        list
    }

    private fun matches(item: BaseItem, f: ItemFilter): Boolean =
        (f.genres.isEmpty() || item.genres.any { g -> g in f.genres }) &&
            (f.years.isEmpty() || item.productionYear in f.years) &&
            (f.countries.isEmpty() || item.productionLocations.any { c -> Countries.key(c) in f.countries })

    val grid = GridModel(state.scope) { start, limit ->
        val f = filter
        val types = f.types.takeIf { it.isNotEmpty() }?.joinToString(",") ?: AppConfig.CONTENT_TYPES
        val m = mode
        val (sortBy, order) = sortOf(m)
        when {
            m == HomeMode.Offline -> state.offline.query(f, null, start, limit)
            // Сервер не умеет фильтровать по странам — отбираем сами, а карточки догружаем по Id
            f.countries.isNotEmpty() -> {
                val all = index().filter { matches(it, f) }
                val page = all.drop(start).take(limit)
                val loaded: Map<String, BaseItem> = if (page.isEmpty()) emptyMap() else api.items(
                    ids = page.joinToString(",") { it.id }, types = null,
                    sortBy = sortBy, sortOrder = order, limit = page.size,
                ).items.associateBy { it.id }
                ItemsResult(page.mapNotNull { loaded[it.id] }, all.size)
            }
            else -> api.items(
                parentId = (m as? HomeMode.Library)?.id, types = types, sortBy = sortBy, sortOrder = order,
                genres = f.genres, years = f.years, startIndex = start, limit = limit,
            )
        }
    }

    init {
        if (!state.offlineMode) loadServerData()
    }

    private fun loadServerData() {
        state.scope.launch { runCatching { api.views() }.onSuccess { views = it } }
        state.scope.launch {
            runCatching { api.items(types = "BoxSet", sortBy = "DateCreated", sortOrder = "Descending", limit = 20) }
                .onSuccess { collections = it.items }
        }
    }

    /** Обновление жестом: заново разделы, подборки и списки фильтра */
    fun refreshServerData() {
        facets = null
        index = null
        sideGenres = null
        if (!state.offlineMode) loadServerData()
    }

    fun select(m: HomeMode) {
        if (m == mode) return
        mode = m
        facets = null
        sideGenres = null
        grid.reload()
    }

    /** Вид «Каталог»: жанры текущего раздела для боковой панели (null — загружается) */
    var sideGenres by mutableStateOf<List<String>?>(null)
    private var genresLoading = false

    fun loadSideGenres() {
        if (sideGenres != null || genresLoading) return
        genresLoading = true
        state.scope.launch {
            try {
                val list = runCatching { index() }.getOrDefault(emptyList())
                var genres = list.flatMap { it.genres }.distinct().sorted()
                if (genres.isEmpty() && !state.offlineMode) genres = runCatching { api.genres() }.getOrDefault(emptyList())
                sideGenres = genres
            } finally {
                genresLoading = false
            }
        }
    }

    /** Выбор жанра в боковой панели (null — все жанры); остальные условия фильтра сохраняются */
    fun selectGenre(g: String?) {
        applyFilter(filter.copy(genres = if (g == null) emptySet() else setOf(g)))
    }

    fun openFilter() {
        showFilter = true
        if (facets == null) state.scope.launch {
            val list = runCatching { index() }.getOrDefault(emptyList())
            var genres = list.flatMap { it.genres }.distinct().sorted()
            if (genres.isEmpty() && !state.offlineMode) genres = runCatching { api.genres() }.getOrDefault(emptyList())
            facets = FilterFacets.from(list, genres)
        }
    }

    fun applyFilter(f: ItemFilter) {
        showFilter = false
        if (f != filter) {
            filter = f
            grid.reload()
        }
    }
}

@Composable
fun HomeScreen(state: AppState, route: Route.Tab) {
    val model = state.model(route) { HomeModel(state) }
    val ui = LocalUi.current
    val catalog = state.catalogLayout
    if (catalog) LaunchedEffect(model.mode, model.sideGenres == null) { model.loadSideGenres() }

    if (catalog && !ui.isPhone) {
        // «Каталог» на ТВ, ПК и планшете: разделы и жанры списком слева, фильмы справа
        Row(Modifier.fillMaxSize()) {
            CatalogSidebar(state, model)
            HomeGrid(state, model, sidebar = true, modifier = Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        HomeGrid(state, model, sidebar = false, modifier = Modifier.fillMaxSize())
    }

    if (model.showFilter) {
        FilterDialog(model.filter, model.facets) { model.applyFilter(it) }
    }
}

@Composable
private fun HomeGrid(state: AppState, model: HomeModel, sidebar: Boolean, modifier: Modifier) {
    val ui = LocalUi.current
    val api = state.api
    val catalog = state.catalogLayout

    PagedGrid(
        model = model.grid,
        api = api,
        onItemClick = { state.navigate(Route.Detail(it.id)) },
        modifier = modifier,
        emptyText = when {
            !state.offlineMode -> "Здесь пока пусто"
            state.offline.state.sources.isEmpty() ->
                "Офлайн-библиотека пуста.\nПодключите источник: Настройки → Офлайн-библиотека."
            else -> "Офлайн-библиотека пуста.\nДобавьте фильмы в папки источника и нажмите «Сканировать папки» в настройках."
        },
        onRefresh = { model.refreshServerData() },
        header = {
            if (!sidebar) item(span = { GridItemSpan(maxLineSpan) }, key = "chips") {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    LazyRow(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        if (!state.offlineMode) {
                            item { AAChip("Новые", model.mode == HomeMode.Latest, { model.select(HomeMode.Latest) }) }
                            item { AAChip("Все", model.mode == HomeMode.All, { model.select(HomeMode.All) }) }
                            items(model.views, key = { it.id }) { v ->
                                AAChip(v.name ?: "", model.mode == HomeMode.Library(v.id), { model.select(HomeMode.Library(v.id)) })
                            }
                        }
                        if (state.offlineMode && state.offline.hasMovies) {
                            item {
                                AAChip(
                                    "Офлайн", model.mode == HomeMode.Offline, { model.select(HomeMode.Offline) },
                                    icon = androidx.compose.material.icons.Icons.Rounded.FolderShared,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    AAChip(
                        if (model.filter.isActive) "Фильтр •" else "", model.filter.isActive,
                        { model.openFilter() }, icon = Icons.Rounded.FilterList,
                    )
                }
            }
            // «Каталог» на телефоне: жанры лентой под разделами
            if (!sidebar && catalog) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "genres-row") {
                    val genres = model.sideGenres.orEmpty()
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        item { AAChip("Все жанры", model.filter.genres.isEmpty(), { model.selectGenre(null) }) }
                        items(genres, key = { "g:$it" }) { g ->
                            AAChip(g, model.filter.genres == setOf(g), { model.selectGenre(g) })
                        }
                    }
                }
            }
            // Активный фильтр: что выбрано + кнопка «Сброс» (палец, OK на пульте, левая или правая кнопка мыши)
            if (model.filter.isActive) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "filter-summary") {
                    val f = model.filter
                    val countryTitles = f.countries.map { k ->
                        model.facets?.countries?.firstOrNull { it.key == k }?.title ?: Countries.title(k, k)
                    }
                    val summary = (f.genres.sorted() + f.years.sortedDescending().map { it.toString() } + countryTitles)
                        .joinToString("  •  ")
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            summary,
                            color = AA.Text,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(12.dp))
                        ResetChip { model.applyFilter(ItemFilter()) }
                    }
                }
            }
            if (model.collections.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "collections") {
                    Column {
                        SectionTitle("Подборки")
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        ) {
                            items(model.collections, key = { it.id }) { c ->
                                WideCard(
                                    c, api,
                                    onClick = { state.navigate(Route.Folder(c.id, c.name ?: "")) },
                                    modifier = Modifier.width(if (ui.isPhone) 240.dp else 300.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "title") {
                val title = when (val m = model.mode) {
                    HomeMode.Latest -> "Новые поступления"
                    HomeMode.All -> "Все фильмы"
                    is HomeMode.Library -> model.views.firstOrNull { it.id == m.id }?.name ?: "Библиотека"
                    HomeMode.Offline -> "Офлайн-библиотека"
                }
                SectionTitle(title)
            }
        },
    )
}

/** Кнопка «Сброс» фильтра */
@Composable
private fun ResetChip(onReset: () -> Unit) {
    val fv = rememberFocusVisual()
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (fv.active) AA.Selector else AA.SurfaceHigh)
            .border(if (fv.active) 2.dp else 1.dp, if (fv.active) AA.Text else AA.Border, RoundedCornerShape(12.dp))
            .aaClickable(fv, onReset, onReset)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.FilterListOff, null, tint = AA.Text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Сброс", color = AA.Text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Боковая панель вида «Каталог»: разделы, фильтр и жанры */
@Composable
private fun CatalogSidebar(state: AppState, model: HomeModel) {
    val ui = LocalUi.current
    LazyColumn(
        Modifier
            .width(if (ui.isTv) 230.dp else 250.dp)
            .fillMaxHeight()
            .background(Color(0xE0080808))
            .border(1.dp, AA.BorderDark),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "h-sections") { SideHeader("Разделы") }
        if (!state.offlineMode) {
            item(key = "latest") {
                SideItem("Новые", Icons.Rounded.NewReleases, model.mode == HomeMode.Latest) { model.select(HomeMode.Latest) }
            }
            item(key = "all") {
                SideItem("Все фильмы", Icons.Rounded.Movie, model.mode == HomeMode.All) { model.select(HomeMode.All) }
            }
            items(model.views, key = { "v:" + it.id }) { v ->
                SideItem(v.name ?: "", Icons.Rounded.VideoLibrary, model.mode == HomeMode.Library(v.id)) {
                    model.select(HomeMode.Library(v.id))
                }
            }
        }
        if (state.offlineMode && state.offline.hasMovies) {
            item(key = "offline") {
                SideItem("Офлайн", Icons.Rounded.FolderShared, model.mode == HomeMode.Offline) { model.select(HomeMode.Offline) }
            }
        }
        item(key = "filter") {
            val f = model.filter
            val extra = f.years.isNotEmpty() || f.countries.isNotEmpty() || f.types.isNotEmpty() || f.genres.size > 1
            SideItem(if (extra) "Фильтр •" else "Фильтр", Icons.Rounded.FilterList, extra) { model.openFilter() }
        }
        if (model.filter.isActive) {
            item(key = "reset") {
                SideItem("Сбросить фильтр", Icons.Rounded.FilterListOff, false) { model.applyFilter(ItemFilter()) }
            }
        }
        item(key = "h-genres") {
            Spacer(Modifier.height(8.dp))
            SideHeader("Жанры")
        }
        item(key = "g-all") {
            SideItem("Все жанры", null, model.filter.genres.isEmpty()) { model.selectGenre(null) }
        }
        val genres = model.sideGenres
        if (genres == null) {
            item(key = "g-loading") {
                Text("Загрузка…", color = AA.TextDim, modifier = Modifier.padding(12.dp))
            }
        } else {
            items(genres, key = { "g:$it" }) { g ->
                SideItem(g, null, model.filter.genres == setOf(g)) { model.selectGenre(g) }
            }
        }
    }
}

@Composable
private fun SideHeader(text: String) {
    Text(
        text.uppercase(),
        color = AA.TextDim,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 4.dp),
    )
}

@Composable
private fun SideItem(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, selected: Boolean, onClick: () -> Unit) {
    val fv = rememberFocusVisual()
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                when {
                    selected -> AA.Red
                    fv.active -> AA.Selector
                    else -> Color.Transparent
                }
            )
            .border(if (fv.active) 2.dp else 0.dp, if (fv.active) AA.Text else Color.Transparent, shape)
            .aaClickable(fv, onClick, null)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (selected) AA.Text else Color(0xCCFFFFFF), modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
        }
        Text(
            text,
            color = if (selected) AA.Text else if (fv.active) AA.RedHover else Color(0xDDFFFFFF),
            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
