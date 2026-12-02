package com.powerbeats.core.jni

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** Android editing state. Basic commands do not depend on a packaged JNI library. */
class TimelineEngine(initialProject: Project? = null) {
    private val _projectFlow = MutableStateFlow((initialProject ?: newProject()).attachLegacyText())
    val projectFlow: StateFlow<Project> = _projectFlow.asStateFlow()
    private val _canUndoFlow = MutableStateFlow(false)
    val canUndoFlow: StateFlow<Boolean> = _canUndoFlow.asStateFlow()
    private val _canRedoFlow = MutableStateFlow(false)
    val canRedoFlow: StateFlow<Boolean> = _canRedoFlow.asStateFlow()
    private val undoStack = mutableListOf<Project>()
    private val redoStack = mutableListOf<Project>()

    fun initEngine(project: Project) {
        _projectFlow.value = project.attachLegacyText()
        undoStack.clear()
        redoStack.clear()
        updateHistory()
    }

    fun addClip(
        trackId: String, asset: MediaAsset, timelineIn: TimeRational,
        sourceIn: TimeRational = TimeRational.ZERO, sourceOut: TimeRational = asset.duration,
        rippleMode: RippleMode = RippleMode.Independent
    ): Result<Unit> = edit { project ->
        val track = project.tracks.firstOrNull { it.id == trackId } ?: error("Track not found")
        require(!track.isLocked) { "Unlock the track before editing" }
        require(timelineIn >= TimeRational.ZERO && sourceIn >= TimeRational.ZERO &&
            sourceOut > sourceIn && sourceOut <= asset.duration) { "Invalid clip range" }
        val clip = Clip(UUID.randomUUID().toString(), asset.displayName, asset.id,
            ClipPlacement(trackId, timelineIn, timelineIn + (sourceOut - sourceIn)),
            TrimRange(sourceIn, sourceOut))
        val shifted = ripple(project, trackId, timelineIn, clip.duration(), rippleMode)
        shifted.copy(
            width = if ((project.canvasAspect==null||project.canvasAspect=="Original")&&asset.width > 0 && project.assets.none { it.width > 0 }) asset.width else project.width,
            height = if ((project.canvasAspect==null||project.canvasAspect=="Original")&&asset.height > 0 && project.assets.none { it.width > 0 }) asset.height else project.height,
            frameRate = if (asset.width > 0 && project.assets.none { it.width > 0 }) asset.frameRate else project.frameRate,
            assets = shifted.assets.filterNot { it.id == asset.id } + asset,
            tracks = shifted.tracks.map {
                if (it.id == trackId) it.copy(clips = (it.clips + clip).sortedBy { c -> c.placement.timelineIn }) else it
            })
    }

    fun trimClipOut(clipId: String, newSourceOut: TimeRational,
                    rippleMode: RippleMode = RippleMode.Independent): Result<Unit> = edit { project ->
        val (track, clip) = editableClip(project, clipId)
        val sourceDuration = if (track.trackType.isGenerated) TimeRational.fromSeconds(86400.0)
            else project.assets.first { it.id == clip.assetId }.duration
        if (clip.settings.reverse) {
            val inside = newSourceOut.coerceIn(TimeRational.ZERO,clip.trimRange.sourceOut-TimeRational.fromSeconds(clip.speedMultiplier/project.frameRate))
            val delta = TimeRational.fromSeconds((clip.trimRange.sourceIn-inside).toSeconds()/clip.speedMultiplier)
            val updated = clip.copy(trimRange=clip.trimRange.copy(sourceIn=inside),
                placement=clip.placement.copy(timelineOut=clip.placement.timelineOut+delta))
            return@edit ripple(replaceClip(project,updated),track.id,clip.placement.timelineOut,delta,rippleMode,clipId)
        }
        val minOut = minOf(sourceDuration, clip.trimRange.sourceIn +
            TimeRational.fromSeconds(clip.speedMultiplier / project.frameRate))
        val out = newSourceOut.coerceIn(minOut, sourceDuration)
        val delta = TimeRational.fromSeconds((out - clip.trimRange.sourceOut).toSeconds() / clip.speedMultiplier)
        val updated = clip.copy(trimRange = clip.trimRange.copy(sourceOut = out),
            placement = clip.placement.copy(timelineOut = clip.placement.timelineOut + delta))
        ripple(replaceClip(project, updated), track.id, clip.placement.timelineOut, delta, rippleMode, clipId)
    }

