package com.powerbeats.core.jni

import kotlin.math.abs

enum class CurveInterpolation { Linear, Hold, Bezier }
enum class AnimatedProperty { PositionX, PositionY, Zoom, Rotation, Volume, TextOpacity }
enum class FrameInterpolation { Nearest, OpticalFlow }
enum class VideoFilter { None, Monochrome, Sepia, Invert, Warm, Cool }

enum class VisualEffectType {
    None,
    // Blurs
    MotionBlur,
    ZoomBlur,
    DirectionalBlur,
    TiltShift,
    Mosaic,
    BokehLens,
    // Cinematic & Light
    FilmGrain,
    RgbSplit,
    GlowBloom,
    LightLeaks,
    Halation,
    // Motion & Glitch
    CameraShake,
    StrobeFlash,
    GlitchVhs,
    NeonOutline,
    RadialBlur,
    Sharpen,
    ChromaKey
}

data class VisualEffectSettings(
    val type: VisualEffectType = VisualEffectType.None,
    val intensity: Float = 0.5f,
    val parameter1: Float = 0.5f,
    val parameter2: Float = 0.5f
)

enum class AiSubjectMaskMode { Cutout, BackgroundBlur, TextBehindSubject, BackgroundDesaturate }
enum class AiMaskTarget { Person, Subject, Sky }

data class AiSubjectMaskSettings(
    val enabled: Boolean = false,
    val mode: AiSubjectMaskMode = AiSubjectMaskMode.Cutout,
    val feather: Float = 0.15f,
    val invert: Boolean = false,
    val backgroundBlurRadius: Float = 12f,
    val backgroundColor: Int = 0,
    val target: AiMaskTarget = AiMaskTarget.Person,
    val skyHorizonOffset: Float = 0f,
    val skyThreshold: Float = 0.5f
)

enum class AiMaskShape { Ellipse, Rectangle, SubjectMatte, Sky }

data class AiSmartMaskSettings(
    val enabled: Boolean = false,
    val shape: AiMaskShape = AiMaskShape.Ellipse,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val radiusX: Float = 0.25f,
    val radiusY: Float = 0.25f,
    val feather: Float = 0.25f,
    val invert: Boolean = false,
    val trackingEnabled: Boolean = false,
    val grade: ColorGrade = ColorGrade()
)

/** Clip-local key times; handle times and legacy handle values are normalized to the following segment. */
data class CurveKey(val seconds: Double = 0.0, val value: Float = 0f,
    val interpolation: CurveInterpolation = CurveInterpolation.Bezier,
    val outX: Float = 0.33f, val outY: Float = 0.33f,
    val inX: Float = 0.67f, val inY: Float = 0.67f,
    // Optional absolute control values allow arches even when endpoint values are equal.
    // Null preserves normalized handles in all existing projects.
    val outValue: Float? = null, val inValue: Float? = null)
fun CurveKey.outgoingValue(next:CurveKey):Float = outValue ?: (value+(next.value-value)*outY)
fun CurveKey.incomingValue(next:CurveKey):Float = inValue ?: (value+(next.value-value)*inY)

data class AnimationCurve(val property: AnimatedProperty = AnimatedProperty.Zoom, val keys: List<CurveKey> = emptyList())
data class CurvePoint(val x: Float = 0f, val y: Float = 0f)
data class ColorCurves(val master: List<CurvePoint> = identity(), val red: List<CurvePoint> = identity(),
    val green: List<CurvePoint> = identity(), val blue: List<CurvePoint> = identity()) {
    companion object { fun identity() = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f)) }
}
data class ColorAdjustments(val temperature:Float=0f,val tint:Float=0f,val vibrance:Float=0f,
    val shadows:Float=0f,val highlights:Float=0f)

data class TextAppearance(val font:String="Sans",val bold:Boolean=true,val italic:Boolean=false,
    val alignment:String="Center",val opacity:Float=1f,val letterSpacing:Float=0f,val lineSpacing:Float=0f,
    val strokeWidth:Float=0f,val strokeColor:Int=-16777216,val shadow:Boolean=false,
    val backgroundColor:Int=0xA0000000.toInt(),val shadowSettings:TextShadowSettings=TextShadowSettings())

data class ClipSettings(
    val positionX: Float = 0f, val positionY: Float = 0f, val zoom: Float = 1f, val rotation: Float = 0f,
    val cropLeft: Float = 0f, val cropRight: Float = 0f, val cropTop: Float = 0f, val cropBottom: Float = 0f,
    val text: String = "", val textSize: Float = 0.07f, val textX: Float = 0.5f, val textY: Float = 0.8f,
    val textColor: Int = -1, val textBackground: Boolean = true,
    val textAppearance:TextAppearance=TextAppearance(),
    val reverse: Boolean = false, val preservePitch: Boolean = true,
    val fadeInSeconds: Float = 0f, val fadeOutSeconds: Float = 0f,
    val interpolation: FrameInterpolation = FrameInterpolation.Nearest,
    val filter: VideoFilter = VideoFilter.None, val blur: Float = 0f, val vignette: Float = 0f,
    val curves: ColorCurves = ColorCurves(), val animation: List<AnimationCurve> = emptyList(),
    // Allows split/export slices to retain animation's original local time.
    val animationOffsetSeconds: Double = 0.0,
    val aiSubjectMask: AiSubjectMaskSettings = AiSubjectMaskSettings(),
    val aiSmartMask: AiSmartMaskSettings = AiSmartMaskSettings(),
    val colorAdjustments: ColorAdjustments = ColorAdjustments(),
    val activeEffect: VisualEffectSettings = VisualEffectSettings(),
    val effects: List<VisualEffectSettings> = emptyList(),
    val audioEffects:AudioEffectsSettings=AudioEffectsSettings(),
    val blendMode:LayerBlendMode=LayerBlendMode.Normal,val blendOpacity:Float=1f
) {
    fun animated(property: AnimatedProperty, localSeconds: Double, fallback: Float): Float =
        animation.firstOrNull { it.property == property }?.keys?.evaluate(localSeconds + animationOffsetSeconds, fallback) ?: fallback
    fun requiresFrameRendering() = copy(preservePitch=true,fadeInSeconds=0f,fadeOutSeconds=0f,audioEffects=AudioEffectsSettings(),
        animation=animation.filterNot { it.property == AnimatedProperty.Volume },animationOffsetSeconds=0.0) != ClipSettings()
}

