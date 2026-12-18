package com.winset.weather.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * City search. CMA autocomplete alone is not enough: it has no "上海" entry
 * (the station is 徐家汇 58367), no 重庆/佛山 city entry, and its global
 * station ids 404 on the weather view endpoint. So: built-in major-city
 * catalog first (exact match wins), then CMA autocomplete for domestic
 * districts/counties, then Open-Meteo geocoding for the rest of the world.
 */
object CitySearch {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<Station>>()

    private fun normalize(query: String): String =
        query.trim().removeSuffix("市").removeSuffix("区").removeSuffix("县")

    private fun normName(name: String): String =
        name.trim().removeSuffix("市").removeSuffix("区").removeSuffix("县")

    /** Instant, zero-network results: saved cities + built-in catalog. */
    fun localSearch(query: String, saved: List<Station> = emptyList()): List<Station> {
        val q = normalize(query)
        if (q.isBlank()) return emptyList()
        val pool = saved + DOMESTIC + GLOBAL
        return rank(pool.filter { it.name.contains(q) || q.contains(it.name) }, q, saved)
    }

    /** Full search (local + network merged). Used by auto-location. */
    suspend fun search(query: String, saved: List<Station> = emptyList()): List<Station> =
        searchNetwork(query, saved)

    /**
     * Network results merged over the local ones. CMA domestic first,
     * global ranked by admin level/population; same-name villages are
     * suppressed when a major city matches exactly (搜上海不再出一堆
     * 浙江上海/云南上海), and one city from two sources keeps one entry
     * (domestic CMA wins). Results are cached per query.
     */
    suspend fun searchNetwork(query: String, saved: List<Station> = emptyList()): List<Station> {
        val q = normalize(query)
        if (q.isBlank()) return emptyList()
        cache[q]?.let { return rank(it + localSearch(query, saved), q, saved) }
        val merged = coroutineScope {
            val cmaDeferred = async {
                runCatching { CmaApi.searchStations(q) }.getOrDefault(emptyList())
            }
            val omDeferred = async {
                runCatching { OpenMeteoApi.searchPlaces(query.trim()) }.getOrDefault(emptyList())
            }
            localSearch(query, saved) + cmaDeferred.await() + omDeferred.await()
        }
        val ranked = rank(merged, q, saved)
        cache[q] = ranked
        return ranked
    }

    private fun rank(pool: List<Station>, q: String, saved: List<Station>): List<Station> {
        val savedIds = saved.map { it.id }.toSet()
        val domesticIds = DOMESTIC.map { it.id }.toSet()
        val globalIds = GLOBAL.map { it.id }.toSet()
        val hasMajorExact = pool.any {
            normName(it.name) == q && (it.id in domesticIds || it.id in globalIds || it.id in savedIds)
        }
        fun score(st: Station): Double {
            var sc = 0.0
            val name = normName(st.name)
            if (name == q) sc += 100 else if (name.startsWith(q)) sc += 60
            else if (name.contains(q)) sc += 30
            if (st.id in savedIds) sc += 45
            if (st.id in domesticIds) sc += 50
            if (st.id in globalIds) sc += 45
            if (st.source == "cma") sc += 20
            if (st.source == "om") {
                if (st.country == "中国" || st.country == "China") sc -= 15
                if (st.featureCode == "PPLC" || st.featureCode == "PPLA") sc += 18
                else if (st.featureCode.startsWith("PPLA")) sc += 10
                if (st.population > 0) sc += kotlin.math.log10(st.population.toDouble()) * 4
            }
            sc -= name.length * 0.5
            return sc
        }
        val cmaNames = pool.filter { it.source == "cma" }.map { normName(it.name) }.toSet()
        val filtered = pool.filter { st ->
            // Domestic cities: CMA only, never an Open-Meteo duplicate.
            !(st.source == "om" && (st.country == "中国" || st.country == "China")) &&
            // Same-name small places lose to a major-city exact match.
            !(hasMajorExact && normName(st.name) == q &&
                st.id !in domesticIds && st.id !in globalIds && st.id !in savedIds) &&
                // Same Chinese city from Open-Meteo duplicates the CMA entry.
                !(st.source == "om" && (st.country == "中国" || st.country == "China") &&
                    normName(st.name) in cmaNames && st.id !in savedIds)
        }
        // Dedup: same city from two sources keeps the best-scored entry
        // (CMA domestic beats Open-Meteo for Chinese cities).
        val byKey = LinkedHashMap<String, Station>()
        for (st in filtered.sortedByDescending { score(it) }) {
            val key = normName(st.name) + "|" +
                if (st.source == "cma") "cma"
                else st.country.ifBlank { st.province } + "|" + st.province
            val existing = byKey[key]
            if (existing == null) byKey[key] = st
            else if (existing.source == "om" && st.source == "cma") byKey[key] = st
        }
        return byKey.values.sortedByDescending { score(it) }.take(20)
    }
}

private fun cma(id: String, name: String, province: String) =
    Station(id = id, name = name, province = province, city = name)

private fun om(name: String, country: String, lat: Double, lon: Double, tz: String) =
    Station(
        id = OpenMeteoApi.omId(lat, lon), name = name, province = country,
        city = country, lat = lat, lon = lon, source = "om", country = country, tz = tz,
    )

