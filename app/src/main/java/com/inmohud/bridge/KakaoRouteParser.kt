package com.inmohud.bridge

import org.json.JSONObject

object KakaoRouteParser {

    fun parsePois(jsonStr: String): List<TmapPoi> {
        val root = JSONObject(jsonStr)
        val docs = root.optJSONArray("documents") ?: return emptyList()
        val result = mutableListOf<TmapPoi>()
        for (i in 0 until docs.length()) {
            val item = docs.optJSONObject(i) ?: continue
            val name = item.optString("place_name").trim()
            val lat = item.optString("y").toDoubleOrNull() ?: continue
            val lon = item.optString("x").toDoubleOrNull() ?: continue
            if (name.isBlank()) continue
            val addr = item.optString("road_address_name").ifBlank { item.optString("address_name") }
            result.add(TmapPoi(name = name, address = addr, lat = lat, lon = lon))
        }
        return result
    }

    fun parseWalkOrBikeRoute(
        jsonStr: String,
        destinationName: String,
        mode: RouteMode
    ): TmapPedestrianRoute {
        val root = JSONObject(jsonStr)
        val status = root.optString("status")
        if (status != "OK") {
            throw IllegalArgumentException("카카오맵 경로 조회 결과: $status")
        }

        val routeObj = root.optJSONObject("route")
            ?: throw IllegalArgumentException("카카오맵 응답에 route가 없습니다.")
        val rProps = routeObj.optJSONObject("properties") ?: JSONObject()
        val totalDistance = rProps.optInt("totalDistance", rProps.optInt("distance", 0))
        val totalTime = rProps.optInt("totalTime", rProps.optInt("duration", rProps.optInt("time", 0)))

        val legs = routeObj.optJSONArray("legs")
            ?: throw IllegalArgumentException("카카오맵 응답에 legs가 없습니다.")

        val waypoints = mutableListOf<NavWaypoint>()
        val routePath = mutableListOf<RoutePoint>()
        var lastLat = Double.NaN
        var lastLon = Double.NaN

        for (li in 0 until legs.length()) {
            val leg = legs.optJSONObject(li) ?: continue
            val steps = leg.optJSONArray("steps") ?: continue
            for (si in 0 until steps.length()) {
                val step = steps.optJSONObject(si) ?: continue
                val sProps = step.optJSONObject("properties") ?: continue

                val points = step.optJSONObject("path")?.optJSONArray("points")
                if (points != null) {
                    for (pi in 0 until points.length()) {
                        val pt = points.optJSONArray(pi) ?: continue
                        if (pt.length() < 2) continue
                        val pLon = pt.optDouble(0, Double.NaN)
                        val pLat = pt.optDouble(1, Double.NaN)
                        if (!pLat.isNaN() && !pLon.isNaN()) {
                            routePath.add(RoutePoint(pLat, pLon))
                            lastLat = pLat
                            lastLon = pLon
                        }
                    }
                }

                val lat = sProps.optDouble("y", Double.NaN)
                val lon = sProps.optDouble("x", Double.NaN)
                if (lat.isNaN() || lon.isNaN()) continue
                if (lastLat.isNaN() || lastLon.isNaN()) {
                    lastLat = lat
                    lastLon = lon
                }

                val guidance = sProps.optString("guidance").trim()
                val label = HudFormatter.compactHudSymbol(guidance).ifBlank { "▲ 직진" }
                val turnType = inferTurnType(guidance)
                waypoints.add(
                    NavWaypoint(
                        index = waypoints.size,
                        lat = lat,
                        lon = lon,
                        turnType = turnType,
                        name = guidance,
                        description = guidance,
                        pointType = "GP",
                        customLabel = label
                    )
                )
            }
        }

        if (!lastLat.isNaN() && !lastLon.isNaN()) {
            waypoints.add(
                NavWaypoint(
                    index = waypoints.size,
                    lat = lastLat,
                    lon = lastLon,
                    turnType = 201,
                    name = destinationName,
                    description = "목적지 도착",
                    pointType = "EP",
                    customLabel = "◎도착"
                )
            )
        }

        if (waypoints.isEmpty()) {
            throw IllegalArgumentException("안내할 카카오맵 경로 단계가 없습니다.")
        }

        val finalPath = if (routePath.size >= 2) {
            routePath
        } else {
            waypoints.map { RoutePoint(it.lat, it.lon) }
        }

        // v0.6.0: 응답에 거리/시간이 없으면 경로선 길이·모드별 평균 속도로 보정
        val distance = if (totalDistance > 0) totalDistance else EtaFormatter.pathLengthMeters(finalPath)
        val seconds = if (totalTime > 0) totalTime else EtaFormatter.estimateSeconds(mode, distance)

        return TmapPedestrianRoute(
            totalDistanceMeters = distance,
            totalTimeSeconds = seconds,
            destinationName = destinationName,
            waypoints = waypoints,
            mode = mode,
            routePath = finalPath
        )
    }

