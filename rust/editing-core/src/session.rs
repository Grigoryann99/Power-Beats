use crate::commands::EditCommand;
use powerbeats_timeline::{Project, TimelineError};

pub const DEFAULT_MAX_HISTORY_DEPTH: usize = 50;

pub struct ProjectSession {
    pub project: Project,
    pub undo_stack: Vec<Project>,
    pub redo_stack: Vec<Project>,
    pub max_history_depth: usize,
    pub is_dirty: bool,
}

impl ProjectSession {
    pub fn new(project: Project) -> Self {
        Self {
            project,
            undo_stack: Vec::new(),
            redo_stack: Vec::new(),
            max_history_depth: DEFAULT_MAX_HISTORY_DEPTH,
            is_dirty: false,
        }
    }

    pub fn can_undo(&self) -> bool {
        !self.undo_stack.is_empty()
    }

    pub fn can_redo(&self) -> bool {
        !self.redo_stack.is_empty()
    }

    /// Push current state to undo stack before executing a mutating command
    fn record_undo_point(&mut self) {
        if self.undo_stack.len() >= self.max_history_depth {
            self.undo_stack.remove(0);
        }
        self.undo_stack.push(self.project.clone());
        self.redo_stack.clear();
        self.is_dirty = true;
    }

    pub fn apply_command(&mut self, command: EditCommand) -> Result<(), TimelineError> {
        match command {
            EditCommand::AddClip { track_id, clip, ripple_mode } => {
                self.record_undo_point();
                self.project.add_clip(&track_id, clip, ripple_mode)?;
            }
            EditCommand::TrimClipOut { clip_id, new_source_out, ripple_mode } => {
                self.record_undo_point();
                self.project.trim_clip_out(&clip_id, new_source_out, ripple_mode)?;
            }
            EditCommand::TrimClipIn { clip_id, new_source_in, ripple_mode } => {
                self.record_undo_point();
                self.project.trim_clip_in(&clip_id, new_source_in, ripple_mode)?;
            }
            EditCommand::SplitClip { clip_id, split_time } => {
                self.record_undo_point();
                self.project.split_clip(&clip_id, split_time)?;
            }
            EditCommand::MoveClip { clip_id, target_track_id, new_timeline_in, ripple_mode } => {
                self.record_undo_point();
                self.project.move_clip(&clip_id, &target_track_id, new_timeline_in, ripple_mode)?;
            }
            EditCommand::RemoveClip { clip_id, ripple_mode } => {
                self.record_undo_point();
                self.project.remove_clip(&clip_id, ripple_mode)?;
            }
            EditCommand::SetClipVolume { clip_id, volume } => {
                let track_id = self.project.find_clip_track_id(&clip_id)?;
                self.record_undo_point();
                let track = self.project.get_track_mut(&track_id)?;
                if let Some(c) = track.clips.iter_mut().find(|c| c.id == clip_id) {
                    c.volume = volume;
                }
            }
            EditCommand::SetClipOpacity { clip_id, opacity } => {
                let track_id = self.project.find_clip_track_id(&clip_id)?;
                self.record_undo_point();
                let track = self.project.get_track_mut(&track_id)?;
                if let Some(c) = track.clips.iter_mut().find(|c| c.id == clip_id) {
                    c.opacity = opacity;
                }
            }
            EditCommand::UpdateEffectParam { clip_id, effect_id, params_json } => {
                let track_id = self.project.find_clip_track_id(&clip_id)?;
                self.record_undo_point();
                let track = self.project.get_track_mut(&track_id)?;
                if let Some(c) = track.clips.iter_mut().find(|c| c.id == clip_id) {
                    if let Some(eff) = c.effects.iter_mut().find(|e| e.id == effect_id) {
                        eff.params_json = params_json;
                    }
                }
            }
            EditCommand::SetPlayhead { time } => {
                self.project.playhead_position = time;
                // Playhead move does not record an undo point
            }
        }
        Ok(())
    }

    pub fn undo(&mut self) -> bool {
        if let Some(previous_state) = self.undo_stack.pop() {
            self.redo_stack.push(self.project.clone());
            self.project = previous_state;
            self.is_dirty = true;
            true
        } else {
            false
        }
    }

    pub fn redo(&mut self) -> bool {
        if let Some(next_state) = self.redo_stack.pop() {
            self.undo_stack.push(self.project.clone());
            self.project = next_state;
            self.is_dirty = true;
            true
        } else {
            false
        }
    }
}
