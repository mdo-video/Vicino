package com.mdovideo.fluid

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.widget.Button

/** Native Views adapter for Fluid geometry and surfaces. No app logic. */
object FluidViews {
    fun dp(c:Context, n:Int):Int = (n*c.resources.displayMetrics.density+.5f).toInt()
    fun mix(a:Int,b:Int,f:Float):Int = Color.rgb(
        (Color.red(a)*(1-f)+Color.red(b)*f).toInt().coerceIn(0,255),
        (Color.green(a)*(1-f)+Color.green(b)*f).toInt().coerceIn(0,255),
        (Color.blue(a)*(1-f)+Color.blue(b)*f).toInt().coerceIn(0,255))
    fun panel(c:Context,surface:Int,background:Int,accent:Int,foreground:Int,radius:Int=22,hero:Boolean=false):GradientDrawable {
        val dark=Color.luminance(background)<.4f
        val upper=mix(surface,accent,if(dark) { if(hero) .095f else .065f } else { if(hero) .045f else .025f })
        val lower=mix(surface,background,if(dark) .26f else .13f)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(upper,lower)).apply {
            cornerRadius=dp(c,radius).toFloat()
            setStroke(dp(c,1),mix(surface,foreground,if(dark) .18f else .12f))
        }
    }
    fun button(b:Button,surface:Int,background:Int,accent:Int,foreground:Int,filled:Boolean=false) {
        val c=b.context
        val d=if(filled) GradientDrawable().apply { setColor(accent);cornerRadius=dp(c,22).toFloat() }
            else panel(c,surface,background,accent,foreground,20)
        val ink=if(filled) { if(Color.luminance(accent)>.4f) Color.BLACK else Color.WHITE } else foreground
        b.backgroundTintList=null
        b.background=RippleDrawable(ColorStateList.valueOf(if(Color.luminance(ink)>.4f) 0x26FFFFFF else 0x26000000),d,null)
        b.setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(mix(ink,background,.5f),ink)))
        b.isAllCaps=false
        b.textSize=15f
        b.minHeight=dp(c,52)
        b.minimumHeight=dp(c,52)
        b.setPadding(dp(c,12),dp(c,8),dp(c,12),dp(c,8))
    }
}
