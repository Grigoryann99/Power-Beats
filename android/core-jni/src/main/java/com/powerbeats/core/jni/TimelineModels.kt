package com.powerbeats.core.jni

import com.google.gson.annotations.SerializedName

/**
 * Rational time representation preventing accumulated floating point drift.
 */
data class TimeRational(
    val num: Long = 0L,
    val den: Long = 1_000_000L
) : Comparable<TimeRational> {

    fun toSeconds(): Double = if (den == 0L) 0.0 else num.toDouble() / den.toDouble()
    fun toMicros(): Long = scaled(1_000_000L)
    fun toMillis(): Long = scaled(1_000L)

    private fun scaled(scale: Long): Long {
        if(den==0L)return 0L
        if(den==scale)return num
        if(den>0 && den%scale==0L)return num/(den/scale)
        try {
            val product=Math.multiplyExact(num,scale)
            if(product==Long.MIN_VALUE&&den == -1L)throw ArithmeticException("Time overflow")
            return product/den
        } catch(_:ArithmeticException) {
            return (num.toBigInteger()*scale.toBigInteger()/den.toBigInteger()).longValueExact()
        }
    }

    override fun compareTo(other: TimeRational): Int {
        if(den>0&&den==other.den)return num.compareTo(other.num)
        try {return Math.multiplyExact(num,other.den).compareTo(Math.multiplyExact(other.num,den))}catch(_:ArithmeticException) { /* Unusual rational rates retain exact overflow handling. */ }
        val left = this.num.toBigInteger() * other.den.toBigInteger()
        val right = other.num.toBigInteger() * this.den.toBigInteger()
        return left.compareTo(right)
    }

    operator fun plus(other: TimeRational): TimeRational {
        return combine(other, subtract = false)
    }

    operator fun minus(other: TimeRational): TimeRational {
        return combine(other, subtract = true)
    }

    private fun combine(other: TimeRational, subtract: Boolean): TimeRational {
        require(den > 0 && other.den > 0) { "Time denominator must be positive" }
        if(den==1_000_000L&&other.den==den) {
            return fromMicros(if(subtract)Math.subtractExact(num,other.num)else Math.addExact(num,other.num))
        }
        val left = num.toBigInteger() * other.den.toBigInteger()
        val right = other.num.toBigInteger() * den.toBigInteger()
        val numerator = if (subtract) left - right else left + right
        val denominator = den.toBigInteger() * other.den.toBigInteger()
        return fromMicros((numerator * 1_000_000L.toBigInteger() / denominator).longValueExact())
    }

    companion object {
        val ZERO = TimeRational(0L, 1_000_000L)

        fun fromSeconds(secs: Double): TimeRational {
            val micros = (secs * 1_000_000.0).toLong()
            return TimeRational(micros, 1_000_000L)
        }

        fun fromMicros(micros: Long): TimeRational {
            return TimeRational(micros, 1_000_000L)
        }

        fun fromMillis(millis: Long): TimeRational {
            return TimeRational(millis * 1000L, 1_000_000L)
        }
    }
}

enum class TrackType {
    @SerializedName("Video") Video,
    @SerializedName("Audio") Audio,
    @SerializedName("Adjustment") Adjustment,
    @SerializedName("Text") Text
}

enum class RippleMode {
    @SerializedName("Independent") Independent,
    @SerializedName("RippleTrack") RippleTrack,
    @SerializedName("RippleAll") RippleAll
}

enum class ProxyStatus {
    @SerializedName("None") None,
    @SerializedName("Queued") Queued,
    @SerializedName("Generating") Generating,
    @SerializedName("Ready") Ready,
    @SerializedName("Failed") Failed
}

data class TrimRange(
    @SerializedName("source_in") val sourceIn: TimeRational,
    @SerializedName("source_out") val sourceOut: TimeRational
) {
    fun duration(): TimeRational = sourceOut - sourceIn
}

