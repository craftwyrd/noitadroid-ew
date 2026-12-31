//! The proxy's `get_mods`, without its mod installer: the names of the mods that are on.
use std::{error::Error, fs::File, io::BufReader, path::Path};

use serde::Deserialize;

#[derive(Deserialize)]
struct ModEntry {
    #[serde(rename = "@enabled")]
    enabled: u8,
    #[serde(rename = "@name")]
    name: String,
}

#[derive(Deserialize)]
struct Mods {
    #[serde(rename = "Mod", default)]
    mod_entries: Vec<ModEntry>,
}

pub fn get_mods(saves_path: &Path) -> Result<Vec<String>, Box<dyn Error>> {
    let config = File::open(saves_path.join("save00/mod_config.xml"))?;
    let data: Mods = quick_xml::de::from_reader(BufReader::new(config))?;
    Ok(data.mod_entries.into_iter().filter(|m| m.enabled == 1).map(|m| m.name).collect())
}

/// For a host's new run. The app only joins rooms.
pub fn get_progress(_: Option<&Path>) -> Option<Vec<String>> {
    None
}
