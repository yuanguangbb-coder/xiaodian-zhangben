//! 小店账本 Rust 核心（Android 版）
//!
//! 与电脑版 `../../src/main.rs` 同一套逻辑：记一笔、余额、月度汇总、
//! 分类统计、软删除回收站，金额用「分」存整数，数据存本地 TSV 文件。
//! 这里以 C ABI 导出，供 `app/src/main/cpp/jni_bridge.c` 调用，再由 Java 界面使用。

use std::collections::BTreeMap;
use std::ffi::{c_char, c_int, c_longlong, CStr};
use std::fs;
use std::path::Path;
use std::ptr;
use std::slice;

#[derive(Clone, Copy, PartialEq, Debug)]
enum Kind {
    Income,
    Expense,
}

impl Kind {
    fn as_str(&self) -> &'static str {
        match self {
            Kind::Income => "income",
            Kind::Expense => "expense",
        }
    }
    fn label(&self) -> &'static str {
        match self {
            Kind::Income => "收入",
            Kind::Expense => "支出",
        }
    }
    fn parse(s: &str) -> Option<Kind> {
        match s {
            "income" | "in" | "收入" => Some(Kind::Income),
            "expense" | "out" | "支出" => Some(Kind::Expense),
            _ => None,
        }
    }
}

#[derive(Clone, Debug)]
struct Record {
    id: u32,
    date: String,
    kind: Kind,
    category: String,
    amount_fen: i64,
    note: String,
    deleted: bool,
}

#[derive(Default)]
struct Ledger {
    records: Vec<Record>,
    next_id: u32,
}

impl Ledger {
    fn add(&mut self, date: &str, kind: Kind, category: &str, amount_fen: i64, note: &str) -> u32 {
        let id = self.next_id.max(1);
        self.next_id = id + 1;
        self.records.push(Record {
            id,
            date: date.to_string(),
            kind,
            category: category.to_string(),
            amount_fen,
            note: note.to_string(),
            deleted: false,
        });
        id
    }

    fn set_deleted(&mut self, rid: u32, v: bool) -> bool {
        for r in &mut self.records {
            if r.id == rid {
                r.deleted = v;
                return true;
            }
        }
        false
    }

    fn balance_fen(&self) -> i64 {
        self.records
            .iter()
            .filter(|r| !r.deleted)
            .map(|r| match r.kind {
                Kind::Income => r.amount_fen,
                Kind::Expense => -r.amount_fen,
            })
            .sum()
    }

    fn monthly(&self, month: &str) -> (i64, i64) {
        let (mut inc, mut exp) = (0i64, 0i64);
        for r in &self.records {
            if r.deleted || !r.date.starts_with(month) {
                continue;
            }
            match r.kind {
                Kind::Income => inc += r.amount_fen,
                Kind::Expense => exp += r.amount_fen,
            }
        }
        (inc, exp)
    }

    fn category_stats(&self, kind: Kind) -> BTreeMap<String, i64> {
        let mut agg: BTreeMap<String, i64> = BTreeMap::new();
        for r in &self.records {
            if !r.deleted && r.kind == kind {
                *agg.entry(r.category.clone()).or_insert(0) += r.amount_fen;
            }
        }
        agg
    }

    fn save(&self, path: &Path) -> std::io::Result<()> {
        let mut out = String::new();
        for r in &self.records {
            out.push_str(&format!(
                "{}\t{}\t{}\t{}\t{}\t{}\t{}\n",
                r.id,
                r.date,
                r.kind.as_str(),
                esc(&r.category),
                r.amount_fen,
                esc(&r.note),
                if r.deleted { 1 } else { 0 }
            ));
        }
        // 先写临时文件再改名，避免写一半断电把账本写坏
        let tmp = path.with_extension("tsv.tmp");
        fs::write(&tmp, out)?;
        fs::rename(&tmp, path)
    }

    fn load(path: &Path) -> Ledger {
        let mut book = Ledger { records: Vec::new(), next_id: 1 };
        let Ok(text) = fs::read_to_string(path) else {
            return book;
        };
        for line in text.lines() {
            let f: Vec<&str> = line.split('\t').collect();
            if f.len() != 7 {
                continue;
            }
            let (Ok(id), Some(kind), Ok(fen)) =
                (f[0].parse::<u32>(), Kind::parse(f[2]), f[4].parse::<i64>())
            else {
                continue;
            };
            book.next_id = book.next_id.max(id + 1);
            book.records.push(Record {
                id,
                date: f[1].to_string(),
                kind,
                category: unesc(f[3]),
                amount_fen: fen,
                note: unesc(f[5]),
                deleted: f[6] == "1",
            });
        }
        book
    }

    fn list_text(&self) -> String {
        let mut out = String::new();
        for r in self.records.iter().rev().filter(|r| !r.deleted) {
            out.push_str(&format!(
                "#{}  {}  {}  {}  {} 元{}\n",
                r.id,
                r.date,
                r.kind.label(),
                r.category,
                yuan(r.amount_fen),
                if r.note.is_empty() { String::new() } else { format!("  {}", r.note) }
            ));
        }
        if out.is_empty() {
            out.push_str("还没有账，记第一笔吧\n");
        }
        out
    }

    fn summary_text(&self, month: &str) -> String {
        let (inc, exp) = self.monthly(month);
        let mut out = format!(
            "{} 收入 {} 元 / 支出 {} 元 / 净 {} 元\n",
            month,
            yuan(inc),
            yuan(exp),
            yuan(inc - exp)
        );
        for (kind, name) in [(Kind::Income, "收入分类"), (Kind::Expense, "支出分类")] {
            out.push_str(name);
            out.push(':');
            let stats = self.category_stats(kind);
            if stats.is_empty() {
                out.push_str(" 无");
            }
            for (k, v) in stats {
                out.push_str(&format!(" {}={}元", k, yuan(v)));
            }
            out.push('\n');
        }
        out
    }
}

