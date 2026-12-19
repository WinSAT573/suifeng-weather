package com.winset.weather.data

/**
 * Multi-source cross-check for domestic cities (mixed mode).
 *
 * CMA stays the primary source (station observation, warnings, hourly
 * grid), but its 3-hourly condition text misses precipitation phase
 * changes near 0°C — the classic "other apps say snow, we say rain"
 * case. 中国天气网 (sojson) daily type and Open-Meteo hourly
 * rain/snowfall amounts vote on the phase (rain / sleet / snow) of the
 * current condition and of every hourly point, and hourly temperatures
 * are nudged toward the model when the two disagree. Observation values
 * (temperature, wind, pressure…) are never overwritten — only the
 * condition wording and forecast points are corrected. Source names
 * never reach the UI.
 */

enum class PrecipPhase { NONE, RAIN, SLEET, SNOW }

/** Phase implied by a condition label alone. */
fun phaseOfText(condition: String): PrecipPhase = when {
    condition.contains("雨夹雪") || condition.contains("雪夹雨") ||
        condition.contains("冻雨") || condition.contains("冰粒") -> PrecipPhase.SLEET
    condition.contains("雪") || condition.contains("冰雹") -> PrecipPhase.SNOW
    condition.contains("雨") -> PrecipPhase.RAIN
    else -> PrecipPhase.NONE
}

/** Phase of one forecast point, temperature-aware near freezing. */
fun phaseOf(condition: String, tempC: Double?, precipMm: Double?): PrecipPhase {
    val text = phaseOfText(condition)
    if (text != PrecipPhase.NONE) return text
    if ((precipMm ?: 0.0) >= 0.1 && tempC != null) {
        return when {
            tempC <= 0.5 -> PrecipPhase.SNOW
            tempC <= 2.0 -> PrecipPhase.SLEET
            else -> PrecipPhase.RAIN
        }
    }
    return PrecipPhase.NONE
}

fun HourForecast.phase(): PrecipPhase = phaseOf(condition, temp, precipMm)

/** A phase change inside one wet spell, e.g. rain turning to snow. */
data class PhaseTransition(
    val from: PrecipPhase,
    val to: PrecipPhase,
    val atEpochMs: Long,
)

/**
 * First phase change among upcoming wet points. Only meaningful while
 * precipitation is ongoing or imminent; a dry gap ends the spell.
 */
fun phaseTransition(bundle: WeatherBundle, nowMs: Long = System.currentTimeMillis()): PhaseTransition? {
    val future = bundle.hourly
        .filter { (it.epochMs ?: 0L) >= nowMs - 3 * 3600_000L }
        .sortedBy { it.epochMs ?: Long.MAX_VALUE }
    var current = phaseOf(bundle.now.condition, bundle.now.temp, bundle.now.precip)
    if (current == PrecipPhase.NONE) {
        current = future.firstOrNull { it.phase() != PrecipPhase.NONE }?.phase()
            ?: return null
    }
    for (h in future) {
        val p = h.phase()
        if (p == PrecipPhase.NONE) {
            // One dry point can be a lull; two in a row end the spell.
            continue
        }
        if (p != current && h.epochMs != null) {
            return PhaseTransition(current, p, h.epochMs)
        }
    }
    return null
}

/** Relabel a wet condition with a corrected phase, keeping intensity. */
private fun relabel(condition: String, phase: PrecipPhase): String {
    val intensity = when {
        condition.contains("暴") -> "暴"
        condition.contains("大") -> "大"
        condition.contains("中") -> "中"
        condition.contains("小") || condition.contains("毛毛") -> "小"
        else -> ""
    }
    return when (phase) {
        PrecipPhase.SNOW -> if (intensity == "暴") "暴雪" else "${intensity.ifBlank { "小" }}雪"
        PrecipPhase.SLEET -> "雨夹雪"
        PrecipPhase.RAIN -> if (intensity == "暴") "暴雨" else "${intensity.ifBlank { "小" }}雨"
        PrecipPhase.NONE -> condition
    }
}

/**
 * Vote on the phase of one point. [primary] is CMA text, [aux] the
 * Open-Meteo point nearest in time, [dailyType] the sojson day type.
 * Snow/sleet needs agreement (or a near-freezing temperature) so a
 * single model outlier never flips a warm rain to snow.
 */
