//! Noita Entangled Worlds' proxy as a library of the Android app: joining a room by IP address. The network code is
//! the proxy's own, staged next to this by tools/android/build_proxy.py; the app's Java side (ProxyService.java) draws what
//! `session::status` says.
#![allow(dead_code, unused_imports)]

use std::{
    net::{IpAddr, SocketAddr, ToSocketAddrs},
    ops::Deref,
    sync::{Arc, atomic::Ordering},
    thread::JoinHandle,
};

use audio_settings::AudioSettings;
use bookkeeping::{mod_manager, releases};
use game_settings::{DefaultSettings, GameSettings};
use player_cosmetics::player_path;
use player_settings::{PlayerAppearance, PlayerColor, PlayerPicker};
use util::{lang, lang::tr, steam_helper};

mod audio_settings;
mod bookkeeping;
mod game_settings;
mod lobby_code;
mod net;
mod paths;
mod perks;
mod player_cosmetics;
mod player_settings;
mod util;

mod jni_api;
pub mod session;

const DEFAULT_PORT: u16 = 5123;

/// As the proxy's own (its lib.rs).
fn parse_connect_addr(raw: &str) -> eyre::Result<SocketAddr> {
    let addr = raw.trim();
    if let Ok(addr) = addr.parse::<SocketAddr>() {
        return Ok(addr);
    }
    if let Ok(ip) = addr.parse::<IpAddr>() {
        return Ok(SocketAddr::new(ip, DEFAULT_PORT));
    }
    let mut addrs = if addr.contains(':') {
        addr.to_socket_addrs()?
    } else {
        (addr, DEFAULT_PORT).to_socket_addrs()?
    };
    addrs.next().ok_or_else(|| eyre::eyre!("could not resolve address: {addr}"))
}

/// A room's network thread, which ends with this.
struct Room(Arc<net::NetManager>, Option<JoinHandle<()>>);

impl Deref for Room {
    type Target = Arc<net::NetManager>;

    fn deref(&self) -> &Self::Target {
        &self.0
    }
}

impl Drop for Room {
    fn drop(&mut self) {
        self.0.continue_running.store(false, Ordering::Relaxed);
        if self.1.take().unwrap().join().is_err() {
            tracing::error!("Net thread panicked");
        }
    }
}
