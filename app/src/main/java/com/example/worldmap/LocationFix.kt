package com.example.worldmap

/** Одно измерение положения. accuracy — погрешность в метрах, time — время в миллисекундах. */
data class LocationFix(
    val lat: Double,
    val lon: Double,
    val accuracy: Float,
    val time: Long,
    val provider: String
) {
    /**
     * Стоит ли заменить предыдущее измерение этим. Телефон получает координаты сразу из
     * нескольких источников (GPS, сети), и грубое измерение не должно перебивать точное.
     */
    fun isBetterThan(old: LocationFix?): Boolean = when {
        old == null -> true
        time - old.time > STALE_MS -> true
        time < old.time -> false
        provider == old.provider -> true
        else -> accuracy <= old.accuracy
    }

    private companion object {
        const val STALE_MS = 15_000L
    }
}
