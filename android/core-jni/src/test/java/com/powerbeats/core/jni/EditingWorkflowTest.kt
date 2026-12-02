package com.powerbeats.core.jni

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class EditingWorkflowTest {
    @Test fun futuristicLibraryCanBeFilteredSearchedAndSavedAsRealFontIds() {
        assertEquals(24,TextFonts.futuristic.size)
        assertEquals(44,TextFonts.builtIn.size)
        assertEquals(TextFonts.builtIn.size,TextFonts.builtIn.distinct().size)
        assertTrue(TextFonts.matches("Orbitron","Orbitron","Futuristic"," ORBIT "))
        assertFalse(TextFonts.matches("Orbitron","Orbitron","Հայերեն",""))
        assertTrue(TextFonts.matches("Noto Serif Armenian","Noto Serif Armenian","Հայերեն","serif"))
        assertTrue(TextFonts.matches("Inter","Inter","Modern",""))
        assertTrue(TextFonts.matches("Cormorant Garamond","Cormorant Garamond","Serif","commourand"))
        assertTrue(TextFonts.matches("DM Mono","DM Mono","Mono","mono"))
        assertTrue(TextFonts.matches("Playfair Display","Playfair Display","Serif","playfair"))
        assertTrue(TextFonts.matches("custom:"+"a".repeat(64),"My Future Font","Imported","future"))
        val e=engine();e.add(0.0,8.0)
        for(font in TextFonts.futuristic) {
            e.setSettings(e.clip().id,ClipSettings(text="PowerBeats",textAppearance=TextAppearance(font=font))).getOrThrow()
            assertEquals(font,Gson().fromJson(Gson().toJson(e.clip().settings),ClipSettings::class.java).textAppearance.font)
        }
    }

    @Test fun advancedShadowGeometryScalesPredictablyAndPreservesLegacyDefaults() {
        val legacy=TextShadowSettings()
        assertEquals(4f,legacy.offset(100f).first,.0001f)
        assertEquals(6f,legacy.offset(100f).second,.0001f)
        val down=legacy.copy(distance=.25f,angle=90f)
        assertEquals(0f,down.offset(200f).first,.0001f);assertEquals(50f,down.offset(200f).second,.0001f)
        assertEquals(-50f,down.copy(angle=-90f).offset(200f).second,.0001f)
        assertEquals(-50f,down.copy(angle=180f).offset(200f).first,.0001f)
        val preview=down.offset(320f);val export=down.offset(1920f)
        assertEquals(preview.second*6,export.second,.0001f)
        assertEquals(legacy,Gson().fromJson("{\"shadow\":true}",TextAppearance::class.java).shadowSettings)
    }

    @Test fun advancedShadowSettingsPersistUndoAndRejectInvalidControls() {
        val e=engine();e.add(0.0,8.0);val id=e.clip().id
        val shadow=TextShadowSettings(color=0xFF57DFFF.toInt(),opacity=.55f,blur=.4f,distance=.3f,angle=135f,spread=.12f)
        val settings=ClipSettings(text="Future",textAppearance=TextAppearance(font="Orbitron",shadow=true,shadowSettings=shadow))
        e.setSettings(id,settings).getOrThrow()
        val saved=Gson().fromJson(Gson().toJson(e.projectFlow.value),Project::class.java)
        assertEquals(shadow,saved.tracks.flatMap {it.clips}.single().settings.textAppearance.shadowSettings)
        assertEquals(ClipSettings().audioProcessingSettings(),settings.audioProcessingSettings())
        e.undo();assertEquals(TextAppearance(),e.clip().settings.textAppearance)
        for(bad in listOf(shadow.copy(opacity=Float.NaN),shadow.copy(opacity=1.1f),shadow.copy(blur=-.01f),
                shadow.copy(blur=Float.POSITIVE_INFINITY),shadow.copy(distance=2.1f),shadow.copy(angle=181f),shadow.copy(spread=.51f)))
            assertTrue(e.setSettings(id,settings.copy(textAppearance=settings.textAppearance.copy(shadowSettings=bad))).isFailure)
        assertEquals(TextAppearance(),e.clip().settings.textAppearance)
    }

    @Test fun normalVideoRevealsTheBackgroundOutsideItsActualTransformedBounds() {
        val background=asset("background",8.0)
        val foreground=asset("portrait",8.0).copy(width=1080,height=1920)
        fun clip(id:String,track:String,assetId:String)=Clip(id,id,assetId,ClipPlacement(track,time(0.0),time(8.0)),TrimRange(time(0.0),time(8.0)))
        val lower=clip("back","V1",background.id);val top=clip("front","V2",foreground.id)
        val project=Project("p","Normal layers",width=1920,height=1080,assets=listOf(background,foreground),
            tracks=listOf(Track("V2","Top",TrackType.Video,clips=listOf(top)),Track("V1","Back",TrackType.Video,clips=listOf(lower))))
        assertEquals(listOf("back","front"),project.videoStackAt(time(1.0)).layers.map {it.clip.id})
        assertTrue(project.videoStackAt(time(1.0)).requiresBlendComposition())
        val fill=project.copy(tracks=project.tracks.map {track->track.copy(clips=track.clips.map {if(it.id==top.id)it.copy(settings=it.settings.copy(zoom=4f))else it})})
        assertEquals(listOf("front"),fill.videoStackAt(time(1.0)).layers.map {it.clip.id})
        assertTrue(fill.requiresSoftwarePreviewAt(time(1.0)))
        assertTrue(fill.requiresBlendCompositionAt(time(1.0)))
        assertEquals(2,fill.overlappingVideoClipsAt(time(1.0)))
        val moved=fill.copy(tracks=fill.tracks.map {track->track.copy(clips=track.clips.map {if(it.id==top.id)it.copy(settings=it.settings.copy(positionX=2f))else it})})
        assertEquals(2,moved.videoStackAt(time(1.0)).layers.count {it.type==TrackType.Video})
    }

    @Test fun blendModesMatchReferenceColorsAndRespectTransparentEdges() {
        val back=0xFF804020.toInt();val front=0xFF4080C0.toInt()
        assertEquals(0xFF202018.toInt(),blendArgb(back,front,LayerBlendMode.Multiply))
        assertEquals(0xFFA0A0C8.toInt(),blendArgb(back,front,LayerBlendMode.Screen))
        assertEquals(0xFF4040A0.toInt(),blendArgb(back,front,LayerBlendMode.Difference))
        assertEquals(0xFF8080B0.toInt(),blendArgb(back,front,LayerBlendMode.Exclusion))
        assertEquals(0xFF606070.toInt(),blendArgb(back,front,LayerBlendMode.Normal,.5f))
        assertEquals(0xFF80007F.toInt(),blendArgb(0xFF0000FF.toInt(),0x80FF0000.toInt(),LayerBlendMode.Normal))
        for(mode in LayerBlendMode.entries) {
            assertEquals(back,blendArgb(back,0x004080C0,mode))
            assertEquals(back,blendArgb(back,front,mode,0f))
            assertEquals(0x804080C0.toInt(),blendArgb(0,0x804080C0.toInt(),mode))
        }
        assertEquals(0xFFFFFFFF.toInt(),blendArgb(0xFFFFFFFF.toInt(),0xFFFFFFFF.toInt(),LayerBlendMode.ColorDodge))
        assertEquals(0xFF000000.toInt(),blendArgb(0xFF000000.toInt(),0xFF000000.toInt(),LayerBlendMode.ColorBurn))
    }

    @Test fun blendStackRetainsBackgroundVideoCaptionsAndScopedAdjustmentsForExport() {
        val a=asset("bottom",8.0);val b=asset("top",8.0)
        val lower=Clip("lower","Lower",a.id,ClipPlacement("V1",time(0.0),time(8.0)),TrimRange(time(0.0),time(8.0)))
        val upper=Clip("upper","Upper",b.id,ClipPlacement("V2",time(2.0),time(6.0)),TrimRange(time(0.0),time(4.0)),settings=ClipSettings(blendMode=LayerBlendMode.Screen))
        val adjustment=Clip("grade","Grade","",ClipPlacement("J",time(2.0),time(6.0)),TrimRange(time(0.0),time(4.0)),
            settings=ClipSettings(blendMode=LayerBlendMode.SoftLight,blendOpacity=.35f))
        val text=Clip("caption","Caption",TEXT_LAYER_ASSET,ClipPlacement("T",time(1.0),time(7.0)),TrimRange(time(0.0),time(6.0)),
            settings=ClipSettings(text="Հայերեն",textAppearance=TextAppearance(font="Noto Serif Armenian")),parentClipId=lower.id)
        val project=Project("p","Blend",assets=listOf(a,b),tracks=listOf(Track("T","Text",TrackType.Text,clips=listOf(text)),
            Track("V2","Top",TrackType.Video,clips=listOf(upper)),Track("J","Grade",TrackType.Adjustment,clips=listOf(adjustment)),Track("V1","Bottom",TrackType.Video,clips=listOf(lower))))
        val stack=project.videoStackAt(time(3.0))
        assertEquals(listOf("lower","caption","grade","upper"),stack.layers.map {it.clip.id})
        assertTrue(stack.requiresBlendComposition());assertTrue(stack.requiresSoftwarePreview())
        assertEquals(listOf(text),project.textLayersAt(time(3.0)))
        val segment=project.exportPlan().filterIsInstance<ExportSegment.Video>().first {it.clip.placement.timelineIn==time(2.0)}
        assertEquals(stack.layers.map {it.clip.id},segment.layers.map {it.clip.id})
        assertEquals(setOf("bottom","top"),segment.layerAssets.map {it.id}.toSet())
        assertTrue(segment.layers.all {it.clip.placement.timelineIn==time(2.0)&&it.clip.placement.timelineOut==time(6.0)})
        val opaque=project.copy(tracks=project.tracks.map {t->t.copy(clips=t.clips.map {if(it.id==upper.id)it.copy(settings=ClipSettings())else it})})
        assertEquals(listOf("upper"),opaque.videoStackAt(time(3.0)).layers.map {it.clip.id})
        assertFalse(opaque.videoStackAt(time(3.0)).requiresBlendComposition())
        assertTrue(opaque.textLayersAt(time(3.0)).isEmpty())
        assertEquals(2,project.audioExportPlans().size)
    }

    @Test fun layerSettingsAndFontsPersistUndoAndKeepPcmCacheIndependent() {
        val e=engine();e.add(0.0,8.0);val id=e.clip().id
        val settings=ClipSettings(blendMode=LayerBlendMode.Overlay,blendOpacity=.4f,
            text="Հայերեն",textAppearance=TextAppearance(font="Noto Sans Armenian"))
        e.setSettings(id,settings).getOrThrow()
        val saved=Gson().fromJson(Gson().toJson(e.projectFlow.value),Project::class.java).tracks.flatMap {it.clips}.single()
        assertEquals(settings,saved.settings)
        assertEquals(ClipSettings().audioProcessingSettings(),settings.audioProcessingSettings())
        assertTrue(e.clip().settings.requiresSoftwarePreview())
        e.undo();assertEquals(ClipSettings(),e.clip().settings)
        for(font in TextFonts.builtIn)assertTrue(e.setSettings(id,ClipSettings(textAppearance=TextAppearance(font=font))).isSuccess)
        assertTrue(e.setSettings(id,ClipSettings(textAppearance=TextAppearance(font="custom:"+"a".repeat(64)))).isSuccess)
        assertTrue(e.setSettings(id,ClipSettings(textAppearance=TextAppearance(font="custom:../../font.ttf"))).isFailure)
        assertTrue(e.setSettings(id,settings.copy(blendOpacity=Float.NaN)).isFailure)
        assertTrue(e.setSettings(id,settings.copy(blendOpacity=1.1f)).isFailure)
        assertEquals(LayerBlendMode.Normal,Gson().fromJson("{}",ClipSettings::class.java).blendMode)
        assertEquals(1f,Gson().fromJson("{}",ClipSettings::class.java).blendOpacity,0f)
    }

    @Test fun normalTextOpacityStaysLightweightAndTextBlendsUseARealDestination() {
        val e=engine();e.add(0.0,8.0);val video=e.clip()
        e.addTextToClip(video.id,"Blend me",time(1.0)).getOrThrow()
        val text=e.projectFlow.value.textLayersAt(time(2.0)).single()
        e.setSettings(text.id,text.settings.copy(blendOpacity=.5f)).getOrThrow()
        assertFalse(e.projectFlow.value.videoStackAt(time(2.0)).requiresBlendComposition())
        assertFalse(e.projectFlow.value.videoStackAt(time(2.0)).requiresSoftwarePreview())
        e.setSettings(text.id,text.settings.copy(blendMode=LayerBlendMode.Difference)).getOrThrow()
        assertTrue(e.projectFlow.value.videoStackAt(time(2.0)).requiresBlendComposition())
        assertTrue(e.projectFlow.value.videoStackAt(time(2.0)).requiresSoftwarePreview())
    }

    @Test fun audioEffectsPersistWithoutRequestingVideoOrRebuildingProcessedPcm() {
        val e=engine();e.add(0.0,8.0);val clip=e.clip()
        val fx=AudioEffectsSettings(highPassEnabled=true,highPassHz=120f,lowPassEnabled=true,lowPassHz=9500f,
            echoEnabled=true,echoDelayMs=320f,reverbEnabled=true,reverbRoomSize=.8f)
        val settings=ClipSettings(audioEffects=fx)
        e.setSettings(clip.id,settings).getOrThrow()
        val restored=Gson().fromJson(Gson().toJson(e.projectFlow.value),Project::class.java).tracks.flatMap {it.clips}.first {it.id==clip.id}
        assertEquals(fx,restored.settings.audioEffects)
        assertFalse(settings.requiresFrameRendering());assertFalse(settings.requiresSoftwarePreview())
        assertEquals(ClipSettings().audioProcessingSettings(),settings.audioProcessingSettings())
        assertEquals(AudioEffectsSettings(),Gson().fromJson("{}",ClipSettings::class.java).audioEffects)
        assertTrue(e.setSettings(clip.id,settings.copy(audioEffects=fx.copy(echoFeedback=Float.NaN))).isFailure)
        assertTrue(e.setSettings(clip.id,settings.copy(audioEffects=fx.copy(highPassHz=12000f))).isFailure)
        assertTrue(e.setSettings(clip.id,settings.copy(audioEffects=fx.copy(reverbDecaySeconds=Float.POSITIVE_INFINITY))).isFailure)
        assertEquals(fx,e.clip().settings.audioEffects)
        e.extractAudio(clip.id).getOrThrow()
        assertEquals(fx,e.projectFlow.value.tracks.flatMap {it.clips}.first {it.extractedFromClipId==clip.id}.settings.audioEffects)
    }

    @Test fun audioFiltersAttenuateTheirStopBandsAndBypassIsExact() {
        val rate=16000
        fun level(settings:AudioEffectsSettings,hz:Double):Double {
            val samples=FloatArray(rate){(.2*kotlin.math.sin(2*Math.PI*hz*it/rate)).toFloat()}
            AudioEffectDsp(rate,1).apply {configure(settings);process(samples)}
            return kotlin.math.sqrt(samples.drop(rate/2).sumOf {it.toDouble()*it}/(rate/2))
        }
        val high=AudioEffectsSettings(highPassEnabled=true,highPassHz=1000f)
        val low=AudioEffectsSettings(lowPassEnabled=true,lowPassHz=1000f)
        assertTrue(level(high,50.0)<level(high,3000.0)*.02)
        assertTrue(level(low,5000.0)<level(low,100.0)*.05)
        assertTrue(level(low.copy(filterSlopeDb=24),5000.0)<level(low,5000.0))
        val samples=floatArrayOf(-1f,-.125f,0f,.75f);val expected=samples.copyOf()
        AudioEffectDsp(rate,1).apply {configure(high.copy(bypass=true));process(samples)}
        assertArrayEquals(expected,samples,0f)
    }

    @Test fun echoHasTheRequestedDelayFeedbackAndIndependentChannelsAcrossBlocks() {
        val rate=8000;val frames=4000
        val settings=AudioEffectsSettings(echoEnabled=true,echoDelayMs=200f,echoFeedback=.5f,echoMix=.5f)
        val input=FloatArray(frames*2).apply {this[0]=.8f}
        val whole=input.copyOf();AudioEffectDsp(rate,2).apply {configure(settings);process(whole)}
        assertEquals(.4f,whole[0],.00001f)
        assertEquals(.4f,whole[1600*2],.00001f)
        assertEquals(.2f,whole[3200*2],.00001f)
        assertTrue((0 until frames).all {whole[it*2+1]==0f})
        val streaming=AudioEffectDsp(rate,2).apply {configure(settings)}
        val chunks=input.toList().chunked(274).flatMap {chunk->chunk.toFloatArray().also {streaming.process(it)}.toList()}.toFloatArray()
        assertArrayEquals(whole,chunks,0f)
        streaming.reset()
        val silence=FloatArray(4000);streaming.process(silence)
        assertTrue(silence.all {it==0f})
    }

    @Test fun reverbProducesAStableDecayingTailAndKeepsPcmWithinBounds() {
        val rate=8000
        val signal=FloatArray(rate*4).apply {this[0]=.8f}
        val settings=AudioEffectsSettings(reverbEnabled=true,reverbPreDelayMs=30f,reverbMix=1f,reverbDecaySeconds=1f)
        AudioEffectDsp(rate,1).apply {configure(settings);process(signal)}
        assertTrue(signal.take(240).all {it==0f})
        fun energy(from:Int,to:Int)=signal.sliceArray(from until to).sumOf {it.toDouble()*it}
        assertTrue(energy(240,8000)>0)
        assertTrue(energy(16000,24000)<energy(240,8000)*.1)
        assertTrue(signal.all {it.isFinite()&&it in -1f..1f})
        val extreme=FloatArray(32000){1f}
        AudioEffectDsp(rate,1).apply {configure(settings.copy(echoEnabled=true,echoFeedback=.9f,echoMix=1f,reverbDecaySeconds=6f));process(extreme)}
        assertTrue(extreme.all {it.isFinite()&&it in -1f..1f})
    }

    @Test fun detectedBeatMarksFollowSourceTimingAndDoNotInvalidateRenderedMedia() {
        val e=engine();e.add(0.0,8.0);val original=e.clip();val before=e.projectFlow.value.renderFingerprint()
        e.setBeatAnalysis(original.id,BeatAnalysis(listOf(1.0,2.0,3.0,6.0),120f)).getOrThrow()
        assertEquals(before,e.projectFlow.value.renderFingerprint())
        e.moveClip(original.id,"V1",time(4.0)).getOrThrow()
        assertEquals(listOf(5.0,6.0,7.0,10.0),e.clip().beatTimelineSeconds())
        e.setSpeed(original.id,2.0).getOrThrow()
        assertEquals(listOf(4.5,5.0,5.5,7.0),e.clip().beatTimelineSeconds())
        e.setSettings(original.id,e.clip().settings.copy(reverse=true)).getOrThrow()
        assertEquals(listOf(5.0,6.5,7.0,7.5),e.clip().beatTimelineSeconds())
        e.setBeatAnalysis(original.id,null).getOrThrow();assertTrue(e.clip().beatTimelineSeconds().isEmpty())
        e.undo();assertEquals(4,e.clip().beatTimelineSeconds().size)
        val saved=Gson().fromJson(Gson().toJson(e.projectFlow.value),Project::class.java)
        assertEquals(e.clip().beatAnalysis,saved.tracks.flatMap {it.clips}.single().beatAnalysis)
        assertTrue(e.setBeatAnalysis(original.id,BeatAnalysis(listOf(2.0,1.0))).isFailure)
        assertTrue(e.setBeatAnalysis(original.id,BeatAnalysis(listOf(Double.NaN))).isFailure)
    }

    @Test fun beatDetectionFindsPercussionAndDoesNotInventASilentTempo() {
        val rate=11025;val detector=AudioBeatDetector(rate);val random=java.util.Random(8)
        val expected=(1..14).map {it*.5}
        for(i in 0 until rate*8) {
            val t=i.toDouble()/rate;val beat=expected.lastOrNull {it<=t}
            val age=if(beat==null)1.0 else t-beat
            val signal=if(age<.045)(random.nextDouble()*2-1)*kotlin.math.exp(-age*85)*.65 else 0.0
            detector.accept(signal.toFloat())
        }
        val result=detector.finish()
        assertTrue("Detected ${result.seconds}",expected.count {time->result.seconds.any {kotlin.math.abs(it-time)<.065}}>=13)
        assertNotNull(result.bpm);assertEquals(120f,result.bpm!!,3f)
        assertTrue(detector.finish(.9f).seconds.size>=detector.finish(.1f).seconds.size)
        val silence=AudioBeatDetector(rate);repeat(rate*2){silence.accept(0f)}
        assertTrue(silence.finish().seconds.isEmpty());assertNull(silence.finish().bpm)
    }

    @Test fun textCanMoveWithinItsParentAndKeepsItsAttachmentWhenTheParentMovesLater() {
        val e=engine();e.add(0.0,10.0);val id=e.clip().id
        e.addTextToClip(id,"Move me",time(2.0)).getOrThrow()
        val text=e.projectFlow.value.textLayersAt(time(3.0)).single()
        e.moveClip(text.id,text.placement.trackId,time(4.0)).getOrThrow()
        assertEquals(time(4.0),e.projectFlow.value.textLayersAt(time(4.0)).single().placement.timelineIn)
        e.moveClip(text.id,text.placement.trackId,time(99.0)).getOrThrow()
        assertEquals(time(5.0),e.projectFlow.value.textLayersAt(time(5.0)).single().placement.timelineIn)
        e.undo()
        e.moveClip(id,"V1",time(3.0)).getOrThrow()
        val followed=e.projectFlow.value.textLayersAt(time(7.0)).single()
        assertEquals(time(7.0),followed.placement.timelineIn);assertEquals(id,followed.parentClipId)
    }

    @Test fun attachedTextFollowsVideoMoveAndSurvivesSavingInTheUpperVideoRow() {
        val e=engine();e.add(0.0,8.0);val video=e.clip()
        e.addTextToClip(video.id,"Attached",time(2.0)).getOrThrow()
        var p=e.projectFlow.value;val text=p.tracks.first {it.isInlineTextStorage()}.clips.single()
        assertEquals(video.id,text.parentClipId)
        assertEquals(listOf("V2","V1","A1"),p.tracks.filterNot {it.isInlineTextStorage()}.map {it.id})
        assertEquals(listOf(text.id),p.inlineTextFor(p.tracks.first {it.id=="V1"}).map {it.id})
        e.moveClip(video.id,"V1",time(3.0)).getOrThrow();p=e.projectFlow.value
        val moved=p.tracks.first {it.isInlineTextStorage()}.clips.single()
        assertEquals(time(5.0),moved.placement.timelineIn);assertEquals(time(10.0),moved.placement.timelineOut)
        val saved=Gson().fromJson(Gson().toJson(p),Project::class.java)
        assertEquals(video.id,saved.textLayersAt(time(6.0)).single().parentClipId)
        e.undo();assertEquals(text,e.projectFlow.value.textLayersAt(time(3.0)).single())
    }

    @Test fun attachedTextIsClippedByItsVideoAndDoesNotCreateABlackTail() {
        val e=engine();e.add(0.0,8.0);val video=e.clip()
        e.addTextToClip(video.id,"Title",time(2.0)).getOrThrow()
        e.trimClipOut(video.id,time(4.0)).getOrThrow()
        val p=e.projectFlow.value
        assertEquals(time(4.0),p.duration())
        assertTrue(p.textLayersAt(time(4.5)).isEmpty())
        val shown=p.inlineTextFor(p.tracks.first {it.id=="V1"}).single()
        assertEquals(time(2.0),shown.placement.timelineIn);assertEquals(time(4.0),shown.placement.timelineOut)
        assertEquals(4_000_000L,p.exportPlan().sumOf {when(it){is ExportSegment.Video->it.clip.duration().toMicros();is ExportSegment.Gap->it.durationUs}})
        e.removeClip(video.id).getOrThrow()
        assertTrue(e.projectFlow.value.tracks.flatMap {it.clips}.isEmpty())
        e.undo();assertTrue(e.projectFlow.value.textLayersAt(time(3.0)).isNotEmpty())
    }

    @Test fun splittingAndDuplicatingVideoPreserveAttachedTextAndCurveTime() {
        val e=engine();e.add(0.0,8.0);val id=e.clip().id
        e.addTextToClip(id,"Title",time(2.0)).getOrThrow()
        val text=e.projectFlow.value.textLayersAt(time(3.0)).single()
        e.setSettings(text.id,text.settings.copy(animation=listOf(AnimationCurve(AnimatedProperty.Zoom,
            listOf(CurveKey(0.0,1f,CurveInterpolation.Linear),CurveKey(5.0,2f)))))).getOrThrow()
        e.splitClip(id,time(4.0)).getOrThrow()
        var p=e.projectFlow.value
        val right=p.tracks.first {it.id=="V1"}.clips.last()
        assertEquals(id,p.textLayersAt(time(3.0)).single().parentClipId)
        val rightText=p.textLayersAt(time(5.0)).single()
        assertEquals(right.id,rightText.parentClipId)
        assertEquals(1.6f,rightText.settings.animated(AnimatedProperty.Zoom,1.0,1f),.0001f)
        e.duplicateClip(right.id).getOrThrow();p=e.projectFlow.value
        val copy=p.tracks.first {it.id=="V1"}.clips.last()
        assertEquals(copy.id,p.textLayersAt(time(9.0)).single().parentClipId)
    }

    @Test fun videoSpeedRetimesItsTextAndDeletingTextNeverRipplesTheVideo() {
        val e=engine();e.add(0.0,8.0);val id=e.clip().id
        e.addTextToClip(id,"Title",time(2.0)).getOrThrow()
        e.setSpeed(id,2.0).getOrThrow()
        val p=e.projectFlow.value;val text=p.textLayersAt(time(1.5)).single()
        assertEquals(time(1.0),text.placement.timelineIn);assertEquals(time(3.5),text.placement.timelineOut)
        val before=p.tracks.first {it.id=="V1"}
        e.removeClip(text.id,RippleMode.RippleAll).getOrThrow()
        assertEquals(before,e.projectFlow.value.tracks.first {it.id=="V1"})
        val other=engine();other.add(0.0,8.0);val parent=other.clip().id
        other.addTextToClip(parent,"Keep time",time(2.0)).getOrThrow()
        other.add(0.0,1.0,"A1")
        val audio=other.projectFlow.value.tracks.first {it.id=="A1"}.clips.single()
        other.removeClip(audio.id,RippleMode.RippleAll).getOrThrow()
        assertEquals(time(2.0),other.projectFlow.value.textLayersAt(time(3.0)).single().placement.timelineIn)
    }

    @Test fun attachedTextObeysVideoTrackLocksAndCannotBeTimedOutsideItsParent() {
        val e=engine();e.add(0.0,8.0);val id=e.clip().id
        e.addTextToClip(id,"One",time(2.0)).getOrThrow();e.addTextToClip(id,"Two",time(2.0)).getOrThrow()
        val p=e.projectFlow.value;assertEquals(2,p.textLayersAt(time(3.0)).size)
        val text=p.textLayersAt(time(3.0)).first()
        assertTrue(e.setTextTiming(text.id,time(7.0),time(3.0)).isFailure)
        e.setTrackLocked("V1").getOrThrow()
        assertTrue(e.setSettings(text.id,text.settings.copy(text="No")).isFailure)
        assertTrue(e.addTextToClip(id,"No",time(3.0)).isFailure)
    }

    @Test fun legacyTextAttachesToV1AndCoveredParentDoesNotLeakTextOverAnUpperVideo() {
        val e=engine();e.add(0.0,8.0);val id=e.clip().id
        e.addTextLayer("Legacy",time(2.0)).getOrThrow()
        e.initEngine(e.projectFlow.value)
        assertEquals(id,e.projectFlow.value.textLayersAt(time(3.0)).single().parentClipId)
        e.addTrack(TrackType.Video).getOrThrow()
        e.addClip("V2",asset("upper",2.0),time(3.0)).getOrThrow()
        assertTrue(e.projectFlow.value.textLayersAt(time(3.5)).isEmpty())
        assertEquals(id,e.projectFlow.value.textLayersAt(time(5.5)).single().parentClipId)
    }

    @Test fun textIsAnIndependentTimedLayerAndKeepsUnderlyingVideoAndAudio() {
        val e=engine();e.add(0.0,8.0);val original=e.clip()
        e.addTextLayer("Բարեւ PowerBeats",time(3.0)).getOrThrow()
        val p=e.projectFlow.value;val text=p.tracks.first().clips.single()
        assertEquals(TrackType.Text,p.tracks.first().trackType)
        assertTrue(text.isTextLayer);assertEquals(time(3.0),text.placement.timelineIn)
        assertEquals(time(8.0),text.placement.timelineOut)
        assertEquals(original,p.tracks.first {it.id=="V1"}.clips.single())
        assertTrue(p.textLayersAt(time(2.0)).isEmpty())
        assertEquals(listOf(text),p.textLayersAt(time(3.0)))
        assertTrue(p.textLayersAt(time(8.0)).isEmpty())
        assertEquals(original.id,p.visibleVideoAt(time(4.0))?.id)
        assertEquals(listOf(original.id),p.audibleClipsAt(time(4.0)).map {it.second.id})
        assertFalse(p.videoStackAt(time(4.0)).requiresSoftwarePreview())
        assertTrue(p.videoStackAt(time(4.0)).requiresFrameRendering())
        val segments=p.exportPlan().map {it as ExportSegment.Video}
        assertEquals(2,segments.size)
        assertTrue(segments.first().adjustments.isEmpty())
        assertTrue(segments.last().adjustments.single().isTextLayer)
    }

    @Test fun textTimingTrimmingDuplicationAndUndoWorkWithoutAMediaAsset() {
        val e=engine();e.addTextLayer("Title",time(0.0)).getOrThrow()
        var text=e.projectFlow.value.tracks.first().clips.single()
        e.setTextTiming(text.id,time(1.0),time(3.0)).getOrThrow()
        e.trimClipOut(text.id,time(4.0)).getOrThrow()
        e.trimClipIn(text.id,time(1.0)).getOrThrow()
        text=e.projectFlow.value.tracks.first().clips.single()
        assertEquals(time(2.0),text.placement.timelineIn)
        assertEquals(time(5.0),text.placement.timelineOut)
        val gaps=e.projectFlow.value.exportPlan().map {it as ExportSegment.Gap}
        assertEquals(2,gaps.size);assertTrue(gaps.last().adjustments.single().isTextLayer)
        e.duplicateClip(text.id).getOrThrow()
        assertEquals(2,e.projectFlow.value.tracks.first().clips.size)
        e.removeClip(text.id).getOrThrow();e.undo()
        assertEquals(text,e.projectFlow.value.tracks.first().clips.first())
        e.setTrackLocked(text.placement.trackId).getOrThrow()
        assertTrue(e.setTextTiming(text.id,time(0.0),time(2.0)).isFailure)
        assertTrue(e.setSpeed(text.id,2.0).isFailure)
    }

    @Test fun advancedTextStyleAndAnimationPersistAndRejectInvalidTypography() {
        val e=engine();e.addTextLayer("Title").getOrThrow();val text=e.projectFlow.value.tracks.first().clips.single()
        val style=TextAppearance(font="Serif",bold=false,italic=true,alignment="Right",opacity=.7f,
            strokeWidth=.01f,shadow=true,letterSpacing=.04f,lineSpacing=.3f,backgroundColor=0x99FF4BC8.toInt())
        val s=text.settings.copy(text="New title",textAppearance=style,rotation=25f,
            animation=listOf(AnimationCurve(AnimatedProperty.TextOpacity,listOf(CurveKey(0.0,0f),CurveKey(1.0,1f)))))
        e.setSettings(text.id,s).getOrThrow()
        val saved=Gson().fromJson(Gson().toJson(e.projectFlow.value),Project::class.java)
        assertEquals(s,saved.tracks.first().clips.single().settings)
        assertEquals("New title",saved.tracks.first().clips.single().name)
        assertEquals(TextAppearance(),Gson().fromJson("{\"text\":\"Legacy\"}",ClipSettings::class.java).textAppearance)
        assertTrue(e.setSettings(text.id,s.copy(textAppearance=style.copy(opacity=Float.NaN))).isFailure)
        assertTrue(e.setSettings(text.id,s.copy(textAppearance=style.copy(strokeWidth=.06f))).isFailure)
    }

    @Test fun effectCardsSelectActualEffectsAndKeepUnrelatedClipEdits() {
        assertEquals(effectCards.size,effectCards.map {it.id}.distinct().size)
        assertEquals(VisualEffectType.entries.toSet(),effectCards.map {it.type}.toSet())
        val s=ClipSettings(text="keep",positionX=.2f,textAppearance=TextAppearance(shadow=true),
            animation=listOf(AnimationCurve(AnimatedProperty.Zoom,listOf(CurveKey(0.0,2f)))))
        effectCards.forEach {card->val applied=card.applyTo(s)
            assertTrue(card.matches(applied));assertEquals(s.text,applied.text)
            assertEquals(s.textAppearance,applied.textAppearance);assertEquals(s.animation,applied.animation)
        }
        val clear=effectCards.first().applyTo(s.copy(blur=8f,vignette=.6f,filter=VideoFilter.Sepia,
            activeEffect=VisualEffectSettings(VisualEffectType.ZoomBlur)))
        assertEquals(s,clear)
    }

    @Test fun addingKeyframesUsesThePlayheadAndPreservesExistingHandles() {
        val first=emptyList<CurveKey>().addingKeyframe(3.0,1.4f,1.0/120)
        assertEquals(listOf(CurveKey(3.0,1.4f)),first)
        val custom=first.single().copy(outValue=2f,inValue=.3f)
        val sameFrame=listOf(custom).addingKeyframe(3.004,1f,1.0/120)
        assertEquals(listOf(custom),sameFrame)
        val keys=listOf(CurveKey(2.0,0f,CurveInterpolation.Linear),CurveKey(6.0,1f))
        val added=keys.addingKeyframe(4.0,99f,1.0/120)
        assertEquals(listOf(2.0,4.0,6.0),added.map {it.seconds})
        assertEquals(.5f,added[1].value,.0001f)
    }

    @Test fun removingLastKeyPersistsWithoutRemovingOtherAnimationChannelsAndCanUndo() {
        val e=engine();e.add(0.0);val id=e.clip().id
        val other=AnimationCurve(AnimatedProperty.Volume,listOf(CurveKey(0.0,.7f),CurveKey(4.0,1f)))
        val before=ClipSettings(positionX=.25f,animation=listOf(other))
            .withAnimationKeys(AnimatedProperty.PositionX,listOf(CurveKey(1.0,.4f)))
        e.setSettings(id,before).getOrThrow()
        e.setSettings(id,before.withAnimationKeys(AnimatedProperty.PositionX,emptyList())).getOrThrow()
        val saved=Gson().fromJson(Gson().toJson(e.projectFlow.value),Project::class.java)
        val settings=saved.tracks.first().clips.first().settings
        assertEquals(listOf(other),settings.animation)
        assertEquals(.25f,settings.animated(AnimatedProperty.PositionX,1.0,settings.positionX),0f)
        e.undo();assertEquals(before,e.clip().settings)
    }

    @Test fun visualChangesKeepPlaybackSourcesAndAudioClockContinuous() {
        val clip=Clip("c","Clip","a",ClipPlacement("v",TimeRational.ZERO,TimeRational.fromSeconds(10.0)),
            TrimRange(TimeRational.fromSeconds(2.0),TimeRational.fromSeconds(12.0)))
        val edited=clip.copy(name="Renamed",settings=clip.settings.copy(zoom=2f,rotation=10f),color=ColorGrade(exposure=.5f))
        assertEquals(clip.playbackSourceKey("source"),edited.playbackSourceKey("source"))
        assertTrue(clip.samePlaybackTiming(edited))
        assertNotEquals(clip.playbackSourceKey("source"),clip.playbackSourceKey("proxy"))
        assertNotEquals(clip.playbackSourceKey("source"),clip.copy(trimRange=TrimRange(TimeRational.ZERO,TimeRational.fromSeconds(10.0))).playbackSourceKey("source"))
        assertFalse(clip.samePlaybackTiming(clip.copy(speedMultiplier=2.0)))
        repeat(120) {tick->assertFalse(playbackCorrectionNeeded(1500L,tick*17L,0,audioMaster=true))}
        assertFalse(playbackCorrectionNeeded(100,5000,0))
        assertFalse(playbackCorrectionNeeded(600,1000,0))
        assertTrue(playbackCorrectionNeeded(600,2000,0))
        assertFalse(playbackCorrectionNeeded(600,2200,2000))
    }

    @Test fun easingOnLastKeyChangesTheIncomingSegmentAndClearsCustomHandles() {
        val keys=listOf(CurveKey(0.0,0f,outValue=3f,inValue=-1f),CurveKey(1.0,1f))
        val easeIn=keys.withEasing(1,MotionEasing.EaseIn)
        assertEquals(MotionEasing.EaseIn,easeIn[0].easingPreset())
        assertEquals(keys.last(),easeIn.last())
        assertNull(easeIn[0].outValue)
        assertTrue(easeIn.evaluate(.25,0f)<.25f)
        val easeOut=keys.withEasing(1,MotionEasing.EaseOut)
        assertTrue(easeOut.evaluate(.25,0f)>.25f)
        val linear=keys.withEasing(1,MotionEasing.Linear)
        assertEquals(.25f,linear.evaluate(.25,0f),.0001f)
        val hold=keys.withEasing(1,MotionEasing.Hold)
        assertEquals(0f,hold.evaluate(.75,0f),0f)
        assertEquals(listOf(keys[0]),listOf(keys[0]).withEasing(0,MotionEasing.EaseOut))
    }

    @Test fun spatialAndPrimaryGradingPreviewDoNotRequireBitmapFrames() {
        val animated=ClipSettings(positionX=.2f,zoom=2f,rotation=15f,
            animation=listOf(AnimationCurve(AnimatedProperty.Zoom,listOf(CurveKey(0.0,1f),CurveKey(1.0,2f)))))
        assertFalse(animated.requiresSoftwarePreview())
        assertTrue(animated.requiresFrameRendering()) // Export still applies the actual transforms.
        assertTrue(animated.copy(blur=.2f).requiresSoftwarePreview())
        assertTrue(animated.copy(text="Title").requiresSoftwarePreview())
        assertTrue(animated.copy(curves=ColorCurves(master=listOf(CurvePoint(0f,0f),CurvePoint(.5f,.7f),CurvePoint(1f,1f)))).requiresSoftwarePreview())
        val video=Clip("c","","a",ClipPlacement("v",TimeRational.ZERO,TimeRational.fromSeconds(1.0)),TrimRange(TimeRational.ZERO,TimeRational.fromSeconds(1.0)),
            settings=animated,color=ColorGrade(exposure=.3f))
        assertFalse(VideoFrameStack(video,emptyList()).requiresSoftwarePreview())
        assertTrue(VideoFrameStack(video,listOf(video)).requiresSoftwarePreview())
    }

    @Test fun equalValueEndpointsCanBendWithAbsoluteBezierControls() {
        val flat=listOf(CurveKey(0.0,.5f),CurveKey(4.0,.5f))
        assertEquals(.5f,flat.evaluate(2.0,0f),.00001f)
        val curved=listOf(flat[0].copy(outValue=.9f,inValue=.9f),flat[1])
        assertEquals(.8f,curved.evaluate(2.0,0f),.00001f)
        assertEquals(.5f,curved.evaluate(0.0,0f),0f);assertEquals(.5f,curved.evaluate(4.0,0f),0f)
        val settings=ClipSettings(animation=listOf(AnimationCurve(AnimatedProperty.TextOpacity,curved)))
        assertEquals(settings,Gson().fromJson(Gson().toJson(settings),ClipSettings::class.java))
        val legacy=Gson().fromJson("{\"seconds\":0.0,\"value\":0.5,\"interpolation\":\"Bezier\",\"outX\":0.33,\"outY\":0.33,\"inX\":0.67,\"inY\":0.67}",CurveKey::class.java)
        assertNull(legacy.outValue);assertNull(legacy.inValue)
        assertEquals(flat[0],legacy)
    }
    @Test fun absoluteHandlesPersistValidateAndFollowClipSlices() {
        val e=engine();e.add(0.0);val clip=e.clip()
        val settings=ClipSettings(animation=listOf(AnimationCurve(AnimatedProperty.PositionY,
            listOf(CurveKey(0.0,0f,outValue=.7f,inValue=-.4f),CurveKey(4.0,0f)))))
        e.setSettings(clip.id,settings).getOrThrow()
        val current=e.clip();val sliced=current.slice(current.placement.timelineIn+TimeRational.fromSeconds(1.0),current.placement.timelineOut)
        for(t in listOf(0.0,.5,1.0,2.0))assertEquals(settings.animated(AnimatedProperty.PositionY,t+1,0f),sliced.settings.animated(AnimatedProperty.PositionY,t,0f),.00001f)
        assertTrue(e.setSettings(clip.id,settings.copy(animation=listOf(AnimationCurve(keys=listOf(CurveKey(outValue=Float.NaN)))))).isFailure)
        assertTrue(e.setSettings(clip.id,settings.copy(animation=listOf(AnimationCurve(keys=listOf(CurveKey(inValue=Float.POSITIVE_INFINITY)))))).isFailure)
    }
    @Test fun smoothingBlendsAbsoluteHandlesWithoutChangingEndpointValues() {
        val keys=listOf(CurveKey(0.0,.5f,outValue=.9f,inValue=.9f),CurveKey(4.0,.5f))
        assertEquals(keys,keys.smoothMotion(0f))
        assertEquals(.65f,keys.smoothMotion(.5f).evaluate(2.0,0f),.00001f)
        assertEquals(.5f,keys.smoothMotion(1f).evaluate(2.0,0f),.00001f)
        assertEquals(keys.map {it.seconds to it.value},keys.smoothMotion().map {it.seconds to it.value})
    }
    @Test fun smoothingPreservesKeyframesAndIsContinuousOnUnevenIntervals() {
        val keys=listOf(CurveKey(0.0,0f),CurveKey(.7,2f),CurveKey(4.0,3f),CurveKey(5.0,-1f),CurveKey(8.0,-1f))
        assertEquals(keys,keys.smoothMotion(0f))
        val smooth=keys.smoothMotion()
        assertEquals(keys.map {it.seconds to it.value},smooth.map {it.seconds to it.value})
        smooth.zipWithNext().forEach {(a,b)->
            repeat(101) {i->val v=smooth.evaluate(a.seconds+(b.seconds-a.seconds)*i/100,0f)
                assertTrue(v>=minOf(a.value,b.value)-.0001f&&v<=maxOf(a.value,b.value)+.0001f)}
        }
        for(i in 1 until smooth.lastIndex) {
            val a=smooth[i-1];val b=smooth[i];val c=smooth[i+1]
            val left=(b.value-a.value)*(1-a.inY)/(1-a.inX)/(b.seconds-a.seconds)
            val right=(c.value-b.value)*b.outY/b.outX/(c.seconds-b.seconds)
            assertEquals(left,right,.00001)
        }
        assertEquals(1,smooth.count {it.seconds==.7})
    }
    @Test fun touchZoomKeepsTheFingerAnchorAndHonoursClampedZoom() {
        val before=ClipSettings(positionX=.1f,positionY=-.1f,zoom=2f)
        val after=before.touchTransform(0.0,.3f,.2f,.04f,-.02f,2f)
        assertEquals(4f,after.zoom,.00001f)
        assertEquals((.3f-before.positionX)/before.zoom,(.3f+.04f-after.positionX)/after.zoom,.00001f)
        assertEquals((.2f-before.positionY)/before.zoom,(.2f-.02f-after.positionY)/after.zoom,.00001f)
        val limited=after.touchTransform(0.0,0f,0f,0f,0f,100f)
        assertEquals(8f,limited.zoom,0f)
        assertEquals(after.positionX*2,limited.positionX,.00001f)
    }
    @Test fun touchEditsAnimatedTransformAtSplitLocalTimeWithoutErasingOtherKeys() {
        val keys=listOf(CurveKey(1.0,1f),CurveKey(5.0,2f))
        val before=ClipSettings(animationOffsetSeconds=2.0,animation=listOf(AnimationCurve(AnimatedProperty.Zoom,keys),AnimationCurve(AnimatedProperty.Rotation,keys)))
        assertEquals(before.animation,before.touchTransform(1.0,0f,0f,.1f,0f,1f).animation)
        val after=before.touchTransform(1.0,0f,0f,.1f,0f,2f)
        val zoom=after.animation.first {it.property==AnimatedProperty.Zoom}.keys
        assertEquals(listOf(1.0,3.0,5.0),zoom.map {it.seconds})
        assertEquals(before.animated(AnimatedProperty.Zoom,1.0,1f)*2,zoom[1].value,.0001f)
        assertEquals(before.animation[1],after.animation[1]);assertEquals(keys.first(),zoom.first());assertEquals(keys.last(),zoom.last())
        assertEquals(1f,after.zoom,0f)
        assertEquals(3,after.touchTransform(1.0,0f,0f,0f,0f,1f).animation.first().keys.size)
    }
    @Test fun touchCropLeavesValidSourcePixelsAndOppositeEdgesIntact() {
        var settings=ClipSettings(cropRight=.3f,cropBottom=.25f)
        settings=settings.touchCrop(0,2f,0f)
        assertTrue(settings.cropLeft+settings.cropRight<.98f);assertEquals(.3f,settings.cropRight,0f)
        settings=settings.touchCrop(2,0f,2f)
        assertTrue(settings.cropTop+settings.cropBottom<.98f);assertEquals(.25f,settings.cropBottom,0f)
        assertEquals(0f,settings.touchCrop(0,-2f,0f).cropLeft,0f)
        assertEquals(0f,settings.touchCrop(3,0f,2f).cropBottom,0f)
    }
    @Test fun portraitCanvasPersistsAcrossImportAndAspectChangesUndoWithoutCroppingMedia() {
        val e=engine();e.add(0.0)
        assertEquals(1080,e.projectFlow.value.width);assertEquals(1920,e.projectFlow.value.height)
        val clip=e.clip();val before=e.projectFlow.value
        e.setAspectRatio("16:9").getOrThrow()
        assertEquals(1920,e.projectFlow.value.width);assertEquals(1080,e.projectFlow.value.height)
        assertEquals(clip,e.clip());assertTrue(e.undo());assertEquals(before,e.projectFlow.value)
        e.setAspectRatio("4:5").getOrThrow();assertEquals(1350,e.projectFlow.value.height)
        assertEquals(e.projectFlow.value,Gson().fromJson(Gson().toJson(e.projectFlow.value),Project::class.java))
        assertTrue(e.setAspectRatio("invalid").isFailure)
    }
    @Test fun playbackTimeFastPathsRemainExactIncludingNegativeAndOverflowValues() {
        val values=listOf(0L,1L,-1L,999999L,-1999999L,Long.MAX_VALUE,Long.MIN_VALUE)
        val rates=listOf(1L,24L,1000L,90000L,1000000L,Long.MAX_VALUE)
        for(n in values)for(d in rates)for(scale in listOf(1000L,1000000L)) {
            val expected=runCatching {(n.toBigInteger()*scale.toBigInteger()/d.toBigInteger()).longValueExact()}
            val actual=runCatching {if(scale==1000L)TimeRational(n,d).toMillis() else TimeRational(n,d).toMicros()}
            assertEquals("$n/$d at $scale",expected.getOrNull(),actual.getOrNull())
            assertEquals(expected.isFailure,actual.isFailure)
        }
    }
    @Test fun rationalComparisonAndMicrosecondArithmeticMatchExactReference() {
        val random=java.util.Random(8521)
        repeat(500) {
            val a=TimeRational(random.nextLong(),if(it%2==0)1000000 else 90000)
            val b=TimeRational(random.nextLong(),if(it%3==0)1000000 else 24000)
            val expected=(a.num.toBigInteger()*b.den.toBigInteger()).compareTo(b.num.toBigInteger()*a.den.toBigInteger())
            assertEquals(expected,a.compareTo(b))
            val x=TimeRational(a.num,1000000);val y=TimeRational(b.num,1000000)
            val added=runCatching {(x.num.toBigInteger()+y.num.toBigInteger()).longValueExact()}
            assertEquals(added.getOrNull(),runCatching {(x+y).toMicros()}.getOrNull())
            val subtracted=runCatching {(x.num.toBigInteger()-y.num.toBigInteger()).longValueExact()}
            assertEquals(subtracted.getOrNull(),runCatching {(x-y).toMicros()}.getOrNull())
        }
    }
    @Test fun independentColorControlsPreserveAlphaAndIdentity() {
        listOf(0x00123456,0x7F83AA21,0xFF000000.toInt(),0xFFFFFFFF.toInt()).forEach { pixel ->
            assertEquals(pixel,ColorAdjustments().applyTo(pixel))
            assertEquals(pixel ushr 24,ColorAdjustments(temperature=65f,tint=-30f,vibrance=40f).applyTo(pixel) ushr 24)
        }
        val grey=0x7F808080
        val warm=ColorAdjustments(temperature=50f).applyTo(grey)
        assertTrue((warm shr 16 and 255)>(warm and 255))
        val cool=ColorAdjustments(temperature=-50f).applyTo(grey)
        assertTrue((cool shr 16 and 255)<(cool and 255))
    }
    @Test fun shadowAndHighlightControlsTargetDifferentLumaRanges() {
        val dark=0xFF303030.toInt();val light=0xFFCFCFCF.toInt()
        fun change(a:ColorAdjustments,p:Int)=(a.applyTo(p) and 255)-(p and 255)
        assertTrue(change(ColorAdjustments(shadows=30f),dark)>change(ColorAdjustments(shadows=30f),light))
        assertTrue(change(ColorAdjustments(highlights=30f),light)>change(ColorAdjustments(highlights=30f),dark))
    }
    @Test fun advancedColorPersistsWithoutAccumulationAndUndoesAtomically() {
        val e=engine();e.add(0.0);val before=e.projectFlow.value
        val adjustments=ColorAdjustments(temperature=32f,tint=-12f,vibrance=18f,shadows=20f,highlights=-8f)
        val settings=ClipSettings(colorAdjustments=adjustments)
        val grade=ColorGrade(exposure=.25f,contrast=.12f)
        e.configureClip(e.clip().id,settings,1.0,1f,color=grade).getOrThrow()
        assertTrue(e.undo());assertEquals(before,e.projectFlow.value);assertTrue(e.redo())
        e.configureClip(e.clip().id,settings,1.0,1f,color=grade).getOrThrow()
        assertEquals(adjustments,e.clip().settings.colorAdjustments)
        val restored=Gson().fromJson(Gson().toJson(e.projectFlow.value),Project::class.java)
        assertEquals(e.projectFlow.value,restored)
        assertEquals(ClipSettings().audioProcessingSettings(),settings.audioProcessingSettings())
        val valid=e.projectFlow.value
        assertTrue(e.setSettings(e.clip().id,settings.copy(colorAdjustments=adjustments.copy(tint=Float.NaN))).isFailure)
        assertTrue(e.setSettings(e.clip().id,settings.copy(colorAdjustments=adjustments.copy(vibrance=101f))).isFailure)
        assertEquals(valid,e.projectFlow.value)
    }
    @Test fun reframeCanvasAndMotionAreOneUndoableEdit() {
        val e=engine();e.add(0.0)
        val before=e.projectFlow.value
        e.configureClip(e.clip().id,ClipSettings(zoom=3.16f),1.0,1f,canvasSize=1080 to 1920).getOrThrow()
        assertEquals(1080,e.projectFlow.value.width);assertEquals(1920,e.projectFlow.value.height)
        assertEquals(3.16f,e.clip().settings.zoom,0f)
        assertTrue(e.undo());assertEquals(before,e.projectFlow.value)
    }
    @org.junit.Test fun skyMaskSeparatesBlueSeaFromSkyAtTheHorizon() {
        val w=80;val h=60
        val pixels=IntArray(w*h){i->if(i/w<25)0xFF8CC8F0.toInt() else 0xFF174474.toInt()}
        val mask=skyCoverage(pixels,w,h)
        org.junit.Assert.assertEquals(1f,mask[10*w+40],0f)
        org.junit.Assert.assertEquals(0f,mask[45*w+40],0f)
        org.junit.Assert.assertEquals(0f,softenCoverage(mask,w,h,2)[45*w+40],0f)
    }
    @org.junit.Test fun featheringIncludesImageEdgesInsteadOfLeavingABlackBorder() {
        val result=softenCoverage(FloatArray(20*12){1f},20,12,3)
        org.junit.Assert.assertTrue(result.all {it==1f})
    }
    @org.junit.Test fun skyCoverageWithHorizonOffsetShiftsCutoffBoundary() {
        val w = 80; val h = 60
        val pixels = IntArray(w * h) { i -> if (i / w < 30) 0xFF8CC8F0.toInt() else 0xFF174474.toInt() }
        val baseMask = skyCoverage(pixels, w, h, horizonOffset = 0f)
        val shiftedDown = skyCoverage(pixels, w, h, horizonOffset = 0.15f)
        val shiftedUp = skyCoverage(pixels, w, h, horizonOffset = -0.15f)

        org.junit.Assert.assertEquals(0f, baseMask[35 * w + 40], 0f)
        org.junit.Assert.assertEquals(1f, shiftedDown[35 * w + 40], 0f)
        org.junit.Assert.assertEquals(1f, baseMask[25 * w + 40], 0f)
        org.junit.Assert.assertEquals(0f, shiftedUp[25 * w + 40], 0f)
    }
    @org.junit.Test fun skyCoverageWithThresholdAdaptsToHazySky() {
        val w = 60; val h = 40
        val pixels = IntArray(w * h) { i -> if (i / w < 18) 0xFFD2E0E8.toInt() else 0xFF352518.toInt() }
        val highSens = skyCoverage(pixels, w, h, threshold = 0.85f)
        org.junit.Assert.assertEquals(1f, highSens[5 * w + 30], 0f)
        org.junit.Assert.assertEquals(0f, highSens[25 * w + 30], 0f)
    }
    @Test fun visualEffectsSerializeAndPreserveParameters() {
        val fx = VisualEffectSettings(
            type = VisualEffectType.MotionBlur,
            intensity = 0.75f,
            parameter1 = 0.33f,
            parameter2 = 0.5f
        )
        val settings = ClipSettings(activeEffect = fx)
        val json = com.google.gson.Gson().toJson(settings)
        val restored = com.google.gson.Gson().fromJson(json, ClipSettings::class.java)
        assertEquals(VisualEffectType.MotionBlur, restored.activeEffect.type)
        assertEquals(0.75f, restored.activeEffect.intensity, 0.001f)
        assertEquals(0.33f, restored.activeEffect.parameter1, 0.001f)
        assertTrue(settings.requiresFrameRendering())
    }
    @Test fun liveVisualSettingsAndColorAreOneAtomicUndoStep() {
        val e=engine();e.add(0.0)
        val before=e.projectFlow.value
        val settings=ClipSettings(blur=5f,positionX=.1f)
        val grade=ColorGrade(exposure=.3f,saturation=12f)
        e.configureClip(e.clip().id,settings,1.0,1f,color=grade).getOrThrow()
        assertEquals(settings,e.clip().settings);assertEquals(grade,e.clip().color)
        assertTrue(e.undo());assertEquals(before,e.projectFlow.value)
        assertTrue(e.redo());assertEquals(settings,e.clip().settings);assertEquals(grade,e.clip().color)
    }

    @Test fun pixelOnlyEditsDoNotInvalidateAudioProcessingIdentity() {
        val audio=ClipSettings(reverse=true,fadeInSeconds=.2f,animationOffsetSeconds=2.0,
            animation=listOf(AnimationCurve(AnimatedProperty.Volume,listOf(CurveKey(0.0,.5f)))))
        val visual=audio.copy(cropLeft=.1f,blur=7f,text="Title",aiSubjectMask=AiSubjectMaskSettings(enabled=true),
            animation=audio.animation+AnimationCurve(AnimatedProperty.PositionX,listOf(CurveKey(0.0,.4f))))
        assertEquals(audio.audioProcessingSettings(),visual.audioProcessingSettings())
        assertNotEquals(audio.audioProcessingSettings(),visual.copy(fadeInSeconds=.5f).audioProcessingSettings())
    }
    @Test fun speedAndSettingsCommitTogetherAndPreserveTheSourceRange() {
        val e=engine();e.add(0.0);e.add(4.0)
        val original=e.clip();val before=e.projectFlow.value
        assertTrue(e.configureClip(original.id,ClipSettings(text="keep"),.5,1f).isFailure)
        assertEquals(before,e.projectFlow.value)
        e.configureClip(original.id,ClipSettings(text="hello"),2.0,.5f).getOrThrow()
        assertEquals(time(2.0),e.clip().duration());assertEquals(original.trimRange,e.clip().trimRange)
        assertEquals(time(1.0),e.clip().sourceTimeAt(.5));assertEquals(time(4.0),e.clip(1).placement.timelineIn)
        assertTrue(e.undo());assertEquals(before,e.projectFlow.value)
    }

    @Test fun reversedSplitAndEdgeTrimsKeepTheCorrectSourceFramesAndAnimationTime() {
        val e=engine();e.add(0.0,8.0)
        val id=e.clip().id
        e.setSettings(id,ClipSettings(reverse=true,animation=listOf(AnimationCurve(AnimatedProperty.Zoom,listOf(CurveKey(0.0,1f),CurveKey(8.0,2f)))))).getOrThrow()
        e.splitClip(id,time(3.0)).getOrThrow()
        assertEquals(TrimRange(time(5.0),time(8.0)),e.clip().trimRange)
        assertEquals(TrimRange(time(0.0),time(5.0)),e.clip(1).trimRange)
        assertEquals(3.0,e.clip(1).settings.animationOffsetSeconds,0.0)
        assertEquals(time(5.0),e.clip(1).sourceTimeAt(0.0))
        e.trimClipIn(e.clip(1).id,time(4.0)).getOrThrow()
        assertEquals(time(4.0),e.clip(1).placement.timelineIn)
        assertEquals(time(4.0),e.clip(1).trimRange.sourceOut)
        e.trimClipOut(e.clip(1).id,time(1.0)).getOrThrow()
        assertEquals(time(7.0),e.clip(1).placement.timelineOut)
        assertEquals(time(1.0),e.clip(1).trimRange.sourceIn)
    }

    @Test fun copyingAndDeletingTracksIsUndoableAndCopiesHaveIndependentIdentity() {
        val e=engine();e.add(0.0)
        val before=e.projectFlow.value
        e.renameTrack("V1","Main").getOrThrow();e.duplicateTrack("V1").getOrThrow()
        val copied=e.projectFlow.value.tracks.first()
        assertNotEquals("V1",copied.id);assertNotEquals(before.tracks.first().clips.single().id,copied.clips.single().id)
        assertEquals(copied.id,copied.clips.single().placement.trackId)
        e.removeTrack(copied.id).getOrThrow();assertTrue(e.undo())
        assertTrue(e.projectFlow.value.tracks.any{it.id==copied.id})
        e.setTrackLocked(copied.id).getOrThrow();assertTrue(e.removeTrack(copied.id).isFailure)
    }

    @Test fun duplicateClipsUseAFreeTrackWhenTheFollowingSpaceIsOccupied() {
        val e=engine();e.add(0.0);e.add(4.0)
        val id=e.clip().id;e.duplicateClip(id).getOrThrow()
        val copies=e.projectFlow.value.tracks.flatMap{it.clips}.filter{it.name.endsWith("copy")}
        assertEquals(1,copies.size);assertNotEquals(id,copies.single().id)
        assertNotEquals("V1",copies.single().placement.trackId)
        assertEquals(time(4.0),copies.single().placement.timelineIn)
        assertTrue(e.undo());assertEquals(2,e.projectFlow.value.tracks.first().clips.size)
    }

    @Test fun adjustmentLayersApplyOnlyBelowTheirTrackAndSplitExportAtTheirBoundaries() {
        val e=engine();e.add(0.0,8.0);e.setPlayhead(time(2.0));e.addAdjustmentLayer().getOrThrow()
        val adjustment=e.projectFlow.value.tracks.first().clips.single()
        e.setSettings(adjustment.id,ClipSettings(text="Overlay")).getOrThrow()
        assertTrue(e.projectFlow.value.videoStackAt(time(1.0)).adjustments.isEmpty())
        assertEquals(1,e.projectFlow.value.videoStackAt(time(3.0)).adjustments.size)
        val plan=e.projectFlow.value.exportPlan()
        assertEquals(2,plan.size);assertEquals(1,(plan.last() as ExportSegment.Video).adjustments.size)
        e.addTrack(TrackType.Video).getOrThrow()
        e.addClip(e.projectFlow.value.tracks.first().id,asset("upper",2.0),time(3.0)).getOrThrow()
        assertTrue(e.projectFlow.value.videoStackAt(time(3.5)).adjustments.isEmpty())
    }

    @Test fun bezierCurvesSupportEasingHoldAndExactKeyframeValues() {
        val linear=listOf(CurveKey(0.0,0f,outX=.25f,outY=.25f,inX=.75f,inY=.75f),CurveKey(2.0,10f))
        assertEquals(5f,linear.evaluate(1.0,-1f),.0001f)
        val ease=listOf(CurveKey(0.0,0f,outX=.42f,outY=0f,inX=1f,inY=1f),CurveKey(2.0,10f))
        assertTrue(ease.evaluate(1.0,0f)<5f)
        val hold=listOf(CurveKey(0.0,2f,CurveInterpolation.Hold),CurveKey(2.0,10f))
        assertEquals(2f,hold.evaluate(1.999,0f),0f);assertEquals(10f,hold.evaluate(2.0,0f),0f)
        val e=engine();e.add(0.0)
        assertTrue(e.setSettings(e.clip().id,ClipSettings(animation=listOf(AnimationCurve(keys=listOf(CurveKey(0.0),CurveKey(0.0)))))).isFailure)
    }

    @Test fun rgbCurvesPreserveIdentityAndAvoidOvershootAtExtrema() {
        for(i in 0..100) assertEquals(i/100f,ColorCurves.identity().mapColor(i/100f),.00001f)
        val points=listOf(CurvePoint(0f,0f),CurvePoint(.3f,.8f),CurvePoint(.7f,.2f),CurvePoint(1f,1f))
        for(i in 30..70) assertTrue(points.mapColor(i/100f) in 0.19999f..0.80001f)
        assertEquals(.8f,points.mapColor(.3f),.0001f)
    }

    @Test fun renderCacheFingerprintIgnoresPlaybackAndProxyMetadataButChangesWithPictureOrSound() {
        val e=engine();e.add(0.0)
        val project=e.projectFlow.value;val key=project.renderFingerprint()
        assertEquals(key,project.copy(playheadPosition=time(2.0),modifiedAt=123,name="Renamed",useProxies=true,
            assets=project.assets.map{it.copy(proxyUri="file:///proxy.mp4",proxyStatus=ProxyStatus.Ready)}).renderFingerprint())
        e.setVolume(e.clip().id,.5f).getOrThrow();assertNotEquals(key,e.projectFlow.value.renderFingerprint())
        e.undo();e.setSettings(e.clip().id,ClipSettings(text="Text")).getOrThrow();assertNotEquals(key,e.projectFlow.value.renderFingerprint())
    }

    @Test fun duplicateProjectsRemapClipLinksAndLeaveOriginalAssetsUntouched() {
        val e=engine();e.add(0.0);e.extractAudio(e.clip().id).getOrThrow()
        val original=e.projectFlow.value;val copy=original.duplicate()
        assertNotEquals(original.id,copy.id);assertEquals(original.assets,copy.assets)
        val video=copy.tracks.first().clips.single();val audio=copy.tracks.last().clips.single()
        assertNotEquals(original.tracks.first().clips.single().id,video.id)
        assertEquals(video.id,audio.extractedFromClipId)
        assertEquals(original.copy(id=original.id),e.projectFlow.value)
        assertEquals(copy,Gson().fromJson(Gson().toJson(copy),Project::class.java))
    }

    @Test fun opticalFlowCompensatesTranslationAndDoesNotBlendHardCuts() {
        val width=96;val height=48
        fun image(shift:Int)=IntArray(width*height){i->
            val x=i%width-shift;val y=i/width
            if(x in 24..55&&y in 12..35) if((x/3+y/3)%2==0)-1 else -8355712 else -16777216
        }
        val a=image(0);val b=image(8);val ideal=image(4)
        val interpolated=MotionInterpolation(a,b,width,height).frame(.5f)
        fun error(pixels:IntArray)=pixels.indices.sumOf{kotlin.math.abs((pixels[it] and 255)-(ideal[it] and 255)).toLong()}
        val blended=IntArray(a.size){i->val c=((a[i] and 255)+(b[i] and 255))/2;(255 shl 24)or(c shl 16)or(c shl 8)or c}
        assertTrue("Motion compensation must improve over simple dissolve",error(interpolated)<error(blended))
        val white=IntArray(a.size){-1};val black=IntArray(a.size){-16777216}
        assertArrayEquals(white,MotionInterpolation(white,black,width,height).frame(.25f))
        assertArrayEquals(black,MotionInterpolation(white,black,width,height).frame(.75f))
    }
    private fun time(seconds: Double) = TimeRational.fromSeconds(seconds)
    private fun asset(id: String = "video", seconds: Double = 15.0) =
        MediaAsset(id, "content://video/$id", "$id.mp4", time(seconds), 1920, 1080, 30.0, true, 2, 48000)
    private fun engine() = TimelineEngine()
    private fun TimelineEngine.clip(index: Int = 0, track: Int = 0) = projectFlow.value.tracks[track].clips[index]
    private fun TimelineEngine.add(start: Double, seconds: Double = 4.0, track: String = "V1") {
        addClip(track, asset(java.util.UUID.randomUUID().toString(), seconds), time(start)).getOrThrow()
    }

    @Test fun fifteenSecondImportAndMixedTimeBasesKeepTheirRealDuration() {
        val engine = engine()
        engine.addClip("V1", asset(), TimeRational.ZERO).getOrThrow()
        assertEquals(15_000_000L, engine.clip().duration().toMicros())
        assertEquals(15_000_000L, (TimeRational(450, 30) + TimeRational.ZERO).toMicros())
        assertEquals(3_600_000_000L, (time(7200.0) - time(3600.0)).toMicros())
        assertEquals(7_200_000L, time(7200.0).toMillis())
    }

    @Test fun independentTrimPreservesFollowingVideoAndAudioThenExportsTheGap() {
        val engine = engine()
        engine.add(0.0); engine.add(4.0); engine.add(0.0, 8.0, "A1")
        engine.trimClipOut(engine.clip().id, time(2.0)).getOrThrow()
        assertEquals(time(4.0), engine.clip(1).placement.timelineIn)
        assertEquals(time(8.0), engine.clip(track = 1).placement.timelineOut)
        engine.setTrackMuted("A1").getOrThrow()
        val segments = engine.projectFlow.value.exportPlan()
        assertEquals(3, segments.size)
        assertEquals(ExportSegment.Gap(2_000_000L), segments[1])
        assertEquals(2_000_000L, (segments[0] as ExportSegment.Video).clip.trimRange.duration().toMicros())
    }

    @Test fun splitDeleteUndoRedoAndSerializationPreserveEditsAndAssets() {
        val engine = engine()
        engine.add(0.0, 15.0)
        engine.splitClip(engine.clip().id, time(5.0)).getOrThrow()
        assertEquals(time(5.0), engine.clip(1).trimRange.sourceIn)
        engine.setColor(engine.clip(1).id, ColorGrade(1f, 0.2f, -40f)).getOrThrow()
        val edited = engine.projectFlow.value
        engine.removeClip(engine.clip().id).getOrThrow()
        assertEquals(time(5.0), engine.clip().placement.timelineIn)
        assertTrue(engine.undo())
        assertEquals(edited, engine.projectFlow.value)
        assertTrue(engine.redo())
        assertEquals(1, engine.projectFlow.value.tracks[0].clips.size)
        val restored = Gson().fromJson(Gson().toJson(engine.projectFlow.value), Project::class.java)
        assertEquals(engine.projectFlow.value, restored)
        assertEquals(-40f, restored.tracks[0].clips[0].color.saturation, 0f)
        assertEquals("content://video/", restored.assets[0].uri.substringBeforeLast("/") + "/")
    }

    @Test fun independentInTrimPreservesRightEdgeAndSourceOffset() {
        val engine = engine()
        engine.add(0.0, 10.0)
        engine.trimClipIn(engine.clip().id, time(3.0)).getOrThrow()
        assertEquals(time(3.0), engine.clip().placement.timelineIn)
        assertEquals(time(10.0), engine.clip().placement.timelineOut)
        assertEquals(time(3.0), engine.clip().trimRange.sourceIn)
        assertEquals(ExportSegment.Gap(3_000_000L), engine.projectFlow.value.exportPlan().first())
    }

    @Test fun rippleAllMovesUnlockedTracksAndProtectsLockedAudio() {
        val engine = engine()
        engine.add(0.0); engine.add(4.0); engine.add(4.0, 4.0, "A1")
        engine.setTrackLocked("A1").getOrThrow()
        engine.trimClipOut(engine.clip().id, time(2.0), RippleMode.RippleAll).getOrThrow()
        assertEquals(time(2.0), engine.clip(1).placement.timelineIn)
        assertEquals(time(4.0), engine.clip(track = 1).placement.timelineIn)
        assertTrue(engine.removeClip(engine.clip(track = 1).id).isFailure)
    }

    @Test fun rippleTrackInTrimAndDeleteCloseOnlyTheEditedTrack() {
        val engine = engine()
        engine.add(0.0); engine.add(4.0); engine.add(4.0, 4.0, "A1")
        engine.trimClipIn(engine.clip().id, time(1.0), RippleMode.RippleTrack).getOrThrow()
        assertEquals(time(0.0), engine.clip().placement.timelineIn)
        assertEquals(time(3.0), engine.clip(1).placement.timelineIn)
        engine.removeClip(engine.clip().id, RippleMode.RippleTrack).getOrThrow()
        assertEquals(time(0.0), engine.clip().placement.timelineIn)
        assertEquals(time(4.0), engine.clip(track = 1).placement.timelineIn)
    }

    @Test fun invalidEditsDoNotChangeStateOrHistoryAndCannotCreateOverlaps() {
        val engine = engine()
        engine.add(0.0); engine.add(4.0)
        val before = engine.projectFlow.value
        assertTrue(engine.splitClip(engine.clip().id, time(0.0)).isFailure)
        assertTrue(engine.splitClip(engine.clip().id, time(10.0)).isFailure)
        assertTrue(engine.addClip("V1", asset(), time(1.0)).isFailure)
        assertEquals(before, engine.projectFlow.value)
        engine.undo()
        assertEquals(1, engine.projectFlow.value.tracks[0].clips.size)
    }

    @Test fun openingAnotherProjectClearsUndoAndClampsSeeking() {
        val engine = engine()
        engine.add(0.0)
        val other = TimelineEngine.newProject("Other")
        engine.initEngine(other)
        assertFalse(engine.canUndoFlow.value)
        assertFalse(engine.undo())
        engine.setPlayhead(time(100.0))
        assertEquals(TimeRational.ZERO, engine.projectFlow.value.playheadPosition)
        assertEquals(other.id, engine.projectFlow.value.id)
    }

    @Test fun exportIncludesSeparateAudioAndRejectsMissingSources() {
        val engine = engine()
        engine.add(0.0); engine.add(0.0, 4.0, "A1")
        assertEquals(2, engine.projectFlow.value.audioExportPlans().size)
        assertEquals(1, engine.projectFlow.value.exportPlan().size)
        val missing = engine.projectFlow.value.copy(assets = emptyList(), tracks = engine.projectFlow.value.tracks.take(1))
        assertTrue(runCatching { missing.exportPlan() }.isFailure)
    }

    @Test fun trimCannotExtendBeyondSourceOrBeforeTimelineZero() {
        val engine = engine()
        engine.add(0.0, 10.0)
        engine.trimClipOut(engine.clip().id, time(100.0)).getOrThrow()
        assertEquals(time(10.0), engine.clip().trimRange.sourceOut)
        engine.trimClipIn(engine.clip().id, time(-5.0)).getOrThrow()
        assertEquals(TimeRational.ZERO, engine.clip().placement.timelineIn)
        assertEquals(TimeRational.ZERO, engine.clip().trimRange.sourceIn)
    }

    @Test fun moveAcrossVideoLayersAndTimePreservesMediaAndOtherClips() {
        val engine = engine()
        engine.add(0.0); engine.add(4.0)
        val moving = engine.clip()
        val untouched = engine.clip(1)
        engine.addTrack(TrackType.Video).getOrThrow()
        val before = engine.projectFlow.value
        engine.moveClip(moving.id, "V2", time(2.5)).getOrThrow()
        val project = engine.projectFlow.value
        val moved = project.tracks.first { it.id == "V2" }.clips.single()
        assertEquals(time(2.5), moved.placement.timelineIn)
        assertEquals(time(6.5), moved.placement.timelineOut)
        assertEquals(moving.trimRange, moved.trimRange)
        assertEquals(untouched, project.tracks.first { it.id == "V1" }.clips.single())
        assertEquals(moving.id, project.visibleVideoAt(time(5.0))?.id)
        assertEquals(untouched.id, project.visibleVideoAt(time(7.0))?.id)
        engine.undo()
        assertEquals(before, engine.projectFlow.value)
    }

    @Test fun moveRejectsWrongTrackTypeLockedDestinationAndSameTrackOverlap() {
        val engine = engine()
        engine.add(0.0); engine.add(4.0)
        val first = engine.clip()
        assertTrue(engine.moveClip(first.id, "A1", time(1.0)).isFailure)
        assertTrue(engine.moveClip(first.id, "V1", time(2.0)).isFailure)
        engine.addTrack(TrackType.Video).getOrThrow()
        engine.setTrackLocked("V2").getOrThrow()
        val before = engine.projectFlow.value
        assertTrue(engine.moveClip(first.id, "V2", time(0.0)).isFailure)
        assertEquals(before, engine.projectFlow.value)
    }

    @Test fun extractAudioPreservesSyncMutesOriginalAndCanBeMovedIndependently() {
        val engine = engine()
        engine.add(0.0, 6.0)
        val videoId = engine.clip().id
        engine.trimClipIn(videoId, time(1.0)).getOrThrow()
        val before = engine.projectFlow.value
        engine.extractAudio(videoId).getOrThrow()
        val extracted = engine.projectFlow.value.tracks.first { it.id == "A1" }.clips.single()
        assertEquals(engine.clip().trimRange, extracted.trimRange)
        assertEquals(engine.clip().placement.timelineIn, extracted.placement.timelineIn)
        assertTrue(engine.clip().isMuted)
        assertEquals(1, engine.projectFlow.value.audibleClipsAt(time(2.0)).size)
        assertTrue(engine.extractAudio(videoId).isFailure)
        engine.moveClip(extracted.id, "A1", time(3.0)).getOrThrow()
        assertEquals(time(1.0), engine.clip().placement.timelineIn)
        assertEquals(time(3.0), engine.projectFlow.value.tracks.first { it.id == "A1" }.clips.single().placement.timelineIn)
        engine.undo(); engine.undo()
        assertEquals(before, engine.projectFlow.value)
    }

    @Test fun extractionCreatesNewAudioTrackWhenExistingOneIsOccupied() {
        val engine = engine()
        engine.add(0.0); engine.add(0.0, 4.0, "A1")
        engine.extractAudio(engine.clip().id).getOrThrow()
        assertEquals(1, engine.projectFlow.value.tracks.first { it.id == "A2" }.clips.size)
        assertEquals(2, engine.projectFlow.value.audioExportPlans().size)
    }

    @Test fun videoLayersFlattenToCorrectSourceOffsetsAndRetainUnderlyingAudio() {
        val engine = engine()
        engine.add(0.0, 8.0)
        val lower = engine.clip()
        engine.addTrack(TrackType.Video).getOrThrow()
        engine.addClip("V2", asset("upper", 2.0), time(3.0)).getOrThrow()
        val project = engine.projectFlow.value
        val plan = project.exportPlan().map { it as ExportSegment.Video }
        assertEquals(listOf(0L, 3_000_000L, 5_000_000L), plan.map { it.clip.placement.timelineIn.toMicros() })
        assertEquals(time(5.0), plan[2].clip.trimRange.sourceIn)
        assertEquals(lower.id, plan[2].clip.id)
        assertEquals(2, project.audibleClipsAt(time(4.0)).size)
        assertEquals(2, project.audioExportPlans().size)
        assertEquals(ExportSegment.Gap(3_000_000L), project.audioExportPlans()[0].first())
    }

    @Test fun audioOnlyProjectExportsBlackVideoAndDoesNotOverrideFutureVideoDimensions() {
        val engine = engine()
        engine.setAspectRatio("Original").getOrThrow()
        val sound = asset("music", 10.0).copy(width = 0, height = 0)
        engine.addClip("A1", sound, time(0.0)).getOrThrow()
        assertEquals(listOf(ExportSegment.Gap(10_000_000L)), engine.projectFlow.value.exportPlan())
        engine.addClip("V1", asset("4k").copy(width = 3840, height = 2160, frameRate = 60.0), time(0.0)).getOrThrow()
        assertEquals(3840, engine.projectFlow.value.width)
        assertEquals(60.0, engine.projectFlow.value.frameRate, 0.0)
    }

    @Test fun sixtyFpsRepeatsThirtyFpsFramesWithoutDoublingDuration() {
        val cadence = FrameCadence(60, 30.0, 6_000_000)
        val frames = (0 until 180).flatMap { cadence.timestampsForInput(it * 1_000_000L / 30) }
        assertEquals(360, frames.size)
        assertEquals(0L, frames.first())
        assertEquals(5_983_333L, frames.last())
        assertTrue(frames.zipWithNext().all { (a, b) -> b - a in 16666L..16667L })
    }

    @Test fun twentyFourFpsDropsSixtyFpsFramesAndKeepsGlobalTimestampOffset() {
        val cadence = FrameCadence(24, 60.0, 6_000_000)
        val frames = (0 until 360).flatMap { cadence.timestampsForInput(2_000_000 + it * 1_000_000L / 60) }
        assertEquals(144, frames.size)
        assertEquals(2_000_000L, frames.first())
        assertTrue(frames.last() < 8_000_000)
    }

    @Test fun rotatedPinchPreservesTheFingerAnchorOnPortraitCanvas() {
        val s=ClipSettings(positionX=.1f,positionY=.2f)
        val moved=s.touchTransform(0.0,.3f,.4f,0f,0f,1f,90f,.5f)
        assertEquals(.7f,moved.positionX,.0001f)
        assertEquals(.3f,moved.positionY,.0001f)
        assertEquals(90f,moved.rotation,.0001f)
    }

    @Test fun amplifiedVolumePersistsAndRejectsInvalidGain() {
        val e=engine();e.add(0.0)
        e.setVolume(e.clip().id,4f).getOrThrow()
        assertEquals(4f,e.clip().volume,0f)
        val saved=Gson().fromJson(Gson().toJson(e.projectFlow.value),Project::class.java)
        assertEquals(4f,saved.tracks.first().clips.first().volume,0f)
        assertTrue(e.setVolume(e.clip().id,4.01f).isFailure)
        assertTrue(e.setVolume(e.clip().id,Float.NaN).isFailure)
    }

    @Test fun spatialSnappingHoldsThenReleasesWithoutLosingRawMovement() {
        val snap=SpatialSnapState()
        val first=snap.apply(ClipSettings(positionX=.005f,rotation=1f),0.0,.01f,.01f)
        assertTrue(first.entered);assertTrue(first.x);assertTrue(first.angle)
        assertEquals(0f,first.settings.positionX,0f);assertEquals(0f,first.settings.rotation,0f)
        val held=snap.apply(ClipSettings(positionX=.015f,rotation=5f),0.0,.01f,.01f)
        assertTrue(held.x);assertTrue(held.angle);assertFalse(held.entered)
        val released=snap.apply(ClipSettings(positionX=.03f,rotation=8f),0.0,.01f,.01f)
        assertFalse(released.x);assertFalse(released.angle)
        assertEquals(.03f,released.settings.positionX,.00001f);assertEquals(8f,released.settings.rotation,.00001f)
        assertTrue(snap.apply(ClipSettings(positionX=.005f,rotation=44f),0.0,.01f,.01f).entered)
    }
}
