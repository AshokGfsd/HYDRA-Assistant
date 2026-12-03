package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class ColorWaveTest {
    @Test fun startsAtContact(){assertEquals(0f,ColorWave.radius(0f,10f,20f,100f,100f),.001f)}
    @Test fun reachesFarthestCorner(){assertEquals(kotlin.math.hypot(90f,80f),ColorWave.radius(1f,10f,20f,100f,100f),.001f)}
    @Test fun expandsMonotonically(){assertTrue(ColorWave.radius(.2f,10f,20f,100f,100f)<ColorWave.radius(.8f,10f,20f,100f,100f))}
    @Test fun offCenterOriginMatters(){assertTrue(ColorWave.radius(.5f,5f,5f,100f,100f)>ColorWave.radius(.5f,50f,50f,100f,100f))}
}
