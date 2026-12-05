//! UniFFI bridge: Kotlin talks to one `MobileSession`; the UI never sees the workbook model.
//! Written against the engine source in crates/engine (signatures checked by reading); NOT yet compiled.
//! Pattern copied from Inkwell: execute(commandId, json) + small read-only views.
#![deny(clippy::unwrap_used, clippy::expect_used)]

use gridcraft_core::{CellRef, RangeRef, Value, MAX_COLS, MAX_ROWS};
use gridcraft_engine::cf::CfCache;
use gridcraft_model::{BorderLine, BorderStyle, Color, HAlign, LineIndex, PatternType, Sheet, Style, Theme, Underline, VAlign, Workbook};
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

/// One border edge of a cell. `style`: 0 none, 1 thin, 2 medium, 3 thick, 4 dashed, 5 dotted, 6 double. `color`: 0xRRGGBB or -1 (automatic).
#[derive(uniffi::Record)]
pub struct Edge { pub style: u8, pub color: i32 }

/// Everything the phone needs to paint one cell exactly as the desktop grid does: style + table style + conditional
/// format + number format already combined. Colours are 0xRRGGBB, -1 = automatic / none.
#[derive(uniffi::Record)]
pub struct RenderCell {
    pub row: u32, pub col: u32, pub text: String, pub numeric: bool,
    pub fg: i32, pub bg: i32,
    pub bold: bool, pub italic: bool, pub underline: u8, pub strike: bool, pub size: f32,
    pub halign: u8, pub valign: u8, pub wrap: bool, pub indent: u8, pub rotation: i16,
    pub left: Edge, pub right: Edge, pub top: Edge, pub bottom: Edge,
    pub bar_frac: f32, pub bar_color: i32, pub icon_set: String, pub icon_index: i32,
    pub span_rows: u32, pub span_cols: u32,
}

/// One picture of the visible part of the sheet. Sizes are in sheet pixels (96 dpi, zoom 100%); 0 = hidden line.
#[derive(uniffi::Record)]
pub struct Frame {
    pub first_row: u32, pub first_col: u32, pub row_start: f32, pub col_start: f32,
    pub row_sizes: Vec<f32>, pub col_sizes: Vec<f32>,
    pub cells: Vec<RenderCell>,
    pub sel: SelectionInfo,
    pub edit_text: String, pub summary: String,
    pub can_undo: bool, pub can_redo: bool,
    pub sheets: Vec<String>, pub active_sheet: u32,
    pub extent_w: f32, pub extent_h: f32,
    pub gridlines: bool, pub headings: bool,
    pub frozen_rows: u32, pub frozen_cols: u32,
    pub revision: u64,
}

fn rgb_i(c: &Color, theme: &Theme) -> i32 {
    c.resolve(theme).map_or(-1, |[r, g, b]| (i32::from(r) << 16) | (i32::from(g) << 8) | i32::from(b))
}

fn pack(rgb: [u8; 3]) -> i32 { (i32::from(rgb[0]) << 16) | (i32::from(rgb[1]) << 8) | i32::from(rgb[2]) }

fn edge_of(b: &BorderLine, theme: &Theme) -> Edge {
    let style = match b.style {
        BorderStyle::None => 0,
        BorderStyle::Thin | BorderStyle::Hair => 1,
        BorderStyle::Medium | BorderStyle::MediumDashed | BorderStyle::MediumDashDot | BorderStyle::MediumDashDotDot => 2,
        BorderStyle::Thick => 3,
        BorderStyle::Dashed | BorderStyle::DashDot | BorderStyle::DashDotDot | BorderStyle::SlantDashDot => 4,
        BorderStyle::Dotted => 5,
        BorderStyle::Double => 6,
    };
    Edge { style, color: rgb_i(&b.color, theme) }
}

