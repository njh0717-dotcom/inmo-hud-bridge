package com.inmohud.bridge

import org.json.JSONException
import org.json.JSONObject

/** 지도 탭 지점의 역지오코딩 결과 (카카오 로컬 coord2address). */
data class TappedPlace(
    /** 표시용 장소명: 건물명 우선, 없으면 도로명 주소, 없으면 지번 주소, 모두 없으면 "선택한 위치" */
    val name: String,
    /** 장소명 아래 회색 서브텍스트: 도로명 우선, 장소명과 같으면 지번 주소 */
    val address: String,
    val buildingName: String,
    val roadAddress: String,
    val jibunAddress: String
) {
    val resolved: Boolean get() = roadAddress.isNotBlank() || jibunAddress.isNotBlank()
}

object KakaoAddressParser {
    const val FALLBACK_NAME = "선택한 위치"
    const val NO_ADDRESS_TEXT = "주소 정보를 찾지 못했습니다"

    /** coord2address 요청 URL (키는 Authorization 헤더로만 전달) */
    fun coord2AddressUrl(lat: Double, lon: Double): String =
        "https://dapi.kakao.com/v2/local/geo/coord2address.json?x=$lon&y=$lat&input_coord=WGS84"

    fun unresolved(): TappedPlace = TappedPlace(FALLBACK_NAME, NO_ADDRESS_TEXT, "", "", "")

    /**
     * documents[0].road_address.{building_name, address_name}, documents[0].address.address_name 를 읽는다.
     * road_address/address는 JSON null일 수 있고 building_name은 빈 문자열일 수 있다.
     */
    fun parseCoord2Address(body: String): TappedPlace {
        val doc = try {
            JSONObject(body).optJSONArray("documents")?.optJSONObject(0)
        } catch (_: JSONException) {
            null
        } ?: return unresolved()

        val road = doc.optJSONObject("road_address")
        val jibun = doc.optJSONObject("address")
        val building = str(road, "building_name")
        val roadName = str(road, "address_name")
        val jibunName = str(jibun, "address_name")

        val name = when {
            building.isNotBlank() -> building
            roadName.isNotBlank() -> roadName
            jibunName.isNotBlank() -> jibunName
            else -> FALLBACK_NAME
        }
        val address = listOf(roadName, jibunName).firstOrNull { it.isNotBlank() && it != name }
            ?: if (name != FALLBACK_NAME) name else NO_ADDRESS_TEXT
        return TappedPlace(name, address, building, roadName, jibunName)
    }

    private fun str(obj: JSONObject?, key: String): String {
        if (obj == null || obj.isNull(key)) return ""
        return obj.optString(key, "").trim()
    }
}
