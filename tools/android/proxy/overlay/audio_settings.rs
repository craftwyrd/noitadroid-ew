//! What the network code reads of the proxy's voice settings.
#[derive(Debug, Clone)]
pub struct AudioSettings {
    pub player_position: bool,
    pub global: bool,
    pub push_to_talk: bool,
    pub mute_in: bool,
    pub mute_in_while_polied: bool,
    pub mute_in_while_dead: bool,
    pub disabled: bool,
    pub loopback: bool,
    pub global_input_volume: f32,
}

impl AudioSettings {
    pub fn off() -> Self {
        Self {
            player_position: true,
            global: false,
            push_to_talk: true,
            mute_in: true,
            mute_in_while_polied: true,
            mute_in_while_dead: false,
            disabled: true,
            loopback: false,
            global_input_volume: 0.0,
        }
    }
}