/// The desktop grid's `look()` + `display_text()` without the painting: what is drawn in cell `c`.
fn render_cell(wb: &Workbook, si: usize, sh: &Sheet, cf: &mut CfCache, c: CellRef, width_px: f32, span: (u32, u32)) -> RenderCell {
    let theme = &wb.theme;
    let mut style: Style = wb.styles.get(sh.style_id(c)).clone();
    if let Some(t) = sh.table_at(c) {
        style = gridcraft_engine::tables::table_cell_shown_style(wb, si, t, cf.table_edges(sh, t), c);
    }
    let cfl = cf.look(wb, si, c);
    if let Some(l) = &cfl {
        if let Some(st) = &l.style {
            if st.fill.pattern != PatternType::None { style.fill = st.fill; }
            if st.font.color != Color::Auto { style.font.color = st.font.color; }
            if st.font.bold { style.font.bold = true; }
            if st.font.italic { style.font.italic = true; }
            if st.font.underline != Underline::None { style.font.underline = st.font.underline; }
            if st.font.strike { style.font.strike = true; }
            if st.num_fmt.as_str() != "General" { style.num_fmt = st.num_fmt.clone(); }
            for (dst, src) in [
                (&mut style.borders.left, st.borders.left),
                (&mut style.borders.right, st.borders.right),
                (&mut style.borders.top, st.borders.top),
                (&mut style.borders.bottom, st.borders.bottom),
            ] {
                if !src.is_none() { *dst = src; }
            }
        }
    }
    let mut bg = match style.fill.pattern {
        PatternType::None => -1,
        PatternType::Solid => rgb_i(&style.fill.fg, theme),
        _ => {
            let fg = style.fill.fg.resolve(theme).unwrap_or([0, 0, 0]);
            let b = style.fill.bg.resolve(theme).unwrap_or([255, 255, 255]);
            let mix = |i: usize| ((u16::from(fg[i]) + u16::from(b[i]) * 3) / 4) as u8;
            pack([mix(0), mix(1), mix(2)])
        }
    };
    if let Some(rgb) = cfl.as_ref().and_then(|l| l.scale_fill) { bg = pack(rgb); }
    let mut fg = rgb_i(&style.font.color, theme);

    // The text, as the desktop grid shows it.
    let v: Value = sh.value(c);
    let code = style.num_fmt.as_str().to_string();
    let mut numeric = false;
    let mut text = String::new();
    if sh.show_formulas && sh.cell(c).is_some_and(|x| x.formula.is_some()) {
        text = sh.cell(c).and_then(|x| x.formula.as_ref()).map(|f| format!("={}", f.text)).unwrap_or_default();
    } else if !sh.show_zeros && v.as_f64() == Some(0.0) {
        // zeros are hidden on this sheet
    } else if code == "checkbox" && matches!(v, Value::Bool(_) | Value::Empty) {
        text = if matches!(v, Value::Bool(true)) { "\u{2611}".to_string() } else { "\u{2610}".to_string() };
    } else if code == "General" && matches!(v, Value::Number(_)) {
        if let Value::Number(n) = v {
            numeric = true;
            let max_chars = ((width_px - 4.0) / 7.0).floor().max(1.0) as usize;
            text = match gridcraft_engine::numfmt::format_general_fit(n, max_chars.min(11)) {
                Some(t) => t,
                None => "#".repeat(max_chars.max(1)),
            };
        }
    } else {
        let f = gridcraft_engine::display::format(&v, &code, wb);
        numeric = f.numeric;
        text = f.text;
        if let Some(rgb) = f.color.and_then(|c| c.rgb()) { fg = pack(rgb); }
    }
    if cfl.as_ref().is_some_and(|l| l.hide_value) { text.clear(); }

    let halign = match style.align.h { HAlign::Left => 1, HAlign::Center | HAlign::CenterAcross => 2, HAlign::Right => 3, _ => 0 };
    let valign = match style.align.v { VAlign::Top => 0, VAlign::Center | VAlign::Justify | VAlign::Distributed => 1, VAlign::Bottom => 2 };
    let (bar_frac, bar_color) = cfl.as_ref().and_then(|l| l.bar).map_or((0.0, -1), |(f, rgb, _)| (f, pack(rgb)));
    let (icon_set, icon_index) = cfl.as_ref().and_then(|l| l.icon.clone()).map_or((String::new(), -1), |(n, i)| (n, i as i32));

    RenderCell {
        row: c.row, col: c.col, text, numeric, fg, bg,
        bold: style.font.bold, italic: style.font.italic,
        underline: match style.font.underline { Underline::None => 0, Underline::Double => 2, _ => 1 },
        strike: style.font.strike, size: style.font.size,
        halign, valign, wrap: style.align.wrap, indent: style.align.indent, rotation: style.align.rotation,
        left: edge_of(&style.borders.left, theme), right: edge_of(&style.borders.right, theme),
        top: edge_of(&style.borders.top, theme), bottom: edge_of(&style.borders.bottom, theme),
        bar_frac, bar_color, icon_set, icon_index,
        span_rows: span.0, span_cols: span.1,
    }
}

