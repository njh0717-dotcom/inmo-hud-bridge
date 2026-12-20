package com.inmohud.bridge

import org.json.JSONObject

object TmapRouteParser {

    fun parsePois(jsonStr: String): List<TmapPoi> {
        val root = JSONObject(jsonStr)
        val searchInfo = root.optJSONObject("searchPoiInfo") ?: return emptyList()
        val poisObj = searchInfo.optJSONObject("pois") ?: return emptyList()
        val poiArr = poisObj.optJSONArray("poi") ?: return emptyList()

        val result = mutableListOf<TmapPoi>()
        for (i in 0 until poiArr.length()) {
            val item = poiArr.optJSONObject(i) ?: continue
            val name = item.optString("name").trim()
            val latStr = item.optString("frontLat").ifBlank { item.optString("noorLat") }
            val lonStr = item.optString("frontLon").ifBlank { item.optString("noorLon") }
            val lat = latStr.toDoubleOrNull() ?: continue
            val lon = lonStr.toDoubleOrNull() ?: continue
            if (name.isBlank()) continue

            val addrParts = listOf(
                item.optString("upperAddrName"),
                item.optString("middleAddrName"),
                item.optString("lowerAddrName"),
                item.optString("roadName"),
                item.optString("firstBuildNo")
            ).filter { it.isNotBlank() }.distinct()

            result.add(
                TmapPoi(
                    name = name,
                    address = addrParts.joinToString(" "),
                    lat = lat,
                    lon = lon
                )
            )
        }
        return result
    }

    fun parsePedestrianRoute(jsonStr: String, destinationName: String): TmapPedestrianRoute {
        val root = JSONObject(jsonStr)
        val features = root.optJSONArray("features")
            ?: throw IllegalArgumentException("TMAP 응답에 features가 없습니다.")

        var totalDistance = 0
        var totalTime = 0
        val waypoints = mutableListOf<NavWaypoint>()
        val routePath = mutableListOf<RoutePoint>()

        for (i in 0 until features.length()) {
            val feat = features.optJSONObject(i) ?: continue
            val geom = feat.optJSONObject("geometry") ?: continue
            val geomType = geom.optString("type")

            if (geomType == "LineString") {
                val coords = geom.optJSONArray("coordinates") ?: continue
                for (ci in 0 until coords.length()) {
                    val pair = coords.optJSONArray(ci) ?: continue
                    if (pair.length() < 2) continue
                    val lon = pair.optDouble(0, Double.NaN)
                    val lat = pair.optDouble(1, Double.NaN)
                    if (!lat.isNaN() && !lon.isNaN()) {
                        routePath.add(RoutePoint(lat, lon))
                    }
                }
                continue
            }

            if (geomType != "Point") continue

            val coords = geom.optJSONArray("coordinates") ?: continue
            if (coords.length() < 2) continue
            val lon = coords.optDouble(0, Double.NaN)
            val lat = coords.optDouble(1, Double.NaN)
            if (lat.isNaN() || lon.isNaN()) continue

            val props = feat.optJSONObject("properties") ?: continue
            val pointType = props.optString("pointType")
            if (pointType == "SP") {
                totalDistance = props.optInt("totalDistance", totalDistance)
                totalTime = props.optInt("totalTime", totalTime)
            }

            val turnType = props.optInt("turnType", 0)
            val desc = props.optString("description").trim()
            val name = props.optString("name").trim()

            if (pointType != "SP") {
                waypoints.add(
                    NavWaypoint(
                        index = waypoints.size,
                        lat = lat,
                        lon = lon,
                        turnType = turnType,
                        name = name,
                        description = desc,
                        pointType = pointType
                    )
                )
            }
        }

        if (waypoints.isEmpty()) {
            throw IllegalArgumentException("안내할 보행자 경유 지점을 찾지 못했습니다.")
        }

        val finalPath = if (routePath.size >= 2) {
            routePath
        } else {
            waypoints.map { RoutePoint(it.lat, it.lon) }
        }

        // v0.6.0: 총 거리·소요시간(totalTime)이 비어 있으면 경로선/보행 속도로 보정
        val distance = if (totalDistance > 0) totalDistance else EtaFormatter.pathLengthMeters(finalPath)
        val seconds = if (totalTime > 0) totalTime else EtaFormatter.estimateSeconds(RouteMode.TMAP_WALK, distance)

        return TmapPedestrianRoute(
            totalDistanceMeters = distance,
            totalTimeSeconds = seconds,
            destinationName = destinationName,
            waypoints = waypoints,
            mode = RouteMode.TMAP_WALK,
            routePath = finalPath
        )
    }

    fun turnLabel(turnType: Int): String = when (turnType) {
        11, 233 -> "▲ 직진"
        12 -> "◀ 좌회전"
        13 -> "▶ 우회전"
        14 -> "▼ 유턴"
        16 -> "◀ 8시 좌회전"
        17 -> "◀ 10시 좌회전"
        18 -> "▶ 2시 우회전"
        19 -> "▶ 4시 우회전"
        125 -> "[육교]"
        126 -> "[지하]"
        127, 128, 129 -> "[계단]"
        200 -> "▲ 출발"
        201 -> "◎도착"
        211, 212, 213, 214, 215, 216, 217 -> "[횡단]"
        218 -> "[승강기]"
        else -> "▲ 이동"
    }
}