    fun trimClipIn(clipId: String, newSourceIn: TimeRational,
                   rippleMode: RippleMode = RippleMode.Independent): Result<Unit> = edit { project ->
        val (track, clip) = editableClip(project, clipId)
        if (clip.settings.reverse) {
            val sourceDuration = if(track.trackType.isGenerated)TimeRational.fromSeconds(86400.0)else project.assets.first { it.id == clip.assetId }.duration
            val latest = minOf(sourceDuration,clip.trimRange.sourceOut+TimeRational.fromSeconds(clip.placement.timelineIn.toSeconds()*clip.speedMultiplier))
            val earliest = clip.trimRange.sourceIn+TimeRational.fromSeconds(clip.speedMultiplier/project.frameRate)
            val outside = newSourceIn.coerceIn(earliest,latest)
            val removed = TimeRational.fromSeconds((clip.trimRange.sourceOut-outside).toSeconds()/clip.speedMultiplier)
            val updated = clip.copy(trimRange=clip.trimRange.copy(sourceOut=outside),
                settings=clip.settings.copy(animationOffsetSeconds=clip.settings.animationOffsetSeconds+removed.toSeconds()),
                placement=if(rippleMode==RippleMode.Independent) clip.placement.copy(timelineIn=clip.placement.timelineIn+removed)
                    else clip.placement.copy(timelineOut=clip.placement.timelineOut-removed))
            return@edit ripple(replaceClip(project,updated),track.id,clip.placement.timelineOut,TimeRational.ZERO-removed,rippleMode,clipId)
        }
        val earliest = maxOf(TimeRational.ZERO, clip.trimRange.sourceIn -
            TimeRational.fromSeconds(clip.placement.timelineIn.toSeconds() * clip.speedMultiplier))
        val latest = maxOf(earliest, clip.trimRange.sourceOut -
            TimeRational.fromSeconds(clip.speedMultiplier / project.frameRate))
        val inside = newSourceIn.coerceIn(earliest, latest)
        val removed = TimeRational.fromSeconds((inside - clip.trimRange.sourceIn).toSeconds() / clip.speedMultiplier)
        val updated = clip.copy(trimRange = clip.trimRange.copy(sourceIn = inside),
            settings = clip.settings.copy(animationOffsetSeconds = clip.settings.animationOffsetSeconds + removed.toSeconds()),
            placement = if (rippleMode == RippleMode.Independent)
                clip.placement.copy(timelineIn = clip.placement.timelineIn + removed)
            else clip.placement.copy(timelineOut = clip.placement.timelineOut - removed))
        ripple(replaceClip(project, updated), track.id, clip.placement.timelineOut,
            TimeRational.ZERO - removed, rippleMode, clipId)
    }

    fun splitClip(clipId: String, splitTime: TimeRational): Result<Unit> = edit { project ->
        val (_, clip) = editableClip(project, clipId)
        require(splitTime > clip.placement.timelineIn && splitTime < clip.placement.timelineOut) {
            "Place the playhead inside the selected clip to split"
        }
        val left = clip.slice(clip.placement.timelineIn, splitTime)
        val right = clip.slice(splitTime, clip.placement.timelineOut).copy(id = UUID.randomUUID().toString())
        project.copy(tracks = project.tracks.map { track ->
            track.copy(clips = track.clips.flatMap { if (it.id == clipId) listOf(left, right) else listOf(it) })
        }).splitAttachedText(clipId,right.id,splitTime)
    }

    fun removeClip(clipId: String, rippleMode: RippleMode = RippleMode.Independent): Result<Unit> = edit { project ->
        val (track, clip) = editableClip(project, clipId)
        val removed = project.copy(tracks = project.tracks.map {
            it.copy(clips = it.clips.filterNot { c -> c.id == clipId })
        })
        ripple(removed, track.id, clip.placement.timelineOut, TimeRational.ZERO - clip.duration(), rippleMode)
    }

    fun setTrackLocked(trackId: String): Result<Unit> = edit { project ->
        project.copy(tracks = project.tracks.map { if (it.id == trackId) it.copy(isLocked = !it.isLocked) else it })
    }

