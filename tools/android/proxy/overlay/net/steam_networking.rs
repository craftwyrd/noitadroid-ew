//! In place of the proxy's Steam rooms: a peer that can't exist.
use std::fmt::Display;

use steamworks::{LobbyId, SteamError, SteamId};
use tangled::{PeerState, Reliability};

use super::omni::OmniNetworkEvent;
use crate::steam_helper::LobbyExtraData;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ConnectError {}

impl Display for ConnectError {
    fn fmt(&self, _: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match *self {}
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ExtraPeerState {
    Tangled(PeerState),
    CouldNotConnect(ConnectError),
}

pub enum SteamPeer {}

impl SteamPeer {
    pub fn flush(&self) {
        match *self {}
    }
    pub fn send_message(&self, _: SteamId, _: &[u8], _: Reliability) -> Result<(), SteamError> {
        match *self {}
    }
    pub fn broadcast_message(&self, _: &[u8], _: Reliability) {
        match *self {}
    }
    pub fn recv(&self) -> Vec<OmniNetworkEvent> {
        match *self {}
    }
    pub fn get_peer_ids(&self) -> Vec<SteamId> {
        match *self {}
    }
    pub fn my_id(&self) -> SteamId {
        match *self {}
    }
    pub fn host_id(&self) -> SteamId {
        match *self {}
    }
    pub fn lobby_id(&self) -> Option<LobbyId> {
        match *self {}
    }
    pub fn state(&self) -> ExtraPeerState {
        match *self {}
    }
    pub fn is_host(&self) -> bool {
        match *self {}
    }
    pub(crate) fn update_lobby_data(&self, _: LobbyExtraData) {
        match *self {}
    }
}
