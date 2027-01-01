package com.adultaristocrat.cinema

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * «Вшитые» настройки сборки: адрес сервера и источник обновлений.
 * Лежат не в коде, а внутри файла установки:
 *  • Android — в блоке подписи APK (подпись при этом остаётся верной);
 *  • Windows — в конце установщика, при установке он пишет их в server.cfg рядом с программой;
 *  • Linux — файл server.cfg в папке ресурсов программы.
 * Один раз прочитанные настройки запоминаются, поэтому обновления их не стирают.
 */
@Serializable
data class EmbeddedConfig(
    val server: String = "",
    /** Репозиторий с обновлениями (owner/repo). Пусто — релизы этого же репозитория */
    val updateRepo: String = "",
    /** Только чтобы узнать настройки старых сборок (до 1.0.97): в них был ключ GitHub. Больше не используется и не пишется */
    val updateToken: String = "",
)

object ServerConfig {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private const val K_EMBEDDED = "embeddedConfig"

    var lockedServer: String = ""
        private set
    var updateRepo: String = BuildSecrets.PUBLIC_UPDATE_REPO
        private set

    /** Сборка без вшитого сервера — человек вводит адрес сам и может создать свой установщик */
    val isPublicBuild: Boolean get() = lockedServer.isBlank()

    fun load(platform: Platform) {
        val stored = platform.store.get(K_EMBEDDED)
        val raw = runCatching { platform.embeddedConfig() }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: stored
        val cfg = raw?.let { runCatching { json.decodeFromString(EmbeddedConfig.serializer(), it.trim()) }.getOrNull() }
            ?: return
        lockedServer = cfg.server.trim().trimEnd('/')
        // Репозиторий с ключом закрытый, без ключа он недоступен: такие сборки переходят на открытый выпуск
        val repo = cfg.updateRepo.trim().takeIf { cfg.updateToken.isBlank() }.orEmpty()
        if (repo.isNotBlank()) updateRepo = repo
        // Запоминаем уже без ключа, заодно стираем его из настроек, сохранённых старой версией
        val clean = json.encodeToString(EmbeddedConfig.serializer(), EmbeddedConfig(lockedServer, repo))
        if (clean != stored) platform.store.put(K_EMBEDDED, clean)
    }

    /** Настройки для личного установщика: адрес сервера человека + обновления из того же места, что и сейчас */
    fun personalPayload(server: String): String = json.encodeToString(
        EmbeddedConfig.serializer(),
        EmbeddedConfig(server = server.trim().trimEnd('/'), updateRepo = updateRepo),
    )
}

/** Состояние обновления */
sealed class UpdateStatus {
    data object Idle : UpdateStatus()
    data object Checking : UpdateStatus()
    data object UpToDate : UpdateStatus()
    data class Downloading(val version: String, val percent: Int) : UpdateStatus()
    /** Скачано и готово к установке */
    data class Ready(val version: String) : UpdateStatus()
    data class Failed(val message: String) : UpdateStatus()
}

/** Автообновление и «свой установщик» (Android и ПК) */
interface Updater {
    /** Текущее состояние (Compose-состояние — экран обновляется сам) */
    val status: UpdateStatus

    /** Проверить и, если есть новая версия, скачать её в фоне */
    fun check(manual: Boolean = false)

    /** Поставить скачанную версию (Android — окно «Установить», Windows — тихая установка и перезапуск) */
    fun install()

    /** Состояние создания личного установщика (null — ещё не создавали) */
    val personalStatus: String?

    /** Создать установщик со вшитым адресом сервера: Android — в «Загрузки», ПК — на рабочий стол */
    fun createPersonalInstaller(server: String)
}