    fun addTrack(type: TrackType): Result<Unit> = edit { project ->
        val prefix = when(type) { TrackType.Video -> "V"; TrackType.Audio -> "A"; TrackType.Adjustment -> "J";TrackType.Text->"T" }
        val number = (project.tracks.mapNotNull { it.id.removePrefix(prefix).toIntOrNull() }.maxOrNull() ?: 0) + 1
        val track = Track("$prefix$number", "$type $number", type)
        project.copy(tracks = if (type != TrackType.Audio) listOf(track) + project.tracks else project.tracks + track)
    }

    fun moveClip(clipId: String, targetTrackId: String, timelineIn: TimeRational): Result<Unit> = edit { project ->
        val (source, clip) = editableClip(project, clipId)
        if(clip.parentClipId!=null){
            require(targetTrackId==source.id){"Text stays attached to its video clip"}
            return@edit replaceClip(project,project.positionAttachedText(clip,timelineIn))
        }
        val target = project.tracks.firstOrNull { it.id == targetTrackId } ?: error("Track not found")
        require(!target.isLocked) { "Unlock the destination track before moving" }
        require(source.trackType == target.trackType) { "Move video to a video track and audio to an audio track" }
        val start = maxOf(TimeRational.ZERO, timelineIn)
        val moved = clip.copy(placement = ClipPlacement(targetTrackId, start, start + clip.duration()))
        project.copy(tracks = project.tracks.map { track ->
            val remaining = track.clips.filterNot { it.id == clipId }
            track.copy(clips = (if (track.id == targetTrackId) remaining + moved else remaining).sortedBy { it.placement.timelineIn })
        })
    }

    fun extractAudio(clipId: String): Result<Unit> = edit { project ->
        val (videoTrack, clip) = editableClip(project, clipId)
        require(videoTrack.trackType == TrackType.Video) { "Select a video clip to extract audio" }
        val asset = project.assets.first { it.id == clip.assetId }
        require(asset.hasAudio) { "This video has no audio track" }
        require(project.tracks.flatMap { it.clips }.none { it.extractedFromClipId == clipId }) { "Audio has already been extracted" }
        val available = project.tracks.firstOrNull { track ->
            track.trackType == TrackType.Audio && !track.isLocked && track.clips.none {
                it.placement.timelineIn < clip.placement.timelineOut && it.placement.timelineOut > clip.placement.timelineIn
            }
        }
        val number = (project.tracks.mapNotNull { it.id.removePrefix("A").toIntOrNull() }.maxOrNull() ?: 0) + 1
        val destination = available ?: Track("A$number", "Audio $number", TrackType.Audio)
        val audio = clip.copy(id = UUID.randomUUID().toString(), name = "${clip.name} · Audio",
            placement = clip.placement.copy(trackId = destination.id), isMuted = false,
            color = ColorGrade(), effects = emptyList(), linkedClipIds = emptyList(), extractedFromClipId = clipId,
            settings = ClipSettings(reverse=clip.settings.reverse,preservePitch=clip.settings.preservePitch,
                fadeInSeconds=clip.settings.fadeInSeconds,fadeOutSeconds=clip.settings.fadeOutSeconds,
                animation=clip.settings.animation.filter { it.property == AnimatedProperty.Volume },
                animationOffsetSeconds=clip.settings.animationOffsetSeconds,audioEffects=clip.settings.audioEffects))
        val tracks = if (available == null) project.tracks + destination else project.tracks
        project.copy(tracks = tracks.map { track ->
            when (track.id) {
                videoTrack.id -> track.copy(clips = track.clips.map { if (it.id == clipId) it.copy(isMuted = true) else it })
                destination.id -> track.copy(clips = (track.clips + audio).sortedBy { it.placement.timelineIn })
                else -> track
            }
        })
    }

    fun setColor(clipId: String, color: ColorGrade): Result<Unit> = edit { project ->
        val (_, clip) = editableClip(project, clipId)
        replaceClip(project, clip.copy(color = ColorGrade(
            color.exposure.coerceIn(-2f, 2f), color.contrast.coerceIn(-0.9f, 0.9f),
            color.saturation.coerceIn(-100f, 100f))))
    }