    fun parsePublicTransitRoute(jsonStr: String, destinationName: String): TmapPedestrianRoute {
        val root = JSONObject(jsonStr)
        val status = root.optString("status")
        if (status != "OK") {
            throw IllegalArgumentException("카카오맵 대중교통 결과: $status")
        }

        val routes = root.optJSONArray("routes")
            ?: throw IllegalArgumentException("대중교통 경로 목록이 없습니다.")
        if (routes.length() == 0) {
            throw IllegalArgumentException("추천 대중교통 경로가 없습니다.")
        }

        val firstRoute = routes.getJSONObject(0)
        val rProps = firstRoute.optJSONObject("properties") ?: JSONObject()
        val totalDistance = rProps.optInt("totalDistance", rProps.optInt("distance", 0))
        val totalTime = rProps.optInt("totalTime", rProps.optInt("duration", rProps.optInt("time", 0)))
        val transfers = rProps.optInt("transfers", 0)

        val steps = firstRoute.optJSONArray("steps")
            ?: throw IllegalArgumentException("대중교통 steps가 없습니다.")

        val waypoints = mutableListOf<NavWaypoint>()
        val routePath = mutableListOf<RoutePoint>()
        val summaryTokens = mutableListOf<String>()

        for (i in 0 until steps.length()) {
            val step = steps.optJSONObject(i) ?: continue
            val sProps = step.optJSONObject("properties") ?: continue
            val stepType = sProps.optString("type")
            val guidance = sProps.optString("guidance").trim()
            val pathPoints = step.optJSONObject("path")?.optJSONArray("points") ?: continue
            if (pathPoints.length() == 0) continue

            for (pi in 0 until pathPoints.length()) {
                val pt = pathPoints.optJSONArray(pi) ?: continue
                if (pt.length() < 2) continue
                val pLon = pt.optDouble(0, Double.NaN)
                val pLat = pt.optDouble(1, Double.NaN)
                if (!pLat.isNaN() && !pLon.isNaN()) {
                    routePath.add(RoutePoint(pLat, pLon))
                }
            }

            val startPt = pathPoints.optJSONArray(0) ?: continue
            val startLon = startPt.optDouble(0, Double.NaN)
            val startLat = startPt.optDouble(1, Double.NaN)
            if (startLat.isNaN() || startLon.isNaN()) continue

            val prefix = when (stepType) {
                "BUS" -> "버스"
                "SUBWAY" -> "지하철"
                "WALKING" -> "도보"
                else -> "이동"
            }
            val label = when (stepType) {
                "BUS" -> "[버스] $guidance"
                "SUBWAY" -> "[지하철] $guidance"
                "WALKING" -> "▲ $guidance"
                else -> guidance
            }.ifBlank { prefix }

            summaryTokens.add(prefix)

            waypoints.add(
                NavWaypoint(
                    index = waypoints.size,
                    lat = startLat,
                    lon = startLon,
                    turnType = 11,
                    name = guidance,
                    description = "$prefix 안내",
                    pointType = "GP",
                    customLabel = HudFormatter.truncateSafe(label, 28)
                )
            )
        }

        val lastStep = steps.optJSONObject(steps.length() - 1)
        val lastPoints = lastStep?.optJSONObject("path")?.optJSONArray("points")
        if (lastPoints != null && lastPoints.length() > 0) {
            val endPt = lastPoints.optJSONArray(lastPoints.length() - 1)
            if (endPt != null && endPt.length() >= 2) {
                waypoints.add(
                    NavWaypoint(
                        index = waypoints.size,
                        lat = endPt.optDouble(1),
                        lon = endPt.optDouble(0),
                        turnType = 201,
                        name = destinationName,
                        description = "목적지 도착",
                        pointType = "EP",
                        customLabel = "◎도착"
                    )
                )
            }
        }

        if (waypoints.isEmpty()) {
            throw IllegalArgumentException("안내할 대중교통 단계가 없습니다.")
        }

        val finalPath = if (routePath.size >= 2) {
            routePath
        } else {
            waypoints.map { RoutePoint(it.lat, it.lon) }
        }

        val summaryLine = summaryTokens.joinToString(" → ") + " (환승 ${transfers}회)"
        val distance = if (totalDistance > 0) totalDistance else EtaFormatter.pathLengthMeters(finalPath)

        return TmapPedestrianRoute(
            totalDistanceMeters = distance,
            totalTimeSeconds = totalTime,
            destinationName = destinationName,
            waypoints = waypoints,
            mode = RouteMode.KAKAO_TRANSIT,
            summaryLine = summaryLine,
            routePath = finalPath
        )
    }

    private fun inferTurnType(guidance: String): Int = when {
        guidance.contains("우회전") || guidance.contains("오른쪽") -> 13
        guidance.contains("좌회전") || guidance.contains("왼쪽") -> 12
        guidance.contains("유턴") || guidance.contains("U턴") -> 14
        guidance.contains("횡단보도") -> 211
        guidance.contains("육교") -> 125
        guidance.contains("지하보도") -> 126
        guidance.contains("도착") -> 201
        else -> 11
    }
}
