//! In place of the proxy's voice chat, which the app doesn't have: `AudioSettings::disabled` keeps it from being made.
use std::sync::mpsc::TryRecvError;

use super::omni::OmniPeerId;
use crate::AudioSettings;

pub(crate) enum AudioManager {}

impl AudioManager {
    pub fn new(_: AudioSettings) -> Self {
        unreachable!("voice chat is off")
    }
    pub fn recv_audio(&mut self) -> Result<Vec<u8>, TryRecvError> {
        match *self {}
    }
    #[allow(clippy::too_many_arguments)]
    pub fn play_audio(
        &mut self,
        _: AudioSettings,
        _: (i32, i32),
        _: OmniPeerId,
        _: Vec<Vec<u8>>,
        _: bool,
        _: (i32, i32),
        _: f32,
    ) {
        match *self {}
    }
}