    fun setSettings(clipId: String, settings: ClipSettings): Result<Unit> = edit { project ->
        val (_, clip) = editableClip(project, clipId)
        settings.audioEffects.validate()
        require(settings.blendOpacity.isFinite()&&settings.blendOpacity in 0f..1f){"Layer opacity must be between 0 and 100%"}
        require(listOf(settings.positionX, settings.positionY, settings.zoom, settings.rotation,
            settings.cropLeft, settings.cropRight, settings.cropTop, settings.cropBottom,
            settings.textSize, settings.textX, settings.textY, settings.blur, settings.vignette).all { it.isFinite() }) { "Invalid settings" }
        require(settings.zoom in 0.1f..8f && settings.cropLeft >= 0 && settings.cropRight >= 0 &&
            settings.cropTop >= 0 && settings.cropBottom >= 0 && settings.cropLeft + settings.cropRight < 0.98f &&
            settings.cropTop + settings.cropBottom < 0.98f) { "Crop must leave a visible image" }
        require(settings.blur in 0f..20f && settings.vignette in 0f..1f && settings.fadeInSeconds.isFinite() &&
            settings.fadeOutSeconds.isFinite() && settings.fadeInSeconds >= 0 && settings.fadeOutSeconds >= 0 && settings.text.length <= 1000 &&
            settings.textSize in 0.01f..0.5f) { "Invalid effect settings" }
        listOf(settings.curves.master, settings.curves.red, settings.curves.green, settings.curves.blue).forEach { points ->
            require(points.size in 2..32 && points.all { it.x.isFinite() && it.y.isFinite() && it.x in 0f..1f && it.y in 0f..1f } &&
                points.sortedBy { it.x }.zipWithNext().all { (a,b) -> b.x-a.x >= 0.001f }) { "Curve points must have distinct input values" }
        }
        require(settings.animation.map { it.property }.distinct().size == settings.animation.size) { "Duplicate animation property" }
        val adjustments=settings.colorAdjustments
        require(listOf(adjustments.temperature,adjustments.tint,adjustments.vibrance,adjustments.shadows,adjustments.highlights)
            .all {it.isFinite()&&it in -100f..100f}) {"Invalid color adjustments"}
        settings.animation.forEach { curve ->
            require(curve.keys.all { it.seconds.isFinite() && it.seconds >= 0 && it.value.isFinite() &&
                it.outX in 0f..1f && it.inX in 0f..1f && it.outX <= it.inX && it.outY.isFinite() && it.inY.isFinite() &&
                    (it.outValue==null||it.outValue.isFinite()) && (it.inValue==null||it.inValue.isFinite()) } &&
                curve.keys.sortedBy { it.seconds }.zipWithNext().all { (a,b) -> b.seconds-a.seconds > 0.000001 }) { "Invalid keyframes" }
        }
        val text=settings.textAppearance
        text.shadowSettings.validate()
        require(TextFonts.isValid(text.font)&&text.alignment in listOf("Left","Center","Right")&&
            text.opacity.isFinite()&&text.opacity in 0f..1f&&text.letterSpacing.isFinite()&&text.letterSpacing in -.1f..1f&&
            text.lineSpacing.isFinite()&&text.lineSpacing in 0f..2f&&text.strokeWidth.isFinite()&&text.strokeWidth in 0f..0.05f) {"Invalid text style"}
        require(settings.aiSubjectMask.feather in 0f..1f && settings.aiSubjectMask.backgroundBlurRadius in 0f..50f) { "Invalid AI subject mask settings" }
        require(settings.aiSmartMask.feather in 0f..1f && settings.aiSmartMask.centerX.isFinite() && settings.aiSmartMask.centerY.isFinite() &&
            settings.aiSmartMask.radiusX.isFinite() && settings.aiSmartMask.radiusY.isFinite()) { "Invalid AI smart mask settings" }
        replaceClip(project, clip.copy(settings = settings,name=if(clip.isTextLayer)settings.text.trim().lineSequence().first().take(40).ifBlank {"Text"}else clip.name))
    }

    fun setSpeed(clipId: String, speed: Double, rippleMode: RippleMode = RippleMode.Independent): Result<Unit> = edit { project ->
        val (track, clip) = editableClip(project, clipId)
        require(!track.trackType.isGenerated && speed.isFinite() && speed in 0.125..8.0) { "Speed must be between 0.125x and 8x" }
        val duration = TimeRational.fromSeconds(clip.trimRange.duration().toSeconds() / speed)
        val updated = clip.copy(speedMultiplier = speed, placement = clip.placement.copy(timelineOut = clip.placement.timelineIn + duration))
        ripple(replaceClip(project, updated), track.id, clip.placement.timelineOut, duration-clip.duration(), rippleMode, clip.id)
    }

