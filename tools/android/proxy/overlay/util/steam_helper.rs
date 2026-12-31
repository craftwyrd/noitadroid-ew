use crate::game_settings::GameMode;

pub struct LobbyExtraData {
    pub name: String,
    pub game_mode: Option<GameMode>,
}