data class ClipPlacement(
    @SerializedName("track_id") val trackId: String,
    @SerializedName("timeline_in") val timelineIn: TimeRational,
    @SerializedName("timeline_out") val timelineOut: TimeRational
) {
    fun duration(): TimeRational = timelineOut - timelineIn
}

data class EffectInstance(
    val id: String,
    @SerializedName("effect_type") val effectType: String,
    @SerializedName("is_enabled") val isEnabled: Boolean = true,
    @SerializedName("params_json") val paramsJson: String = "{}"
)

data class Clip(
    val id: String,
    val name: String,
    @SerializedName("asset_id") val assetId: String,
    val placement: ClipPlacement,
    @SerializedName("trim_range") val trimRange: TrimRange,
    @SerializedName("speed_multiplier") val speedMultiplier: Double = 1.0,
    val volume: Float = 1.0f,
    val opacity: Float = 1.0f,
    @SerializedName("is_muted") val isMuted: Boolean = false,
    @SerializedName("is_disabled") val isDisabled: Boolean = false,
    @SerializedName("linked_clip_ids") val linkedClipIds: List<String> = emptyList(),
    val effects: List<EffectInstance> = emptyList(),
    val color: ColorGrade = ColorGrade(),
    val extractedFromClipId: String? = null,
    val settings: ClipSettings = ClipSettings(),
    val parentClipId:String?=null,
    val beatAnalysis:BeatAnalysis?=null,
    val captionBatchId:String?=null
) {
    fun duration(): TimeRational = placement.duration()
}

data class ColorGrade(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f
)

data class Track(
    val id: String,
    val name: String,
    @SerializedName("track_type") val trackType: TrackType,
    @SerializedName("is_locked") val isLocked: Boolean = false,
    @SerializedName("is_muted") val isMuted: Boolean = false,
    @SerializedName("is_solo") val isSolo: Boolean = false,
    @SerializedName("sync_locked") val syncLocked: Boolean = true,
    val clips: List<Clip> = emptyList()
) {
    fun duration(): TimeRational =
        clips.maxOfOrNull { it.placement.timelineOut } ?: TimeRational.ZERO
}

data class MediaAsset(
    val id: String,
    val uri: String,
    @SerializedName("display_name") val displayName: String,
    val duration: TimeRational,
    val width: Int,
    val height: Int,
    @SerializedName("frame_rate") val frameRate: Double,
    @SerializedName("has_audio") val hasAudio: Boolean,
    @SerializedName("audio_channels") val audioChannels: Int,
    @SerializedName("audio_sample_rate") val audioSampleRate: Int,
    @SerializedName("proxy_uri") val proxyUri: String? = null,
    @SerializedName("proxy_status") val proxyStatus: ProxyStatus = ProxyStatus.None
)

data class Project(
    val id: String,
    val name: String,
    val width: Int = 1920,
    val height: Int = 1080,
    @SerializedName("frame_rate") val frameRate: Double = 30.0,
    @SerializedName("created_at") val createdAt: Long = System.currentTimeMillis(),
    @SerializedName("modified_at") val modifiedAt: Long = System.currentTimeMillis(),
    @SerializedName("playhead_position") val playheadPosition: TimeRational = TimeRational.ZERO,
    @SerializedName("zoom_level") val zoomLevel: Float = 1.0f,
    val assets: List<MediaAsset> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val useProxies: Boolean = false,
    val smartRenderCache: Boolean = false,
    val canvasAspect:String?=null
) {
    fun duration(): TimeRational =
        tracks.flatMap {it.clips}.filter {it.parentClipId==null}.maxOfOrNull {it.placement.timelineOut} ?: TimeRational.ZERO
}

data class CommandResponse(
    val success: Boolean,
    val error: String?,
    @SerializedName("can_undo") val canUndo: Boolean,
    @SerializedName("can_redo") val canRedo: Boolean
)

data class WaveformPeak(
    val min: Float,
    val max: Float
)