    fun setVolume(clipId: String, volume: Float): Result<Unit> = edit { project ->
        val (_, clip) = editableClip(project, clipId)
        require(volume.isFinite() && volume in 0f..4f) { "Volume must be between 0 and 400%" }
        replaceClip(project, clip.copy(volume = volume))
    }

    fun setBeatAnalysis(clipId:String,analysis:BeatAnalysis?):Result<Unit> = edit {project->
        val (track,clip)=editableClip(project,clipId)
        val asset=project.assets.first {it.id==clip.assetId}
        require(!track.trackType.isGenerated&&asset.hasAudio){"Select a clip with audio"}
        if(analysis!=null) {
            require(analysis.sourceSeconds.size<=200000&&analysis.sourceSeconds.all {it.isFinite()&&it>=0&&it<asset.duration.toSeconds()}&&
                analysis.sourceSeconds.zipWithNext().all {(a,b)->b-a>.001}&&
                (analysis.bpm==null||analysis.bpm.isFinite()&&analysis.bpm in 30f..300f)){"Invalid beat markers"}
        }
        replaceClip(project,clip.copy(beatAnalysis=analysis))
    }

    fun configureClip(id: String, settings: ClipSettings, speed: Double, volume: Float,
        mode: RippleMode = RippleMode.Independent, color: ColorGrade? = null,
        canvasSize:Pair<Int,Int>? = null): Result<Unit> = edit { project ->
        val trial = TimelineEngine(project)
        trial.setSettings(id,settings).getOrThrow()
        trial.setVolume(id,volume).getOrThrow()
        if(color!=null) trial.setColor(id,color).getOrThrow()
        if (trial.projectFlow.value.tracks.flatMap { it.clips }.first { it.id == id }.speedMultiplier != speed)
            trial.setSpeed(id,speed,mode).getOrThrow()
        if(canvasSize!=null) {
            require(canvasSize.first in 16..8192&&canvasSize.second in 16..8192){"Invalid project canvas"}
            trial.projectFlow.value.copy(width=canvasSize.first,height=canvasSize.second,canvasAspect="Custom")
        } else trial.projectFlow.value
    }

    fun renameTrack(id: String, name: String): Result<Unit> = edit { project ->
        require(name.isNotBlank() && name.trim().length <= 100) { "Enter a track name (1–100 characters)" }
        require(project.tracks.any { it.id == id }) { "Track not found" }
        project.copy(tracks = project.tracks.map { if (it.id == id) it.copy(name = name.trim()) else it })
    }

    fun removeTrack(id: String): Result<Unit> = edit { project ->
        if (id == "subtitles") {
            return@edit project.copy(tracks = project.tracks.map { track ->
                track.copy(clips = track.clips.filterNot { it.captionBatchId != null })
            })
        }
        val track = project.tracks.firstOrNull { it.id == id } ?: error("Track not found")
        require(!track.isLocked) { "Unlock the track before deleting" }
        val titles=project.tracks.filter {it.trackType==TrackType.Text}.flatMap {it.clips}
            .filter {it.parentClipId!=null&&project.textOverlayTrack(it)?.id==id}.map {it.id}.toSet()
        project.copy(tracks = project.tracks.filterNot { it.id == id }.map {it.copy(clips=it.clips.filterNot {clip->clip.id in titles})})
    }

    fun removeSubtitles(): Result<Unit> = removeTrack("subtitles")

    fun duplicateTrack(id: String): Result<Unit> = edit { project ->
        val source = project.tracks.firstOrNull { it.id == id } ?: error("Track not found")
        val trackId = "${source.trackType}-${UUID.randomUUID()}"
        val copied = source.copy(id = trackId, name = "${source.name} copy", isLocked = false,
            clips = source.clips.map { it.copy(id = UUID.randomUUID().toString(), placement = it.placement.copy(trackId = trackId),
                linkedClipIds = emptyList(), extractedFromClipId = null) })
        project.copy(tracks = project.tracks.toMutableList().apply { add(indexOf(source), copied) }).copyAttachedText(source.clips.zip(copied.clips))
    }

