package com.example.worldmap

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleApiTest {
    @Test
    fun searchBodyAddsBiasOnlyWhenPositionKnown() {
        val plain = JSONObject(GoogleApi.searchBody("Кафе"))
        assertEquals("Кафе", plain.getString("textQuery"))
        assertFalse(plain.has("locationBias"))

        val near = JSONObject(GoogleApi.searchBody("Кафе", 55.79, 49.12))
        val center = near.getJSONObject("locationBias").getJSONObject("circle").getJSONObject("center")
        assertEquals(55.79, center.getDouble("latitude"), 1e-9)
    }

    @Test
    fun reverseUrlUsesDot() {
        assertTrue(GoogleApi.reverseUrl(55.75, -37.5).contains("/55.750000,-37.500000?"))
    }

    @Test
    fun parsesSearchResults() {
        val json = """{"places":[{"displayName":{"text":"Казань"},"formattedAddress":"Казань, Россия",
            "location":{"latitude":55.79,"longitude":49.12},
            "viewport":{"low":{"latitude":55.6,"longitude":48.8},"high":{"latitude":55.9,"longitude":49.4}}},
            {"displayName":{"text":"без координат"}}]}"""
        val places = GoogleApi.parseSearch(json)
        assertEquals(1, places.size)
        assertEquals("Казань", places[0].name)
        assertEquals(Bounds(55.6, 48.8, 55.9, 49.4), places[0].bounds)
    }

    private val reverse = """{"results":[
        {"formattedAddress":"69GG2222+22","types":["plus_code"]},
        {"formattedAddress":"Кремлёвская, 1, Казань","types":["street_address"]},
        {"formattedAddress":"Казань, Россия","types":["locality","political"]},
        {"formattedAddress":"Татарстан, Россия","types":["administrative_area_level_1"]},
        {"formattedAddress":"Россия","types":["country","political"]}]}"""

    @Test
    fun reverseDetailDependsOnZoom() {
        fun name(zoom: Double) = GoogleApi.parseReverse(reverse, 1.0, 2.0, zoom)?.name
        assertEquals("Россия", name(2.0))
        assertEquals("Татарстан", name(6.0))
        assertEquals("Казань", name(10.0))
        assertEquals("Кремлёвская", name(16.0))
    }

    @Test
    fun reverseKeepsTappedPoint() {
        val place = GoogleApi.parseReverse(reverse, 1.0, 2.0, 2.0)
        assertEquals(1.0, place!!.lat, 1e-9)
        assertEquals(2.0, place.lon, 1e-9)
    }

    @Test
    fun badAnswersGiveNothing() {
        assertTrue(GoogleApi.parseSearch("не json").isEmpty())
        assertTrue(GoogleApi.parseSearch("{}").isEmpty())
        assertNull(GoogleApi.parseReverse("{}", 0.0, 0.0, 5.0))
        assertNull(GoogleApi.parseReverse("не json", 0.0, 0.0, 5.0))
        val onlyCode = """{"results":[{"formattedAddress":"69GG2222+22","types":["plus_code"]}]}"""
        assertNull(GoogleApi.parseReverse(onlyCode, 0.0, 0.0, 5.0))
    }

    @Test
    fun coordinatesUseDot() {
        assertEquals("55.75000, -37.50000", GoogleApi.formatCoordinates(55.75, -37.5))
    }
}
