package com.example.worldmap

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

/**
 * Чистые функции для веб-API Google: собрать запрос и разобрать ответ.
 * Без Android и сети — легко тестируются.
 */
object GoogleApi {
    /** Places API (New): поиск мест по тексту. */
    const val SEARCH_URL = "https://places.googleapis.com/v1/places:searchText"

    /** Какие поля места нужны в ответе (обязательный заголовок Places API). */
    const val SEARCH_FIELDS =
        "places.displayName,places.formattedAddress,places.location,places.viewport"

    const val SEARCH_LIMIT = 5
    private const val NEARBY_RADIUS_METERS = 50_000.0

    /** Тело поиска. Если известно положение пользователя, ближние места показываются первыми. */
    fun searchBody(query: String, nearLat: Double? = null, nearLon: Double? = null): String {
        val body = JSONObject()
            .put("textQuery", query)
            .put("languageCode", "ru")
            .put("pageSize", SEARCH_LIMIT)
        if (nearLat != null && nearLon != null) {
            val center = JSONObject().put("latitude", nearLat).put("longitude", nearLon)
            val circle = JSONObject().put("center", center).put("radius", NEARBY_RADIUS_METERS)
            body.put("locationBias", JSONObject().put("circle", circle))
        }
        return body.toString()
    }

    /** Geocoding API v4: что находится в точке. */
    fun reverseUrl(lat: Double, lon: Double): String = String.format(
        Locale.US,
        "https://geocode.googleapis.com/v4beta/geocode/location/%.6f,%.6f?languageCode=ru",
        lat, lon
    )

    fun parseSearch(json: String): List<Place> {
        return try {
            val places = JSONObject(json).optJSONArray("places") ?: return emptyList()
            (0 until places.length()).mapNotNull { index ->
                val item = places.getJSONObject(index)
                val location = item.optJSONObject("location") ?: return@mapNotNull null
                val address = item.optString("formattedAddress")
                val name = item.optJSONObject("displayName")?.optString("text").orEmpty()
                    .ifEmpty { address.substringBefore(',') }
                if (name.isEmpty()) return@mapNotNull null
                Place(
                    name = name,
                    address = address,
                    lat = location.getDouble("latitude"),
                    lon = location.getDouble("longitude"),
                    bounds = parseBounds(item.optJSONObject("viewport"))
                )
            }
        } catch (e: JSONException) {
            emptyList()
        }
    }

    /**
     * Выбирает из ответа подходящий по масштабу адрес: на общем виде — страну, ближе — область
     * или город, вблизи — самый подробный. null — названия нет (например, открытый океан).
     */
    fun parseReverse(json: String, lat: Double, lon: Double, mapZoom: Double): Place? {
        return try {
            val results = JSONObject(json).optJSONArray("results") ?: return null
            // Plus Code вида "69GG2222+22" — это только закодированные координаты, не название.
            val named = (0 until results.length())
                .map { results.getJSONObject(it) }
                .filterNot { "plus_code" in types(it.optJSONArray("types")) }
            val wanted = when {
                mapZoom < 5 -> "country"
                mapZoom < 8 -> "administrative_area_level_1"
                mapZoom < 12 -> "locality"
                else -> null
            }
            val best = named.firstOrNull { wanted != null && wanted in types(it.optJSONArray("types")) }
                ?: named.firstOrNull()
                ?: return null
            val address = best.optString("formattedAddress")
            if (address.isEmpty()) return null
            Place(address.substringBefore(','), address, lat, lon)
        } catch (e: JSONException) {
            null
        }
    }

    private fun types(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).map { array.optString(it) }

    private fun parseBounds(viewport: JSONObject?): Bounds? {
        val low = viewport?.optJSONObject("low") ?: return null
        val high = viewport.optJSONObject("high") ?: return null
        // Нулевые значения Google в ответе пропускает, поэтому optDouble со значением 0.
        return Bounds(
            south = low.optDouble("latitude", 0.0),
            west = low.optDouble("longitude", 0.0),
            north = high.optDouble("latitude", 0.0),
            east = high.optDouble("longitude", 0.0)
        )
    }

    fun formatCoordinates(lat: Double, lon: Double): String =
        String.format(Locale.US, "%.5f, %.5f", lat, lon)
}