    fun duplicateClip(id: String): Result<Unit> = edit { project ->
        val (track, clip) = editableClip(project, id)
        if(clip.parentClipId!=null) {
            val copy=clip.copy(id=UUID.randomUUID().toString(),name="${clip.name} copy")
            return@edit project.copy(tracks=project.tracks.map {if(it.id==track.id)it.copy(clips=it.clips+copy)else it})
        }
        val start = clip.placement.timelineOut
        val end = start + clip.duration()
        val free = track.clips.none { it.placement.timelineIn < end && it.placement.timelineOut > start }
        val target = if (free) track else track.copy(id = "${track.trackType}-${UUID.randomUUID()}", name = "${track.name} copy", clips = emptyList())
        val copy = clip.copy(id = UUID.randomUUID().toString(), name = "${clip.name} copy", linkedClipIds = emptyList(), extractedFromClipId = null,
            placement = ClipPlacement(target.id, start, end))
        val tracks = if (free) project.tracks else project.tracks.toMutableList().apply { add(indexOf(track), target) }
        project.copy(tracks = tracks.map { if (it.id == target.id) it.copy(clips = (it.clips + copy).sortedBy { c -> c.placement.timelineIn }) else it }).copyAttachedText(listOf(clip to copy))
    }

    fun addAdjustmentLayer(): Result<Unit> = edit { project ->
        val id = "J-${UUID.randomUUID()}"
        val start = project.playheadPosition
        val end = maxOf(start + TimeRational.fromSeconds(5.0), project.duration())
        val clip = Clip(UUID.randomUUID().toString(), "Adjustment", "", ClipPlacement(id, start, end), TrimRange(TimeRational.ZERO, end-start))
        project.copy(tracks = listOf(Track(id, "Adjustment", TrackType.Adjustment, clips = listOf(clip))) + project.tracks)
    }

    fun addTextLayer(text:String,at:TimeRational=projectFlow.value.playheadPosition):Result<Unit> = edit {project->
        require(text.isNotBlank()&&text.length<=1000){"Enter text (1–1000 characters)"}
        val start=maxOf(TimeRational.ZERO,at)
        val length=minOf(5.0,(project.duration()-start).toSeconds()).takeIf {it>=1.0/project.frameRate}?:5.0
        val end=start+TimeRational.fromSeconds(length)
        val number=(project.tracks.mapNotNull {it.id.removePrefix("T").toIntOrNull()}.maxOrNull()?:0)+1
        val id="T$number"
        val clip=Clip(UUID.randomUUID().toString(),text.trim().lineSequence().first().take(40),TEXT_LAYER_ASSET,
            ClipPlacement(id,start,end),TrimRange(TimeRational.ZERO,end-start),isMuted=true,
            settings=ClipSettings(text=text,textX=.5f,textY=.5f,textBackground=false))
        project.copy(tracks=listOf(Track(id,"Text $number",TrackType.Text,clips=listOf(clip)))+project.tracks)
    }

    fun setTextTiming(id:String,start:TimeRational,duration:TimeRational):Result<Unit> = edit {project->
        val (_,clip)=editableClip(project,id)
        require(clip.isTextLayer&&start>=TimeRational.ZERO&&duration>=TimeRational.fromSeconds(1.0/project.frameRate)&&
            (start+duration).toSeconds()<=86400.0){"Invalid text timing"}
        project.parentVideo(clip)?.let {require(start>=it.placement.timelineIn&&start+duration<=it.placement.timelineOut){"Keep text inside its video clip"}}
        replaceClip(project,clip.copy(placement=clip.placement.copy(timelineIn=start,timelineOut=start+duration),
            trimRange=clip.trimRange.copy(sourceOut=clip.trimRange.sourceIn+duration)))
    }