fn is_plain(c: &RenderCell) -> bool {
    c.text.is_empty() && c.bg < 0 && c.bar_frac <= 0.0 && c.icon_index < 0
        && c.left.style == 0 && c.right.style == 0 && c.top.style == 0 && c.bottom.style == 0
}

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

    /// Everything needed to draw the part of the active sheet around (scroll_x, scroll_y), in sheet pixels, plus the
    /// selection, formula-bar text, status text, undo state and sheet tabs: one consistent snapshot per call.
    pub fn frame(&self, scroll_x: f32, scroll_y: f32, view_w: f32, view_h: f32) -> Result<Frame, BridgeError> {
        let s = self.inner.lock().map_err(fail)?;
        let d: &DocState = s.doc().map_err(fail)?;
        let sheet = gridcraft_engine::active_sheet(&s).ok_or_else(|| fail("no sheet"))?;
        let si = d.wb.active_sheet();
        let ri = LineIndex::new(&sheet.rows, sheet.default_row_height, MAX_ROWS);
        let ci = LineIndex::new(&sheet.cols, sheet.default_col_width, MAX_COLS);

        // The window: the viewport plus half a screen each way, capped so a zoomed-out view stays cheap.
        let x0 = f64::from((scroll_x - view_w * 0.5).max(0.0));
        let y0 = f64::from((scroll_y - view_h * 0.5).max(0.0));
        let first_col = ci.at(x0);
        let first_row = ri.at(y0);
        let last_col = ci.at(f64::from(scroll_x + view_w * 1.5)).min(first_col + 80).min(MAX_COLS - 1);
        let last_row = ri.at(f64::from(scroll_y + view_h * 1.5)).min(first_row + 300).min(MAX_ROWS - 1);
        let col_sizes: Vec<f32> = (first_col..=last_col).map(|c| (ci.start(c + 1) - ci.start(c)) as f32).collect();
        let row_sizes: Vec<f32> = (first_row..=last_row).map(|r| (ri.start(r + 1) - ri.start(r)) as f32).collect();

        let mut cf = CfCache::new();
        let mut cells = Vec::new();
        for r in first_row..=last_row {
            if row_sizes[(r - first_row) as usize] <= 0.0 { continue; }
            for c in first_col..=last_col {
                let w = col_sizes[(c - first_col) as usize];
                if w <= 0.0 { continue; }
                let cr = CellRef::new(r, c);
                let span = match sheet.merge_at(cr) {
                    Some(m) if m.start != cr => continue,
                    Some(m) => (m.end.row - m.start.row + 1, m.end.col - m.start.col + 1),
                    None => (1, 1),
                };
                let rc = render_cell(&d.wb, si, sheet, &mut cf, cr, w, span);
                if !is_plain(&rc) || span != (1, 1) { cells.push(rc); }
            }
        }
        // A merged area whose top-left cell is scrolled out of the window still has to be drawn.
        for m in &sheet.merges {
            let overlaps = m.end.row >= first_row && m.start.row <= last_row && m.end.col >= first_col && m.start.col <= last_col;
            let anchor_in = m.start.row >= first_row && m.start.row <= last_row && m.start.col >= first_col && m.start.col <= last_col;
            if overlaps && !anchor_in {
                let w = (ci.start(m.start.col + 1) - ci.start(m.start.col)) as f32;
                cells.push(render_cell(&d.wb, si, sheet, &mut cf, m.start, w, (m.end.row - m.start.row + 1, m.end.col - m.start.col + 1)));
            }
        }

        let cur = d.selection.current();
        let sel = SelectionInfo {
            active_row: d.selection.active.row, active_col: d.selection.active.col,
            r0: cur.start.row, c0: cur.start.col, r1: cur.end.row, c1: cur.end.col,
        };
        let (used_r, used_c) = sheet.used_range().map_or((0, 0), |u| (u.end.row, u.end.col));
        let extent_w = ci.start(used_c + 30).max(ci.start(last_col + 1) + f64::from(view_w)) as f32;
        let extent_h = ri.start(used_r + 60).max(ri.start(last_row + 1) + f64::from(view_h)) as f32;
        let (frozen_rows, frozen_cols) = sheet.freeze.unwrap_or((0, 0));
        let st = display::stats(sheet, &d.selection.ranges);
        let summary = match (st.numeric, st.average) {
            (n, Some(avg)) if n > 0 && st.count > 1 => format!("Average {}  ·  Count {}  ·  Sum {}", num(avg), st.count, num(st.sum)),
            _ if st.count > 1 => format!("Count {}", st.count),
            _ => String::new(),
        };
        Ok(Frame {
            first_row, first_col,
            row_start: ri.start(first_row) as f32, col_start: ci.start(first_col) as f32,
            row_sizes, col_sizes, cells, sel,
            edit_text: display::edit_text(&d.wb, sheet, CellRef::new(d.selection.active.row, d.selection.active.col)),
            summary,
            can_undo: !d.undo.is_empty(), can_redo: !d.redo.is_empty(),
            sheets: d.wb.sheets.iter().map(|sh| sh.name.clone()).collect(),
            active_sheet: si as u32,
            extent_w, extent_h,
            gridlines: sheet.show_gridlines, headings: sheet.show_headings,
            frozen_rows, frozen_cols,
            revision: d.revision,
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
    fn frame_has_cells_borders_and_extent() -> Result<(), BridgeError> {
        let session = MobileSession::new();
        session.execute("cell.set".into(), r#"{"cell":"B2","input":"=1+2"}"#.into())?;
        session.execute("selection.set".into(), r#"{"range":"B2"}"#.into())?;
        session.execute("home.borders".into(), r#"{"preset":"all"}"#.into())?;
        let f = session.frame(0.0, 0.0, 400.0, 600.0)?;
        let b2 = f.cells.iter().find(|c| c.row == 1 && c.col == 1);
        assert!(b2.is_some_and(|c| c.text == "3" && c.numeric && c.left.style > 0 && c.bottom.style > 0));
        assert!(f.extent_w > 400.0 && f.extent_h > 600.0);
        assert!(!f.col_sizes.is_empty() && !f.row_sizes.is_empty());
        assert_eq!((f.sel.active_row, f.sel.active_col), (1, 1));
        Ok(())
    }

    #[test]
    fn bad_json_is_an_error_not_a_panic() {
        let session = MobileSession::new();
        assert!(session.execute("cell.set".into(), "not json".into()).is_err());
    }
}