fun List<CurveKey>.evaluate(seconds: Double, fallback: Float): Float {
    if (isEmpty()) return fallback
    var ordered = true
    for(i in 1 until size) if(this[i].seconds < this[i-1].seconds) { ordered = false; break }
    val keys = if(ordered) this else sortedBy { it.seconds }
    if (seconds <= keys.first().seconds) return keys.first().value
    if (seconds >= keys.last().seconds) return keys.last().value
    val index = keys.indexOfLast { it.seconds <= seconds }
    val a = keys[index]; val b = keys[index + 1]
    val fraction = ((seconds - a.seconds) / (b.seconds - a.seconds)).toFloat()
    val amount = when (a.interpolation) {
        CurveInterpolation.Hold -> 0f
        CurveInterpolation.Linear -> fraction
        CurveInterpolation.Bezier -> {
            var lo = 0f; var hi = 1f
            repeat(24) {
                val mid = (lo + hi) / 2
                if (cubic(mid, a.outX, a.inX) < fraction) lo = mid else hi = mid
            }
            val t=(lo+hi)/2
            if(a.outValue!=null||a.inValue!=null){val u=1-t
                return u*u*u*a.value+3*u*u*t*a.outgoingValue(b)+3*u*t*t*a.incomingValue(b)+t*t*t*b.value}
            cubic(t,a.outY,a.inY)
        }
    }
    return a.value + (b.value - a.value) * amount
}
private fun cubic(t: Float, a: Float, b: Float): Float = 3 * (1-t)*(1-t)*t*a + 3*(1-t)*t*t*b + t*t*t

/** Shape-preserving cubic Hermite interpolation avoids RGB curve overshoot between control points. */
fun List<CurvePoint>.mapColor(input: Float): Float {
    val p = sortedBy { it.x }
    if (p.size < 2) return input
    val x = input.coerceIn(0f, 1f)
    if (x <= p.first().x) return p.first().y
    if (x >= p.last().x) return p.last().y
    val i = p.indexOfLast { it.x <= x }.coerceAtMost(p.lastIndex - 1)
    fun slope(k: Int) = (p[k+1].y - p[k].y) / (p[k+1].x - p[k].x)
    fun tangent(k: Int): Float {
        if (k == 0) return slope(0)
        if (k == p.lastIndex) return slope(k-1)
        val a = slope(k-1); val b = slope(k)
        if (a*b <= 0) return 0f
        val h0 = p[k].x-p[k-1].x; val h1 = p[k+1].x-p[k].x
        return 3*(h0+h1)/((2*h1+h0)/a+(h1+2*h0)/b)
    }
    val h = p[i+1].x-p[i].x; val t = (x-p[i].x)/h
    return ((2*t*t*t-3*t*t+1)*p[i].y+(t*t*t-2*t*t+t)*h*tangent(i)+
        (-2*t*t*t+3*t*t)*p[i+1].y+(t*t*t-t*t)*h*tangent(i+1)).coerceIn(0f, 1f)
}

fun Clip.sourceTimeAt(localSeconds: Double, frameDuration: Double = 0.0): TimeRational {
    val offset = (localSeconds.coerceIn(0.0, duration().toSeconds()) * speedMultiplier)
    val source = if (settings.reverse) trimRange.sourceOut.toSeconds() - frameDuration - offset
        else trimRange.sourceIn.toSeconds() + offset
    return TimeRational.fromSeconds(source.coerceIn(trimRange.sourceIn.toSeconds(), trimRange.sourceOut.toSeconds()))
}

fun Clip.slice(start: TimeRational, end: TimeRational): Clip {
    val a = (start - placement.timelineIn).toSeconds() * speedMultiplier
    val b = (end - placement.timelineIn).toSeconds() * speedMultiplier
    val trim = if (settings.reverse) TrimRange(trimRange.sourceOut - TimeRational.fromSeconds(b),
        trimRange.sourceOut - TimeRational.fromSeconds(a)) else TrimRange(trimRange.sourceIn + TimeRational.fromSeconds(a),
        trimRange.sourceIn + TimeRational.fromSeconds(b))
    return copy(placement = placement.copy(timelineIn = start, timelineOut = end), trimRange = trim,
        settings = settings.copy(animationOffsetSeconds = settings.animationOffsetSeconds + (start-placement.timelineIn).toSeconds()))
}
