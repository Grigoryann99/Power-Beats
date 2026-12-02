package com.powerbeats.core.jni

import kotlin.math.*

enum class LayerBlendMode(val label:String) {
    Normal("Normal"),Multiply("Multiply"),Screen("Screen"),Overlay("Overlay"),SoftLight("Soft Light"),HardLight("Hard Light"),
    Darken("Darken"),Lighten("Lighten"),ColorDodge("Color Dodge"),ColorBurn("Color Burn"),LinearBurn("Linear Burn"),
    Add("Add"),Subtract("Subtract"),Divide("Divide"),Difference("Difference"),Exclusion("Exclusion")
}

/** Straight-alpha source-over blending; reference/fallback for every supported Android version. */
fun blendArgb(back:Int,front:Int,mode:LayerBlendMode,opacity:Float=1f):Int {
    val sa=(front ushr 24)/255f*opacity.coerceIn(0f,1f)
    if(sa<=0)return back
    if(mode==LayerBlendMode.Normal&&sa>=1)return front
    val ba=(back ushr 24)/255f;val alpha=sa+ba*(1-sa)
    if(alpha<=0)return 0
    fun channel(shift:Int):Int {
        val b=(back shr shift and 255)/255f;val s=(front shr shift and 255)/255f
        val mixed=when(mode) {
            LayerBlendMode.Normal->s
            LayerBlendMode.Multiply->b*s
            LayerBlendMode.Screen->b+s-b*s
            LayerBlendMode.Overlay->if(b<=.5f)2*b*s else 1-2*(1-b)*(1-s)
            LayerBlendMode.HardLight->if(s<=.5f)2*b*s else 1-2*(1-b)*(1-s)
            LayerBlendMode.SoftLight->if(s<=.5f)b-(1-2*s)*b*(1-b) else b+(2*s-1)*((if(b<=.25f)((16*b-12)*b+4)*b else sqrt(b))-b)
            LayerBlendMode.Darken->min(b,s)
            LayerBlendMode.Lighten->max(b,s)
            LayerBlendMode.ColorDodge->if(b<=0)0f else if(s>=1)1f else min(1f,b/(1-s))
            LayerBlendMode.ColorBurn->if(b>=1)1f else if(s<=0)0f else 1-min(1f,(1-b)/s)
            LayerBlendMode.LinearBurn->max(0f,b+s-1)
            LayerBlendMode.Add->min(1f,b+s)
            LayerBlendMode.Subtract->max(0f,b-s)
            LayerBlendMode.Divide->if(b<=0)0f else if(s<=0)1f else min(1f,b/s)
            LayerBlendMode.Difference->abs(b-s)
            LayerBlendMode.Exclusion->b+s-2*b*s
        }
        return (((ba*(1-sa)*b+sa*(1-ba)*s+sa*ba*mixed)/alpha)*255).roundToInt().coerceIn(0,255)
    }
    return ((alpha*255).roundToInt().coerceIn(0,255) shl 24)or(channel(16) shl 16)or(channel(8) shl 8)or channel(0)
}

data class FrameLayer(val clip:Clip,val type:TrackType)
val Clip.layerOpacity:Float get()=(opacity*settings.blendOpacity).coerceIn(0f,1f)

object TextFonts {
    val futuristic=listOf("Orbitron","Audiowide","Rajdhani","Oxanium","Exo 2","Chakra Petch","Space Grotesk","Space Mono",
        "Quantico","Electrolize","Michroma","Jura","Russo One","Teko","Turret Road","Share Tech Mono","Major Mono Display",
        "Geo","Tomorrow","Saira Stencil One","Bruno Ace","Bruno Ace SC","Black Ops One","Zen Dots")
    val modern=listOf("Inter","Poppins","Montserrat","Space Grotesk")
    val serif=listOf("Cormorant Garamond","Playfair Display","Cinzel")
    val mono=listOf("DM Mono","Space Mono","Share Tech Mono","Major Mono Display")
    val display=listOf("Bebas Neue","Oswald","Russo One","Teko","Black Ops One")
    val handwriting=listOf("Pacifico","Casual","Cursive")
    val armenian=listOf("Noto Sans Armenian","Noto Serif Armenian")
    val popular=listOf("Inter","Cormorant Garamond","Playfair Display","DM Mono","Poppins","Bebas Neue","Cinzel","Pacifico")
    val builtIn=(listOf("Sans","Serif","Mono","Condensed","Light","Black","Cursive","Casual","Noto Sans Armenian","Noto Serif Armenian","Oswald","Montserrat")+popular+futuristic).distinct()
    fun category(id:String)=when {
        id in armenian || (id.startsWith("Noto ")&&id.contains("Armenian")) -> "Հայերեն"
        id in modern || id == "Inter" || id == "Poppins" -> "Modern"
        id in serif || id == "Cormorant Garamond" || id == "Playfair Display" || id == "Cinzel" -> "Serif"
        id in mono || id == "DM Mono" -> "Mono"
        id in display || id == "Bebas Neue" -> "Display"
        id in handwriting || id == "Pacifico" -> "Handwriting"
        id in futuristic -> "Futuristic"
        id.startsWith("custom:") -> "Imported"
        else -> "Classic"
    }
    fun matches(id:String,name:String,filterCategory:String,query:String)= (filterCategory=="All"||category(id)==filterCategory)&&
        (query.isBlank()||name.contains(query.trim(),ignoreCase=true)||(name.contains("Cormorant",ignoreCase=true)&&query.trim().contains("commour",ignoreCase=true)))
    fun isValid(id:String)=id in builtIn||id.matches(Regex("custom:[a-f0-9]{64}"))
}
