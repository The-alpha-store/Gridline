//! UniFFI bridge: Kotlin talks to one `MobileSession`; the UI never sees the workbook model.
//! Written against the engine source in crates/engine (signatures checked by reading); NOT yet compiled.
//! Pattern copied from Inkwell: execute(commandId, json) + small read-only views.
#![deny(clippy::unwrap_used, clippy::expect_used)]

use gridcraft_core::{CellRef, RangeRef};
use gridcraft_engine::{display, io, Session, Trust, DocState};
use std::sync::Mutex;

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum BridgeError {
    #[error("{0}")]
    Failed(String),
}
fn fail<E: std::fmt::Display>(e: E) -> BridgeError { BridgeError::Failed(e.to_string()) }

/// One visible cell for the Compose grid.
#[derive(uniffi::Record)]
pub struct GridCell { pub row: u32, pub col: u32, pub text: String }

#[derive(uniffi::Object)]
pub struct MobileSession { inner: Mutex<Session> }

#[uniffi::export]
impl MobileSession {
    #[uniffi::constructor]
    pub fn new() -> Self {
        let mut s = Session::new();
        s.new_workbook();
        Self { inner: Mutex::new(s) }
    }

    /// Any engine command, e.g. "cell.set" with {"cell":"B2","input":"=SUM(A1:A9)"}.
    /// Check the real parameter names with commands_json() / the engine's command docs.
    pub fn execute(&self, id: String, params_json: String) -> Result<String, BridgeError> {
        let params: serde_json::Value = serde_json::from_str(&params_json).map_err(fail)?;
        let mut s = self.inner.lock().map_err(fail)?;
        let out = s.execute(&id, params).map_err(fail)?;
        Ok(out.to_string())
    }

    /// The command catalogue (id, label, enabled…) as a JSON array, so the UI/AI can be built from data.
    pub fn commands_json(&self) -> Result<String, BridgeError> {
        let s = self.inner.lock().map_err(fail)?;
        serde_json::to_string(&s.commands()).map_err(fail)
    }

    /// Displayed text of a window of the active sheet. The grid view is YOURS to build:
    /// GridCraft has no layout API for a touch grid, only cell_text per cell.
    pub fn grid(&self, row0: u32, col0: u32, rows: u32, cols: u32) -> Result<Vec<GridCell>, BridgeError> {
        let s = self.inner.lock().map_err(fail)?;
        let d: &DocState = s.doc().map_err(fail)?;
        let Some(sheet) = gridcraft_engine::active_sheet(&s) else { return Ok(vec![]) };
        let mut out = Vec::new();
        for r in row0..row0 + rows {
            for c in col0..col0 + cols {
                let t = display::cell_text(&d.wb, sheet, CellRef::new(r, c));
                if !t.is_empty() { out.push(GridCell { row: r, col: c, text: t }); }
            }
        }
        Ok(out)
    }

    /// What the formula bar shows for a cell (the raw formula or value).
    pub fn edit_text(&self, row: u32, col: u32) -> Result<String, BridgeError> {
        let s = self.inner.lock().map_err(fail)?;
        let d = s.doc().map_err(fail)?;
        let Some(sheet) = gridcraft_engine::active_sheet(&s) else { return Ok(String::new()) };
        Ok(display::edit_text(&d.wb, sheet, CellRef::new(row, col)))
    }

    /// Tab-separated text of a range (clipboard).
    pub fn range_text(&self, r0: u32, c0: u32, r1: u32, c1: u32) -> Result<String, BridgeError> {
        let s = self.inner.lock().map_err(fail)?;
        let idx = s.active_index();
        let d = s.doc().map_err(fail)?;
        Ok(display::range_text(&d.wb, idx, RangeRef::new(CellRef::new(r0, c0), CellRef::new(r1, c1))))
    }

    /// Open xlsx/csv bytes as a new workbook (name's extension picks the reader).
    pub fn open_bytes(&self, name: String, bytes: Vec<u8>) -> Result<(), BridgeError> {
        let (wb, _warnings) = io::open_bytes(&name, &bytes).map_err(fail)?;
        let mut s = self.inner.lock().map_err(fail)?;
        s.add_document(DocState::new(wb, Some(name.clone()), name, Trust::FromFile));
        Ok(())
    }

    /// Serialise the active workbook; the extension of `name` picks xlsx/csv.
    pub fn save_bytes(&self, name: String) -> Result<Vec<u8>, BridgeError> {
        let s = self.inner.lock().map_err(fail)?;
        let d = s.doc().map_err(fail)?;
        io::save_bytes(&d.wb, &name).map_err(fail)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Host-side proof that the bridge talks to the real engine: set cells, calculate, read the grid back.
    #[test]
    fn set_cells_and_read_grid() -> Result<(), BridgeError> {
        let session = MobileSession::new();
        session.execute("cell.set".into(), r#"{"cell":"A1","input":"5"}"#.into())?;
        session.execute("cell.set".into(), r#"{"cell":"A2","input":"7"}"#.into())?;
        session.execute("cell.set".into(), r#"{"cell":"A3","input":"=SUM(A1:A2)"}"#.into())?;
        let cells = session.grid(0, 0, 5, 3)?;
        let a3 = cells.iter().find(|c| c.row == 2 && c.col == 0).map(|c| c.text.clone());
        assert_eq!(a3.as_deref(), Some("12"));
        assert_eq!(session.edit_text(2, 0)?, "=SUM(A1:A2)");
        assert!(!session.commands_json()?.is_empty());
        Ok(())
    }

    #[test]
    fn bad_json_is_an_error_not_a_panic() {
        let session = MobileSession::new();
        assert!(session.execute("cell.set".into(), "not json".into()).is_err());
    }
}
