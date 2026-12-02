package com.powerbeats.core.jni

import com.google.gson.Gson
import java.security.MessageDigest
import java.util.UUID

/** Media references remain shared and read-only; all timeline identities are independent. */
fun Project.duplicate(newName: String = "$name copy"): Project {
    require(newName.isNotBlank() && newName.trim().length <= 100) { "Enter a project name (1–100 characters)" }
    val ids = tracks.flatMap { it.clips }.associate { it.id to UUID.randomUUID().toString() }
    val now = System.currentTimeMillis()
    return copy(id = UUID.randomUUID().toString(), name = newName.trim(), createdAt = now, modifiedAt = now,
        tracks = tracks.map { track -> track.copy(clips = track.clips.map { clip -> clip.copy(id = ids.getValue(clip.id),
            linkedClipIds = clip.linkedClipIds.mapNotNull { ids[it] }, extractedFromClipId = clip.extractedFromClipId?.let { ids[it] }) }) })
}

/** Playback position, names, storage metadata and proxy availability cannot invalidate picture/sound. */
fun Project.renderFingerprint(): String {
    val normalized = copy(id = "", name = "", createdAt = 0, modifiedAt = 0, playheadPosition = TimeRational.ZERO,
        zoomLevel = 1f, useProxies = false, smartRenderCache = false,
        assets = assets.map { it.copy(proxyUri = null, proxyStatus = ProxyStatus.None, displayName = "") },
        tracks = tracks.map { it.copy(name = "", isLocked = false, clips = it.clips.map { c -> c.copy(name = "",beatAnalysis=null) }) })
    return MessageDigest.getInstance("SHA-256").digest(Gson().toJson(normalized).toByteArray()).joinToString("") { "%02x".format(it) }
}