    fun addTextToClip(parentId:String,text:String,at:TimeRational):Result<Unit> = edit {project->
        val (track,parent)=editableClip(project,parentId)
        require(track.trackType==TrackType.Video&&text.isNotBlank()&&text.length<=1000){"Select a video clip and enter text"}
        val frame=TimeRational.fromSeconds(1.0/project.frameRate)
        val start=at.coerceIn(parent.placement.timelineIn,maxOf(parent.placement.timelineIn,parent.placement.timelineOut-frame))
        val end=minOf(parent.placement.timelineOut,start+TimeRational.fromSeconds(5.0))
        require(project.tracks.filter {it.trackType==TrackType.Video}.takeWhile {it.id!=track.id}.lastOrNull()?.isLocked!=true){"Unlock the overlay track before adding text"}
        val storage=project.tracks.firstOrNull {it.isInlineTextStorage()&&!it.isLocked&&!it.isMuted}?:Track("text-${UUID.randomUUID()}","Text",TrackType.Text)
        val textClip=Clip(UUID.randomUUID().toString(),text.trim().lineSequence().first().take(40),TEXT_LAYER_ASSET,
            ClipPlacement(storage.id,start,end),TrimRange(TimeRational.ZERO,end-start),isMuted=true,
            settings=ClipSettings(text=text,textX=.5f,textY=.5f,textBackground=false),parentClipId=parentId)
        val tracks=if(project.tracks.any {it.id==storage.id})project.tracks else listOf(storage)+project.tracks
        project.copy(tracks=tracks.map {if(it.id==storage.id)it.copy(clips=it.clips+textClip)else it}).withTextOverlayTracks()
    }

    fun addAutoCaptions(parentId:String,cues:List<CaptionCue>,style:CaptionStyle,replace:Boolean=true):Result<Unit> =
        edit {it.withAutoCaptions(parentId,cues,style,replace)}

    fun addSubtitleCue(at: TimeRational, text: String): Result<Unit> = edit { project ->
        val existing = project.tracks.flatMap { it.clips }.filter { it.captionBatchId != null }
        val sample = existing.firstOrNull()
        val batch = sample?.captionBatchId ?: UUID.randomUUID().toString()
        val settings = sample?.settings?.copy(text = text) ?: CaptionStyle.Clean.settings(text)
        val videos = project.tracks.filter { it.trackType == TrackType.Video }.flatMap { it.clips }
        val parent = videos.firstOrNull { it.contains(at) } ?: videos.firstOrNull() ?: error("No video clip found at playhead")
        val frame = TimeRational.fromSeconds(1.0 / project.frameRate)
        val start = at.coerceIn(parent.placement.timelineIn, maxOf(parent.placement.timelineIn, parent.placement.timelineOut - frame))
        val end = minOf(parent.placement.timelineOut, start + TimeRational.fromSeconds(2.5))
        val storage = project.tracks.firstOrNull { it.isInlineTextStorage() && !it.isLocked && !it.isMuted }
            ?: Track("text-${UUID.randomUUID()}", "Text", TrackType.Text)
        val cueClip = Clip(
            id = UUID.randomUUID().toString(),
            name = text.take(40),
            assetId = TEXT_LAYER_ASSET,
            placement = ClipPlacement(storage.id, start, end),
            trimRange = TrimRange(TimeRational.ZERO, end - start),
            isMuted = true,
            settings = settings,
            parentClipId = parent.id,
            captionBatchId = batch
        )
        val tracks = if (project.tracks.any { it.id == storage.id }) project.tracks else listOf(storage) + project.tracks
        project.copy(tracks = tracks.map { t ->
            if (t.id == storage.id) t.copy(clips = (t.clips + cueClip).sortedBy { c -> c.placement.timelineIn })
            else t
        })
    }

    fun setPlaybackTools(proxies: Boolean, smartCache: Boolean): Result<Unit> = edit { it.copy(useProxies = proxies, smartRenderCache = smartCache) }
    fun setAspectRatio(preset:String):Result<Unit> = edit {p->
        val size=when(preset){
            "9:16"->1080 to 1920;"16:9"->1920 to 1080;"1:1"->1080 to 1080;"4:5"->1080 to 1350
            "Original"->p.assets.firstOrNull {it.width>0&&it.height>0}?.let {it.width to it.height}?: (1920 to 1080)
            else->error("Unsupported aspect ratio")
        }
        p.copy(width=size.first,height=size.second,canvasAspect=preset)
    }

    /** Generated proxies are cache metadata, not editing commands and never resurrected by undo. */
    fun updateProxy(assetId: String, uri: String?, status: ProxyStatus) {
        _projectFlow.value = _projectFlow.value.copy(assets = _projectFlow.value.assets.map {
            if (it.id == assetId) it.copy(proxyUri = uri, proxyStatus = status) else it
        })
    }

    fun setTrackMuted(trackId: String): Result<Unit> = edit { project ->
        project.copy(tracks = project.tracks.map { if (it.id == trackId) it.copy(isMuted = !it.isMuted) else it })
    }

