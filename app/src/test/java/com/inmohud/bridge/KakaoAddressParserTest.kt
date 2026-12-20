package com.inmohud.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KakaoAddressParserTest {

    @Test
    fun buildingNameWinsAndRoadAddressIsSubtitle() {
        val body = """
            {"meta":{"total_count":1},"documents":[{
              "road_address":{"address_name":"전북 군산시 수송로 123","building_name":"더센트","road_name":"수송로"},
              "address":{"address_name":"전북 군산시 수송동 456-7"}}]}
        """.trimIndent()
        val p = KakaoAddressParser.parseCoord2Address(body)
        assertEquals("더센트", p.name)
        assertEquals("전북 군산시 수송로 123", p.address)
        assertEquals("더센트", p.buildingName)
        assertEquals("전북 군산시 수송동 456-7", p.jibunAddress)
        assertTrue(p.resolved)
    }

    @Test
    fun emptyBuildingNameFallsBackToRoadAddressAndShowsJibunBelow() {
        val body = """
            {"documents":[{
              "road_address":{"address_name":"전북 군산시 칠성4길 10","building_name":""},
              "address":{"address_name":"전북 군산시 지곡동 99"}}]}
        """.trimIndent()
        val p = KakaoAddressParser.parseCoord2Address(body)
        assertEquals("전북 군산시 칠성4길 10", p.name)
        assertEquals("전북 군산시 지곡동 99", p.address)
    }

    @Test
    fun nullRoadAddressFallsBackToJibun() {
        val body = """{"documents":[{"road_address":null,"address":{"address_name":"전북 군산시 미룡동 1-1"}}]}"""
        val p = KakaoAddressParser.parseCoord2Address(body)
        assertEquals("전북 군산시 미룡동 1-1", p.name)
        assertEquals("전북 군산시 미룡동 1-1", p.address)
        assertEquals("", p.buildingName)
        assertTrue(p.resolved)
    }

    @Test
    fun nullBuildingNameIsNotTheStringNull() {
        val body = """{"documents":[{"road_address":{"address_name":"전북 군산시 수송로 1","building_name":null},"address":null}]}"""
        val p = KakaoAddressParser.parseCoord2Address(body)
        assertEquals("전북 군산시 수송로 1", p.name)
        assertFalse(p.name.contains("null"))
    }

    @Test
    fun emptyOrBrokenResponsesGiveFallback() {
        listOf("""{"documents":[]}""", "not json", "", """{"meta":{}}""").forEach {
            val p = KakaoAddressParser.parseCoord2Address(it)
            assertEquals(KakaoAddressParser.FALLBACK_NAME, p.name)
            assertEquals(KakaoAddressParser.NO_ADDRESS_TEXT, p.address)
            assertFalse(p.resolved)
        }
    }

    @Test
    fun requestUrlUsesLonAsXAndNoKeyInUrl() {
        val url = KakaoAddressParser.coord2AddressUrl(35.9677, 126.7366)
        assertEquals(
            "https://dapi.kakao.com/v2/local/geo/coord2address.json?x=126.7366&y=35.9677&input_coord=WGS84",
            url
        )
        assertFalse(url.contains("KakaoAK"))
    }
}
