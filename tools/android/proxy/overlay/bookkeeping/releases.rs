//! The proxy's version, without its updater. Players send theirs to each other as `Display` writes it.
use std::fmt::Display;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Version(&'static str);

impl Version {
    pub fn current() -> Self {
        Self(env!("CARGO_PKG_VERSION"))
    }
}

impl Display for Version {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "v{}", self.0)
    }
}
