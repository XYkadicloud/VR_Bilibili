/*
 * Window geometry implementation adapted in this repository from the OpenNOW-VR Cardboard
 * workspace. Copyright (c) 2025 Zortos. Licensed under MIT. See OPENNOW_LICENSE.txt.
 * Source reference: OpenNOW-VR commit 608d3803218e2a7dba6f6d691ea498e889d6381e.
 */
package com.example.pilinara.vr

import kotlin.math.cos
import kotlin.math.sin

/** Pixel bounds in the shared UI texture. This class has no Android dependency. */
data class PanelSource(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    fun contains(x: Float, y: Float) = x >= left && x <= right && y >= top && y <= bottom
}

/** A planar window with its own position and inward-facing horizontal rotation. */
data class SpatialPanel(
    val id: String,
    val source: PanelSource,
    val x: Float,
    val y: Float,
    val z: Float,
    val width: Float,
    val yawDegrees: Float = 0f,
) {
    val height get() = width * source.height / source.width
    private val angle get() = yawDegrees * Math.PI.toFloat() / 180f
    val axisX get() = cos(angle)
    val axisZ get() = -sin(angle)
    val normalX get() = sin(angle)
    val normalZ get() = cos(angle)

    fun point(pixelX: Float, pixelY: Float, offset: Float = 0f): FloatArray {
        val localX = ((pixelX - source.left) / source.width - .5f) * width
        val localY = (.5f - (pixelY - source.top) / source.height) * height
        return floatArrayOf(x + axisX * localX + normalX * offset, y + localY,
            z + axisZ * localX + normalZ * offset)
    }

    /** Intersect a head-centered forward ray and map the nearest point back to UI pixels. */
    fun intersect(dx: Float, dy: Float, dz: Float): PanelHit? {
        val denominator = normalX * dx + normalZ * dz
        if (!denominator.isFinite() || denominator >= -.001f) return null
        val distance = (normalX * x + normalZ * z) / denominator
        if (!distance.isFinite() || distance <= 0f) return null
        val localX = (dx * distance - x) * axisX + (dz * distance - z) * axisZ
        val localY = dy * distance - y
        val u = localX / width + .5f
        val v = .5f - localY / height
        if (u !in 0f..1f || v !in 0f..1f) return null
        return PanelHit(this, source.left + u * source.width, source.top + v * source.height, distance)
    }

    companion object {
        fun layout(rects: Map<String, PanelSource>, cinema: Boolean): List<SpatialPanel> {
            val valid = rects.filterValues { it.width > 1f && it.height > 1f &&
                it.left.isFinite() && it.top.isFinite() && it.right.isFinite() && it.bottom.isFinite() }
            val mainSource = valid["main"] ?: return emptyList()
            val main = SpatialPanel("main", mainSource, 0f, .2f, if (cinema) -3.5f else -3f,
                if (cinema) 4.8f else 2.8f)
            val result = mutableListOf(main)
            val mainBottom = main.y - main.height / 2f
            val controls = valid["controls"]?.let {
                val width = if (cinema) 3.8f else 2.8f
                val height = width * it.height / it.width
                SpatialPanel("controls", it, 0f, mainBottom - .16f - height / 2f,
                    if (cinema) -3.35f else -2.95f, width)
            }
            if (!cinema) {
                valid["left"]?.let { result += SpatialPanel("left", it, -2.25f, .15f, -3.15f, 1.3f, 35f) }
                valid["right"]?.let { result += SpatialPanel("right", it, 2.25f, .15f, -3.15f, 1.3f, -35f) }
                valid["dock"]?.let {
                    val top = controls?.let { panel -> panel.y - panel.height / 2f } ?: mainBottom
                    val width = 3.1f
                    result += SpatialPanel("dock", it, 0f, top - .15f - width * it.height / it.width / 2f, -3f, width)
                }
            }
            if (controls != null) result += controls
            return result
        }

        fun nearest(panels: List<SpatialPanel>, dx: Float, dy: Float, dz: Float): PanelHit? =
            panels.mapNotNull { it.intersect(dx, dy, dz) }.minByOrNull { it.distance }
    }
}

data class PanelHit(val panel: SpatialPanel, val pixelX: Float, val pixelY: Float, val distance: Float)
