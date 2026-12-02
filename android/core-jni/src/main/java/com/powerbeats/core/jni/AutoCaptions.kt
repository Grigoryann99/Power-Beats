package com.powerbeats.core.jni

import java.util.UUID

/** Times are seconds from the beginning of the selected source trim, before playback speed. */
data class CaptionCue(val start:Double,val end:Double,val text:String)
data class CaptionWord(val start:Double,val text:String,val end:Double=Double.NaN)

data class CaptionOptions(val wordsPerCaption:Int=5,val multiline:Boolean=false,val uppercase:Boolean=false,
    val hidePunctuation:Boolean=false)

fun captionsFromWords(words:List<CaptionWord>,duration:Double,options:CaptionOptions=CaptionOptions()):List<CaptionCue> {
    require(duration.isFinite()&&duration>0)
    val clean=words.filter {it.start.isFinite()&&it.end.isFinite()&&it.start>=0&&it.end>it.start&&it.start<duration&&it.text.isNotBlank()}.sortedBy {it.start}
    val result=mutableListOf<CaptionCue>();var first=0
    val limit=options.wordsPerCaption.coerceIn(1,8)
    while(first<clean.size) {
        var last=first+1
        while(last<clean.size&&last-first<limit&&clean[last].start-clean[first].start<3.0&&
            clean[last].start-clean[last-1].end<.65)last++
        val from=clean[first].start
        val to=minOf(duration,clean.getOrNull(last)?.start?:duration,clean[last-1].end+.12)
        val texts=clean.subList(first,last).map {word->
            val value=if(options.hidePunctuation)word.text.filterNot {it in ".,!?;:"}else word.text
            if(options.uppercase)value.uppercase(java.util.Locale.US)else value
        }
        val text=if(options.multiline&&texts.size>2)texts.take((texts.size+1)/2).joinToString(" ")+"\n"+texts.drop((texts.size+1)/2).joinToString(" ")else texts.joinToString(" ")
        if(to>from&&text.isNotBlank())result+=CaptionCue(from,to,text)
        first=last
    }
    return result
}

fun captionPhrases(words:List<CaptionWord>,duration:Double):List<CaptionCue> {
    require(duration.isFinite()&&duration>0)
    val clean=words.filter {it.start.isFinite()&&it.start>=0&&it.start<duration&&it.text.isNotBlank()}.sortedBy {it.start}
    val result=mutableListOf<CaptionCue>();var from=0
    while(from<clean.size) {
        var to=from+1
        while(to<clean.size&&to-from<6&&clean[to].start-clean[from].start<3.0&&
            clean[to].start-clean[to-1].start<.8&&!Regex("[.!?]$").containsMatchIn(clean[to-1].text.trim()))to++
        val start=clean[from].start
        val end=minOf(duration,clean.getOrNull(to)?.start?:duration)
        if(end>start)result+=CaptionCue(start,end,clean.subList(from,to).joinToString(" "){it.text.trim()})
        from=to
    }
    return result
}

enum class CaptionStyle { Clean, Boxed, Accent, Bold, Neon, Pop, Mono, Soft, Editorial;
    fun settings(text:String)=ClipSettings(text=text,textX=.5f,textY=.82f,textSize=.055f,
        textColor=when(this){Accent->0xFF83E6ED.toInt();Neon->0xFFD8FF63.toInt();Soft->0xFFFFC7E7.toInt();else->-1},
        textBackground=this==Boxed||this==Pop,
        textAppearance=TextAppearance(font=when(this){Mono->"Mono";Editorial->"Serif";else->"Sans"},bold=this!=Soft&&this!=Editorial,
            italic=this==Editorial,strokeWidth=if(this==Boxed||this==Pop)0f else if(this==Bold).0025f else .0018f,
            shadow=this!=Boxed&&this!=Pop,backgroundColor=if(this==Pop)0xFF7738DC.toInt()else 0xC9000000.toInt()))
}

/** One transaction: replacement never removes manually added titles. */
internal fun Project.withAutoCaptions(parentId:String,cues:List<CaptionCue>,style:CaptionStyle,replace:Boolean):Project {
    val track=tracks.firstOrNull {t->t.trackType==TrackType.Video&&t.clips.any {it.id==parentId}}?:error("Select a video clip")
    val parent=track.clips.first {it.id==parentId}
    require(!track.isLocked&&!parent.settings.reverse){"Unlock the video clip and turn off Reverse before generating captions"}
    require(tracks.takeWhile {it.id!=track.id}.lastOrNull {it.trackType==TrackType.Video}?.isLocked!=true){"Unlock the overlay track before adding captions"}
    require(cues.isNotEmpty()&&cues.size<=3000){"No captions to add"}
    val frame=1.0/frameRate;val duration=parent.trimRange.duration().toSeconds()
    val sorted=cues.sortedBy {it.start}
    require(sorted.all {it.start.isFinite()&&it.end.isFinite()&&it.start>=0&&it.end<=duration+.00001&&
        (it.end-it.start)/parent.speedMultiplier>=frame-.000001&&it.text.isNotBlank()&&it.text.length<=1000}&&
        sorted.zipWithNext().all {(a,b)->a.end<=b.start+.000001}){"Check caption timing: captions must stay inside the clip and cannot overlap"}
    val storage=tracks.firstOrNull {it.isInlineTextStorage()&&!it.isLocked&&!it.isMuted}
        ?:Track("text-${UUID.randomUUID()}","Text",TrackType.Text)
    val batch=UUID.randomUUID().toString()
    val added=sorted.map {cue->
        val start=parent.placement.timelineIn+TimeRational.fromSeconds(cue.start/parent.speedMultiplier)
        val end=minOf(parent.placement.timelineOut,parent.placement.timelineIn+TimeRational.fromSeconds(cue.end/parent.speedMultiplier))
        Clip(UUID.randomUUID().toString(),cue.text.trim().take(40),TEXT_LAYER_ASSET,
            ClipPlacement(storage.id,start,end),TrimRange(TimeRational.ZERO,end-start),isMuted=true,
            settings=style.settings(cue.text.trim()),parentClipId=parentId,captionBatchId=batch)
    }
    val all=if(tracks.any {it.id==storage.id})tracks else listOf(storage)+tracks
    return copy(tracks=all.map {t->t.copy(clips=t.clips.filterNot {replace&&it.parentClipId==parentId&&it.captionBatchId!=null}+
        if(t.id==storage.id)added else emptyList())}).withTextOverlayTracks()
}
