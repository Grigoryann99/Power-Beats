use crate::model::*;
use crate::time::TimeRational;

impl Project {
    /// Helper to find a track by id
    pub fn get_track(&self, track_id: &str) -> Result<&Track, TimelineError> {
        self.tracks
            .iter()
            .find(|t| t.id == track_id)
            .ok_or_else(|| TimelineError::TrackNotFound(track_id.to_string()))
    }

    /// Helper to find a mutable track by id
    pub fn get_track_mut(&mut self, track_id: &str) -> Result<&mut Track, TimelineError> {
        self.tracks
            .iter_mut()
            .find(|t| t.id == track_id)
            .ok_or_else(|| TimelineError::TrackNotFound(track_id.to_string()))
    }

    /// Locate which track contains a clip by id
    pub fn find_clip_track_id(&self, clip_id: &str) -> Result<String, TimelineError> {
        for track in &self.tracks {
            if track.clips.iter().any(|c| c.id == clip_id) {
                return Ok(track.id.clone());
            }
        }
        Err(TimelineError::ClipNotFound(clip_id.to_string()))
    }

    /// Add a track to the project
    pub fn add_track(&mut self, track: Track) {
        self.tracks.push(track);
    }

    /// Add a media asset to the project catalog
    pub fn add_asset(&mut self, asset: MediaAsset) {
        self.assets.push(asset);
    }

    /// Find asset by id
    pub fn get_asset(&self, asset_id: &str) -> Result<&MediaAsset, TimelineError> {
        self.assets
            .iter()
            .find(|a| a.id == asset_id)
            .ok_or_else(|| TimelineError::AssetNotFound(asset_id.to_string()))
    }

    /// Add a clip to a track
    pub fn add_clip(
        &mut self,
        track_id: &str,
        clip: Clip,
        ripple_mode: RippleMode,
    ) -> Result<(), TimelineError> {
        let track = self.get_track_mut(track_id)?;
        if track.is_locked {
            return Err(TimelineError::TrackLocked(track_id.to_string()));
        }

        let clip_in = clip.placement.timeline_in;
        let clip_out = clip.placement.timeline_out;
        let clip_dur = clip.duration();

        match ripple_mode {
            RippleMode::Independent => {
                // Check for overlapping clips on this track
                for existing in &track.clips {
                    let ex_in = existing.placement.timeline_in;
                    let ex_out = existing.placement.timeline_out;
                    if (clip_in < ex_out) && (clip_out > ex_in) {
                        return Err(TimelineError::ClipOverlap(track_id.to_string(), clip_in));
                    }
                }
                track.clips.push(clip);
                track.sort_clips();
            }
            RippleMode::RippleTrack => {
                // Ripple subsequent clips on this track forward
                for existing in &mut track.clips {
                    if existing.placement.timeline_in >= clip_in {
                        existing.placement.timeline_in += clip_dur;
                        existing.placement.timeline_out += clip_dur;
                    }
                }
                track.clips.push(clip);
                track.sort_clips();
            }
            RippleMode::RippleAll => {
                // Ripple subsequent clips on all participating unlocked tracks forward
                for t in &mut self.tracks {
                    if !t.is_locked {
                        for existing in &mut t.clips {
                            if existing.placement.timeline_in >= clip_in {
                                existing.placement.timeline_in += clip_dur;
                                existing.placement.timeline_out += clip_dur;
                            }
                        }
                        t.sort_clips();
                    }
                }
                let target_track = self.get_track_mut(track_id)?;
                target_track.clips.push(clip);
                target_track.sort_clips();
            }
        }

        Ok(())
    }