fn esc(s: &str) -> String {
    s.replace('\\', "\\\\").replace('\t', "\\t").replace('\n', "\\n")
}

fn unesc(s: &str) -> String {
    let mut out = String::new();
    let mut chars = s.chars();
    while let Some(c) = chars.next() {
        if c == '\\' {
            match chars.next() {
                Some('t') => out.push('\t'),
                Some('n') => out.push('\n'),
                Some(other) => out.push(other),
                None => out.push('\\'),
            }
        } else {
            out.push(c);
        }
    }
    out
}

fn yuan(fen: i64) -> String {
    let sign = if fen < 0 { "-" } else { "" };
    let a = fen.abs();
    format!("{}{}.{:02}", sign, a / 100, a % 100)
}

// ---------- C ABI（供 JNI 桥调用） ----------

unsafe fn cstr<'a>(p: *const c_char) -> &'a str {
    if p.is_null() {
        return "";
    }
    CStr::from_ptr(p).to_str().unwrap_or("")
}

/// 把文本写入调用方缓冲区（UTF-8，NUL 结尾），返回实际字节数（不含 NUL）。
unsafe fn write_out(text: &str, out: *mut c_char, out_len: c_int) -> c_int {
    if out.is_null() || out_len <= 0 {
        return -1;
    }
    let bytes = text.as_bytes();
    let n = bytes.len().min((out_len - 1) as usize);
    // 不在多字节字符中间截断
    let mut n = n;
    while n > 0 && !text.is_char_boundary(n) {
        n -= 1;
    }
    let dst = slice::from_raw_parts_mut(out as *mut u8, out_len as usize);
    dst[..n].copy_from_slice(&bytes[..n]);
    dst[n] = 0;
    n as c_int
}

/// 记一笔。kind: 1=收入 2=支出；amount_fen 金额（分，正数）。
/// 成功返回新记录 id，失败返回 -1。
#[no_mangle]
pub extern "C" fn ledger_add(
    path: *const c_char,
    kind: c_int,
    category: *const c_char,
    amount_fen: c_longlong,
    date: *const c_char,
    note: *const c_char,
) -> c_int {
    let kind = match kind {
        1 => Kind::Income,
        2 => Kind::Expense,
        _ => return -1,
    };
    if amount_fen <= 0 {
        return -1;
    }
    let path = Path::new(unsafe { cstr(path) });
    let mut book = Ledger::load(path);
    let id = book.add(
        unsafe { cstr(date) },
        kind,
        unsafe { cstr(category) },
        amount_fen,
        unsafe { cstr(note) },
    );
    match book.save(path) {
        Ok(()) => id as c_int,
        Err(_) => -1,
    }
}

/// 当前余额（分）。
#[no_mangle]
pub extern "C" fn ledger_balance_fen(path: *const c_char) -> c_longlong {
    Ledger::load(Path::new(unsafe { cstr(path) })).balance_fen()
}

/// 账单列表文本（新到旧）写入 out。
#[no_mangle]
pub extern "C" fn ledger_list(path: *const c_char, out: *mut c_char, out_len: c_int) -> c_int {
    let book = Ledger::load(Path::new(unsafe { cstr(path) }));
    unsafe { write_out(&book.list_text(), out, out_len) }
}

/// 月度汇总文本（month = "YYYY-MM"）写入 out。
#[no_mangle]
pub extern "C" fn ledger_summary(
    path: *const c_char,
    month: *const c_char,
    out: *mut c_char,
    out_len: c_int,
) -> c_int {
    let book = Ledger::load(Path::new(unsafe { cstr(path) }));
    unsafe { write_out(&book.summary_text(cstr(month)), out, out_len) }
}

/// 删除（进回收站）/恢复。deleted: 1=删除 0=恢复。成功返回 1。
#[no_mangle]
pub extern "C" fn ledger_set_deleted(path: *const c_char, id: c_int, deleted: c_int) -> c_int {
    if id <= 0 {
        return 0;
    }
    let path = Path::new(unsafe { cstr(path) });
    let mut book = Ledger::load(path);
    if book.set_deleted(id as u32, deleted != 0) && book.save(path).is_ok() {
        1
    } else {
        0
    }
}

/// 版本号文本，界面上标明核心是 Rust。
#[no_mangle]
pub extern "C" fn ledger_core_version(out: *mut c_char, out_len: c_int) -> c_int {
    if out.is_null() {
        return -1;
    }
    let _ = ptr::null::<c_char>();
    unsafe { write_out("Rust 核心 v1.0.0", out, out_len) }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn balance_and_summary() {
        let mut book = Ledger::default();
        book.add("2026-12-01", Kind::Income, "烟酒销售", 125050, "");
        book.add("2026-12-03", Kind::Expense, "进货", 320000, "");
        let bad = book.add("2026-12-06", Kind::Expense, "进货", 9999900, "手滑");
        book.set_deleted(bad, true);
        assert_eq!(book.balance_fen(), 125050 - 320000);
        assert_eq!(book.monthly("2026-12"), (125050, 320000));
        assert_eq!(book.category_stats(Kind::Expense)["进货"], 320000);
        assert!(book.summary_text("2026-12").contains("净 -1949.50 元"));
    }

    #[test]
    fn yuan_format() {
        assert_eq!(yuan(125050), "1250.50");
        assert_eq!(yuan(-5), "-0.05");
        assert_eq!(yuan(0), "0.00");
    }
}
