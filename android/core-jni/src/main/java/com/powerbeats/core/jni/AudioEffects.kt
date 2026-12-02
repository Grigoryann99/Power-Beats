package com.powerbeats.core.jni

/** Saved per clip. These settings never request video frame rendering or a PCM cache rebuild. */
data class AudioEffectsSettings(
    val bypass:Boolean=false,
    val highPassEnabled:Boolean=false,val highPassHz:Float=80f,val highPassQ:Float=.7071f,
    val lowPassEnabled:Boolean=false,val lowPassHz:Float=12000f,val lowPassQ:Float=.7071f,
    val filterSlopeDb:Int=12,
    val echoEnabled:Boolean=false,val echoDelayMs:Float=250f,val echoFeedback:Float=.35f,val echoMix:Float=.25f,
    val reverbEnabled:Boolean=false,val reverbRoomSize:Float=.5f,val reverbDamping:Float=.45f,
    val reverbDecaySeconds:Float=1.8f,val reverbPreDelayMs:Float=20f,val reverbMix:Float=.2f
) {
    fun active()=!bypass&&(highPassEnabled||lowPassEnabled||echoEnabled||reverbEnabled)
    fun validate() {
        require(highPassHz.isFinite()&&highPassHz in 20f..20000f&&lowPassHz.isFinite()&&lowPassHz in 20f..20000f&&
            highPassQ.isFinite()&&highPassQ in .3f..2f&&lowPassQ.isFinite()&&lowPassQ in .3f..2f&&filterSlopeDb in listOf(12,24)&&
            echoDelayMs.isFinite()&&echoDelayMs in 20f..1500f&&echoFeedback.isFinite()&&echoFeedback in 0f.. .9f&&
            echoMix.isFinite()&&echoMix in 0f..1f&&reverbRoomSize.isFinite()&&reverbRoomSize in 0f..1f&&
            reverbDamping.isFinite()&&reverbDamping in 0f.. .95f&&reverbDecaySeconds.isFinite()&&reverbDecaySeconds in .2f..6f&&
            reverbPreDelayMs.isFinite()&&reverbPreDelayMs in 0f..150f&&reverbMix.isFinite()&&reverbMix in 0f..1f) {"Invalid audio effect settings"}
        require(!highPassEnabled||!lowPassEnabled||highPassHz<lowPassHz){"High-pass frequency must be below low-pass frequency"}
    }
}

/** Source timestamps survive moving, trimming, splitting, speed changes and reversing a clip. */
data class BeatAnalysis(val sourceSeconds:List<Double> = emptyList(),val bpm:Float?=null)
fun Clip.beatTimelineSeconds():List<Double> = beatAnalysis?.sourceSeconds.orEmpty().asSequence()
    .filter {it>=trimRange.sourceIn.toSeconds()&&it<trimRange.sourceOut.toSeconds()}
    .map {placement.timelineIn.toSeconds()+(if(settings.reverse)trimRange.sourceOut.toSeconds()-it else it-trimRange.sourceIn.toSeconds())/speedMultiplier}
    .filter {it>=placement.timelineIn.toSeconds()&&it<placement.timelineOut.toSeconds()}.sorted().toList()