    /// Trim clip out point (end of clip)
    /// In Independent Mode: only this clip's duration changes. Other clips and tracks DO NOT move.
    pub fn trim_clip_out(
        &mut self,
        clip_id: &str,
        new_source_out: TimeRational,
        ripple_mode: RippleMode,
    ) -> Result<(), TimelineError> {
        let track_id = self.find_clip_track_id(clip_id)?;
        let track = self.get_track(&track_id)?;
        if track.is_locked {
            return Err(TimelineError::TrackLocked(track_id));
        }

        let clip_index = track
            .clips
            .iter()
            .position(|c| c.id == clip_id)
            .ok_or_else(|| TimelineError::ClipNotFound(clip_id.to_string()))?;

        let old_clip = &track.clips[clip_index];
        let asset = self.get_asset(&old_clip.asset_id)?;

        if new_source_out <= old_clip.trim_range.source_in {
            return Err(TimelineError::InvalidTrimRange(old_clip.trim_range.source_in, new_source_out));
        }
        if new_source_out > asset.duration {
            return Err(TimelineError::DurationExceeded(new_source_out, asset.duration));
        }

        let old_timeline_out = old_clip.placement.timeline_out;
        let speed = old_clip.speed_multiplier;
        let new_source_duration = new_source_out - old_clip.trim_range.source_in;
        let new_timeline_duration = TimeRational::from_seconds(new_source_duration.to_seconds() / speed);
        let new_timeline_out = old_clip.placement.timeline_in + new_timeline_duration;

        let delta = new_timeline_out - old_timeline_out;

        match ripple_mode {
            RippleMode::Independent => {
                // Verify no collision with the NEXT clip on the track if expanding
                if delta.num > 0 && clip_index + 1 < track.clips.len() {
                    let next_in = track.clips[clip_index + 1].placement.timeline_in;
                    if new_timeline_out > next_in {
                        return Err(TimelineError::ClipOverlap(track_id.clone(), next_in));
                    }
                }

                let track_mut = self.get_track_mut(&track_id)?;
                let clip_mut = &mut track_mut.clips[clip_index];
                clip_mut.trim_range.source_out = new_source_out;
                clip_mut.placement.timeline_out = new_timeline_out;
            }
            RippleMode::RippleTrack => {
                let track_mut = self.get_track_mut(&track_id)?;
                track_mut.clips[clip_index].trim_range.source_out = new_source_out;
                track_mut.clips[clip_index].placement.timeline_out = new_timeline_out;

                // Shift all subsequent clips on this track
                for i in (clip_index + 1)..track_mut.clips.len() {
                    track_mut.clips[i].placement.timeline_in += delta;
                    track_mut.clips[i].placement.timeline_out += delta;
                }
            }
            RippleMode::RippleAll => {
                let track_mut = self.get_track_mut(&track_id)?;
                track_mut.clips[clip_index].trim_range.source_out = new_source_out;
                track_mut.clips[clip_index].placement.timeline_out = new_timeline_out;

                // Shift all subsequent clips across all unlocked tracks
                for t in &mut self.tracks {
                    if !t.is_locked {
                        for c in &mut t.clips {
                            if c.id != clip_id && c.placement.timeline_in >= old_timeline_out {
                                c.placement.timeline_in += delta;
                                c.placement.timeline_out += delta;
                            }
                        }
                    }
                }
            }
        }

        Ok(())
    }

