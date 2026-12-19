package com.inmohud.bridge

data class TmapPoi(
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double
)

data class NavWaypoint(
    val index: Int,
    val lat: Double,
    val lon: Double,
    val turnType: Int,
    val name: String,
    val description: String,
    val pointType: String
)

data class TmapPedestrianRoute(
    val totalDistanceMeters: Int,
    val totalTimeSeconds: Int,
    val destinationName: String,
    val waypoints: List<NavWaypoint>
)
