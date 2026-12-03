//! UniFFI bridge: Kotlin talks to one `MobileSession`; the UI never sees the workbook model.
//! Written against the engine source in crates/engine (signatures checked by reading); NOT yet compiled.
//! Pattern copied from Inkwell: execute(commandId, json) + small read-only views.
#![deny(clippy::unwrap_used, clippy::expect_used)]

use gridcraft_core::{CellRef, RangeRef};
use gridcraft_model::{Color, HAlign, PatternType, Underline};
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

/// The current selection: the active cell plus the corners of the selected area (all 0-based).
#[derive(uniffi::Record)]
pub struct SelectionInfo { pub active_row: u32, pub active_col: u32, pub r0: u32, pub c0: u32, pub r1: u32, pub c1: u32 }

/// A visible cell with the formatting the grid needs to draw it like Excel does.
/// `fg`/`bg` are 0xRRGGBB, or -1 for automatic text colour / no fill. `align`: 0 general, 1 left, 2 centre, 3 right.
#[derive(uniffi::Record)]
pub struct StyledCell {
    pub row: u32, pub col: u32, pub text: String,
    pub bold: bool, pub italic: bool, pub underline: bool, pub strike: bool,
    pub size: f32, pub fg: i32, pub bg: i32, pub align: u8,
}

/// One button of Excel's ribbon that this engine implements (tab, group, label as Excel shows them).
#[derive(uniffi::Record)]
pub struct CatalogItem { pub tab: String, pub group: String, pub label: String, pub id: String, pub params: String, pub shortcut: String }

/// Every command the engine has (for "Tell me what you want to do"), with whether it can run right now.
#[derive(uniffi::Record)]
pub struct CommandEntry { pub id: String, pub label: String, pub location: String, pub params: String, pub enabled: bool }