    fun setPlayhead(time: TimeRational) {
        _projectFlow.value = _projectFlow.value.copy(playheadPosition = time.coerceIn(TimeRational.ZERO, _projectFlow.value.duration()))
    }

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        redoStack.add(_projectFlow.value)
        _projectFlow.value = undoStack.removeAt(undoStack.lastIndex)
        updateHistory()
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        undoStack.add(_projectFlow.value)
        _projectFlow.value = redoStack.removeAt(redoStack.lastIndex)
        updateHistory()
        return true
    }

    fun calculateSnapping(timeMicros: Long, toleranceMicros: Long = 100_000L): Long? =
        (listOf(0L, _projectFlow.value.playheadPosition.toMicros()) +
            _projectFlow.value.tracks.filterNot { it.isLocked }.flatMap { it.clips }.flatMap {
                listOf(it.placement.timelineIn.toMicros(), it.placement.timelineOut.toMicros())
            }).filter { kotlin.math.abs(it - timeMicros) <= toleranceMicros }.minByOrNull { kotlin.math.abs(it - timeMicros) }

    private fun edit(transform: (Project) -> Project): Result<Unit> = runCatching {
        val current = _projectFlow.value
        val updated = transform(current).followTextParents(current).withTextOverlayTracks()
        validate(updated)
        if (updated != current) {
            if (undoStack.size >= 50) undoStack.removeAt(0)
            undoStack.add(current)
            redoStack.clear()
            _projectFlow.value = updated.copy(modifiedAt = System.currentTimeMillis(),
                playheadPosition = updated.playheadPosition.coerceIn(TimeRational.ZERO, updated.duration()))
            updateHistory()
        }
    }

    private fun validate(project: Project) {
        project.tracks.forEach { track ->
            val clips = track.clips.sortedBy { it.placement.timelineIn }
            clips.forEach { require(it.placement.timelineIn >= TimeRational.ZERO && it.duration() > TimeRational.ZERO) { "Invalid clip placement" } }
            if(track.trackType!=TrackType.Text)clips.zipWithNext().forEach { (a, b) ->
                require(a.placement.timelineOut <= b.placement.timelineIn) { "Clips cannot overlap on the same track" }
            }
        }
    }

    private fun editableClip(project: Project, id: String): Pair<Track, Clip> {
        val track = project.tracks.firstOrNull { t -> t.clips.any { it.id == id } } ?: error("Clip not found")
        require(!track.isLocked) { "Unlock the track before editing" }
        val clip=track.clips.first {it.id==id}
        if(clip.parentClipId!=null)require(project.textOverlayTrack(clip)?.isLocked!=true){"Unlock the overlay track before editing its text"}
        clip.parentClipId?.let {parent->require(project.tracks.none {it.isLocked&&it.clips.any {c->c.id==parent}}){"Unlock the video track before editing its text"}}
        return track to clip
    }

    private fun replaceClip(project: Project, clip: Clip) = project.copy(tracks = project.tracks.map { track ->
        track.copy(clips = track.clips.map { if (it.id == clip.id) clip else it })
    })

    private fun ripple(project: Project, trackId: String, threshold: TimeRational, delta: TimeRational,
                       mode: RippleMode, excludedClipId: String? = null): Project {
        if (mode == RippleMode.Independent || delta == TimeRational.ZERO||project.tracks.firstOrNull {it.id==trackId}?.trackType==TrackType.Text) return project
        return project.copy(tracks = project.tracks.map { track ->
            if (track.isLocked || (mode == RippleMode.RippleTrack && track.id != trackId)) track
            else track.copy(clips = track.clips.map { clip ->
                if (clip.parentClipId!=null||clip.id == excludedClipId || clip.placement.timelineIn < threshold) clip
                else clip.copy(placement = clip.placement.copy(
                    timelineIn = clip.placement.timelineIn + delta, timelineOut = clip.placement.timelineOut + delta))
            })
        })
    }

    private fun updateHistory() {
        _canUndoFlow.value = undoStack.isNotEmpty()
        _canRedoFlow.value = redoStack.isNotEmpty()
    }

    companion object {
        fun newProject(name: String = "Untitled Project") = Project(UUID.randomUUID().toString(), name,width=1080,height=1920,canvasAspect="9:16",
            tracks = listOf(Track("V1", "Video 1", TrackType.Video), Track("A1", "Audio 1", TrackType.Audio)))
    }
}
