package com.powerbeats.feature.editor

import com.powerbeats.core.jni.Clip
import com.powerbeats.core.media.AutoCaptionResult

data class CaptionGeneration(val token:String="",val projectId:String="",val source:Clip?=null,
    val running:Boolean=false,val fraction:Float=0f,val status:String="",val result:AutoCaptionResult?=null,val error:String?=null)
