//! 小店账本 Rust 核心（Android 版）v1.1.0
//!
//! 与电脑版同一套逻辑，功能对齐原 Kotlin 版 v0.10.0 的主要项：
//! 记一笔（分类/账户/日期/商品/数量）、改账、按天账单、搜索筛选、
//! 回收站、首页利润与税额估算、报表、商品聚合、赊账、设置、CSV 备份。
//! 金额用「分」存整数。数据文件（与 ledger.tsv 同目录）：
//!   ledger.tsv   账单（v2 十二字段，兼容 v1 七字段自动迁移）
//!   debts.tsv    赊账
//!   settings.tsv 税务规则 + 自定义分类/账户
//! 以 C ABI 导出 ledger_call(path, op, arg) 通用接口供 JNI 桥调用。

use std::collections::BTreeMap;
use std::ffi::{c_char, c_int, c_longlong, CStr};
use std::fs;
use std::path::{Path, PathBuf};
use std::slice;

const US: char = '\u{1f}'; // 字段分隔（Java 侧拼参数用）

#[derive(Clone, Copy, PartialEq, Debug)]
enum Kind {
    Income,
    Expense,
}
impl Kind {
    fn as_str(&self) -> &'static str {
        match self { Kind::Income => "income", Kind::Expense => "expense" }
    }
    fn parse(s: &str) -> Option<Kind> {
        match s {
            "income" | "in" | "收入" | "1" => Some(Kind::Income),
            "expense" | "out" | "支出" | "2" => Some(Kind::Expense),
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
    account: String,
    product: String,
    qty: i64,
    customer: String,
    deleted_date: String,
}

#[derive(Clone, Debug)]
struct Debt {
    id: u32,
    customer: String,
    amount_fen: i64,
    date: String,
    note: String,
    settled: bool,
    income_id: u32,
}

#[derive(Clone, Debug)]
struct Settings {
    threshold_fen: i64,   // 每月免税额
    rate_bp: i64,         // 税率万分比，1% = 100
    quarter_fen: i64,     // 季度增值税起征点
    income_cats: Vec<String>,
    expense_cats: Vec<String>,
    accounts: Vec<String>,
}
impl Default for Settings {
    fn default() -> Self {
        Settings {
            threshold_fen: 0,
            rate_bp: 100,
            quarter_fen: 30_000_000,
            income_cats: vec!["销售收入".into(), "烟酒销售".into(), "日用品销售".into(), "其他收入".into()],
            expense_cats: vec!["进货".into(), "房租".into(), "人工".into(), "水电".into(), "其他支出".into()],
            accounts: vec!["现金".into(), "微信".into(), "支付宝".into(), "银行卡".into(), "赊账".into()],
        }
    }
}

fn sibling(path: &Path, name: &str) -> PathBuf {
    path.parent().map(|p| p.join(name)).unwrap_or_else(|| PathBuf::from(name))
}
fn esc(s: &str) -> String {
    s.replace('\\', "\\\\").replace('\t', "\\t").replace('\n', "\\n").replace('\r', "")
}
fn unesc(s: &str) -> String {
    let mut out = String::new();
    let mut chars = s.chars();
    while let Some(c) = chars.next() {
        if c == '\\' {
            match chars.next() {
                Some('t') => out.push('\t'),
                Some('n') => out.push('\n'),
                Some(o) => out.push(o),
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
fn save_atomic(path: &Path, text: &str) -> std::io::Result<()> {
    let tmp = path.with_extension("tmp");
    fs::write(&tmp, text)?;
    fs::rename(&tmp, path)
}

// ---------- 账单 ----------
#[derive(Default)]
struct Ledger {
    records: Vec<Record>,
    next_id: u32,
}
impl Ledger {
    fn load(path: &Path) -> Ledger {
        let mut book = Ledger { records: Vec::new(), next_id: 1 };
        let Ok(text) = fs::read_to_string(path) else { return book };
        for line in text.lines() {
            if line.is_empty() { continue; }
            let f: Vec<&str> = line.split('\t').collect();
            if f.len() < 7 { continue; }
            let (Ok(id), Some(kind), Ok(fen)) =
                (f[0].parse::<u32>(), Kind::parse(f[2]), f[4].parse::<i64>()) else { continue };
            let get = |i: usize| if f.len() > i { unesc(f[i]) } else { String::new() };
            book.next_id = book.next_id.max(id + 1);
            book.records.push(Record {
                id,
                date: f[1].to_string(),
                kind,
                category: unesc(f[3]),
                amount_fen: fen,
                note: unesc(f[5]),
                deleted: f[6] == "1",
                account: { let a = get(7); if a.is_empty() { "现金".into() } else { a } },
                product: get(8),
                qty: get(9).parse().unwrap_or(0),
                customer: get(10),
                deleted_date: get(11),
            });
        }
        book
    }
    fn save(&self, path: &Path) -> std::io::Result<()> {
        let mut out = String::new();
        for r in &self.records {
            out.push_str(&format!(
                "{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\n",
                r.id, r.date, r.kind.as_str(), esc(&r.category), r.amount_fen,
                esc(&r.note), if r.deleted { 1 } else { 0 }, esc(&r.account),
                esc(&r.product), r.qty, esc(&r.customer), r.deleted_date
            ));
        }
        save_atomic(path, &out)
    }
    fn active(&self) -> impl Iterator<Item = &Record> {
        self.records.iter().filter(|r| !r.deleted)
    }
    fn balance_fen(&self) -> i64 {
        self.active().map(|r| match r.kind {
            Kind::Income => r.amount_fen,
            Kind::Expense => -r.amount_fen,
        }).sum()
    }
    fn monthly(&self, month: &str) -> (i64, i64) {
        let (mut inc, mut exp) = (0i64, 0i64);
        for r in self.active() {
            if !r.date.starts_with(month) { continue; }
            match r.kind {
                Kind::Income => inc += r.amount_fen,
                Kind::Expense => exp += r.amount_fen,
            }
        }
        (inc, exp)
    }
    fn range_income(&self, from: &str, to: &str) -> i64 {
        self.active()
            .filter(|r| r.kind == Kind::Income && r.date.as_str() >= from && r.date.as_str() <= to)
            .map(|r| r.amount_fen).sum()
    }
    fn category_stats(&self, month: &str, kind: Kind) -> BTreeMap<String, i64> {
        let mut agg: BTreeMap<String, i64> = BTreeMap::new();
        for r in self.active() {
            if r.kind == kind && (month.is_empty() || r.date.starts_with(month)) {
                *agg.entry(r.category.clone()).or_insert(0) += r.amount_fen;
            }
        }
        agg
    }
}

// ---------- 赊账 ----------
fn load_debts(path: &Path) -> Vec<Debt> {
    let mut v = Vec::new();
    let Ok(text) = fs::read_to_string(&sibling(path, "debts.tsv")) else { return v };
    for line in text.lines() {
        let f: Vec<&str> = line.split('\t').collect();
        if f.len() < 7 { continue; }
        let (Ok(id), Ok(fen)) = (f[0].parse::<u32>(), f[2].parse::<i64>()) else { continue };
        v.push(Debt {
            id,
            customer: unesc(f[1]),
            amount_fen: fen,
            date: f[3].to_string(),
            note: unesc(f[4]),
            settled: f[5] == "1",
            income_id: f[6].parse().unwrap_or(0),
        });
    }
    v
}
fn save_debts(path: &Path, debts: &[Debt]) -> std::io::Result<()> {
    let mut out = String::new();
    for d in debts {
        out.push_str(&format!("{}\t{}\t{}\t{}\t{}\t{}\t{}\n",
            d.id, esc(&d.customer), d.amount_fen, d.date, esc(&d.note),
            if d.settled { 1 } else { 0 }, d.income_id));
    }
    save_atomic(&sibling(path, "debts.tsv"), &out)
}

// ---------- 设置 ----------
fn load_settings(path: &Path) -> Settings {
    let mut s = Settings::default();
    let Ok(text) = fs::read_to_string(&sibling(path, "settings.tsv")) else { return s };
    let (mut ic, mut ec, mut ac) = (Vec::new(), Vec::new(), Vec::new());
    for line in text.lines() {
        let f: Vec<&str> = line.split('\t').collect();
        if f.len() < 2 { continue; }
        match f[0] {
            "threshold_fen" => s.threshold_fen = f[1].parse().unwrap_or(0),
            "rate_bp" => s.rate_bp = f[1].parse().unwrap_or(100),
            "quarter_fen" => s.quarter_fen = f[1].parse().unwrap_or(30_000_000),
            "income_cat" => ic.push(unesc(f[1])),
            "expense_cat" => ec.push(unesc(f[1])),
            "account" => ac.push(unesc(f[1])),
            _ => {}
        }
    }
    if !ic.is_empty() { s.income_cats = ic; }
    if !ec.is_empty() { s.expense_cats = ec; }
    if !ac.is_empty() { s.accounts = ac; }
    s
}
fn save_settings(path: &Path, s: &Settings) -> std::io::Result<()> {
    let mut out = format!("threshold_fen\t{}\nrate_bp\t{}\nquarter_fen\t{}\n",
        s.threshold_fen, s.rate_bp, s.quarter_fen);
    for c in &s.income_cats { out.push_str(&format!("income_cat\t{}\n", esc(c))); }
    for c in &s.expense_cats { out.push_str(&format!("expense_cat\t{}\n", esc(c))); }
    for a in &s.accounts { out.push_str(&format!("account\t{}\n", esc(a))); }
    save_atomic(&sibling(path, "settings.tsv"), &out)
}

fn tax_estimate(income_fen: i64, s: &Settings) -> i64 {
    let taxable = income_fen - s.threshold_fen;
    if taxable <= 0 { 0 } else { taxable * s.rate_bp / 10_000 }
}

/// "2026-12" -> 上一个月 "2026-11"；月份加减
fn month_add(month: &str, delta: i64) -> String {
    let y: i64 = month.get(0..4).and_then(|s| s.parse().ok()).unwrap_or(2026);
    let m: i64 = month.get(5..7).and_then(|s| s.parse().ok()).unwrap_or(1);
    let total = y * 12 + (m - 1) + delta;
    format!("{:04}-{:02}", total.div_euclid(12), total.rem_euclid(12) + 1)
}
fn quarter_of(month: &str) -> (i64, String, String) {
    let y: i64 = month.get(0..4).and_then(|s| s.parse().ok()).unwrap_or(2026);
    let m: i64 = month.get(5..7).and_then(|s| s.parse().ok()).unwrap_or(1);
    let q = (m - 1) / 3 + 1;
    let start_m = (q - 1) * 3 + 1;
    (q, format!("{:04}-{:02}-01", y, start_m), format!("{:04}-{:02}-31", y, start_m + 2))
}
fn days_between(a: &str, b: &str) -> i64 {
    fn to_days(s: &str) -> i64 {
        let y: i64 = s.get(0..4).and_then(|x| x.parse().ok()).unwrap_or(1970);
        let m: i64 = s.get(5..7).and_then(|x| x.parse().ok()).unwrap_or(1);
        let d: i64 = s.get(8..10).and_then(|x| x.parse().ok()).unwrap_or(1);
        let y2 = if m <= 2 { y - 1 } else { y };
        let era = y2.div_euclid(400);
        let yoe = y2.rem_euclid(400);
        let mp = if m > 2 { m - 3 } else { m + 9 };
        let doy = (153 * mp + 2) / 5 + d - 1;
        era * 146097 + yoe * 365 + yoe / 4 - yoe / 100 + doy
    }
    to_days(b) - to_days(a)
}

fn record_line(r: &Record) -> String {
    format!("R\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\n",
        r.id, r.date, r.kind.as_str(), esc(&r.category), r.amount_fen,
        esc(&r.note), esc(&r.account), esc(&r.product), r.qty, esc(&r.customer))
}

fn parse_record_fields(f: &[&str]) -> Option<(Kind, String, i64, String, String, String, String, i64, String)> {
    // kind, category, amount_fen, date, note, account, product, qty, customer
    if f.len() < 9 { return None; }
    let kind = Kind::parse(f[0])?;
    let fen: i64 = f[2].parse().ok()?;
    if fen <= 0 || f[1].trim().is_empty() || f[3].len() != 10 { return None; }
    Some((kind, f[1].to_string(), fen, f[3].to_string(), f[4].to_string(),
          if f[5].is_empty() { "现金".into() } else { f[5].to_string() },
          f[6].to_string(), f[7].parse().unwrap_or(0), f[8].to_string()))
}

// ---------- CSV ----------
fn csv_cell(s: &str) -> String {
    if s.contains(',') || s.contains('"') || s.contains('\n') {
        format!("\"{}\"", s.replace('"', "\"\""))
    } else {
        s.to_string()
    }
}
fn parse_csv_line(line: &str) -> Vec<String> {
    let mut out = Vec::new();
    let mut cur = String::new();
    let mut in_q = false;
    let mut chars = line.chars().peekable();
    while let Some(c) = chars.next() {
        if in_q {
            if c == '"' {
                if chars.peek() == Some(&'"') { cur.push('"'); chars.next(); }
                else { in_q = false; }
            } else { cur.push(c); }
        } else if c == '"' {
            in_q = true;
        } else if c == ',' {
            out.push(cur.clone()); cur.clear();
        } else {
            cur.push(c);
        }
    }
    out.push(cur);
    out
}
fn export_csv(book: &Ledger, debts: &[Debt]) -> String {
    let mut out = String::from("type,date,kind,category,amount_yuan,note,account,product,qty,customer,settled\n");
    for r in book.active() {
        out.push_str(&format!("record,{},{},{},{},{},{},{},{},{},\n",
            r.date, r.kind.as_str(), csv_cell(&r.category), yuan(r.amount_fen),
            csv_cell(&r.note), csv_cell(&r.account), csv_cell(&r.product), r.qty,
            csv_cell(&r.customer)));
    }
    for d in debts {
        out.push_str(&format!("debt,{},{},{},{},{},赊账,,,{},{}\n",
            d.date, "income", "销售收入", yuan(d.amount_fen), csv_cell(&d.note),
            csv_cell(&d.customer), if d.settled { 1 } else { 0 }));
    }
    out
}

// ---------- 通用接口 ----------
fn call(path: &Path, op: &str, arg: &str) -> String {
    let f: Vec<&str> = arg.split(US).collect();
    match op {
        "version" => "Rust 核心 v1.1.0".to_string(),
        "home" => {
            let month = f.first().copied().unwrap_or("");
            let book = Ledger::load(path);
            let s = load_settings(path);
            let (inc, exp) = book.monthly(month);
            let (q, qs, qe) = quarter_of(month);
            let qinc = book.range_income(&qs, &qe);
            format!("income\t{}\nexpense\t{}\nprofit\t{}\nbalance\t{}\nquarter\t{}\nquarter_income\t{}\nquarter_limit\t{}\ntax\t{}\n",
                inc, exp, inc - exp, book.balance_fen(), q, qinc, s.quarter_fen,
                tax_estimate(inc, &s))
        }
        "records" | "trash" => {
            // arg: monthFilter(空=全部) US search US today(回收站清理用)
            let month = f.first().copied().unwrap_or("");
            let search = f.get(1).copied().unwrap_or("").to_lowercase();
            let today = f.get(2).copied().unwrap_or("");
            let mut book = Ledger::load(path);
            if op == "trash" && !today.is_empty() {
                let before = book.records.len();
                book.records.retain(|r| !(r.deleted && !r.deleted_date.is_empty()
                    && days_between(&r.deleted_date, today) > 30));
                if book.records.len() != before { let _ = book.save(path); }
            }
            let want_deleted = op == "trash";
            let mut rows: Vec<&Record> = book.records.iter()
                .filter(|r| r.deleted == want_deleted)
                .filter(|r| month.is_empty() || r.date.starts_with(month))
                .filter(|r| search.is_empty()
                    || r.note.to_lowercase().contains(&search)
                    || r.category.to_lowercase().contains(&search)
                    || r.account.to_lowercase().contains(&search)
                    || r.product.to_lowercase().contains(&search)
                    || r.customer.to_lowercase().contains(&search))
                .collect();
            rows.sort_by(|a, b| b.date.cmp(&a.date).then(b.id.cmp(&a.id)));
            rows.iter().map(|r| record_line(r)).collect()
        }
        "add" | "update" => {
            let (id_part, fields) = if op == "update" {
                (f.first().copied().unwrap_or(""), &f[1.min(f.len())..])
            } else {
                ("", &f[..])
            };
            let Some((kind, cat, fen, date, note, account, product, qty, customer)) =
                parse_record_fields(fields) else { return "ERR\t参数不对".into() };
            let mut book = Ledger::load(path);
            if op == "update" {
                let id: u32 = id_part.parse().unwrap_or(0);
                let Some(r) = book.records.iter_mut().find(|r| r.id == id) else {
                    return "ERR\t没找到这笔账".into();
                };
                r.kind = kind; r.category = cat; r.amount_fen = fen; r.date = date;
                r.note = note; r.account = account; r.product = product;
                r.qty = qty; r.customer = customer;
                match book.save(path) { Ok(()) => format!("OK\t{}", id), Err(_) => "ERR\t保存失败".into() }
            } else {
                let id = book.next_id.max(1);
                book.next_id = id + 1;
                book.records.push(Record { id, date, kind, category: cat, amount_fen: fen,
                    note, deleted: false, account, product, qty, customer,
                    deleted_date: String::new() });
                match book.save(path) { Ok(()) => format!("OK\t{}", id), Err(_) => "ERR\t保存失败".into() }
            }
        }
        "delete" | "restore" | "purge" => {
            // arg: id US today
            let id: u32 = f.first().and_then(|s| s.parse().ok()).unwrap_or(0);
            let today = f.get(1).copied().unwrap_or("").to_string();
            let mut book = Ledger::load(path);
            let ok = match op {
                "purge" => {
                    let before = book.records.len();
                    book.records.retain(|r| r.id != id);
                    book.records.len() != before
                }
                _ => {
                    if let Some(r) = book.records.iter_mut().find(|r| r.id == id) {
                        r.deleted = op == "delete";
                        r.deleted_date = if op == "delete" { today } else { String::new() };
                        true
                    } else { false }
                }
            };
            if ok && book.save(path).is_ok() { "OK".into() } else { "ERR\t没找到".into() }
        }
        "delete_all" => {
            let today = f.first().copied().unwrap_or("").to_string();
            let mut book = Ledger::load(path);
            for r in &mut book.records {
                if !r.deleted { r.deleted = true; r.deleted_date = today.clone(); }
            }
            if book.save(path).is_ok() { "OK".into() } else { "ERR\t保存失败".into() }
        }
        "report" => {
            let month = f.first().copied().unwrap_or("");
            let book = Ledger::load(path);
            let (inc, exp) = book.monthly(month);
            let mut out = format!("income\t{}\nexpense\t{}\nprofit\t{}\n", inc, exp, inc - exp);
            for (k, v) in book.category_stats(month, Kind::Expense) {
                out.push_str(&format!("exp_cat\t{}\t{}\n", esc(&k), v));
            }
            for (k, v) in book.category_stats(month, Kind::Income) {
                out.push_str(&format!("inc_cat\t{}\t{}\n", esc(&k), v));
            }
            for i in (0..6).rev() {
                let m = month_add(month, -i);
                let (a, b) = book.monthly(&m);
                out.push_str(&format!("month_profit\t{}\t{}\n", m, a - b));
            }
            out
        }
        "products" => {
            let today = f.first().copied().unwrap_or("");
            let book = Ledger::load(path);
            #[derive(Default)]
            struct Agg { sold_qty: i64, revenue: i64, buy_qty: i64, cost: i64,
                         last_sold: String, sold_30: i64 }
            let mut map: BTreeMap<String, Agg> = BTreeMap::new();
            for r in book.active() {
                if r.product.trim().is_empty() { continue; }
                let a = map.entry(r.product.clone()).or_default();
                match r.kind {
                    Kind::Income => {
                        a.sold_qty += r.qty; a.revenue += r.amount_fen;
                        if r.date > a.last_sold { a.last_sold = r.date.clone(); }
                        if !today.is_empty() && days_between(&r.date, today) <= 30 {
                            a.sold_30 += r.qty;
                        }
                    }
                    Kind::Expense => { a.buy_qty += r.qty; a.cost += r.amount_fen; }
                }
            }
            let mut rows: Vec<(String, Agg)> = map.into_iter().collect();
            rows.sort_by(|a, b| b.1.revenue.cmp(&a.1.revenue));
            let mut out = String::new();
            for (name, a) in rows {
                let stock = (a.buy_qty - a.sold_qty).max(0);
                let unit_cost = if a.buy_qty > 0 { a.cost / a.buy_qty } else { 0 };
                let stock_value = stock * unit_cost;
                let tag = if a.sold_30 >= 10 { "畅销" }
                    else if a.sold_30 == 0 && stock > 0 { "滞销" } else { "" };
                out.push_str(&format!("P\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\t{}\n",
                    esc(&name), a.sold_qty, a.revenue, a.buy_qty, a.cost,
                    stock, stock_value, tag, a.last_sold));
            }
            out
        }
        "debts" => {
            let debts = load_debts(path);
            let mut by_customer: BTreeMap<String, i64> = BTreeMap::new();
            for d in &debts {
                if !d.settled { *by_customer.entry(d.customer.clone()).or_insert(0) += d.amount_fen; }
            }
            let mut out = String::new();
            for (name, total) in &by_customer {
                out.push_str(&format!("C\t{}\t{}\n", esc(name), total));
            }
            for d in debts.iter().rev() {
                out.push_str(&format!("D\t{}\t{}\t{}\t{}\t{}\t{}\n",
                    d.id, esc(&d.customer), d.amount_fen, d.date, esc(&d.note),
                    if d.settled { 1 } else { 0 }));
            }
            out
        }
        "debt_add" => {
            // customer US amount_fen US date US note
            if f.len() < 4 || f[0].trim().is_empty() { return "ERR\t客户不能为空".into(); }
            let fen: i64 = f[1].parse().unwrap_or(0);
            if fen <= 0 { return "ERR\t金额不对".into(); }
            let mut book = Ledger::load(path);
            let income_id = book.next_id.max(1);
            book.next_id = income_id + 1;
            book.records.push(Record {
                id: income_id, date: f[2].to_string(), kind: Kind::Income,
                category: "销售收入".into(), amount_fen: fen, note: f[3].to_string(),
                deleted: false, account: "赊账".into(), product: String::new(),
                qty: 0, customer: f[0].to_string(), deleted_date: String::new(),
            });
            if book.save(path).is_err() { return "ERR\t保存失败".into(); }
            let mut debts = load_debts(path);
            let id = debts.iter().map(|d| d.id).max().unwrap_or(0) + 1;
            debts.push(Debt { id, customer: f[0].to_string(), amount_fen: fen,
                date: f[2].to_string(), note: f[3].to_string(), settled: false, income_id });
            match save_debts(path, &debts) {
                Ok(()) => format!("OK\t{}", id),
                Err(_) => "ERR\t保存失败".into(),
            }
        }
        "debt_settle" => {
            let id: u32 = f.first().and_then(|s| s.parse().ok()).unwrap_or(0);
            let mut debts = load_debts(path);
            let mut ok = false;
            for d in &mut debts {
                if d.id == id { d.settled = !d.settled; ok = true; }
            }
            if ok && save_debts(path, &debts).is_ok() { "OK".into() } else { "ERR\t没找到".into() }
        }
        "customer_delete" => {
            let name = f.first().copied().unwrap_or("");
            let today = f.get(1).copied().unwrap_or("").to_string();
            let debts = load_debts(path);
            let income_ids: Vec<u32> = debts.iter()
                .filter(|d| d.customer == name).map(|d| d.income_id).collect();
            let kept: Vec<Debt> = debts.into_iter().filter(|d| d.customer != name).collect();
            if save_debts(path, &kept).is_err() { return "ERR\t保存失败".into(); }
            let mut book = Ledger::load(path);
            for r in &mut book.records {
                if income_ids.contains(&r.id) && !r.deleted {
                    r.deleted = true;
                    r.deleted_date = today.clone();
                }
            }
            let _ = book.save(path);
            "OK".into()
        }
        "settings_get" => {
            let s = load_settings(path);
            let mut out = format!("threshold_fen\t{}\nrate_bp\t{}\nquarter_fen\t{}\n",
                s.threshold_fen, s.rate_bp, s.quarter_fen);
            for c in &s.income_cats { out.push_str(&format!("income_cat\t{}\n", esc(c))); }
            for c in &s.expense_cats { out.push_str(&format!("expense_cat\t{}\n", esc(c))); }
            for a in &s.accounts { out.push_str(&format!("account\t{}\n", esc(a))); }
            out
        }
        "settings_set" => {
            // threshold_fen US rate_bp US quarter_fen
            let mut s = load_settings(path);
            s.threshold_fen = f.first().and_then(|x| x.parse().ok()).unwrap_or(s.threshold_fen);
            s.rate_bp = f.get(1).and_then(|x| x.parse().ok()).unwrap_or(s.rate_bp);
            s.quarter_fen = f.get(2).and_then(|x| x.parse().ok()).unwrap_or(s.quarter_fen);
            if save_settings(path, &s).is_ok() { "OK".into() } else { "ERR\t保存失败".into() }
        }
        "list_add" | "list_delete" => {
            // type(income_cat/expense_cat/account) US name
            let (ty, name) = (f.first().copied().unwrap_or(""), f.get(1).copied().unwrap_or("").trim());
            if name.is_empty() { return "ERR\t名字不能为空".into(); }
            let mut s = load_settings(path);
            let list = match ty {
                "income_cat" => &mut s.income_cats,
                "expense_cat" => &mut s.expense_cats,
                "account" => &mut s.accounts,
                _ => return "ERR\t类型不对".into(),
            };
            if op == "list_add" {
                if list.iter().any(|x| x == name) { return "ERR\t已经有了".into(); }
                list.push(name.to_string());
            } else {
                let book = Ledger::load(path);
                let used = book.records.iter().any(|r| match ty {
                    "account" => r.account == name,
                    "income_cat" => r.kind == Kind::Income && r.category == name,
                    _ => r.kind == Kind::Expense && r.category == name,
                });
                if used { return "ERR\t有账单在用，删不掉".into(); }
                list.retain(|x| x != name);
            }
            if save_settings(path, &s).is_ok() { "OK".into() } else { "ERR\t保存失败".into() }
        }
        "export_csv" => export_csv(&Ledger::load(path), &load_debts(path)),
        "import_csv" => {
            let mut book = Ledger::load(path);
            let mut debts = load_debts(path);
            let (mut added, mut skipped) = (0i64, 0i64);
            for (i, line) in arg.lines().enumerate() {
                if i == 0 || line.trim().is_empty() { continue; }
                let c = parse_csv_line(line);
                if c.len() < 11 { skipped += 1; continue; }
                let fen = (c[4].parse::<f64>().unwrap_or(0.0) * 100.0).round() as i64;
                if fen <= 0 { skipped += 1; continue; }
                if c[0] == "debt" {
                    if debts.iter().any(|d| d.customer == c[9] && d.amount_fen == fen && d.date == c[1]) {
                        skipped += 1; continue;
                    }
                    let id = debts.iter().map(|d| d.id).max().unwrap_or(0) + 1;
                    debts.push(Debt { id, customer: c[9].clone(), amount_fen: fen,
                        date: c[1].clone(), note: c[5].clone(),
                        settled: c[10] == "1", income_id: 0 });
                    added += 1;
                } else {
                    let Some(kind) = Kind::parse(&c[2]) else { skipped += 1; continue };
                    let dup = book.records.iter().any(|r| !r.deleted
                        && r.date == c[1] && r.kind == kind && r.category == c[3]
                        && r.amount_fen == fen && r.note == c[5] && r.account == c[6]);
                    if dup { skipped += 1; continue; }
                    let id = book.next_id.max(1);
                    book.next_id = id + 1;
                    book.records.push(Record { id, date: c[1].clone(), kind,
                        category: c[3].clone(), amount_fen: fen, note: c[5].clone(),
                        deleted: false,
                        account: if c[6].is_empty() { "现金".into() } else { c[6].clone() },
                        product: c[7].clone(), qty: c[8].parse().unwrap_or(0),
                        customer: c[9].clone(), deleted_date: String::new() });
                    added += 1;
                }
            }
            let _ = book.save(path);
            let _ = save_debts(path, &debts);
            format!("OK\t{}\t{}", added, skipped)
        }
        _ => "ERR\t未知操作".into(),
    }
}

// ---------- C ABI ----------
unsafe fn cstr<'a>(p: *const c_char) -> &'a str {
    if p.is_null() { return ""; }
    CStr::from_ptr(p).to_str().unwrap_or("")
}
unsafe fn write_out(text: &str, out: *mut c_char, out_len: c_int) -> c_int {
    if out.is_null() || out_len <= 0 { return -1; }
    let bytes = text.as_bytes();
    let mut n = bytes.len().min((out_len - 1) as usize);
    while n > 0 && !text.is_char_boundary(n) { n -= 1; }
    let dst = slice::from_raw_parts_mut(out as *mut u8, out_len as usize);
    dst[..n].copy_from_slice(&bytes[..n]);
    dst[n] = 0;
    n as c_int
}

/// 通用接口：op 操作名，arg 参数（字段用 \x1f 分隔），结果文本写入 out。
#[no_mangle]
pub extern "C" fn ledger_call(
    path: *const c_char, op: *const c_char, arg: *const c_char,
    out: *mut c_char, out_len: c_int,
) -> c_int {
    let text = call(Path::new(unsafe { cstr(path) }),
                    unsafe { cstr(op) }, unsafe { cstr(arg) });
    unsafe { write_out(&text, out, out_len) }
}

// 旧接口保留兼容
#[no_mangle]
pub extern "C" fn ledger_balance_fen(path: *const c_char) -> c_longlong {
    Ledger::load(Path::new(unsafe { cstr(path) })).balance_fen()
}
#[no_mangle]
pub extern "C" fn ledger_core_version(out: *mut c_char, out_len: c_int) -> c_int {
    unsafe { write_out("Rust 核心 v1.1.0", out, out_len) }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::env;

    fn tmp_path(tag: &str) -> PathBuf {
        let dir = env::temp_dir().join(format!("xiaodian-test-{}-{}", tag, std::process::id()));
        let _ = fs::create_dir_all(&dir);
        dir.join("ledger.tsv")
    }
    fn arg(fields: &[&str]) -> String { fields.join("\u{1f}") }

    #[test]
    fn old_tsv_migrates_and_home_works() {
        let p = tmp_path("migrate");
        fs::write(&p, "1\t2026-12-01\tincome\t烟酒销售\t125050\t周一\t0\n2\t2026-12-03\texpense\t进货\t320000\t\t0\n").unwrap();
        let home = call(&p, "home", "2026-12");
        assert!(home.contains("income\t125050"), "{}", home);
        assert!(home.contains("profit\t-194950"), "{}", home);
        assert!(home.contains("quarter\t4"), "{}", home);
        assert!(home.contains("tax\t1250"), "{}", home); // 125050*1%
        let recs = call(&p, "records", &arg(&["2026-12", "烟酒"]));
        assert!(recs.contains("现金"), "旧账账户默认现金: {}", recs);
    }

    #[test]
    fn add_update_trash_report_products() {
        let p = tmp_path("crud");
        let _ = fs::remove_file(&p);
        let r = call(&p, "add", &arg(&["expense", "进货", "320000", "2026-12-03", "补货", "微信", "可乐", "100", ""]));
        assert!(r.starts_with("OK"), "{}", r);
        call(&p, "add", &arg(&["income", "销售收入", "50000", "2026-12-04", "", "现金", "可乐", "20", ""]));
        let prod = call(&p, "products", "2026-12-24");
        assert!(prod.contains("可乐\t20\t50000\t100\t320000\t80\t256000"), "{}", prod);
        let rep = call(&p, "report", "2026-12");
        assert!(rep.contains("exp_cat\t进货\t320000"), "{}", rep);
        assert!(rep.contains("month_profit\t2026-12\t-270000"), "{}", rep);
        call(&p, "delete", &arg(&["1", "2026-12-24"]));
        assert!(call(&p, "trash", &arg(&["", "", "2026-12-24"])).contains("进货"));
        call(&p, "restore", "1");
        assert!(call(&p, "records", "").contains("进货"));
    }

    #[test]
    fn debt_flow_and_csv_roundtrip() {
        let p = tmp_path("debt");
        let _ = fs::remove_file(&p);
        let _ = fs::remove_file(sibling(&p, "debts.tsv"));
        let r = call(&p, "debt_add", &arg(&["老王", "20000", "2026-12-05", "两条烟"]));
        assert!(r.starts_with("OK"), "{}", r);
        // 赊账同时记收入
        assert!(call(&p, "home", "2026-12").contains("income\t20000"));
        assert!(call(&p, "debts", "").contains("C\t老王\t20000"));
        call(&p, "debt_settle", "1");
        assert!(!call(&p, "debts", "").contains("C\t老王"));
        let csv = call(&p, "export_csv", "");
        assert!(csv.contains("debt,2026-12-05"));
        // 重复导入应跳过
        let imp = call(&p, "import_csv", &csv);
        assert!(imp.starts_with("OK\t0\t"), "{}", imp);
        // 删客户连带收入进回收站
        call(&p, "customer_delete", &arg(&["老王", "2026-12-24"]));
        assert!(call(&p, "trash", &arg(&["", "", "2026-12-24"])).contains("销售收入"));
    }

    #[test]
    fn settings_and_lists() {
        let p = tmp_path("settings");
        let _ = fs::remove_file(sibling(&p, "settings.tsv"));
        call(&p, "settings_set", &arg(&["100000", "300", "30000000"]));
        let s = call(&p, "settings_get", "");
        assert!(s.contains("rate_bp\t300"), "{}", s);
        assert!(s.contains("income_cat\t销售收入"), "{}", s);
        assert_eq!(call(&p, "list_add", &arg(&["account", "云闪付"])), "OK");
        assert!(call(&p, "settings_get", "").contains("account\t云闪付"));
    }
}