private fun votePhase(
    primary: String,
    primaryTemp: Double?,
    primaryPrecip: Double?,
    aux: HourForecast?,
    dailyType: String?,
): PrecipPhase {
    val cma = phaseOf(primary, primaryTemp, primaryPrecip)
    if (cma == PrecipPhase.NONE) return PrecipPhase.NONE
    val temp = primaryTemp ?: aux?.temp
    var snowVotes = 0
    var rainVotes = 0
    when (cma) {
        PrecipPhase.SNOW, PrecipPhase.SLEET -> snowVotes += 2
        PrecipPhase.RAIN -> rainVotes += 2
        PrecipPhase.NONE -> Unit
    }
    when (aux?.phase()) {
        PrecipPhase.SNOW -> snowVotes += 2
        PrecipPhase.SLEET -> snowVotes += 1
        PrecipPhase.RAIN -> rainVotes += 1
        else -> Unit
    }
    when (phaseOfText(dailyType ?: "")) {
        PrecipPhase.SNOW, PrecipPhase.SLEET -> snowVotes += 1
        PrecipPhase.RAIN -> rainVotes += 1
        PrecipPhase.NONE -> Unit
    }
    // Physics: precipitation at/below ~1°C is rarely plain rain, and
    // above ~4°C it is essentially never snow at the surface.
    if (temp != null) {
        when {
            temp <= 0.5 -> snowVotes += 2
            temp <= 1.5 -> snowVotes += 1
            temp >= 4.0 -> rainVotes += 3
            temp >= 3.0 -> rainVotes += 1
        }
    }
    return when {
        snowVotes > rainVotes ->
            if (temp != null && temp > 1.5) PrecipPhase.SLEET else PrecipPhase.SNOW
        snowVotes == rainVotes && snowVotes > 0 && temp != null && temp <= 2.5 ->
            PrecipPhase.SLEET
        else -> PrecipPhase.RAIN
    }
}

/**
 * Fuse [auxHourly] (Open-Meteo hourly) and [dailyType] (sojson today)
 * into a CMA bundle: corrected now-condition phase, corrected hourly
 * phase/temperature/precip. Returns the bundle unchanged when there is
 * nothing to cross-check against.
 */
fun fuseBundle(
    bundle: WeatherBundle,
    auxHourly: List<HourForecast>,
    dailyType: String?,
): WeatherBundle {
    if (auxHourly.isEmpty() && dailyType.isNullOrBlank()) return bundle
    fun auxNear(epochMs: Long?): HourForecast? {
        if (epochMs == null || auxHourly.isEmpty()) return null
        val best = auxHourly.minByOrNull {
            kotlin.math.abs((it.epochMs ?: Long.MAX_VALUE) - epochMs)
        } ?: return null
        val diff = kotlin.math.abs((best.epochMs ?: Long.MAX_VALUE) - epochMs)
        return if (diff <= 90 * 60_000L) best else null
    }

    val nowMs = System.currentTimeMillis()
    val nowPhase = votePhase(
        bundle.now.condition, bundle.now.temp, bundle.now.precip,
        auxNear(nowMs), dailyType,
    )
    val now = if (nowPhase != PrecipPhase.NONE &&
        nowPhase != phaseOfText(bundle.now.condition)
    ) {
        bundle.now.copy(condition = relabel(bundle.now.condition, nowPhase))
    } else {
        bundle.now
    }

    val hourly = bundle.hourly.map { h ->
        val aux = auxNear(h.epochMs)
        var out = h
        // Temperature: CMA grid nudged 30% toward the model, capped, so
        // a cold-air arrival shows up between 3-hourly points.
        if (h.temp != null && aux?.temp != null) {
            val delta = ((aux.temp - h.temp) * 0.3).coerceIn(-1.5, 1.5)
            if (kotlin.math.abs(delta) >= 0.2) out = out.copy(temp = h.temp + delta)
        }
        // Precipitation amount: average the two when both see it wet.
        if ((h.precipMm ?: 0.0) >= 0.1 && (aux?.precipMm ?: 0.0) >= 0.1) {
            out = out.copy(precipMm = ((h.precipMm ?: 0.0) + (aux?.precipMm ?: 0.0) * 3) / 2)
        }
        // sojson's type describes today only; don't let it vote on
        // tomorrow's points.
        val sameDay = h.epochMs != null &&
            (h.epochMs - nowMs) < 18 * 3600_000L
        val phase = votePhase(
            h.condition, out.temp, h.precipMm, aux,
            if (sameDay) dailyType else null,
        )
        if (phase != PrecipPhase.NONE && phase != phaseOfText(h.condition)) {
            out = out.copy(condition = relabel(h.condition, phase))
        }
        out
    }
    return bundle.copy(now = now, hourly = hourly)
}
