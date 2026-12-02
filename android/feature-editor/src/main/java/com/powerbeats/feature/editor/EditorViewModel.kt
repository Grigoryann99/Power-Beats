package com.powerbeats.feature.editor

import android.app.Application
import android.net.Uri
import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.powerbeats.core.jni.*
import com.powerbeats.core.media.*
import com.powerbeats.core.storage.ProjectRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ActivePanel { None, Inspector, GraphEditor, ColorStudio, Export, Advanced, PlaybackTools, AiStudio, Profiler }
data class BeatScanProgress(val clipId:String,val fraction:Float)
private fun Project.previewPosition():TimeRational = if(playheadPosition>=duration()&&duration()>TimeRational.ZERO)duration()-TimeRational.fromMicros(1)else playheadPosition

@OptIn(UnstableApi::class)
class EditorViewModel(application: Application) : AndroidViewModel(application) {
    var requestedWorkspaceSection: String = "Edit"
    val engine = TimelineEngine()
    val repository = ProjectRepository(application)
    val mediaPipeline = MediaPipelineManager(application)
    val mediaCache = EditingMediaCache(application)
    val cacheActivity = mediaCache.activity
    val renderCacheProgress = mediaCache.renderProgress
    val profilerMetrics = PipelineProfiler.metrics
    private val _previewFrame = MutableStateFlow<Bitmap?>(null)
    private val workspacePreviewOwned = MutableStateFlow(false)
    private val _interactiveEditing = MutableStateFlow(false)
    val interactiveEditing = _interactiveEditing.asStateFlow()
    private val scrubbing = MutableStateFlow(false)
    private val uiForeground = MutableStateFlow(false)
    private val _beatScan=MutableStateFlow<BeatScanProgress?>(null)
    val beatScan=_beatScan.asStateFlow()
    private var beatJob:Job?=null
    private val _captionGeneration=MutableStateFlow(CaptionGeneration())
    val captionGeneration=_captionGeneration.asStateFlow()
    private var captionJob:Job?=null
    fun setUiForeground(active:Boolean) {uiForeground.value=active}
    fun setInteractiveEditing(active:Boolean) {_interactiveEditing.value=active}
    private val thermal=thermalStatus(application).stateIn(viewModelScope,SharingStarted.Eagerly,0)
    private val backgroundRenderBlocked=combine(mediaPipeline.isPlaying,interactiveEditing,thermal,uiForeground,scrubbing) {playing,editing,pressure,foreground,seeking->playing||editing||seeking||pressure>=2||!foreground}
        .combine(_beatScan){blocked,scan->blocked||scan!=null}
        .combine(_captionGeneration){blocked,captions->blocked||captions.running}
    fun setWorkspacePreviewOwned(owned: Boolean) { workspacePreviewOwned.value = owned }
    val previewFrame = _previewFrame.asStateFlow()
    private val _preparingPlayback = MutableStateFlow(false)
    val preparingPlayback = _preparingPlayback.asStateFlow()
    private val cacheRevision = MutableStateFlow(0)
    private var immediateCacheStart=false
    private val clearingCache = MutableStateFlow(false)
    private val cacheGate = Mutex()
    private val proxyPreparing = MutableStateFlow(false)
    private val importer = MediaImporter(application)
    private val exporter = PowerBeatsTransformer(application)
    val exportState = exporter.exportStateFlow
    val projectState = engine.projectFlow
    // Transport ticks are not edits. Static clip rows and tool panels do not observe the playback clock.
    val workspaceProject=projectState.map {it.copy(playheadPosition=TimeRational.ZERO)}.distinctUntilChanged()
        .stateIn(viewModelScope,SharingStarted.Eagerly,projectState.value.copy(playheadPosition=TimeRational.ZERO))
    val playhead=projectState.map {it.playheadPosition}.distinctUntilChanged()
        .stateIn(viewModelScope,SharingStarted.Eagerly,projectState.value.playheadPosition)
    val softwarePreviewNeeded=projectState.map {p->p.requiresSoftwarePreviewAt(p.previewPosition())}
        .distinctUntilChanged().stateIn(viewModelScope,SharingStarted.Eagerly,false)
    val blendPreviewNeeded=projectState.map {p->p.requiresBlendCompositionAt(p.previewPosition())}
        .distinctUntilChanged().stateIn(viewModelScope,SharingStarted.Eagerly,false)
    val canUndo = engine.canUndoFlow
    val canRedo = engine.canRedoFlow
    val isPlaying = mediaPipeline.isPlaying
    private val _selectedClipId = MutableStateFlow<String?>(null)
    val selectedClipId = _selectedClipId.asStateFlow()
    private val _activePanel = MutableStateFlow(ActivePanel.None)
    val activePanel = _activePanel.asStateFlow()
    private val _rippleMode = MutableStateFlow(RippleMode.Independent)
    val rippleMode = _rippleMode.asStateFlow()
    private val _editorOpen = MutableStateFlow(false)
    val editorOpen = _editorOpen.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private val _saveStatus = MutableStateFlow("Saved")
    val saveStatus = _saveStatus.asStateFlow()
    private var importJob: Job? = null
    private var pendingExport: Pair<Project, ExportConfiguration>? = null
    private val persistence = Mutex()
    private suspend fun saveCurrentProject() = persistence.withLock { repository.saveProject(projectState.value) }