fn num(n: f64) -> String {
    if n.fract() == 0.0 && n.abs() < 1e15 { format!("{}", n as i64) } else { format!("{n:.4}").trim_end_matches('0').trim_end_matches('.').to_string() }
}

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

    /// A session holding just the workbook in `bytes` (xlsx/csv, the extension of `name` picks the reader).
    #[uniffi::constructor]
    pub fn from_bytes(name: String, bytes: Vec<u8>) -> Result<Self, BridgeError> {
        let (wb, _warnings) = io::open_bytes(&name, &bytes).map_err(fail)?;
        let mut s = Session::new();
        s.add_document(DocState::new(wb, Some(name.clone()), name, Trust::FromFile));
        Ok(Self { inner: Mutex::new(s) })
    }

    /// Active cell and selected area, for drawing the selection and addressing commands.
    pub fn selection(&self) -> Result<SelectionInfo, BridgeError> {
        let s = self.inner.lock().map_err(fail)?;
        let d = s.doc().map_err(fail)?;
        let cur = d.selection.current();
        Ok(SelectionInfo {
            active_row: d.selection.active.row,
            active_col: d.selection.active.col,
            r0: cur.start.row,
            c0: cur.start.col,
            r1: cur.end.row,
            c1: cur.end.col,
        })
    }

    pub fn can_undo(&self) -> bool { self.inner.lock().map(|s| s.doc().map(|d| !d.undo.is_empty()).unwrap_or(false)).unwrap_or(false) }
    pub fn can_redo(&self) -> bool { self.inner.lock().map(|s| s.doc().map(|d| !d.redo.is_empty()).unwrap_or(false)).unwrap_or(false) }

    /// Forget undo/redo and mark the workbook as saved: used after a template is filled in, so Undo cannot take it apart.
    pub fn reset_history(&self) -> Result<(), BridgeError> {
        let mut s = self.inner.lock().map_err(fail)?;
        let d = s.doc_mut().map_err(fail)?;
        d.undo.clear();
        d.redo.clear();
        d.saved = d.wb.clone();
        Ok(())
    }

    /// Status-bar text for the selection, e.g. "Average 14.5  ·  Count 2  ·  Sum 29" (empty for one plain cell).
    pub fn summary(&self) -> Result<String, BridgeError> {
        let s = self.inner.lock().map_err(fail)?;
        let d = s.doc().map_err(fail)?;
        let Some(sheet) = gridcraft_engine::active_sheet(&s) else { return Ok(String::new()) };
        let st = display::stats(sheet, &d.selection.ranges);
        Ok(match (st.numeric, st.average) {
            (n, Some(avg)) if n > 0 && st.count > 1 => format!("Average {}  ·  Count {}  ·  Sum {}", num(avg), st.count, num(st.sum)),
            _ if st.count > 1 => format!("Count {}", st.count),
            _ => String::new(),
        })
    }

    /// Like `grid`, but with each cell's formatting (fill, font colour, bold/italic/underline/strike, alignment).
    pub fn grid_styled(&self, row0: u32, col0: u32, rows: u32, cols: u32) -> Result<Vec<StyledCell>, BridgeError> {
        let s = self.inner.lock().map_err(fail)?;
        let d: &DocState = s.doc().map_err(fail)?;
        let Some(sheet) = gridcraft_engine::active_sheet(&s) else { return Ok(vec![]) };
        let theme = &d.wb.theme;
        let rgb = |c: &Color| c.resolve(theme).map_or(-1, |[r, g, b]| ((i32::from(r)) << 16) | ((i32::from(g)) << 8) | i32::from(b));
        let mut out = Vec::new();
        for r in row0..row0 + rows {
            for c in col0..col0 + cols {
                let cr = CellRef::new(r, c);
                let text = display::cell_text(&d.wb, sheet, cr);
                let Some(cell) = sheet.cell(cr) else {
                    if !text.is_empty() {
                        out.push(StyledCell { row: r, col: c, text, bold: false, italic: false, underline: false, strike: false, size: 11.0, fg: -1, bg: -1, align: 0 });
                    }
                    continue;
                };
                let st = d.wb.styles.get(cell.style);
                let solid = matches!(st.fill.pattern, PatternType::Solid);
                let bg = if solid { rgb(&st.fill.fg) } else { -1 };
                if text.is_empty() && bg < 0 { continue; }
                let align = match st.align.h { HAlign::Left => 1, HAlign::Center | HAlign::CenterAcross => 2, HAlign::Right => 3, _ => 0 };
                out.push(StyledCell {
                    row: r, col: c, text,
                    bold: st.font.bold, italic: st.font.italic,
                    underline: !matches!(st.font.underline, Underline::None), strike: st.font.strike,
                    size: st.font.size, fg: rgb(&st.font.color), bg, align,
                });
            }
        }
        Ok(out)
    }

    /// Column widths (first `cols` columns) and row heights (first `rows` rows) of the active sheet, in pixels at 96 dpi; 0 = hidden.
    pub fn col_widths(&self, cols: u32) -> Vec<f32> {
        let Ok(s) = self.inner.lock() else { return vec![] };
        let Some(sheet) = gridcraft_engine::active_sheet(&s) else { return vec![] };
        (0..cols).map(|c| sheet.col_width(c)).collect()
    }
    pub fn row_heights(&self, rows: u32) -> Vec<f32> {
        let Ok(s) = self.inner.lock() else { return vec![] };
        let Some(sheet) = gridcraft_engine::active_sheet(&s) else { return vec![] };
        (0..rows).map(|r| sheet.row_height(r)).collect()
    }

    /// Sheet names in tab order, and which one is showing.
    pub fn sheet_names(&self) -> Vec<String> {
        let Ok(s) = self.inner.lock() else { return vec![] };
        s.doc().map(|d| d.wb.sheets.iter().map(|sh| sh.name.clone()).collect()).unwrap_or_default()
    }
    pub fn active_sheet_index(&self) -> u32 {
        let Ok(s) = self.inner.lock() else { return 0 };
        s.doc().map(|d| d.wb.active_sheet() as u32).unwrap_or(0)
    }

    /// Excel's ribbon (tab, group, label) restricted to the commands this engine has: the phone ribbon is built from it.
    pub fn ribbon_catalog(&self) -> Vec<CatalogItem> {
        let Ok(s) = self.inner.lock() else { return vec![] };
        let cmds = s.commands();
        gridcraft_engine::catalog::CATALOG
            .iter()
            .filter_map(|(id, tab, group, label)| {
                let c = cmds.iter().find(|c| c.id == *id)?;
                Some(CatalogItem {
                    tab: (*tab).to_string(), group: (*group).to_string(), label: (*label).to_string(), id: (*id).to_string(),
                    params: c.params.to_string(), shortcut: c.shortcut.unwrap_or("").to_string(),
                })
            })
            .collect()
    }

    /// The whole command list, for the "Tell me" search.
    pub fn all_commands(&self) -> Vec<CommandEntry> {
        let Ok(s) = self.inner.lock() else { return vec![] };
        s.commands()
            .into_iter()
            .map(|c| CommandEntry { id: c.id.to_string(), label: c.label.to_string(), location: c.menu.join(" › "), params: c.params.to_string(), enabled: c.enabled })
            .collect()
    }

    /// Ids of the commands that can run right now (greys out ribbon buttons, shows contextual tabs).
    pub fn enabled_commands(&self) -> Vec<String> {
        let Ok(s) = self.inner.lock() else { return vec![] };
        s.commands().into_iter().filter(|c| c.enabled).map(|c| c.id.to_string()).collect()
    }

    /// Requests the last commands made of the UI (open a dialog, show a message…), as JSON, oldest first.
    pub fn take_ui_requests(&self) -> Vec<String> {
        let Ok(mut s) = self.inner.lock() else { return vec![] };
        s.take_ui_requests().iter().filter_map(|r| serde_json::to_string(r).ok()).collect()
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
    fn selection_undo_and_summary() -> Result<(), BridgeError> {
        let session = MobileSession::new();
        session.execute("cell.set".into(), r#"{"cell":"A1","input":"10"}"#.into())?;
        session.execute("cell.set".into(), r#"{"cell":"A2","input":"20"}"#.into())?;
        assert!(session.can_undo());
        session.execute("selection.set".into(), r#"{"range":"A1:B2","active":"A1"}"#.into())?;
        let sel = session.selection()?;
        assert_eq!((sel.r0, sel.c0, sel.r1, sel.c1), (0, 0, 1, 1));
        assert!(session.summary()?.contains("Sum 30"));
        session.reset_history()?;
        assert!(!session.can_undo());
        Ok(())
    }

    #[test]
    fn styled_grid_catalog_and_sheets() -> Result<(), BridgeError> {
        let session = MobileSession::new();
        session.execute("cell.set".into(), r#"{"cell":"A1","input":"Hi"}"#.into())?;
        session.execute("selection.set".into(), r#"{"range":"A1"}"#.into())?;
        session.execute("home.bold".into(), "{}".into())?;
        session.execute("home.fillColor".into(), r##"{"color":"#FFFF00"}"##.into())?;
        let cells = session.grid_styled(0, 0, 3, 3)?;
        let a1 = cells.iter().find(|c| c.row == 0 && c.col == 0);
        assert!(a1.is_some_and(|c| c.bold && c.bg == 0xFFFF00));
        assert!(session.ribbon_catalog().len() > 100);
        assert!(session.enabled_commands().iter().any(|id| id == "home.bold"));
        assert!(!session.sheet_names().is_empty());
        assert_eq!(session.col_widths(3).len(), 3);
        Ok(())
    }

    #[test]
    fn bad_json_is_an_error_not_a_panic() {
        let session = MobileSession::new();
        assert!(session.execute("cell.set".into(), "not json".into()).is_err());
    }
}
