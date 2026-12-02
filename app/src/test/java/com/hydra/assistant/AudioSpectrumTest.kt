package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
class AudioSpectrumTest {
    @Test fun silenceIsSilent(){val s=AudioSpectrum().analyze(ShortArray(800),800,16000);assertEquals(0f,s.level,0.0001f);assertTrue(s.bands.all{it==0f})}
    @Test fun actualFrequencyChangesBands(){
        fun tone(hz:Int)=ShortArray(800){(sin(2*PI*hz*it/16000)*7000).toInt().toShort()}
        val a=AudioSpectrum().analyze(tone(220),800,16000);val b=AudioSpectrum().analyze(tone(1800),800,16000)
        assertTrue(a.level>0);assertEquals(1,a.bands.indices.maxByOrNull{a.bands[it]});assertEquals(4,b.bands.indices.maxByOrNull{b.bands[it]})
    }
}