    /// Trim clip in point (start of clip)
    pub fn trim_clip_in(
        &mut self,
        clip_id: &str,
        new_source_in: TimeRational,
        ripple_mode: RippleMode,
    ) -> Result<(), TimelineError> {
        let track_id = self.find_clip_track_id(clip_id)?;
        let track = self.get_track(&track_id)?;
        if track.is_locked {
            return Err(TimelineError::TrackLocked(track_id));
        }

        let clip_index = track
            .clips
            .iter()
            .position(|c| c.id == clip_id)
            .ok_or_else(|| TimelineError::ClipNotFound(clip_id.to_string()))?;

        let old_clip = &track.clips[clip_index];

        if new_source_in >= old_clip.trim_range.source_out {
            return Err(TimelineError::InvalidTrimRange(new_source_in, old_clip.trim_range.source_out));
        }
        if new_source_in.is_negative() {
            return Err(TimelineError::NegativePosition(new_source_in));
        }

        let _old_timeline_in = old_clip.placement.timeline_in;
        let speed = old_clip.speed_multiplier;
        let new_source_duration = old_clip.trim_range.source_out - new_source_in;
        let new_timeline_duration = TimeRational::from_seconds(new_source_duration.to_seconds() / speed);

        match ripple_mode {
            RippleMode::Independent => {
                // In independent mode: changing source_in advances timeline_in without shifting other clips
                let new_timeline_in = old_clip.placement.timeline_out - new_timeline_duration;
                if clip_index > 0 {
                    let prev_out = track.clips[clip_index - 1].placement.timeline_out;
                    if new_timeline_in < prev_out {
                        return Err(TimelineError::ClipOverlap(track_id.clone(), new_timeline_in));
                    }
                }
                let track_mut = self.get_track_mut(&track_id)?;
                let clip_mut = &mut track_mut.clips[clip_index];
                clip_mut.trim_range.source_in = new_source_in;
                clip_mut.placement.timeline_in = new_timeline_in;
            }
            RippleMode::RippleTrack => {
                let delta = old_clip.placement.duration() - new_timeline_duration;
                let track_mut = self.get_track_mut(&track_id)?;
                track_mut.clips[clip_index].trim_range.source_in = new_source_in;
                track_mut.clips[clip_index].placement.timeline_out = track_mut.clips[clip_index].placement.timeline_in + new_timeline_duration;

                // Shift subsequent clips back
                for i in (clip_index + 1)..track_mut.clips.len() {
                    track_mut.clips[i].placement.timeline_in -= delta;
                    track_mut.clips[i].placement.timeline_out -= delta;
                }
            }
            RippleMode::RippleAll => {
                let delta = old_clip.placement.duration() - new_timeline_duration;
                let old_timeline_out = old_clip.placement.timeline_out;
                let track_mut = self.get_track_mut(&track_id)?;
                track_mut.clips[clip_index].trim_range.source_in = new_source_in;
                track_mut.clips[clip_index].placement.timeline_out = track_mut.clips[clip_index].placement.timeline_in + new_timeline_duration;

                for t in &mut self.tracks {
                    if !t.is_locked {
                        for c in &mut t.clips {
                            if c.id != clip_id && c.placement.timeline_in >= old_timeline_out {
                                c.placement.timeline_in -= delta;
                                c.placement.timeline_out -= delta;
                            }
                        }
                    }
                }
            }
        }

        Ok(())
    }

    /// Split clip at a specific timeline timestamp
    pub fn split_clip(
        &mut self,
        clip_id: &str,
        split_time: TimeRational,
    ) -> Result<(String, String), TimelineError> {
        let track_id = self.find_clip_track_id(clip_id)?;
        let track = self.get_track_mut(&track_id)?;
        if track.is_locked {
            return Err(TimelineError::TrackLocked(track_id));
        }

        let clip_index = track
            .clips
            .iter()
            .position(|c| c.id == clip_id)
            .ok_or_else(|| TimelineError::ClipNotFound(clip_id.to_string()))?;

        let old_clip = &track.clips[clip_index];
        if split_time <= old_clip.placement.timeline_in || split_time >= old_clip.placement.timeline_out {
            return Err(TimelineError::SplitPointOutsideRange(
                split_time,
                old_clip.placement.timeline_in,
                old_clip.placement.timeline_out,
            ));
        }

        // Calculate source split offset
        let timeline_offset = split_time - old_clip.placement.timeline_in;
        let source_offset = TimeRational::from_seconds(timeline_offset.to_seconds() * old_clip.speed_multiplier);
        let split_source_point = old_clip.trim_range.source_in + source_offset;

        let part1_id = old_clip.id.clone();
        let part2_id = crate::id::generate_uuid();

        let mut clip2 = old_clip.clone();
        clip2.id = part2_id.clone();
        clip2.name = format!("{}_split", old_clip.name);
        clip2.placement.timeline_in = split_time;
        clip2.placement.timeline_out = old_clip.placement.timeline_out;
        clip2.trim_range.source_in = split_source_point;
        clip2.trim_range.source_out = old_clip.trim_range.source_out;

        // Mutate clip1
        let clip1 = &mut track.clips[clip_index];
        clip1.placement.timeline_out = split_time;
        clip1.trim_range.source_out = split_source_point;

        track.clips.insert(clip_index + 1, clip2);

        Ok((part1_id, part2_id))
    }

