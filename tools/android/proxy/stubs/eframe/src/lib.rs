//! The proxy's settings and appearance types share their files with their editors, which draw with egui. Those compile
//! against egui alone and are never called: the app has its own pages.
pub use egui::{self, epaint};
