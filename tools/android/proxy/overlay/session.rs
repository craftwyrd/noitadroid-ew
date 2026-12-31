//! The one room the app can be in.
use std::{
    fmt::Write as _,
    fs::File,
    path::PathBuf,
    sync::{LazyLock, Mutex, Once, atomic::Ordering},
};

use tangled::{Peer, PeerState};
use tracing::info;

use crate::{
    AudioSettings, Room,
    bookkeeping::{
        save_library::SaveLibrary,
        save_state::SaveState,
    },
    lang,
    net::{NetManager, NetManagerInit, NetManagerPaths, omni::PeerVariant},
    parse_connect_addr,
    paths::{NOITA_QUANTEW_INSTALL, QUANTEW_PLAYER_SPRITESHEET},
    player_settings::PlayerAppearance,
};

#[derive(Clone)]
pub struct Config {
    pub nickname: String,
    /// The room's address, with its port or without.
    pub address: String,
    /// Noita's folder.
    pub game: PathBuf,
    /// Has `save00` in it.
    pub saves: PathBuf,
    /// The proxy's own files.
    pub data: PathBuf,
    /// Where the game finds this proxy, on this device.
    pub game_port: u16,
    /// As in assets/lang.
    pub language: String,
}

enum State {
    Idle,
    Connecting(Peer, Config),
    InRoom(Room, Config),
}

struct Session {
    state: State,
    /// Why the last room ended or couldn't be joined.
    error: Option<String>,
}

/// The connection's tasks run here, as in the proxy's `#[tokio::main]`.
static RUNTIME: LazyLock<tokio::runtime::Runtime> = LazyLock::new(|| {
    tokio::runtime::Builder::new_multi_thread().worker_threads(2).enable_all().build().expect("a tokio runtime")
});

static SESSION: Mutex<Session> = Mutex::new(Session { state: State::Idle, error: None });

fn session() -> std::sync::MutexGuard<'static, Session> {
    SESSION.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn start_log(config: &Config) {
    static ONCE: Once = Once::new();
    ONCE.call_once(|| {
        if let Ok(file) = File::create(config.data.join("ew_log.txt")) {
            tracing_subscriber::fmt().with_ansi(false).with_writer(Mutex::new(file)).init();
        }
    });
}

/// Starts joining; `status` tells how it goes.
pub fn join(config: Config) {
    leave();
    let _ = std::fs::create_dir_all(&config.data);
    start_log(&config);
    if let Ok(language) = config.language.parse() {
        lang::set_current_locale(language);
    }
    info!("Joining a room");
    let _runtime = RUNTIME.enter();
    let peer = parse_connect_addr(&config.address)
        .and_then(|addr| Peer::connect(addr, None).map_err(|err| eyre::eyre!("{err}")));
    let mut session = session();
    match peer {
        Ok(peer) => {
            session.error = None;
            session.state = State::Connecting(peer, config);
        }
        Err(err) => session.error = Some(err.to_string()),
    }
}

pub fn leave() {
    let old = {
        let mut session = session();
        session.error = None;
        std::mem::replace(&mut session.state, State::Idle)
    };
    drop(old); // joins the network thread
}

fn enter(peer: Peer, config: &Config) -> Room {
    let install = config.game.join(NOITA_QUANTEW_INSTALL);
    let spritesheet = install.join(QUANTEW_PLAYER_SPRITESHEET);
    let appearance = PlayerAppearance::default();
    let init = NetManagerInit {
        my_nickname: config.nickname.clone(),
        save_state: SaveState::new(config.data.join("save_state")),
        cosmetics: appearance.unlocked_cosmetics(Some(&config.saves)),
        player_png_desc: appearance.create_png_desc(Some(config.saves.clone())),
        paths: NetManagerPaths {
            noita_quantew_install: install,
            noita_quantew_player_spritesheet: spritesheet.clone(),
            noita_save: Some(config.saves.clone()),
        },
        noita_port: config.game_port,
    };
    let netman = NetManager::new(PeerVariant::Tangled(peer), init, AudioSettings::off());
    let thread = netman.clone().start(spritesheet);
    Room(netman, Some(thread))
}