    /// Move a clip to a new position and/or new track
    pub fn move_clip(
        &mut self,
        clip_id: &str,
        target_track_id: &str,
        new_timeline_in: TimeRational,
        ripple_mode: RippleMode,
    ) -> Result<(), TimelineError> {
        let src_track_id = self.find_clip_track_id(clip_id)?;
        let src_track = self.get_track(&src_track_id)?;
        if src_track.is_locked {
            return Err(TimelineError::TrackLocked(src_track_id));
        }
        let target_track = self.get_track(target_track_id)?;
        if target_track.is_locked {
            return Err(TimelineError::TrackLocked(target_track_id.to_string()));
        }

        // Find clip
        let clip_index = src_track
            .clips
            .iter()
            .position(|c| c.id == clip_id)
            .unwrap();
        let mut clip = self.get_track_mut(&src_track_id)?.clips.remove(clip_index);

        let duration = clip.duration();
        let new_timeline_out = new_timeline_in + duration;
        clip.placement.track_id = target_track_id.to_string();
        clip.placement.timeline_in = new_timeline_in;
        clip.placement.timeline_out = new_timeline_out;

        self.add_clip(target_track_id, clip, ripple_mode)
    }

    /// Remove a clip from its track
    pub fn remove_clip(&mut self, clip_id: &str, ripple_mode: RippleMode) -> Result<Clip, TimelineError> {
        let track_id = self.find_clip_track_id(clip_id)?;
        let track = self.get_track(&track_id)?;
        if track.is_locked {
            return Err(TimelineError::TrackLocked(track_id));
        }

        let clip_index = track
            .clips
            .iter()
            .position(|c| c.id == clip_id)
            .ok_or_else(|| TimelineError::ClipNotFound(clip_id.to_string()))?;

        let track_mut = self.get_track_mut(&track_id)?;
        let removed_clip = track_mut.clips.remove(clip_index);
        let removed_dur = removed_clip.duration();
        let removed_out = removed_clip.placement.timeline_out;

        match ripple_mode {
            RippleMode::Independent => {
                // Gap is left intentionally! Do not move subsequent clips.
            }
            RippleMode::RippleTrack => {
                for c in &mut track_mut.clips {
                    if c.placement.timeline_in >= removed_out {
                        c.placement.timeline_in -= removed_dur;
                        c.placement.timeline_out -= removed_dur;
                    }
                }
            }
            RippleMode::RippleAll => {
                for t in &mut self.tracks {
                    if !t.is_locked {
                        for c in &mut t.clips {
                            if c.placement.timeline_in >= removed_out {
                                c.placement.timeline_in -= removed_dur;
                                c.placement.timeline_out -= removed_dur;
                            }
                        }
                    }
                }
            }
        }

        Ok(removed_clip)
    }

    /// Duplicate a clip immediately following it on the same track or next available space
    pub fn duplicate_clip(&mut self, clip_id: &str) -> Result<String, TimelineError> {
        let track_id = self.find_clip_track_id(clip_id)?;
        let track = self.get_track(&track_id)?;
        let clip = track
            .clips
            .iter()
            .find(|c| c.id == clip_id)
            .ok_or_else(|| TimelineError::ClipNotFound(clip_id.to_string()))?
            .clone();

        let new_id = crate::id::generate_uuid();
        let mut dup = clip.clone();
        dup.id = new_id.clone();
        dup.name = format!("{}_copy", clip.name);
        dup.placement.timeline_in = clip.placement.timeline_out;
        dup.placement.timeline_out = dup.placement.timeline_in + clip.duration();

        self.add_clip(&track_id, dup, RippleMode::Independent)?;
        Ok(new_id)
    }

    /// Find all empty gaps on a track
    pub fn find_gaps(&self, track_id: &str) -> Result<Vec<Gap>, TimelineError> {
        let track = self.get_track(track_id)?;
        let mut gaps = Vec::new();

        if track.clips.is_empty() {
            return Ok(gaps);
        }

        // Check if there is a gap before the first clip
        if track.clips[0].placement.timeline_in.num > 0 {
            gaps.push(Gap {
                start: TimeRational::ZERO,
                end: track.clips[0].placement.timeline_in,
            });
        }

        // Gaps between consecutive clips
        for i in 0..(track.clips.len() - 1) {
            let current_out = track.clips[i].placement.timeline_out;
            let next_in = track.clips[i + 1].placement.timeline_in;
            if next_in > current_out {
                gaps.push(Gap {
                    start: current_out,
                    end: next_in,
                });
            }
        }

        Ok(gaps)
    }

