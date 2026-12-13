package com.adultaristocrat.cinema

import java.util.Calendar

/** Местное время устройства — в часовом поясе человека (Чукотка, Новосибирск, Белгород — у каждого своё) */
object LocalClock {
    fun now(): IntArray {
        val c = Calendar.getInstance()
        return intArrayOf(
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
            c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND),
        )
    }

    /** Момент местной полуночи указанного дня, мс */
    fun midnightMillis(year: Int, month: Int, day: Int): Long {
        val c = Calendar.getInstance()
        c.clear()
        c.set(year, month - 1, day, 0, 0, 0)
        return c.timeInMillis
    }
}
