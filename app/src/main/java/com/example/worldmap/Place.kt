package com.example.worldmap

/** Прямоугольник, в который помещается объект на карте. */
data class Bounds(val south: Double, val west: Double, val north: Double, val east: Double)

/** Место на карте: результат поиска или то, на что нажали. */
data class Place(
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val bounds: Bounds? = null
)