impl Session {
    fn update(&mut self) {
        let mut ended = None;
        self.state = match std::mem::replace(&mut self.state, State::Idle) {
            State::Connecting(peer, _) if peer.state() == PeerState::Disconnected => {
                ended = Some(lang::tr("ip_could_not_connect"));
                State::Idle
            }
            State::Connecting(peer, config) if peer.my_id().is_some() => {
                State::InRoom(enter(peer, &config), config)
            }
            State::InRoom(room, _) if room.stopped.load(Ordering::Relaxed) => {
                let error = room.error.lock().unwrap().take();
                ended = Some(error.map_or("stopped".to_string(), |err| err.to_string()));
                State::Idle
            }
            State::InRoom(room, _) if room.back_out.load(Ordering::Relaxed) => {
                // Empty: the host left, or kicked us.
                ended = Some(room.leave_reason.lock().unwrap().take().unwrap_or_default());
                State::Idle
            }
            state => state,
        };
        if ended.is_some() {
            self.error = ended;
        }
    }
}

/// Lines of `key=value`: state (idle, connecting, room); error, when the last room ended on its own (empty: the host
/// left or kicked us); in a room also ready (the game may start), game (it's connected), port and, for each player,
/// player=(host|me|other) and the name.
pub fn status() -> String {
    let mut session = session();
    session.update();
    let mut out = String::new();
    let state = match &session.state {
        State::Idle => "idle",
        State::Connecting(..) => "connecting",
        State::InRoom(..) => "room",
    };
    let _ = writeln!(out, "state={state}");
    if let Some(error) = &session.error {
        let _ = writeln!(out, "error={}", error.replace(['\n', '\r'], " ").replace(['\u{2068}', '\u{2069}'], ""));
    }
    if let State::InRoom(room, _) = &session.state {
        let flag = |on: bool| if on { 1 } else { 0 };
        let _ = writeln!(out, "ready={}", flag(room.accept_local.load(Ordering::SeqCst)));
        let _ = writeln!(out, "game={}", flag(room.local_connected.load(Ordering::Relaxed)));
        let _ = writeln!(out, "port={}", room.actual_noita_port.load(Ordering::Relaxed));
        let names = room.nicknames.lock().unwrap();
        let mut peers = room.peer.iter_peer_ids();
        peers.sort_by_key(|peer| peer.0);
        for peer in peers {
            let role = if peer == room.peer.host_id() {
                "host"
            } else if peer == room.peer.my_id() {
                "me"
            } else {
                "other"
            };
            let name = names.get(&peer).cloned().unwrap_or_default();
            let _ = writeln!(out, "player={role} {}", name.replace(['\n', '\r'], " "));
        }
    }
    out
}

/// Before the game starts: as the PC proxy, makes sure it can only continue this room's run. The save of another run
/// is stored (in `data`/save_library) and comes back with its own room. Slow. Returns whether there's a run to continue.
pub fn prepare() -> eyre::Result<bool> {
    let (run_id, adopt_untagged, config) = match &session().state {
        State::InRoom(room, config) => {
            let (run_id, adopt_untagged) = room.run_id();
            (run_id, adopt_untagged, config.clone())
        }
        _ => eyre::bail!("not in a room"),
    };
    if run_id.is_empty() {
        return Ok(false);
    }
    let library = SaveLibrary::new(
        config.saves,
        config.data.join("save_state"),
        config.data.join("save_library"),
    );
    library.recover()?;
    let prepared = library.prepare(&run_id, adopt_untagged)?;
    info!("Prepared the save: {prepared:?}");
    Ok(matches!(prepared, crate::bookkeeping::save_library::Prepared::CanContinue))
}
