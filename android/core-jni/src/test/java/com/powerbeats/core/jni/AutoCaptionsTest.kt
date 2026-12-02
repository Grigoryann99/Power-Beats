package com.powerbeats.core.jni

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class AutoCaptionsTest {
    @Test fun offlineWordEndTimesDoNotStretchCaptionsAcrossSilence() {
        val words=listOf(CaptionWord(.2,"hello",.5),CaptionWord(.6,"world",.9),CaptionWord(4.0,"again",4.4))
        val result=captionsFromWords(words,6.0)
        assertEquals(2,result.size)
        assertEquals("hello world",result.first().text)
        assertEquals(1.02,result.first().end,.00001)
        assertEquals(4.52,result.last().end,.00001)
    }
    @Test fun offlineLayoutSupportsWordsTwoLinesAndTranscriptionControls() {
        val words=(0..4).map {CaptionWord(it*.3,"word$it,",it*.3+.2)}
        val single=captionsFromWords(words,3.0,CaptionOptions(1))
        assertEquals(5,single.size)
        assertTrue(single.zipWithNext().all {(a,b)->a.end<=b.start})
        val wrapped=captionsFromWords(words,3.0,CaptionOptions(5,true,true,true)).single()
        assertEquals("WORD0 WORD1 WORD2\nWORD3 WORD4",wrapped.text)
    }
    @Test fun captionStylesShareRendererSettingsAndAllRemainEditable() {
        assertEquals(9,CaptionStyle.entries.size)
        assertEquals("Mono",CaptionStyle.Mono.settings("test").textAppearance.font)
        assertTrue(CaptionStyle.Pop.settings("test").textBackground)
        assertTrue(CaptionStyle.Editorial.settings("test").textAppearance.italic)
        assertTrue(CaptionStyle.entries.all {it.settings("sample").text=="sample"&&it.settings("sample").textY==.82f})
    }
    private fun t(s:Double)=TimeRational.fromSeconds(s)
    private fun fixture():TimelineEngine {
        val e=TimelineEngine()
        e.addClip("V1",MediaAsset("a","content://speech","Speech",t(30.0),1080,1920,30.0,true,2,48000),t(4.0),t(5.0),t(15.0)).getOrThrow()
        return e
    }
    private fun TimelineEngine.parent()=projectFlow.value.tracks.first {it.id=="V1"}.clips.single()
    private fun TimelineEngine.captions()=projectFlow.value.tracks.flatMap {it.clips}.filter {it.captionBatchId!=null}

    @Test fun phrasesUseWordTimesAndBreakAtPunctuationAndLongPauses() {
        val result=captionPhrases(listOf(CaptionWord(0.0,"Hello"),CaptionWord(.4,"world."),CaptionWord(.8,"Keep"),CaptionWord(1.2,"going"),CaptionWord(3.0,"Now")),4.0)
        assertEquals(listOf("Hello world.","Keep going","Now"),result.map {it.text})
        assertEquals(.8,result.first().end,0.00001)
        assertTrue(result.zipWithNext().all {(a,b)->a.end<=b.start})
    }
    @Test fun phrasesLimitReadingLengthAndRejectInvalidWordOffsets() {
        val words=(0..19).map {CaptionWord(it*.2,"word$it")}+CaptionWord(Double.NaN,"bad")+CaptionWord(10.0,"outside")
        val result=captionPhrases(words,4.0)
        assertTrue(result.all {it.text.split(" ").size<=6&&it.end>it.start&&it.end<=4})
        assertEquals((0..19).joinToString(" "){"word$it"},result.joinToString(" "){it.text})
    }
    @Test fun silenceProducesNoUtterancesAndSpeechKeepsSmallMargins() {
        val windows=SpeechWindows();repeat(50){windows.accept(0.0)}
        assertTrue(windows.finish(1.0).isEmpty())
        repeat(50){windows.accept(.1)};repeat(30){windows.accept(0.0)}
        val result=windows.finish(2.6)
        assertEquals(1,result.size)
        assertEquals(.84,result.single().start,.0001)
        assertEquals(2.16,result.single().end,.0001)
    }
    @Test fun longSpeechIsBoundedAndAdjacentWindowsNeverOverlap() {
        val windows=SpeechWindows();repeat(1201){windows.accept(.05)}
        val result=windows.finish(24.02)
        assertTrue(result.size>=3)
        assertTrue(result.all {it.end-it.start<=8.001})
        assertTrue(result.zipWithNext().all {(a,b)->a.end<=b.start})
        assertEquals(24.02,result.last().end,.00001)
    }
    @Test fun captionSourceOffsetsMapToTrimmedSpeedAndUndoAsOneOperation() {
        val e=fixture();val parent=e.parent()
        e.configureClip(parent.id,parent.settings,2.0,1f,RippleMode.Independent).getOrThrow()
        val before=e.projectFlow.value
        e.addAutoCaptions(parent.id,listOf(CaptionCue(1.0,3.0,"One"),CaptionCue(4.0,6.0,"Two")),CaptionStyle.Boxed).getOrThrow()
        assertEquals(listOf(t(4.5),t(6.0)),e.captions().map {it.placement.timelineIn})
        assertEquals(t(1.0),e.captions().first().duration())
        assertTrue(e.captions().all {it.parentClipId==parent.id&&it.settings.textBackground})
        assertEquals("V2",e.projectFlow.value.textOverlayTrack(e.captions().first())?.id)
        assertTrue(e.undo());assertEquals(before,e.projectFlow.value)
        assertTrue(e.redo());assertEquals(2,e.captions().size)
    }
    @Test fun replacementPreservesManualTextAndAppendKeepsPreviousBatch() {
        val e=fixture();val id=e.parent().id
        e.addTextToClip(id,"Manual title",t(4.0)).getOrThrow()
        e.addAutoCaptions(id,listOf(CaptionCue(0.0,1.0,"Old")),CaptionStyle.Clean).getOrThrow()
        e.addAutoCaptions(id,listOf(CaptionCue(1.0,2.0,"New")),CaptionStyle.Accent).getOrThrow()
        assertEquals("New",e.captions().single().settings.text)
        assertTrue(e.projectFlow.value.tracks.flatMap {it.clips}.any {it.settings.text=="Manual title"})
        e.addAutoCaptions(id,listOf(CaptionCue(2.0,3.0,"Extra")),CaptionStyle.Clean,false).getOrThrow()
        assertEquals(2,e.captions().size)
    }
    @Test fun invalidOrLockedBatchCannotPartiallyChangeProject() {
        val e=fixture();val id=e.parent().id;val before=e.projectFlow.value
        assertTrue(e.addAutoCaptions(id,listOf(CaptionCue(0.0,2.0,"A"),CaptionCue(1.0,3.0,"B")),CaptionStyle.Clean).isFailure)
        assertEquals(before,e.projectFlow.value)
        e.addTrack(TrackType.Video).getOrThrow();e.setTrackLocked("V2").getOrThrow()
        val locked=e.projectFlow.value
        assertTrue(e.addAutoCaptions(id,listOf(CaptionCue(0.0,1.0,"A")),CaptionStyle.Clean).isFailure)
        assertEquals(locked,e.projectFlow.value)
    }
    @Test fun captionsPersistAndReuseExistingTextPreviewAndExportLayers() {
        val e=fixture();val id=e.parent().id
        e.addAutoCaptions(id,listOf(CaptionCue(0.0,2.0,"Saved caption")),CaptionStyle.Clean).getOrThrow()
        val restored=TimelineEngine(Gson().fromJson(Gson().toJson(e.projectFlow.value),Project::class.java)).projectFlow.value
        val title=restored.textLayersAt(t(5.0)).single()
        assertEquals("Saved caption",title.settings.text)
        assertEquals(id,title.parentClipId);assertNotNull(title.captionBatchId)
        assertTrue(restored.textLayersAt(t(7.0)).isEmpty())
    }

    @Test fun subtitlesGetDedicatedSubtitlesRowAndCanApplyStyleToAll() {
        val e=fixture();val id=e.parent().id
        e.addAutoCaptions(id,listOf(CaptionCue(0.0,2.0,"Sub 1"),CaptionCue(3.0,5.0,"Sub 2")),CaptionStyle.Clean).getOrThrow()
        val rows=e.projectFlow.value.timelineRows()
        val subRow=rows.firstOrNull {it.track.id=="subtitles"}
        assertNotNull(subRow)
        assertEquals("Subtitles",subRow?.track?.name)
        assertEquals(2,subRow?.texts?.size)
        val firstSub=subRow!!.texts.first().first
        val newSettings=firstSub.settings.copy(textAppearance=firstSub.settings.textAppearance.copy(font="Inter",bold=true),textColor=0xFF00BCD4.toInt(),textSize=0.08f)
        e.setSettings(firstSub.id,newSettings).getOrThrow()
        e.projectFlow.value.tracks.flatMap {it.clips}.filter {it.captionBatchId!=null&&it.id!=firstSub.id}.forEach {
            val updated=it.settings.copy(textAppearance=newSettings.textAppearance,textColor=newSettings.textColor,textSize=newSettings.textSize)
            e.setSettings(it.id,updated).getOrThrow()
        }
        val updatedSubs=e.projectFlow.value.tracks.flatMap {it.clips}.filter {it.captionBatchId!=null}
        assertTrue(updatedSubs.all {it.settings.textAppearance.font=="Inter"&&it.settings.textColor==0xFF00BCD4.toInt()&&it.settings.textSize==0.08f})
    }

    @Test fun removeTrackWithSubtitlesIdRemovesAllSubtitleClipsAndRow() {
        val e=fixture();val id=e.parent().id
        e.addAutoCaptions(id,listOf(CaptionCue(0.0,2.0,"Sub 1"),CaptionCue(3.0,5.0,"Sub 2")),CaptionStyle.Clean).getOrThrow()
        assertEquals(2,e.captions().size)
        e.removeTrack("subtitles").getOrThrow()
        assertTrue(e.captions().isEmpty())
        assertTrue(e.projectFlow.value.timelineRows().none { it.track.id == "subtitles" })
    }

    @Test fun addSubtitleCueAddsCueToSubtitles() {
        val e=fixture()
        e.addSubtitleCue(t(6.0),"Manual Subtitle").getOrThrow()
        assertEquals(1,e.captions().size)
        assertEquals("Manual Subtitle",e.captions().single().settings.text)
        assertEquals("Subtitles",e.projectFlow.value.timelineRows().first { it.track.id == "subtitles" }.track.name)
    }
}