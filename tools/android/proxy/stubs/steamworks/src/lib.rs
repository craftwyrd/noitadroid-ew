//! The few Steam types that the proxy's IP rooms mention. There is no Steam on Android.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct SteamId(u64);

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct LobbyId(u64);

impl SteamId {
    pub fn raw(self) -> u64 {
        self.0
    }
    pub fn from_raw(id: u64) -> Self {
        Self(id)
    }
}

impl LobbyId {
    pub fn raw(self) -> u64 {
        self.0
    }
    pub fn from_raw(id: u64) -> Self {
        Self(id)
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum SteamError {
    Generic,
    Ignored,
    InvalidParameter,
    InvalidState,
    InvalidSteamID,
    LimitExceeded,
    NoConnection,
}