/** Municipalities, provincial capitals and major cities (CMA station ids verified live). */
val DOMESTIC: List<Station> = listOf(
    cma("54511", "北京", "北京"), cma("54517_tj", "天津", "天津"),
    // 上海/重庆/佛山 have no city-named CMA station; use the representative
    // station and keep the city name for display (province == name marks alias).
    cma("58367", "上海", "上海"), cma("57516", "重庆", "重庆"),
    cma("59287", "广州", "广东"), cma("59493", "深圳", "广东"),
    cma("59289", "东莞", "广东"), cma("59480", "佛山", "佛山"),
    cma("S1003", "成都", "四川"), cma("58606", "南昌", "江西"),
    cma("53698-sjz", "石家庄", "河北"), cma("53679", "太原", "山西"),
    cma("53466", "呼和浩特", "内蒙古"), cma("54342", "沈阳", "辽宁"),
    cma("54161", "长春", "吉林"), cma("50953", "哈尔滨", "黑龙江"),
    cma("58238", "南京", "江苏"), cma("58349", "苏州", "江苏"),
    cma("58354", "无锡", "江苏"), cma("58457", "杭州", "浙江"),
    cma("58562", "宁波", "浙江"), cma("58321", "合肥", "安徽"),
    cma("58847", "福州", "福建"), cma("59134", "厦门", "福建"),
    cma("54823", "济南", "山东"), cma("54857", "青岛", "山东"),
    cma("57083", "郑州", "河南"), cma("57494", "武汉", "湖北"),
    cma("57687", "长沙", "湖南"), cma("59431", "南宁", "广西"),
    cma("59758", "海口", "海南"), cma("57816", "贵阳", "贵州"),
    cma("56778", "昆明", "云南"), cma("55591", "拉萨", "西藏"),
    cma("V8870", "西安", "陕西"), cma("52889", "兰州", "甘肃"),
    cma("52866", "西宁", "青海"), cma("53614", "银川", "宁夏"),
    cma("51463", "乌鲁木齐", "新疆"), cma("54662", "大连", "辽宁"),
    cma("58968", "台北", "台湾"), cma("45005", "香港", "香港"),
    cma("45011B", "澳门", "澳门"),
)

/** Major world cities with Chinese names (Open-Meteo geocoding is weak in zh). */
val GLOBAL: List<Station> = listOf(
    om("东京", "日本", 35.6895, 139.6917, "Asia/Tokyo"),
    om("大阪", "日本", 34.6937, 135.5023, "Asia/Tokyo"),
    om("京都", "日本", 35.0116, 135.7681, "Asia/Tokyo"),
    om("首尔", "韩国", 37.5665, 126.9780, "Asia/Seoul"),
    om("曼谷", "泰国", 13.7563, 100.5018, "Asia/Bangkok"),
    om("新加坡", "新加坡", 1.3521, 103.8198, "Asia/Singapore"),
    om("吉隆坡", "马来西亚", 3.1390, 101.6869, "Asia/Kuala_Lumpur"),
    om("河内", "越南", 21.0278, 105.8342, "Asia/Ho_Chi_Minh"),
    om("雅加达", "印度尼西亚", -6.2088, 106.8456, "Asia/Jakarta"),
    om("新德里", "印度", 28.6139, 77.2090, "Asia/Kolkata"),
    om("迪拜", "阿联酋", 25.2048, 55.2708, "Asia/Dubai"),
    om("伦敦", "英国", 51.5074, -0.1278, "Europe/London"),
    om("巴黎", "法国", 48.8566, 2.3522, "Europe/Paris"),
    om("柏林", "德国", 52.5200, 13.4050, "Europe/Berlin"),
    om("马德里", "西班牙", 40.4168, -3.7038, "Europe/Madrid"),
    om("罗马", "意大利", 41.9028, 12.4964, "Europe/Rome"),
    om("阿姆斯特丹", "荷兰", 52.3676, 4.9041, "Europe/Amsterdam"),
    om("莫斯科", "俄罗斯", 55.7558, 37.6173, "Europe/Moscow"),
    om("伊斯坦布尔", "土耳其", 41.0082, 28.9784, "Europe/Istanbul"),
    om("纽约", "美国", 40.7128, -74.0060, "America/New_York"),
    om("洛杉矶", "美国", 34.0522, -118.2437, "America/Los_Angeles"),
    om("旧金山", "美国", 37.7749, -122.4194, "America/Los_Angeles"),
    om("芝加哥", "美国", 41.8781, -87.6298, "America/Chicago"),
    om("休斯顿", "美国", 29.7604, -95.3698, "America/Chicago"),
    om("西雅图", "美国", 47.6062, -122.3321, "America/Los_Angeles"),
    om("多伦多", "加拿大", 43.6532, -79.3832, "America/Toronto"),
    om("温哥华", "加拿大", 49.2827, -123.1207, "America/Vancouver"),
    om("墨西哥城", "墨西哥", 19.4326, -99.1332, "America/Mexico_City"),
    om("圣保罗", "巴西", -23.5505, -46.6333, "America/Sao_Paulo"),
    om("悉尼", "澳大利亚", -33.8688, 151.2093, "Australia/Sydney"),
    om("墨尔本", "澳大利亚", -37.8136, 144.9631, "Australia/Melbourne"),
    om("奥克兰", "新西兰", -36.8485, 174.7633, "Pacific/Auckland"),
    om("开罗", "埃及", 30.0444, 31.2357, "Africa/Cairo"),
    om("开普敦", "南非", -33.9249, 18.4241, "Africa/Johannesburg"),
)
