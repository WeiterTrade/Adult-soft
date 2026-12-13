package com.adultaristocrat.cinema.social

import com.adultaristocrat.cinema.AppConfig
import com.adultaristocrat.cinema.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Одна соцсеть: название, адрес, подпись (@ник) */
@Serializable
data class SocialLink(val network: String, val url: String, val handle: String)

/** Что знаем о человеке, чтобы найти его на TMDB без ошибки */
data class PersonClues(
    val name: String,
    /** Имена из биографии: русское, настоящее, псевдонимы */
    val altNames: List<String> = emptyList(),
    /** 1981-09-21 или только год «1981» */
    val birthDate: String? = null,
    /** Человек умер (из Jellyfin / .bio) */
    val deceased: Boolean = false,
    /** Точный id TMDB: из Jellyfin (ProviderIds) или из .bio («* TMDB: 12345») */
    val tmdbId: String? = null,
    /** Ссылки, вписанные в биографию вручную, — главнее TMDB */
    val manual: List<SocialLink> = emptyList(),
)

@Serializable
private data class CacheEntry(val tmdbId: String? = null, val links: List<SocialLink> = emptyList(), val time: Long = 0)

/**
 * Соцсети актрис. Источники (по убыванию доверия):
 *  1. Вписанные вручную в биографию («* YouTube: @ник») — всегда главнее всего.
 *  2. StashDB — база актрис фильмов для взрослых, ссылки правят сами пользователи, обычно свежие
 *     (нужен ключ при сборке STASHDB_API_KEY, иначе пропускается).
 *  3. Wikidata — по точному id TMDB; старые аккаунты там помечаются «устаревшими» или с датой окончания —
 *     такие отбрасываем.
 *  4. TMDB — только если в других источниках этой сети нет.
 * Ссылки YouTube и личных сайтов дополнительно проверяются: если страница не существует (404) — не показываем,
 * берём ссылку из следующего источника.
 *
 * Как не перепутать однофамильцев (TMDB и StashDB):
 *  • дата рождения известна — должна совпасть (день или хотя бы год);
 *  • у нас человек жив, а там указана дата смерти — не тот человек;
 *  • даты нет — принимаем, только если подходящий кандидат ровно один.
 *  Сомневаемся — ничего не показываем: лучше без ссылок, чем чужие.
 */
