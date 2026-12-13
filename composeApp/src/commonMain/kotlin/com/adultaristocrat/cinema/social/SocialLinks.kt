package com.adultaristocrat.cinema.social

import com.adultaristocrat.cinema.AppConfig
import com.adultaristocrat.cinema.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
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
 * Соцсети актрис с TMDB (только соцсети — биографию берём свою).
 *
 * Как не перепутать однофамильцев:
 *  1. Есть точный id TMDB (Jellyfin его хранит, или он вписан в .bio) — берём его.
 *  2. Иначе ищем по имени и проверяем каждого кандидата:
 *     • дата рождения известна — должна совпасть (день или хотя бы год, если у нас только год);
 *     • у нас человек жив, а на TMDB указана дата смерти — не тот человек;
 *     • даты рождения нет — принимаем, только если ровно один подходящий кандидат,
 *       он жив и помечен на TMDB как «для взрослых».
 *  Сомневаемся — ничего не показываем: лучше без ссылок, чем чужие.
 */
class SocialLinksService(private val store: KeyValueStore, private val nowMs: () -> Long) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http by lazy { HttpClient() }
    // Ключ задаётся только при сборке (секрет GitHub TMDB_API_KEY) — пользователю вводить ничего не нужно
    private val key get() = AppConfig.TMDB_API_KEY

    val enabled: Boolean get() = key.isNotBlank()

    suspend fun linksFor(p: PersonClues): List<SocialLink> {
        if (!enabled) return p.manual
        val cacheKey = "social:" + norm(p.name) + ":" + (p.tmdbId ?: "") + ":" + (p.birthDate ?: "")
        val cached = store.get(cacheKey)?.let { runCatching { json.decodeFromString(CacheEntry.serializer(), it) }.getOrNull() }
        val fresh = cached != null && nowMs() - cached.time < (if (cached.tmdbId != null) 30L else 7L) * DAY
        val tmdb = if (fresh) cached!!.links else runCatching { fetch(p) }.getOrNull()?.also { (id, links) ->
            store.put(cacheKey, json.encodeToString(CacheEntry.serializer(), CacheEntry(id, links, nowMs())))
        }?.second ?: cached?.links.orEmpty()
        // Вручную вписанные — первыми, с TMDB добавляем недостающие сети
        val have = p.manual.map { it.network }.toSet()
        return p.manual + tmdb.filter { it.network !in have }
    }

    private suspend fun fetch(p: PersonClues): Pair<String?, List<SocialLink>> {
        val id = p.tmdbId?.takeIf { it.isNotBlank() } ?: match(p) ?: return null to emptyList()
        val details = get("/person/$id", "append_to_response" to "external_ids") ?: return id to emptyList()
        return id to links(details)
    }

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
        add("IMDb", ext.str("imdb_id"), { "https://www.imdb.com/name/$it/" }, { it })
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

        private fun networkOf(url: String): String = when {
            "onlyfans.com" in url -> "OnlyFans"
            "fansly.com" in url -> "Fansly"
            "instagram.com" in url -> "Instagram"
            "twitter.com" in url || "x.com" in url -> "X"
            else -> "Сайт"
        }

        private fun JsonObject.str(k: String): String? = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    }
}
