package com.hydra.assistant

import kotlin.math.*

data class Spectrum(val level: Float, val bands: List<Float>)

/** 512-point windowed FFT. One reusable analyzer per audio producer. */
class AudioSpectrum {
    private val size = 512
    private val real = DoubleArray(size)
    private val imag = DoubleArray(size)
    private val window = DoubleArray(size) { .5 - .5*cos(2*PI*it/(size-1)) }
    private val edges = intArrayOf(60,140,280,560,1120,2240,4480,6500,8000)
    fun analyze(data: ShortArray, count: Int, rate: Int): Spectrum {
        val n = count.coerceIn(0,data.size)
        if(n==0 || rate<=0) return Spectrum(0f,List(8){0f})
        var sum = 0.0
        for(i in 0 until n){val x=data[i]/32768.0;sum+=x*x}
        val level=(sqrt(sum/n)*5.5).coerceIn(0.0,1.0).toFloat()
        val take=min(n,size); val start=n-take
        for(i in 0 until size){real[i]=if(i<take)data[start+i]/32768.0*window[i] else 0.0;imag[i]=0.0}
        var j=0
        for(i in 1 until size){
            var bit=size shr 1
            while((j and bit)!=0){j=j xor bit;bit=bit shr 1}
            j=j xor bit
            if(i<j){val r=real[i];real[i]=real[j];real[j]=r}
        }
        var len=2
        while(len<=size){
            val angle=-2*PI/len; val cr=cos(angle);val ci=sin(angle)
            var base=0
            while(base<size){
                var wr=1.0;var wi=0.0
                for(k in 0 until len/2){
                    val a=base+k;val b=a+len/2
                    val tr=real[b]*wr-imag[b]*wi;val ti=real[b]*wi+imag[b]*wr
                    real[b]=real[a]-tr;imag[b]=imag[a]-ti;real[a]+=tr;imag[a]+=ti
                    val next=wr*cr-wi*ci;wi=wr*ci+wi*cr;wr=next
                };base+=len
            };len*=2
        }
        val bands=List(8){band->
            val lo=ceil(edges[band].toDouble()*size/rate).toInt().coerceIn(1,size/2)
            val hi=ceil(edges[band+1].toDouble()*size/rate).toInt().coerceIn(lo,size/2)
            var energy=0.0
            for(k in lo until hi)energy+=real[k]*real[k]+imag[k]*imag[k]
            (sqrt(energy)/size*12).coerceIn(0.0,1.0).toFloat()
        }
        return Spectrum(level,bands)
    }
}