    init {
        mediaPipeline.processedAudioProvider = { asset, clip -> mediaCache.processedAudio(asset,clip)?.let { Uri.fromFile(it).toString() } }
        mediaPipeline.initialize()
        viewModelScope.launch {
            // Playback position updates must never rebuild the source or seek the player.
            projectState.map { it.copy(playheadPosition = TimeRational.ZERO) }
                .distinctUntilChanged().collect {
                    syncPreview()
                }
        }
        viewModelScope.launch {
            mediaPipeline.currentPositionUs.collect { engine.setPlayhead(TimeRational.fromMicros(it)) }
        }
        viewModelScope.launch {
            mediaPipeline.error.filterNotNull().collect { _error.value = it }
        }
        viewModelScope.launch {
            combine(projectState, editorOpen) { project, opened -> project to opened }
                .distinctUntilChangedBy { (project, opened) -> project.copy(playheadPosition = TimeRational.ZERO) to opened }
                .collect { (project, opened) ->
                    if (opened) {
                        _saveStatus.value = "Saving…"
                        saveCurrentProject().fold(
                            onSuccess = { _saveStatus.value = "Saved" },
                            onFailure = { _saveStatus.value = "Save failed"; report(it) })
                    }
                }
        }
        viewModelScope.launch { manageProxies() }
        viewModelScope.launch { managePlaybackMedia() }
        viewModelScope.launch { renderAdvancedPreview() }
        viewModelScope.launch {
            val previewNeeded = combine(projectState, mediaPipeline.usingRenderCache, workspacePreviewOwned, activePanel) { p, cached, owned, panel ->
                owned || panel == ActivePanel.AiStudio || (!cached && p.requiresSoftwarePreviewAt(p.previewPosition()))
            }
            combine(previewNeeded, editorOpen, isPlaying,blendPreviewNeeded) { needed, opened, playing,blend ->
                opened && (if(playing)blend&&!mediaPipeline.usingRenderCache.value else needed)
            }.distinctUntilChanged().collect { mediaPipeline.setExternalVideoPreview(it) }
        }
        viewModelScope.launch {
            projectState.map { it.assets to it.useProxies }.distinctUntilChanged().collect { (assets, useProxies) ->
                if (useProxies) {
                    assets.forEach { asset ->
                        if (asset.proxyUri == null) {
                            val cached = mediaCache.proxyFile(asset)
                            if (cached != null && cached.exists() && cached.length() > 0) {
                                engine.updateProxy(asset.id, Uri.fromFile(cached).toString(), ProxyStatus.Ready)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun syncPreview() {
        val project = projectState.value
        mediaCache.syncRenderProgress(project)
        mediaPipeline.setProject(project, if (project.smartRenderCache) mediaCache.readyRender(project) else null)
    }

    private suspend fun manageProxies() {
        // Source products are independent of edits, the playhead, scrubbing and
        // render-cache settings. Only source/lifecycle changes cancel this worker.
        val available=combine(editorOpen,exportState,clearingCache,uiForeground) {opened,export,clearing,foreground->
            opened && foreground && !clearing && export !is ExportState.Progress && export !is ExportState.Saving
        }.distinctUntilChanged()
        val window=combine(isPlaying,interactiveEditing,scrubbing,thermal,uiForeground) {playing,editing,seeking,pressure,foreground->
            foreground && !playing && !editing && !seeking && pressure<2
        }.distinctUntilChanged()
        combine(projectState.map {ProxyWorkKey.from(it)}.distinctUntilChanged(),available,cacheRevision) {sources,allowed,revision->
            Triple(sources,allowed,revision)
        }.distinctUntilChanged().collectLatest { (key,allowed,_) ->
            if(!allowed || !key.enabled || key.ranges.isEmpty()) return@collectLatest
            proxyPreparing.value=true
            try {
                cacheGate.withLock {
                    mediaCache.pinProject(projectState.value)
                    for(range in key.ranges) {
                        val asset=key.sources.first {it.id==range.assetId}
                        val ready=EditingMediaCache.resolveProxy(getApplication(),asset,range)
                        if(ready!=null) {
                            engine.updateProxy(asset.id,Uri.fromFile(ready.file).toString(),ProxyStatus.Ready)
                            continue
                        }
                        engine.updateProxy(asset.id,null,ProxyStatus.Generating)
                        try {
                            // Keep the actual display name for the progress label only.
                            val source=projectState.value.assets.firstOrNull {it.id==asset.id}?:continue
                            val file=mediaCache.generateProxy(source,range) {action->
                                runProxyWhenIdle(window,onWaiting={mediaCache.waiting(when {
                                    thermal.value>=2->"Proxy paused: phone is cooling"
                                    isPlaying.value->"Proxy paused during playback"
                                    else->"Proxy paused while editing"
                                })},block=action)
                            }
                            engine.updateProxy(asset.id,Uri.fromFile(file).toString(),ProxyStatus.Ready)
                            syncPreview()
                        } catch(cancelled:CancellationException) {
                            engine.updateProxy(asset.id,null,ProxyStatus.None)
                            throw cancelled
                        } catch(error:Exception) {
                            engine.updateProxy(asset.id,null,ProxyStatus.Failed)
                            mediaCache.failed(error.message?:"Proxy generation failed")
                            report(error)
                        }
                    }
                    syncPreview()
                    mediaCache.refresh()
                }
            } finally {proxyPreparing.value=false}
        }
    }

    private suspend fun managePlaybackMedia() {
        val mediaKeys=combine(projectState.map { it.copy(playheadPosition=TimeRational.ZERO,modifiedAt=0) }.distinctUntilChanged(),
            editorOpen,cacheRevision,exportState,clearingCache) { p,opened,revision,export,clearing ->
            listOf(p.renderFingerprint(),p.useProxies,p.smartRenderCache,opened,revision,
                export is ExportState.Progress || export is ExportState.Saving,clearing)
        }
        combine(mediaKeys,backgroundRenderBlocked,thermal,proxyPreparing) {keys,blocked,pressure,proxy->keys+blocked+pressure+proxy}.distinctUntilChanged().collectLatest { key ->
            if (key[3] != true || key[5] == true || key[6] == true || key[9] == true) return@collectLatest
            val manualAllowed=immediateCacheStart&&thermal.value<3&&uiForeground.value&&!isPlaying.value&&!interactiveEditing.value&&!scrubbing.value
            if(key[7]==true&&!manualAllowed) {
                if(projectState.value.smartRenderCache)mediaCache.waiting(when {
                    thermal.value>=2->"Cache paused: phone is cooling"
                    isPlaying.value->"Cache paused during playback"
                    else->"Cache paused while editing"
                })
                return@collectLatest
            }
            cacheGate.withLock {
            val snapshot = projectState.value
            try {
                mediaCache.pinProject(snapshot)
                _preparingPlayback.value = true
                mediaCache.prepareAudio(snapshot)
                _preparingPlayback.value = false
                syncPreview()
                if(!immediateCacheStart)delay(8000)
                if (snapshot.smartRenderCache && snapshot.duration() > TimeRational.ZERO) {
                    mediaCache.generateRender(snapshot)
                    if (projectState.value.renderFingerprint() == snapshot.renderFingerprint()) syncPreview()
                }
                immediateCacheStart=false
                mediaCache.refresh()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mediaCache.failed(e.message ?: "Playback cache failed"); report(e) }
            finally { _preparingPlayback.value = false }
            }
        }
    }

    private suspend fun renderAdvancedPreview() {
        var renderer: ProjectFrameRenderer? = null
        var renderedProject: Project? = null
        var renderedAt=0L
        try {
            combine(projectState,mediaPipeline.usingRenderCache,editorOpen,activePanel,workspacePreviewOwned) { p,cached,opened,panel,owned ->
                Triple(p,cached,opened && !owned && panel !in setOf(ActivePanel.AiStudio,ActivePanel.Advanced,ActivePanel.ColorStudio))
            }.combine(isPlaying) { request, playing ->
                // Only actual layer blends own moving bitmap playback; ordinary edits retain the player.
                request.copy(third=request.third && (!playing||request.first.requiresBlendCompositionAt(request.first.previewPosition())))
            }
                .conflate().collect { (p,cached,opened) ->
                    if (!opened || cached || !p.requiresSoftwarePreviewAt(p.previewPosition())) {
                        _previewFrame.value = null
                        if (!opened || cached) {withContext(Dispatchers.IO){renderer?.close()};renderer = null; renderedProject = null }
                    } else {
                        val interval=interactivePreviewIntervalMs(thermal.value)
                        val wait=interval-(android.os.SystemClock.elapsedRealtime()-renderedAt)
                        if(wait>0) delay(wait)
                        // State may change during throttling or a frame decode. Do not
                        // start another still-frame decode after playback has begun.
                        if(isPlaying.value&&!blendPreviewNeeded.value || workspacePreviewOwned.value || !editorOpen.value) return@collect
                        val snapshot=if(isPlaying.value)projectState.value else p
                        val normalized = snapshot.copy(playheadPosition=TimeRational.ZERO,modifiedAt=0)
                        try {
                            val frame = runInterruptible(Dispatchers.Default) {
                                if (renderer==null||renderedProject?.id!=normalized.id||renderedProject?.width!=normalized.width||renderedProject?.height!=normalized.height) {
                                    renderer?.close()
                                    val scale=640f/maxOf(p.width,p.height)
                                    renderer = ProjectFrameRenderer(getApplication(),normalized,(p.width*scale).toInt().coerceAtLeast(2),(p.height*scale).toInt().coerceAtLeast(2),allowProxies=true)
                                }
                                renderedProject = normalized
                                checkNotNull(renderer).updateProject(normalized)
                                val raw=checkNotNull(renderer).render(snapshot.playheadPosition,fastPreview=true)
                                try {raw.copy(Bitmap.Config.ARGB_8888,false)} finally {FrameBitmapPool.release(raw)}
                            }
                            renderedAt=android.os.SystemClock.elapsedRealtime()
                            if (editorOpen.value && (!isPlaying.value||blendPreviewNeeded.value) && !workspacePreviewOwned.value &&
                                !mediaPipeline.usingRenderCache.value) _previewFrame.value = frame
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { _previewFrame.value = null; report(e) }
                    }
                }
        } finally {withContext(NonCancellable+Dispatchers.IO){renderer?.close()}}
    }

    private fun freshProject(): Project {
        val created = TimelineEngine.newProject("Project " + java.text.SimpleDateFormat("MMM d HH:mm", java.util.Locale.getDefault()).format(java.util.Date()))
        return withUpperVideoTrack(created)
    }

    fun createProject() {
        if (_busy.value) return
        importJob?.cancel()
        mediaPipeline.pause()
        engine.initEngine(freshProject())
        _selectedClipId.value = null
        _activePanel.value = ActivePanel.None
        _editorOpen.value = true
    }

    fun createProjectFromVideo(uri: Uri) {
        if (_busy.value) return
        importJob = viewModelScope.launch {
            _busy.value = true
            try {
                mediaPipeline.pause()
                // Resolve metadata and retain the gallery grant before creating any new project.
                val asset = importer.readVideo(uri)
                val created = freshProject()
                engine.initEngine(created)
                val track = created.tracks.last { it.trackType == TrackType.Video && !it.isLocked }
                engine.addClip(track.id, asset, TimeRational.ZERO).getOrThrow()
                _selectedClipId.value = projectState.value.tracks.first {it.id==track.id}.clips.last().id
                _activePanel.value = ActivePanel.None
                seekPlayhead(TimeRational.ZERO)
                _editorOpen.value = true
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { report(e) }
            finally { _busy.value = false }
        }
    }

    fun openProject(id: String) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                repository.loadProject(id).fold(onSuccess = {
                    mediaPipeline.pause()
                    engine.initEngine(it)
                    _selectedClipId.value = null
                    _activePanel.value = ActivePanel.None
                    _editorOpen.value = true
                }, onFailure = ::report)
            } finally { _busy.value = false }
        }
    }

    fun saveAndClose() {
        if (_busy.value || exportState.value is ExportState.Progress || exportState.value is ExportState.Saving) return
        cancelBeatScan();cancelCaptions()
        mediaPipeline.pause()
        viewModelScope.launch {
            _busy.value = true
            try {
                saveCurrentProject().fold(
                    onSuccess = { _editorOpen.value = false },
                    onFailure = ::report)
            } finally { _busy.value = false }
        }
    }

    private fun withUpperVideoTrack(project: Project): Project =
        if (project.tracks.count { it.trackType == TrackType.Video } < 2)
            project.copy(tracks = listOf(Track("V2", "Video 2", TrackType.Video)) + project.tracks)
        else project

    fun onImportVideo(uri: Uri) = importMedia(uri, audioOnly = false)
    fun onImportAudio(uri: Uri) = importMedia(uri, audioOnly = true)
    private fun importMedia(uri: Uri, audioOnly: Boolean) {
        if (_busy.value) return
        importJob = viewModelScope.launch {
            _busy.value = true
            try {
                mediaPipeline.pause()
                val asset = if (audioOnly) importer.readAudio(uri) else importer.readVideo(uri)
                val current = projectState.value
                val type = if (audioOnly) TrackType.Audio else TrackType.Video
                if (current.tracks.none { it.trackType == type && !it.isLocked }) engine.addTrack(type).getOrThrow()
                val track = projectState.value.tracks.last { it.trackType == type && !it.isLocked }
                val trackId = track.id
                val start = track.duration()
                engine.addClip(trackId, asset, start, rippleMode = _rippleMode.value).getOrThrow()
                selectClip(projectState.value.tracks.first { it.id == trackId }.clips.last().id)
                seekPlayhead(start)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { report(e) }
            finally { _busy.value = false }
        }
    }

    fun selectClip(id: String?) { _selectedClipId.value = id }
    fun setActivePanel(panel: ActivePanel) {
        if (panel == ActivePanel.Export) {cancelBeatScan();exporter.reset()}
        _activePanel.value = if (_activePanel.value == panel) ActivePanel.None else panel
    }
    fun closePanel() { _activePanel.value = ActivePanel.None }
    fun clearError() { _error.value = null }
    private fun report(error: Throwable) { _error.value = error.message ?: "The operation failed" }
    private fun apply(result: Result<Unit>) { result.onFailure(::report) }
    fun analyzeBeats(clipId:String,sensitivity:Float) {
        if(beatJob!=null)return
        val project=projectState.value
        val track=project.tracks.firstOrNull {t->t.clips.any {it.id==clipId}}?:return
        val clip=track.clips.first {it.id==clipId}
        val asset=project.assets.firstOrNull {it.id==clip.assetId&&it.hasAudio}
        if(track.isLocked||asset==null||track.trackType.isGenerated){report(IllegalArgumentException("Select an unlocked clip with audio"));return}
        pause();_beatScan.value=BeatScanProgress(clipId,0f)
        beatJob=viewModelScope.launch {
            try {
                val result=analyzeAudioBeats(getApplication(),asset,clip,sensitivity) {_beatScan.value=BeatScanProgress(clipId,it)}
                val current=projectState.value
                val latest=current.tracks.flatMap {it.clips}.firstOrNull {it.id==clipId}
                require(current.id==project.id&&latest!=null&&latest.assetId==clip.assetId&&latest.trimRange==clip.trimRange){"The clip changed during analysis. Analyze again."}
                engine.setBeatAnalysis(clipId,result).getOrThrow()
            }catch(cancelled:CancellationException){throw cancelled}
            catch(error:Exception){report(error)}
            finally {_beatScan.value=null;beatJob=null}
        }
    }
    fun cancelBeatScan(){beatJob?.cancel()}
    fun clearBeats(clipId:String){apply(engine.setBeatAnalysis(clipId,null))}
    fun generateCaptions(clipId:String) {
        if(_captionGeneration.value.running)return
        val project=projectState.value
        val clip=project.tracks.filter {it.trackType==TrackType.Video&&!it.isLocked}.flatMap {it.clips}.firstOrNull {it.id==clipId}
        val asset=project.assets.firstOrNull {it.id==clip?.assetId&&it.hasAudio}
        if(clip==null||asset==null) {_captionGeneration.value=CaptionGeneration(error="Select an unlocked video clip with audio");return}
        pause();cancelBeatScan()
        val token=java.util.UUID.randomUUID().toString()
        _captionGeneration.value=CaptionGeneration(token,project.id,clip,running=true,status="Preparing captions")
        captionJob=viewModelScope.launch {
            try {
                val result=AutoCaptionRecognizer.generate(getApplication(),asset,clip,progress={fraction,status->
                    if(_captionGeneration.value.token==token)_captionGeneration.value=_captionGeneration.value.copy(fraction=fraction,status=status)
                },partial={partial->
                    if(_captionGeneration.value.token==token)_captionGeneration.value=_captionGeneration.value.copy(result=partial)
                })
                if(_captionGeneration.value.token==token)_captionGeneration.value=_captionGeneration.value.copy(result=result,status="Ready")
            }catch(timeout:TimeoutCancellationException) {if(_captionGeneration.value.token==token)_captionGeneration.value=_captionGeneration.value.copy(error="Caption generation timed out. Try again.")}
            catch(cancelled:CancellationException){throw cancelled}
            catch(error:LinkageError) {if(_captionGeneration.value.token==token)_captionGeneration.value=_captionGeneration.value.copy(error="The caption engine could not start on this device")}
            catch(error:Exception) {if(_captionGeneration.value.token==token)_captionGeneration.value=_captionGeneration.value.copy(error=error.message?:"Caption generation failed")}
            finally {if(_captionGeneration.value.token==token)_captionGeneration.value=_captionGeneration.value.copy(running=false)}
        }
    }
    fun cancelCaptions(){captionJob?.cancel();captionJob=null;_captionGeneration.value=CaptionGeneration()}
    fun applyCaptions(cues:List<CaptionCue>,style:CaptionStyle,replace:Boolean):Boolean {
        val draft=_captionGeneration.value;val source=draft.source?:return false
        val project=projectState.value;val latest=project.tracks.flatMap {it.clips}.firstOrNull {it.id==source.id}
        if(project.id!=draft.projectId||latest==null||latest.assetId!=source.assetId||latest.trimRange!=source.trimRange||
            latest.speedMultiplier!=source.speedMultiplier||latest.settings.reverse!=source.settings.reverse) {
            _captionGeneration.value=draft.copy(error="The video changed. Generate captions again.");return false
        }
        pause()
        val result=engine.addAutoCaptions(source.id,cues,style,replace)
        if(result.isFailure){_captionGeneration.value=draft.copy(error=result.exceptionOrNull()?.message);return false}
        projectState.value.tracks.flatMap {it.clips}.lastOrNull {it.parentClipId==source.id&&it.captionBatchId!=null}?.let {selectClip(it.id);seekPlayhead(it.placement.timelineIn)}
        cancelCaptions();return true
    }
    fun toggleRippleMode() {
        _rippleMode.value = when (_rippleMode.value) {
            RippleMode.Independent -> RippleMode.RippleTrack
            RippleMode.RippleTrack -> RippleMode.RippleAll
            RippleMode.RippleAll -> RippleMode.Independent
        }
    }
    fun trimClipOut(id: String, time: TimeRational) { mediaPipeline.pause(); apply(engine.trimClipOut(id, time, _rippleMode.value)) }
    fun trimClipIn(id: String, time: TimeRational) { mediaPipeline.pause(); apply(engine.trimClipIn(id, time, _rippleMode.value)) }
    fun splitClip(id: String, time: TimeRational) { mediaPipeline.pause(); apply(engine.splitClip(id, time)) }
    fun removeClip(id: String) { mediaPipeline.pause(); apply(engine.removeClip(id, _rippleMode.value)) }
    fun toggleTrackLock(id: String) {
        if(id == "subtitles") {
            val tracks = projectState.value.tracks.filter { it.trackType == TrackType.Text && it.clips.any { c -> c.captionBatchId != null } }
            tracks.forEach { apply(engine.setTrackLocked(it.id)) }
        } else {
            apply(engine.setTrackLocked(id))
        }
    }
    fun toggleTrackMute(id: String) {
        if(id == "subtitles") {
            val tracks = projectState.value.tracks.filter { it.trackType == TrackType.Text && it.clips.any { c -> c.captionBatchId != null } }
            tracks.forEach { apply(engine.setTrackMuted(it.id)) }
        } else {
            apply(engine.setTrackMuted(id))
        }
    }

    fun applySubtitleStyleToAll(sourceClipId: String, newSettings: ClipSettings? = null): Boolean {
        val project = projectState.value
        val sourceClip = project.tracks.flatMap { it.clips }.firstOrNull { it.id == sourceClipId } ?: return false
        val s = newSettings ?: sourceClip.settings
        val subtitles = project.tracks.flatMap { it.clips }.filter { it.isTextLayer && it.captionBatchId != null && it.id != sourceClipId }
        if(subtitles.isEmpty()) return true
        var ok = true
        subtitles.forEach { target ->
            val updated = target.settings.copy(
                textAppearance = s.textAppearance,
                textColor = s.textColor,
                textSize = s.textSize,
                textBackground = s.textBackground,
                textX = s.textX,
                textY = s.textY,
                positionX = s.positionX,
                positionY = s.positionY,
                zoom = s.zoom,
                rotation = s.rotation
            )
            val res = engine.setSettings(target.id, updated)
            if(res.isFailure) ok = false
        }
        return ok
    }
    fun addTrack(type: TrackType) { apply(engine.addTrack(type)) }
    fun addAdjustmentLayer() { apply(engine.addAdjustmentLayer()) }
    fun addTextLayer(text:String):Boolean {
        mediaPipeline.pause()
        val project=projectState.value
        val before=project.tracks.flatMap {it.clips}.map {it.id}.toSet()
        val at=TimeRational.fromMicros(mediaPipeline.currentPositionUs.value)
        val selected=project.tracks.flatMap {it.clips}.firstOrNull {it.id==_selectedClipId.value}
        val videos=project.tracks.filter {it.trackType==TrackType.Video}.flatMap {it.clips}
        val parent=videos.firstOrNull {it.id==(selected?.parentClipId?:selected?.id)}
            ?:project.tracks.firstOrNull {it.id=="V1"}?.clips?.firstOrNull {it.contains(at)}
            ?:project.visibleVideoAt(at)
            ?:videos.firstOrNull {it.contains(at)}
            ?:videos.firstOrNull()
        if(parent==null){report(IllegalArgumentException("Select a video clip at the playhead to add text"));return false}
        val result=engine.addTextToClip(parent.id,text,at)
        apply(result)
        if(result.isSuccess)projectState.value.tracks.flatMap {it.clips}.firstOrNull {it.id !in before&&it.isTextLayer}?.let {
            selectClip(it.id);if(it.placement.timelineIn!=at)seekPlayhead(it.placement.timelineIn)
        }
        return result.isSuccess
    }
    fun updateSubtitleText(clipId: String, newText: String): Boolean {
        val clip = projectState.value.tracks.flatMap { it.clips }.firstOrNull { it.id == clipId } ?: return false
        val trimmed = newText.take(1000)
        val result = engine.setSettings(clipId, clip.settings.copy(text = trimmed))
        apply(result)
        return result.isSuccess
    }
    fun addSubtitleCue(text: String = "New Subtitle"): Boolean {
        mediaPipeline.pause()
        val at = TimeRational.fromMicros(mediaPipeline.currentPositionUs.value)
        val before = projectState.value.tracks.flatMap { it.clips }.map { it.id }.toSet()
        val result = engine.addSubtitleCue(at, text)
        apply(result)
        if (result.isSuccess) {
            projectState.value.tracks.flatMap { it.clips }.firstOrNull { it.id !in before && it.captionBatchId != null }?.let {
                selectClip(it.id)
                seekPlayhead(it.placement.timelineIn)
            }
        }
        return result.isSuccess
    }
    fun setTextTiming(id:String,start:TimeRational,duration:TimeRational):Boolean {
        mediaPipeline.pause();val result=engine.setTextTiming(id,start,duration);apply(result)
        if(result.isSuccess)seekPlayhead(start)
        return result.isSuccess
    }
    fun duplicateClip(id: String) { mediaPipeline.pause(); apply(engine.duplicateClip(id)) }
    fun removeTrack(id: String) { mediaPipeline.pause(); apply(engine.removeTrack(id)); clearMissingSelection() }
    fun removeSubtitles() { mediaPipeline.pause(); apply(engine.removeSubtitles()); clearMissingSelection() }
    fun duplicateTrack(id: String) { mediaPipeline.pause(); apply(engine.duplicateTrack(id)) }
    fun renameTrack(id: String, name: String) { apply(engine.renameTrack(id,name)) }
    fun configureClip(id: String, settings: ClipSettings, speed: Double, volume: Float, color:ColorGrade?=null, pausePlayback:Boolean=true, canvasSize:Pair<Int,Int>?=null): Boolean {
        if(pausePlayback) mediaPipeline.pause()
        val result = engine.configureClip(id,settings,speed,volume,_rippleMode.value,color,canvasSize)
        apply(result)
        return result.isSuccess
    }
    fun setPlaybackTools(proxies: Boolean, smart: Boolean) {
        if((smart&&!projectState.value.smartRenderCache)||(proxies&&!projectState.value.useProxies)) {
            mediaPipeline.pause();immediateCacheStart=true
            mediaCache.waiting("Starting preview cache…")
        }
        apply(engine.setPlaybackTools(proxies,smart))
        if (proxies) {
            projectState.value.assets.forEach { asset ->
                val cached = mediaCache.proxyFile(asset)
                if (cached != null && cached.exists() && cached.length() > 0) {
                    engine.updateProxy(asset.id, Uri.fromFile(cached).toString(), ProxyStatus.Ready)
                }
            }
        }
        syncPreview()
    }
    fun setAspectRatio(preset:String) {mediaPipeline.pause();apply(engine.setAspectRatio(preset))}
    fun retryCache() {mediaPipeline.pause();immediateCacheStart=true;cacheRevision.value++}
    fun setCacheBudget(bytes: Long) { mediaCache.budgetBytes = bytes; retryCache() }
    fun clearCache() {
        viewModelScope.launch {
            clearingCache.value = true
            try {
                cacheGate.withLock {
                    engine.setPlaybackTools(false,false)
                    mediaPipeline.pause()
                    mediaCache.clear()
                    projectState.value.assets.forEach { engine.updateProxy(it.id,null,ProxyStatus.None) }
                    syncPreview()
                }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { report(e) }
            finally { clearingCache.value = false }
        }
    }
    fun renameProject(id: String, name: String) { viewModelScope.launch { repository.renameProject(id,name).onFailure(::report) } }
    fun duplicateProject(id: String) { viewModelScope.launch { repository.duplicateProject(id).onFailure(::report) } }
    fun deleteProject(id: String) { viewModelScope.launch { repository.deleteProject(id).onFailure(::report) } }
    fun moveClip(id: String, trackId: String, time: TimeRational) {
        mediaPipeline.pause()
        apply(engine.moveClip(id, trackId, time))
    }
    fun extractAudio(id: String) { mediaPipeline.pause(); apply(engine.extractAudio(id)) }
    fun setColor(id: String, color: ColorGrade) { mediaPipeline.pause(); apply(engine.setColor(id, color)) }
    fun setAiSubjectMask(clipId: String, mask: AiSubjectMaskSettings) {
        val clip = projectState.value.tracks.flatMap { it.clips }.firstOrNull { it.id == clipId } ?: return
        mediaPipeline.pause()
        apply(engine.setSettings(clipId, clip.settings.copy(aiSubjectMask = mask)))
    }
    fun setAiSmartMask(clipId: String, mask: AiSmartMaskSettings) {
        val clip = projectState.value.tracks.flatMap { it.clips }.firstOrNull { it.id == clipId } ?: return
        mediaPipeline.pause()
        apply(engine.setSettings(clipId, clip.settings.copy(aiSmartMask = mask)))
    }
    fun autoReframeToVertical(clipId: String) {
        val clip = projectState.value.tracks.flatMap { it.clips }.firstOrNull { it.id == clipId } ?: return
        val duration = clip.trimRange.duration().toSeconds()
        val reframeKeys = listOf(
            CurveKey(0.0, 0f, CurveInterpolation.Bezier, outX = 0.4f, inX = 0.6f),
            CurveKey(duration * 0.33, -0.12f, CurveInterpolation.Bezier, outX = 0.4f, inX = 0.6f),
            CurveKey(duration * 0.66, 0.08f, CurveInterpolation.Bezier, outX = 0.4f, inX = 0.6f),
            CurveKey(duration, 0f, CurveInterpolation.Bezier, outX = 0.4f, inX = 0.6f)
        )
        val anims = clip.settings.animation.filterNot { it.property == AnimatedProperty.PositionX || it.property == AnimatedProperty.Zoom } +
            AnimationCurve(AnimatedProperty.PositionX, reframeKeys) +
            AnimationCurve(AnimatedProperty.Zoom, listOf(CurveKey(0.0, 1.78f, CurveInterpolation.Hold)))
        mediaPipeline.pause()
        apply(engine.setSettings(clipId, clip.settings.copy(animation = anims, zoom = 1.78f)))
    }
    fun attachTrackedMotion(clipId: String, curves: List<AnimationCurve>) {
        val clip = projectState.value.tracks.flatMap { it.clips }.firstOrNull { it.id == clipId } ?: return
        val existing = clip.settings.animation.filterNot { a -> curves.any { c -> c.property == a.property } }
        mediaPipeline.pause()
        apply(engine.setSettings(clipId, clip.settings.copy(animation = existing + curves)))
    }
    fun seekPlayhead(time: TimeRational) {
        engine.setPlayhead(time)
        mediaPipeline.syncPlaybackAt(projectState.value.playheadPosition)
    }
    fun beginScrub() {scrubbing.value=true;mediaPipeline.beginScrub()}
    fun scrubTo(time:TimeRational) {
        engine.setPlayhead(time)
        mediaPipeline.requestScrub(projectState.value.playheadPosition)
    }
    fun endScrub() {mediaPipeline.endScrub();scrubbing.value=false}
    fun togglePlayPause() { if (!_preparingPlayback.value&&!_captionGeneration.value.running) mediaPipeline.togglePlayPause() }
    fun pause() { mediaPipeline.pause() }
    fun stepFrames(delta: Int) {
        mediaPipeline.pause()
        seekPlayhead(projectState.value.playheadPosition + TimeRational.fromSeconds(delta / projectState.value.frameRate))
    }
    fun undo() { mediaPipeline.pause(); engine.undo(); clearMissingSelection() }
    fun redo() { mediaPipeline.pause(); engine.redo(); clearMissingSelection() }
    private fun clearMissingSelection() {
        if (projectState.value.tracks.none { t -> t.clips.any { it.id == _selectedClipId.value } }) _selectedClipId.value = null
    }

    fun prepareExport(config: ExportConfiguration): Boolean = try {
        projectState.value.exportPlan()
        projectState.value.audioExportPlans()
        config.encodingError()?.let { error(it) }
        pendingExport = projectState.value to config
        mediaPipeline.pause()
        true
    } catch (e: Exception) { report(e); false }

    fun exportTo(uri: Uri?) {
        val request = pendingExport
        pendingExport = null
        if (uri == null || request == null) return
        viewModelScope.launch { exporter.exportProject(request.first, request.second, uri) }
    }
    fun cancelExport() { exporter.cancelExport() }

    override fun onCleared() {
        cancelBeatScan();cancelCaptions()
        exporter.cancelExport()
        mediaPipeline.release()
        super.onCleared()
    }
}
