package com.mobile.ecosnap.core.util

import android.content.Context
import android.location.Address
import android.location.Geocoder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

data class GeocodedPlace(
    val displayName: String,
    val latitude: Double,
    val longitude: Double,
)

/**
 * Định vị địa chỉ hai chiều (Forward & Reverse Geocoding) cho bản đồ điểm thu gom:
 * - Ưu tiên dữ liệu chi tiết cấp đường/phường/quận có dấu tiếng Việt từ OpenStreetMap Nominatim
 *   (đồng bộ 100% với bản đồ OSM và tránh lỗi `Geocoder` hệ thống trên một số ROM Xiaomi/Trung Quốc
 *   chỉ trả về tên tỉnh/thành chung chung không dấu như `"Thanh Pho Ho Chi Minh, Viet Nam"`).
 * - Kết hợp Android [Geocoder] khi có dữ liệu chi tiết tới tận tên đường / số nhà (`thoroughfare`).
 */
object MapGeocoder {
    private const val VN_MIN_LAT = 8.18
    private const val VN_MIN_LNG = 102.14
    private const val VN_MAX_LAT = 23.39
    private const val VN_MAX_LNG = 109.46

    private val vietnameseLocale: Locale = Locale.forLanguageTag("vi-VN")
    private val housePrefixRegex = Regex("""^\s*(?:số\s+|so\s+)?\d+[A-Za-z0-9/\-]*\s+""", RegexOption.IGNORE_CASE)
    private val hcmAliasRegex = Regex("""\b(?:TP\.?\s*HCM|TPHCM|HCM)\b""", RegexOption.IGNORE_CASE)
    private val hnAliasRegex = Regex("""\bHN\b""")
    private val trailingCountryRegex =
        Regex("""(?:,\s*\d{5,6})?,\s*(?:Việt\s*Nam|Viet\s*Nam|Vietnam)\s*$""", RegexOption.IGNORE_CASE)
    private val standalonePostcodeSegmentRegex = Regex("""^\d{5,6}$""")

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    suspend fun search(context: Context, rawQuery: String): List<GeocodedPlace> = withContext(Dispatchers.IO) {
        val cleaned = rawQuery.trim()
        if (cleaned.isEmpty()) return@withContext emptyList()

        val normalized = normalizeVietnameseAddress(cleaned)

        // Chỉ nhận kết quả từ Android Geocoder nếu thực sự chi tiết tới cấp đường/phường (bỏ qua kết quả gộp chung cấp thành phố)
        val geocoderHits = searchWithAndroidGeocoder(context, normalized, requireStreetLevel = true)
        if (geocoderHits.isNotEmpty()) return@withContext geocoderHits

        for (candidateQuery in buildFallbackQueries(normalized)) {
            val nominatimHits = searchWithNominatim(context, candidateQuery)
            if (nominatimHits.isNotEmpty()) return@withContext nominatimHits
        }

        // Dự phòng cuối nếu mất kết nối Nominatim
        searchWithAndroidGeocoder(context, normalized, requireStreetLevel = false)
    }

    suspend fun reverse(context: Context, latitude: Double, longitude: Double): String? = withContext(Dispatchers.IO) {
        val nominatimResult = reverseWithNominatim(context, latitude, longitude)
        val geocoderAddr = reverseAndroidGeocoderRaw(context, latitude, longitude)

        val detailedGeocoderLine = geocoderAddr
            ?.takeIf(::isDetailedStreetAddress)
            ?.let(::formatAndroidAddress)

        if (nominatimResult != null) {
            // Nếu Nominatim đã ra tên đường/phường có dấu nhưng thiếu số nhà, bổ sung số nhà từ Google Geocoder (nếu có)
            val houseNum = geocoderAddr?.subThoroughfare?.trim()?.takeIf { it.isNotEmpty() }
            return@withContext if (!nominatimResult.hasHouseNumber && houseNum != null &&
                !nominatimResult.formatted.startsWith(houseNum, ignoreCase = true)
            ) {
                "$houseNum ${nominatimResult.formatted}"
            } else {
                nominatimResult.formatted
            }
        }

        if (!detailedGeocoderLine.isNullOrBlank()) {
            return@withContext detailedGeocoderLine
        }

        // Chỉ dùng kết quả thô của Geocoder hệ thống khi hoàn toàn không truy cập được Nominatim
        geocoderAddr?.let(::formatAndroidAddress)
    }