    /// Explicitly remove a gap, moving subsequent clips backward
    pub fn remove_gap(
        &mut self,
        track_id: &str,
        gap_start: TimeRational,
        gap_end: TimeRational,
    ) -> Result<(), TimelineError> {
        let track = self.get_track_mut(track_id)?;
        if track.is_locked {
            return Err(TimelineError::TrackLocked(track_id.to_string()));
        }
        if gap_start >= gap_end {
            return Ok(());
        }

        let gap_duration = gap_end - gap_start;

        for clip in &mut track.clips {
            if clip.placement.timeline_in >= gap_end {
                clip.placement.timeline_in -= gap_duration;
                clip.placement.timeline_out -= gap_duration;
            }
        }

        Ok(())
    }

    /// Link two clips together (e.g., imported video and its detached audio)
    pub fn link_clips(&mut self, clip_a_id: &str, clip_b_id: &str) -> Result<(), TimelineError> {
        let track_a_id = self.find_clip_track_id(clip_a_id)?;
        let track_b_id = self.find_clip_track_id(clip_b_id)?;

        let track_a = self.get_track_mut(&track_a_id)?;
        if let Some(c) = track_a.clips.iter_mut().find(|c| c.id == clip_a_id) {
            if !c.linked_clip_ids.contains(&clip_b_id.to_string()) {
                c.linked_clip_ids.push(clip_b_id.to_string());
            }
        }

        let track_b = self.get_track_mut(&track_b_id)?;
        if let Some(c) = track_b.clips.iter_mut().find(|c| c.id == clip_b_id) {
            if !c.linked_clip_ids.contains(&clip_a_id.to_string()) {
                c.linked_clip_ids.push(clip_a_id.to_string());
            }
        }

        Ok(())
    }

    /// Unlink a clip from any other clips
    pub fn unlink_clip(&mut self, clip_id: &str) -> Result<(), TimelineError> {
        let track_id = self.find_clip_track_id(clip_id)?;
        let track = self.get_track_mut(&track_id)?;
        let linked = if let Some(c) = track.clips.iter_mut().find(|c| c.id == clip_id) {
            let l = c.linked_clip_ids.clone();
            c.linked_clip_ids.clear();
            l
        } else {
            return Err(TimelineError::ClipNotFound(clip_id.to_string()));
        };

        for other_id in linked {
            if let Ok(other_track_id) = self.find_clip_track_id(&other_id) {
                if let Ok(other_track) = self.get_track_mut(&other_track_id) {
                    if let Some(c) = other_track.clips.iter_mut().find(|c| c.id == other_id) {
                        c.linked_clip_ids.retain(|id| id != clip_id);
                    }
                }
            }
        }

        Ok(())
    }

    /// Snapping calculation: given a target time on the timeline and a tolerance,
    /// returns the nearest snap point (clip edges across all unlocked tracks, playhead, 0)
    pub fn calculate_snapping(
        &self,
        time: TimeRational,
        tolerance: TimeRational,
    ) -> Option<TimeRational> {
        let mut candidates = vec![TimeRational::ZERO, self.playhead_position];

        for track in &self.tracks {
            if !track.is_locked {
                for clip in &track.clips {
                    candidates.push(clip.placement.timeline_in);
                    candidates.push(clip.placement.timeline_out);
                }
            }
        }

        let mut closest: Option<TimeRational> = None;
        let mut min_diff = tolerance;

        for candidate in candidates {
            let diff = if candidate >= time {
                candidate - time
            } else {
                time - candidate
            };
            if diff <= min_diff {
                min_diff = diff;
                closest = Some(candidate);
            }
        }

        closest
    }

    /// Query active clips at a specific playback position
    pub fn get_active_clips_at(&self, time: TimeRational) -> Vec<&Clip> {
        let mut active = Vec::new();
        for track in &self.tracks {
            if !track.is_muted {
                for clip in &track.clips {
                    if !clip.is_disabled
                        && time >= clip.placement.timeline_in
                        && time < clip.placement.timeline_out
                    {
                        active.push(clip);
                    }
                }
            }
        }
        active
    }
}
