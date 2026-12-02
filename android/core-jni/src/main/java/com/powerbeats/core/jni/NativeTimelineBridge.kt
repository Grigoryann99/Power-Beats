package com.powerbeats.core.jni

/**
 * JNI boundary bridge to the native Rust PowerBeats editing engine.
 * Communicates via structured JSON payloads and batched state snapshots.
 */
object NativeTimelineBridge {

    private var isLibraryLoaded = false

    init {
        try {
            System.loadLibrary("powerbeats_ffi")
            isLibraryLoaded = true
        } catch (e: UnsatisfiedLinkError) {
            System.err.println("Native library powerbeats_ffi not found in runtime classpath: ${e.message}")
            isLibraryLoaded = false
        }
    }

    fun isNativeLoaded(): Boolean = isLibraryLoaded

    @JvmStatic
    external fun nativePlanRenderSegments(requestsJson: String): String

    @JvmStatic
    external fun nativeYuv420ToRgba(y:java.nio.ByteBuffer,u:java.nio.ByteBuffer,v:java.nio.ByteBuffer,output:java.nio.ByteBuffer,
        width:Int,height:Int,left:Int,top:Int,yRow:Int,uRow:Int,vRow:Int,uPixel:Int,vPixel:Int,standard:Int,range:Int):Boolean

    @JvmStatic
    external fun nativeInit(projectJson: String): Boolean

    @JvmStatic
    external fun nativeExecuteCommand(commandJson: String): String

    @JvmStatic
    external fun nativeGetProjectJson(): String

    @JvmStatic
    external fun nativeUndo(): Boolean

    @JvmStatic
    external fun nativeRedo(): Boolean

    @JvmStatic
    external fun nativeGetActiveClipsAt(timeMicros: Long): String

    @JvmStatic
    external fun nativeCalculateSnapping(timeMicros: Long, toleranceMicros: Long): Long

    @JvmStatic
    external fun nativeGenerateWaveformPeaks(samples: FloatArray, targetCount: Int): String

    @JvmStatic
    external fun nativeEvaluateCurve(curveJson: String, timeMicros: Long): Float

    @JvmStatic
    external fun nativeComputeCacheKey(clipJson: String, assetUri: String, width: Int, height: Int): String

    @JvmStatic
    external fun nativeInsertCacheSegment(key: String, clipId: String, inMicros: Long, outMicros: Long, filePath: String, sizeBytes: Long, nowMs: Long)

    @JvmStatic
    external fun nativeInvalidateClip(clipId: String): String

    @JvmStatic
    external fun nativeIsSegmentValid(key: String, nowMs: Long): Boolean
}
