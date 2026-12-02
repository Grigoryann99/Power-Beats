package com.powerbeats.core.jni

data class EffectCard(val id:String,val title:String,val category:String,
    val type:VisualEffectType=VisualEffectType.None,val blur:Float=0f,val vignette:Float=0f,val filter:VideoFilter=VideoFilter.None) {
    fun applyTo(settings:ClipSettings):ClipSettings=settings.copy(activeEffect=VisualEffectSettings(type),blur=blur,vignette=vignette,filter=filter)
    fun matches(s:ClipSettings)=s.activeEffect.type==type&&s.filter==filter&&
        (if(blur>0)s.blur>0 else s.blur==0f)&&(if(vignette>0)s.vignette>0 else s.vignette==0f)
}

val effectCards=listOf(
    EffectCard("none","None","All"),
    EffectCard("soft","Soft blur","Blurs",blur=8f),
    EffectCard("radial","Radial blur","Blurs",VisualEffectType.RadialBlur),
    EffectCard("sharpen","Sharpen","Style",VisualEffectType.Sharpen),
    EffectCard("chroma","Green screen","Style",VisualEffectType.ChromaKey),
    EffectCard("motion","Motion blur","Blurs",VisualEffectType.MotionBlur),
    EffectCard("zoom","Zoom blur","Blurs",VisualEffectType.ZoomBlur),
    EffectCard("direction","Directional","Blurs",VisualEffectType.DirectionalBlur),
    EffectCard("tilt","Tilt-shift","Blurs",VisualEffectType.TiltShift),
    EffectCard("bokeh","Bokeh lens","Blurs",VisualEffectType.BokehLens),
    EffectCard("mosaic","Mosaic","Blurs",VisualEffectType.Mosaic),
    EffectCard("shake","Camera shake","Motion",VisualEffectType.CameraShake),
    EffectCard("split","RGB split","Motion",VisualEffectType.RgbSplit),
    EffectCard("vhs","VHS glitch","Motion",VisualEffectType.GlitchVhs),
    EffectCard("flash","Strobe flash","Motion",VisualEffectType.StrobeFlash),
    EffectCard("glow","Glow","Light",VisualEffectType.GlowBloom),
    EffectCard("leaks","Light leaks","Light",VisualEffectType.LightLeaks),
    EffectCard("halation","Halation","Light",VisualEffectType.Halation),
    EffectCard("outline","Neon outline","Style",VisualEffectType.NeonOutline),
    EffectCard("grain","Film grain","Style",VisualEffectType.FilmGrain),
    EffectCard("vignette","Vignette","Style",vignette=.6f)
)+VideoFilter.entries.filter {it!=VideoFilter.None}.map {EffectCard("filter-${it.name}",it.name,"Color",filter=it)}