    private data class NominatimReverseResult(
        val formatted: String,
        val hasHouseNumber: Boolean,
    )

    private fun reverseWithNominatim(context: Context, latitude: Double, longitude: Double): NominatimReverseResult? =
        runCatching {
            val url = "https://nominatim.openstreetmap.org/reverse".toHttpUrl().newBuilder()
                .addQueryParameter("format", "jsonv2")
                .addQueryParameter("lat", String.format(Locale.US, "%.6f", latitude))
                .addQueryParameter("lon", String.format(Locale.US, "%.6f", longitude))
                .addQueryParameter("zoom", "18")
                .addQueryParameter("addressdetails", "1")
                .addQueryParameter("accept-language", "vi")
                .build()

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "EcoSnap/1.0 (${context.packageName})")
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@use null
                val obj = JsonParser.parseString(body).asJsonObject
                val addrObj = obj.getAsJsonObject("address")
                val hasHouse = !addrObj?.str("house_number").isNullOrBlank()
                val formatted = formatNominatimObject(obj)?.takeIf { it.isNotEmpty() } ?: return@use null
                NominatimReverseResult(formatted = formatted, hasHouseNumber = hasHouse)
            }
        }.getOrNull()

    private fun reverseAndroidGeocoderRaw(context: Context, latitude: Double, longitude: Double): Address? =
        runCatching {
            if (!Geocoder.isPresent()) return@runCatching null
            @Suppress("DEPRECATION")
            Geocoder(context, vietnameseLocale).getFromLocation(latitude, longitude, 1)?.firstOrNull()
        }.getOrNull()

    private fun searchWithAndroidGeocoder(
        context: Context,
        query: String,
        requireStreetLevel: Boolean,
    ): List<GeocodedPlace> =
        runCatching {
            if (!Geocoder.isPresent()) return@runCatching emptyList()
            @Suppress("DEPRECATION")
            val results = Geocoder(context, vietnameseLocale).getFromLocationName(
                query,
                5,
                VN_MIN_LAT,
                VN_MIN_LNG,
                VN_MAX_LAT,
                VN_MAX_LNG,
            ).orEmpty()

            results.mapNotNull { addr ->
                val lat = addr.latitude
                val lng = addr.longitude
                if (lat !in VN_MIN_LAT..VN_MAX_LAT || lng !in VN_MIN_LNG..VN_MAX_LNG) {
                    return@mapNotNull null
                }
                if (requireStreetLevel && !isDetailedStreetAddress(addr)) {
                    return@mapNotNull null
                }
                val line = formatAndroidAddress(addr) ?: return@mapNotNull null
                GeocodedPlace(displayName = line, latitude = lat, longitude = lng)
            }.distinctBy {
                "${String.format(Locale.US, "%.4f", it.latitude)},${String.format(Locale.US, "%.4f", it.longitude)}"
            }
        }.getOrDefault(emptyList())

    private fun searchWithNominatim(context: Context, query: String): List<GeocodedPlace> =
        runCatching {
            val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
                .addQueryParameter("format", "jsonv2")
                .addQueryParameter("limit", "5")
                .addQueryParameter("addressdetails", "1")
                .addQueryParameter("countrycodes", "vn")
                .addQueryParameter("accept-language", "vi")
                .addQueryParameter("q", query)
                .build()

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "EcoSnap/1.0 (${context.packageName})")
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@use emptyList()
                val arr = JsonParser.parseString(body).asJsonArray
                arr.mapNotNull { el ->
                    val obj = el.asJsonObject
                    val lat = obj.get("lat")?.asString?.toDoubleOrNull() ?: return@mapNotNull null
                    val lon = obj.get("lon")?.asString?.toDoubleOrNull() ?: return@mapNotNull null
                    val name = formatNominatimObject(obj)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    GeocodedPlace(displayName = name, latitude = lat, longitude = lon)
                }
            }
        }.getOrDefault(emptyList())

    /**
     * Kiểm tra kết quả [Address] từ Android Geocoder có thực sự chi tiết (có tên đường hoặc từ 3 cấp hành chính trở lên)
     * để loại bỏ kết quả thô cấp tỉnh/thành như `"Thanh Pho Ho Chi Minh, Viet Nam"` trên một số thiết bị.
     */
    private fun isDetailedStreetAddress(addr: Address): Boolean {
        if (!addr.thoroughfare.isNullOrBlank()) return true
        val line = formatAndroidAddress(addr).orEmpty()
        val segments = line.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return !addr.subLocality.isNullOrBlank() && segments.size >= 3
    }

    private fun formatAndroidAddress(addr: Address): String? {
        val fullLine = (0..addr.maxAddressLineIndex)
            .mapNotNull { idx -> addr.getAddressLine(idx)?.trim()?.takeIf { it.isNotEmpty() } }
            .joinToString(", ")
            .let(::cleanDisplayAddress)
        if (fullLine.isNotEmpty()) return fullLine

        val parts = listOfNotNull(
            listOfNotNull(addr.subThoroughfare?.trim(), addr.thoroughfare?.trim())
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .ifEmpty { null },
            addr.subLocality?.trim()?.takeIf { it.isNotEmpty() },
            addr.subAdminArea?.trim()?.takeIf { it.isNotEmpty() },
            addr.adminArea?.trim()?.takeIf { it.isNotEmpty() },
        )
        return deduplicateSegments(parts).takeIf { it.isNotEmpty() }
    }

    private fun formatNominatimObject(obj: JsonObject): String? {
        val addr = obj.getAsJsonObject("address")
        if (addr != null) {
            val poiName = obj.str("name")
            val houseNumber = addr.str("house_number")
            val road = addr.str("road")
                ?: addr.str("pedestrian")
                ?: addr.str("residential")
                ?: addr.str("living_street")
                ?: addr.str("alley")
                ?: addr.str("footway")
                ?: addr.str("path")
            val streetCombined = listOfNotNull(houseNumber, road).joinToString(" ").trim().ifEmpty { null }
            val quarter = addr.str("neighbourhood") ?: addr.str("quarter")
            val ward = addr.str("suburb") ?: addr.str("village") ?: addr.str("hamlet")
            val district = addr.str("city_district")
                ?: addr.str("district")
                ?: addr.str("county")
                ?: addr.str("town")
                ?: addr.str("municipality")
            val city = addr.str("city") ?: addr.str("state") ?: addr.str("province")

            val rawParts = buildList {
                if (!poiName.isNullOrBlank() && !poiName.equals(road, ignoreCase = true)) {
                    add(poiName)
                }
                if (streetCombined != null) add(streetCombined)
                if (quarter != null) add(quarter)
                if (ward != null) add(ward)
                if (district != null) add(district)
                if (city != null) add(city)
            }
            val structured = deduplicateSegments(rawParts)
            if (structured.split(",").size >= 2) {
                return structured
            }
        }

        return obj.str("display_name")?.let(::cleanDisplayAddress)
    }

    private fun deduplicateSegments(parts: List<String>): String {
        val kept = mutableListOf<String>()
        for (part in parts) {
            val clean = part.trim()
            if (clean.isEmpty() || standalonePostcodeSegmentRegex.matches(clean)) continue
            if (kept.none { it.equals(clean, ignoreCase = true) }) {
                kept += clean
            }
        }
        return kept.joinToString(", ")
    }

    private fun JsonObject.str(key: String): String? =
        get(key)?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotEmpty() }

    private fun normalizeVietnameseAddress(raw: String): String {
        var s = raw.replace(Regex("""\s+"""), " ").trim()
        s = hcmAliasRegex.replace(s, "Thành phố Hồ Chí Minh")
        s = hnAliasRegex.replace(s, "Hà Nội")
        return s
    }

    private fun buildFallbackQueries(normalized: String): List<String> {
        val candidates = LinkedHashSet<String>()
        candidates += normalized

        val withoutHouse = stripHouseNumber(normalized)
        if (withoutHouse.length >= 4) {
            candidates += withoutHouse
        }

        val parts = normalized.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size >= 3) {
            val firstStreet = stripHouseNumber(parts.first()).ifEmpty { parts.first() }
            if (parts.size >= 4) {
                candidates += (listOf(firstStreet) + parts.drop(2)).joinToString(", ")
            }
            candidates += "$firstStreet, ${parts.last()}"
        }

        return candidates.toList()
    }

    private fun stripHouseNumber(address: String): String =
        address.replaceFirst(housePrefixRegex, "").trim()

    private fun cleanDisplayAddress(address: String): String {
        val withoutCountry = address.replace(trailingCountryRegex, "").trim().trimEnd(',').trim()
        val segments = withoutCountry.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() && !standalonePostcodeSegmentRegex.matches(it) }
        return deduplicateSegments(segments)
    }
}
