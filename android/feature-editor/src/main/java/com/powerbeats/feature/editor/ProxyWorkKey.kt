package com.powerbeats.feature.editor

import com.powerbeats.core.jni.MediaAsset
import com.powerbeats.core.jni.Project
import com.powerbeats.core.jni.ProxyStatus
import com.powerbeats.core.jni.ProxySourceRange
import com.powerbeats.core.jni.proxySourceRanges

/** Cache availability, timeline changes and labels do not change the source video. */
internal data class ProxyWorkKey(val projectId:String,val enabled:Boolean,val sources:List<MediaAsset>,val ranges:List<ProxySourceRange>) {
    companion object {
        fun from(project:Project)=ProxyWorkKey(project.id,project.useProxies,project.assets.map {
            it.copy(displayName="",proxyUri=null,proxyStatus=ProxyStatus.None)
        },project.proxySourceRanges())
    }
}