class SocialLinksService(private val store: KeyValueStore, private val nowMs: () -> Long) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http by lazy { HttpClient() }
    // Ключи задаются только при сборке (секреты GitHub) — пользователю вводить ничего не нужно
    private val key get() = AppConfig.TMDB_API_KEY
    private val stashKey get() = AppConfig.STASHDB_API_KEY

    val enabled: Boolean get() = key.isNotBlank() || stashKey.isNotBlank()

    suspend fun linksFor(p: PersonClues): List<SocialLink> {
        if (!enabled) return p.manual
        val cacheKey = "social2:" + norm(p.name) + ":" + (p.tmdbId ?: "") + ":" + (p.birthDate ?: "")
        val cached = store.get(cacheKey)?.let { runCatching { json.decodeFromString(CacheEntry.serializer(), it) }.getOrNull() }
        // Аккаунты меняются — перепроверяем раз в 3 дня
        val fresh = cached != null && nowMs() - cached.time < 3L * DAY
        val found = if (fresh) cached!!.links else runCatching { fetch(p) }.getOrNull()?.also { (id, links) ->
            store.put(cacheKey, json.encodeToString(CacheEntry.serializer(), CacheEntry(id, links, nowMs())))
        }?.second ?: cached?.links.orEmpty()
        // Вручную вписанные — первыми, из баз добавляем недостающие сети
        val have = p.manual.map { it.network }.toSet()
        return p.manual + found.filter { it.network !in have }
    }

    private suspend fun fetch(p: PersonClues): Pair<String?, List<SocialLink>> = coroutineScope {
        // TMDB: точный id и дата рождения (помогает сверить человека в StashDB)
        var tmdbBirth: String? = null
        val id = if (key.isBlank()) null else runCatching { p.tmdbId?.takeIf { it.isNotBlank() } ?: match(p) }.getOrNull()
        val details = if (id != null) runCatching { get("/person/$id", "append_to_response" to "external_ids") }.getOrNull() else null
        tmdbBirth = details?.str("birthday")?.takeIf { it.isNotBlank() }
        val tmdb = details?.let { links(it) }.orEmpty()

        val wiki = async { if (id != null) runCatching { wikidata(id) }.getOrDefault(emptyList()) else emptyList() }
        val stash = async { if (stashKey.isNotBlank()) runCatching { stashdb(p, p.birthDate ?: tmdbBirth) }.getOrDefault(emptyList()) else emptyList() }

        // По каждой сети — кандидаты в порядке доверия; берём первый живой
        val sources = listOf(stash.await(), wiki.await(), tmdb)
        val networks = sources.flatten().map { it.network }.distinct()
        val out = mutableListOf<SocialLink>()
        for (net in networks) {
            val candidates = sources.flatMap { src -> src.filter { it.network == net } }.distinctBy { it.url.lowercase().trimEnd('/') }
            val alive = candidates.firstOrNull { isAlive(it) } ?: continue
            out += alive
        }
        id to out
    }

    /** Проверка, что страница существует. Instagram, X и TikTok без входа не проверить — им верим. */
    private suspend fun isAlive(l: SocialLink): Boolean {
        if (l.network != "YouTube" && l.network != "Сайт") return true
        return try {
            val code = http.get(l.url) { header("User-Agent", UA) }.status.value
            code != 404 && code != 410
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Сайт не открывается вовсе (домен не существует) — не показываем; YouTube при сбое сети — оставляем
            l.network == "YouTube"
        }
    }

    // ---------------- Wikidata ----------------

    private suspend fun wikidata(tmdbId: String): List<SocialLink> {
        val q = """
            SELECT ?prop ?value WHERE {
              ?item wdt:P4985 "$tmdbId" .
              VALUES (?prop ?p ?ps) {
                ("Instagram" p:P2003 ps:P2003) ("X" p:P2002 ps:P2002) ("TikTok" p:P7085 ps:P7085)
                ("YouTubeId" p:P2397 ps:P2397) ("YouTube" p:P11245 ps:P11245) ("OnlyFans" p:P8604 ps:P8604)
                ("Facebook" p:P2013 ps:P2013) ("Telegram" p:P3789 ps:P3789) ("Сайт" p:P856 ps:P856)
              }
              ?item ?p ?st . ?st ?ps ?value . ?st wikibase:rank ?rank .
              FILTER(?rank != wikibase:DeprecatedRank)
              FILTER NOT EXISTS { ?st pq:P582 ?end }
            } LIMIT 40
        """.trimIndent()
        val r = http.get("https://query.wikidata.org/sparql") {
            parameter("query", q)
            parameter("format", "json")
            header("Accept", "application/sparql-results+json")
            header("User-Agent", UA)
        }
        if (!r.status.isSuccess()) return emptyList()
        val rows = json.parseToJsonElement(r.bodyAsText()).jsonObject["results"]?.jsonObject?.get("bindings")?.jsonArray.orEmpty()
        val out = mutableListOf<SocialLink>()
        for (row in rows) {
            val o = row.jsonObject
            val prop = o["prop"]?.jsonObject?.str("value") ?: continue
            val v = o["value"]?.jsonObject?.str("value")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            out += when (prop) {
                "YouTubeId" -> SocialLink("YouTube", "https://www.youtube.com/channel/$v", "YouTube")
                "YouTube" -> SocialLink("YouTube", "https://www.youtube.com/@" + v.removePrefix("@"), "@" + v.removePrefix("@"))
                "Сайт" -> SocialLink("Сайт", v, v.substringAfter("://").removePrefix("www.").trimEnd('/'))
                else -> SocialLink(prop, urlFor(prop, v.removePrefix("@")) ?: continue, if (prop == "Facebook") v else "@" + v.removePrefix("@"))
            }
        }
        // Сначала ник YouTube (@…), потом id канала
        return out.sortedBy { if (it.network == "YouTube" && "/channel/" in it.url) 1 else 0 }
    }

    // ---------------- StashDB ----------------

    private suspend fun stashdb(p: PersonClues, birth: String?): List<SocialLink> {
        suspend fun search(fields: String): List<JsonObject>? {
            val q = "query(\$t: String!) { searchPerformer(term: \$t, limit: 8) { $fields } }"
            val body = buildJsonObject {
                put("query", q)
                put("variables", buildJsonObject { put("t", p.name) })
            }.toString()
            val r = http.post("https://stashdb.org/graphql") {
                header("ApiKey", stashKey)
                header("User-Agent", UA)
                setBody(TextContent(body, ContentType.Application.Json))
            }
            if (!r.status.isSuccess()) return null
            return (json.parseToJsonElement(r.bodyAsText()).jsonObject["data"] as? JsonObject)
                ?.get("searchPerformer")?.jsonArray?.map { it.jsonObject }
        }
        val base = "name disambiguation aliases deleted urls { url site { name } }"
        // Дата рождения в схеме StashDB менялась — если поле не принято, ищем без неё (тогда нужен единственный кандидат)
        val withBirth = search("$base birth_date")
        val list = withBirth ?: search(base) ?: return emptyList()
        val names = (listOf(p.name) + p.altNames).map { norm(it) }.filter { it.isNotEmpty() }.toSet()
        val byName = list.filter { o ->
            o["deleted"]?.jsonPrimitive?.booleanOrNull != true &&
                (norm(o.str("name") ?: "") in names ||
                    o["aliases"]?.jsonArray.orEmpty().any { a -> norm(a.jsonPrimitive.contentOrNull ?: "") == norm(p.name) })
        }
        val ours = if (withBirth != null) birth?.trim()?.takeIf { it.length >= 4 } else null
        val pick = if (ours != null) {
            byName.firstOrNull { o ->
                val b = o.str("birth_date")?.trim().orEmpty()
                b.length >= 4 && (if (ours.length >= 10 && b.length >= 10) b.take(10) == ours.take(10) else b.take(4) == ours.take(4))
            }
        } else {
            byName.singleOrNull()
        } ?: return emptyList()
        val out = mutableListOf<SocialLink>()
        pick["urls"]?.jsonArray.orEmpty().forEach { u ->
            val o = u.jsonObject
            val url = o.str("url")?.trim()?.takeIf { it.startsWith("http") } ?: return@forEach
            val site = o["site"]?.jsonObject?.str("name").orEmpty().lowercase()
            val net = networkOf(url).takeIf { it != "Сайт" }
                ?: if (site == "home" || site == "website" || site.contains("official")) "Сайт" else return@forEach
            out += SocialLink(net, url, handleOf(net, url))
        }
        return out
    }

    // ---------------- TMDB ----------------

    private suspend fun match(p: PersonClues): String? {
        val names = (listOf(p.name) + p.altNames).map { norm(it) }.filter { it.isNotEmpty() }.toSet()
        val found = get("/search/person", "query" to p.name, "include_adult" to "true")
            ?.get("results")?.jsonArray?.toList().orEmpty()
            .map { it.jsonObject }
            .filter { r -> norm(r.str("name") ?: "") in names }
            .take(6)
        if (found.isEmpty()) return null
        val ours = p.birthDate?.trim()?.takeIf { it.isNotEmpty() }
        val good = mutableListOf<JsonObject>()
        for (r in found) {
            val id = r["id"]?.jsonPrimitive?.intOrNull ?: continue
            val d = get("/person/$id") ?: continue
            val death = d.str("deathday")
            if (!p.deceased && !death.isNullOrBlank()) continue // у нас жива, там умерла — другой человек
            val birth = d.str("birthday")
            if (ours != null) {
                if (birth.isNullOrBlank()) continue
                val same = if (ours.length >= 10) birth.take(10) == ours.take(10) else birth.take(4) == ours.take(4)
                if (!same) continue
                return id.toString() // дата рождения совпала — уверены
            }
            good += d
        }
        if (ours != null) return null
        // Даты рождения нет — только если кандидат единственный и это актриса фильмов для взрослых
        val adult = good.filter { it["adult"]?.jsonPrimitive?.booleanOrNull == true }
        return if (good.size == 1 && adult.size == 1) adult[0]["id"]?.jsonPrimitive?.intOrNull?.toString() else null
    }

    private fun links(d: JsonObject): List<SocialLink> {
        val ext = d["external_ids"]?.jsonObject ?: JsonObject(emptyMap())
        val out = mutableListOf<SocialLink>()
        fun add(net: String, value: String?, url: (String) -> String, handle: (String) -> String = { "@$it" }) {
            val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return
            out += SocialLink(net, url(v), handle(v))
        }
        add("Instagram", ext.str("instagram_id"), { "https://instagram.com/$it" })
        add("X", ext.str("twitter_id"), { "https://x.com/$it" })
        add("TikTok", ext.str("tiktok_id"), { "https://www.tiktok.com/@$it" })
        add("YouTube", ext.str("youtube_id"), { "https://www.youtube.com/@$it" })
        add("Facebook", ext.str("facebook_id"), { "https://facebook.com/$it" }, { it })
        d.str("homepage")?.takeIf { it.startsWith("http") }?.let { out += SocialLink(networkOf(it), it, it.substringAfter("://").removePrefix("www.").trimEnd('/')) }
        return out.distinctBy { it.url }
    }

    private suspend fun get(path: String, vararg params: Pair<String, String>): JsonObject? {
        val r = http.get("https://api.themoviedb.org/3$path") {
            parameter("api_key", key)
            parameter("language", "en-US")
            params.forEach { (k, v) -> parameter(k, v) }
        }
        if (!r.status.isSuccess()) return null
        return json.parseToJsonElement(r.bodyAsText()).jsonObject
    }

    companion object {
        private const val DAY = 24L * 3600 * 1000

        fun norm(s: String): String = s.lowercase().replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

        /** Ссылки, вписанные в «Краткую справку» биографии: «* Instagram: …», «* OnlyFans: …», «* TMDB: 12345» */
        fun fromFacts(facts: List<Pair<String, String>>): Pair<List<SocialLink>, String?> {
            var tmdb: String? = null
            val out = mutableListOf<SocialLink>()
            for ((k, v) in facts) {
                val key = k.lowercase().trim()
                val value = v.trim()
                when {
                    key == "tmdb" || key == "tmdb id" -> tmdb = Regex("\\d+").find(value)?.value
                    key in NETWORK_KEYS -> {
                        val net = NETWORK_KEYS.getValue(key)
                        val url = if (value.startsWith("http")) value else urlFor(net, value.removePrefix("@"))
                        if (url != null) out += SocialLink(net, url, if (value.startsWith("http")) value.substringAfter("://").removePrefix("www.") else "@" + value.removePrefix("@"))
                    }
                }
            }
            return out to tmdb
        }

        private val NETWORK_KEYS = mapOf(
            "instagram" to "Instagram", "инстаграм" to "Instagram",
            "x" to "X", "twitter" to "X", "твиттер" to "X",
            "tiktok" to "TikTok", "тикток" to "TikTok",
            "youtube" to "YouTube", "ютуб" to "YouTube",
            "facebook" to "Facebook",
            "onlyfans" to "OnlyFans", "fansly" to "Fansly",
            "telegram" to "Telegram", "телеграм" to "Telegram",
            "сайт" to "Сайт", "website" to "Сайт", "соцсеть" to "Сайт",
        )

        private fun urlFor(net: String, h: String): String? = when (net) {
            "Instagram" -> "https://instagram.com/$h"
            "X" -> "https://x.com/$h"
            "TikTok" -> "https://www.tiktok.com/@$h"
            "YouTube" -> "https://www.youtube.com/@$h"
            "Facebook" -> "https://facebook.com/$h"
            "OnlyFans" -> "https://onlyfans.com/$h"
            "Fansly" -> "https://fansly.com/$h"
            "Telegram" -> "https://t.me/$h"
            else -> null
        }

        private const val UA = "AdultAristocrat/1.0 (personal media client)"

        private fun networkOf(url: String): String {
            val host = url.substringAfter("://").substringBefore('/').lowercase().removePrefix("www.").removePrefix("m.")
            return when {
                host == "onlyfans.com" -> "OnlyFans"
                host == "fansly.com" -> "Fansly"
                host == "instagram.com" -> "Instagram"
                host == "twitter.com" || host == "x.com" -> "X"
                host == "tiktok.com" -> "TikTok"
                host == "youtube.com" || host == "youtu.be" -> "YouTube"
                host == "facebook.com" || host == "fb.com" -> "Facebook"
                host == "t.me" || host == "telegram.me" -> "Telegram"
                else -> "Сайт"
            }
        }

        private fun handleOf(net: String, url: String): String {
            if (net == "Сайт") return url.substringAfter("://").removePrefix("www.").trimEnd('/')
            val last = url.substringAfter("://").substringAfter('/').substringBefore('?').trimEnd('/').substringAfterLast('/')
            return if (last.isBlank()) net else "@" + last.removePrefix("@")
        }

        private fun JsonObject.str(k: String): String? = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    }
}
