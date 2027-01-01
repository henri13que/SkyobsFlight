package com.skyguard.flight

import java.time.*
import kotlin.math.*

internal fun shiftMinutes(at: Instant, from: String?, to: String?): Int? = runCatching {
    fun offset(z: String?) = ZoneId.of(z).rules.getOffset(at).totalSeconds
    ((offset(to) - offset(from))/60).takeIf { abs(it) >= 180 }
}.getOrNull()

internal data class WindowEvent(val at: Long, val rising: Boolean, val right: Boolean?)

// Great-circle estimate, sunrise/sunset at the standard horizon, not a position report.
internal fun windowEvent(start: Long, end: Long, lat1: Double, lon1: Double, lat2: Double, lon2: Double): WindowEvent? {
    if (end-start !in 60_000L..86_400_000L || abs(lat1)>90 || abs(lat2)>90) return null
    val r = PI/180
    val a=lat1*r
    val b=lat2*r
    val dl=(lon2-lon1)*r
    val arc=acos((sin(a)*sin(b)+cos(a)*cos(b)*cos(dl)).coerceIn(-1.0,1.0))
    if (!arc.isFinite() || sin(arc)<0.00001) return null
    var previous: Boolean?=null
    for(i in 0..120){
        val f=i/120.0
        val t=start+((end-start)*f).toLong()
        val p=sin((1-f)*arc)/sin(arc)
        val q=sin(f*arc)/sin(arc)
        val lat=asin((p*sin(a)+q*sin(b)).coerceIn(-1.0,1.0))
        val lon=lon1*r+atan2(q*cos(b)*sin(dl),p*cos(a)+q*cos(b)*cos(dl))
        val days=t/86400000.0-10957.5
        val g=(357.529+0.98560028*days)*r
        val mean=(280.459+0.98564736*days)*r
        val ecliptic=mean+r*(1.915*sin(g)+0.020*sin(2*g))
        val tilt=(23.439-0.00000036*days)*r
        val dec=asin(sin(tilt)*sin(ecliptic))
        val hour=(280.46061837+360.98564736629*days)*r+lon-atan2(cos(tilt)*sin(ecliptic),cos(ecliptic))
        val up=sin(lat)*sin(dec)+cos(lat)*cos(dec)*cos(hour)>sin(-0.833*r)
        if(previous!=null && up!=previous){
            val bearing=atan2(sin(lon2*r-lon)*cos(b),cos(lat)*sin(b)-sin(lat)*cos(b)*cos(lon2*r-lon))
            val az=atan2(-sin(hour),tan(dec)*cos(lat)-sin(lat)*cos(hour))
            val side=sin(az-bearing)
            return WindowEvent(t,up,(side>0).takeIf { i<120 && abs(side)>0.2 })
        }
        previous=up
    }
    return null
}

internal fun underYear(raw:String?,today:LocalDate):Boolean = runCatching {
    val date=LocalDate.parse(raw)
    !date.isAfter(today) && today.isBefore(date.plusYears(1))
}.getOrDefault(false)

internal fun northernNight(at:Long,lat:Double,lon:Double):Boolean {
    if(lat !in 55.0..90.0 || lon !in -180.0..180.0)return false
    val r=PI/180
    val day=Instant.ofEpochMilli(at).atZone(ZoneOffset.UTC).dayOfYear
    val declination=23.44*r*sin(2*PI*(day-81)/365.25)
    val angle=2*PI*((at%86400000L)/86400000.0-0.5)+lon*r
    return sin(lat*r)*sin(declination)+cos(lat*r)*cos(declination)*cos(angle)<sin(-12*r)
}
