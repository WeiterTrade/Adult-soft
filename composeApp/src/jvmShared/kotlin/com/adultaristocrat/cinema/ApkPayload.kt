package com.adultaristocrat.cinema

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Настройки (адрес сервера) внутри APK без пересборки и без порчи подписи.
 *
 * APK подписан схемой v2/v3: подпись лежит в «блоке подписи» между файлами архива и его оглавлением.
 * В этот блок можно добавить свою запись (id → данные): Android её пропускает, а подпись остаётся верной —
 * так делают «канальные» сборки. Сюда кладём JSON с адресом сервера.
 */
object ApkPayload {
    private const val PAYLOAD_ID = 0x41415356 // "AASV"
    private const val PADDING_ID = 0x42726577 // выравнивание блока (verity)
    private const val MAGIC_LO = 0x20676953204b5041L // "APK Sig "
    private const val MAGIC_HI = 0x3234206b636f6c42L // "Block 42"

    private class Layout(
        val eocdOffset: Long,
        val cdOffset: Long,
        val blockStart: Long,
        val pairs: List<Pair<Int, ByteArray>>,
    )

    private fun le(n: Int) = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)

    private fun layout(f: RandomAccessFile): Layout? {
        val len = f.length()
        // Конец центрального каталога: ищем сигнатуру с конца (комментарий до 64 КБ)
        val tail = minOf(len, 65_557L).toInt()
        val buf = ByteArray(tail)
        f.seek(len - tail)
        f.readFully(buf)
        var eocdRel = -1
        for (i in tail - 22 downTo 0) {
            if (buf[i] == 0x50.toByte() && buf[i + 1] == 0x4b.toByte() && buf[i + 2] == 0x05.toByte() && buf[i + 3] == 0x06.toByte()) {
                eocdRel = i; break
            }
        }
        if (eocdRel < 0) return null
        val eocdOffset = len - tail + eocdRel
        val bb = ByteBuffer.wrap(buf, eocdRel, 22).order(ByteOrder.LITTLE_ENDIAN)
        val cdOffset = (bb.getInt(eocdRel + 16).toLong() and 0xffffffffL)
        if (cdOffset < 32) return null
        // Хвост блока подписи: [размер u64][магия 16 байт] прямо перед оглавлением
        val foot = le(24)
        f.seek(cdOffset - 24)
        f.readFully(foot.array())
        val size = foot.getLong(0)
        if (foot.getLong(8) != MAGIC_LO || foot.getLong(16) != MAGIC_HI) return null
        val blockStart = cdOffset - size - 8
        if (blockStart < 0) return null
        val pairsBytes = ByteArray((size - 24).toInt())
        f.seek(blockStart + 8)
        f.readFully(pairsBytes)
        val p = ByteBuffer.wrap(pairsBytes).order(ByteOrder.LITTLE_ENDIAN)
        val pairs = mutableListOf<Pair<Int, ByteArray>>()
        while (p.remaining() >= 12) {
            val l = p.long
            if (l < 4 || l > p.remaining()) return null
            val id = p.int
            val v = ByteArray((l - 4).toInt())
            p.get(v)
            pairs += id to v
        }
        return Layout(eocdOffset, cdOffset, blockStart, pairs)
    }

    /** Прочитать вшитые настройки из APK (null — их нет) */
    fun read(apk: File): String? = runCatching {
        RandomAccessFile(apk, "r").use { f ->
            layout(f)?.pairs?.firstOrNull { it.first == PAYLOAD_ID }?.second?.toString(Charsets.UTF_8)
        }
    }.getOrNull()

    /** Сделать копию APK со своими настройками внутри. Подпись остаётся действительной. */
    fun write(src: File, dst: File, payload: String) {
        RandomAccessFile(src, "r").use { f ->
            val l = layout(f) ?: error("Файл установки не подписан схемой v2 — вшить адрес нельзя")
            val hadPadding = l.pairs.any { it.first == PADDING_ID }
            val pairs = l.pairs.filter { it.first != PAYLOAD_ID && it.first != PADDING_ID }.toMutableList()
            pairs += PAYLOAD_ID to payload.toByteArray(Charsets.UTF_8)
            fun pairsSize() = pairs.sumOf { 8L + 4 + it.second.size }
            if (hadPadding) {
                // Блок должен оставаться кратным 4096 — добиваем нулевой записью
                val total = 8 + pairsSize() + 8 + 16
                var pad = ((4096 - total % 4096) % 4096)
                if (pad in 1 until 12) pad += 4096
                if (pad > 0) pairs += PADDING_ID to ByteArray((pad - 12).toInt())
            }
            val blockSize = pairsSize() + 8 + 16
            val block = le((blockSize + 8).toInt())
            block.putLong(blockSize)
            for ((id, v) in pairs) {
                block.putLong(4L + v.size); block.putInt(id); block.put(v)
            }
            block.putLong(blockSize)
            block.putLong(MAGIC_LO); block.putLong(MAGIC_HI)
            val newCdOffset = l.blockStart + block.capacity()

            dst.parentFile?.mkdirs()
            RandomAccessFile(dst, "rw").use { out ->
                out.setLength(0)
                copy(f, out, 0, l.blockStart)
                out.write(block.array())
                copy(f, out, l.cdOffset, l.eocdOffset - l.cdOffset)
                val eocd = ByteArray((f.length() - l.eocdOffset).toInt())
                f.seek(l.eocdOffset); f.readFully(eocd)
                ByteBuffer.wrap(eocd).order(ByteOrder.LITTLE_ENDIAN).putInt(16, newCdOffset.toInt())
                out.write(eocd)
            }
        }
    }

    private fun copy(from: RandomAccessFile, to: RandomAccessFile, offset: Long, count: Long) {
        from.seek(offset)
        val buf = ByteArray(1 shl 16)
        var left = count
        while (left > 0) {
            val n = from.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) error("Файл оборвался")
            to.write(buf, 0, n)
            left -= n
        }
    }
}
