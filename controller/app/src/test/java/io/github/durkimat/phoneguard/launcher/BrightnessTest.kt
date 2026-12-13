package io.github.durkimat.phoneguard.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class BrightnessTest {
    private var auto = false

    private fun page(sensor: Boolean): LauncherModel {
        val m = LauncherModel(listOf(MenuItem(SETTINGS_PKG, "Settings")))
        m.hasLightSensor = sensor; m.adaptive = { auto }; m.onAdaptive = { auto = it }; m.brightness = { 3 }
        m.onKey(Key.OK); m.onKey(Key.OK); m.onKey(Key.DIGIT, 2); m.onKey(Key.DIGIT, 5)
        assertEquals("Brightness", m.title)
        return m
    }

    @Test fun adaptiveTakesTheLevelAwayAndGivesItBack() {
        val m = page(sensor = true)
        assertEquals(listOf("Adaptive: Off", "Level: 3 of 5"), m.rows)
        m.onKey(Key.OK); assertEquals(listOf("Adaptive: On"), m.rows)
        m.onKey(Key.OK); assertEquals(listOf("Adaptive: Off", "Level: 3 of 5"), m.rows)
    }

    @Test fun withoutASensorThereIsOnlyTheLevel() = assertEquals(listOf("Level: 3 of 5"), page(sensor = false).rows)
}
