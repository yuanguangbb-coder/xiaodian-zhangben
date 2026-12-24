//! 小店账本 · Rust 版
//!
//! 给县城个体户、小卖部、烟酒店用的离线记账工具。
//! 原为 Kotlin + Jetpack Compose + Room 的 Android App，现以 Rust 重写核心：
//! 记一笔、看余额、月度汇总、分类统计、软删除回收站，数据存本地文件。
//!
//! 金额一律用「分」存整数，避免浮点误差——与原 App 口径一致。

use std::collections::BTreeMap;
use std::env;
use std::fs;
use std::path::PathBuf;
use std::process::exit;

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
    date: String, // YYYY-MM-DD
    kind: Kind,
    category: String,
    amount_fen: i64, // 金额（分），恒为正
    note: String,
    deleted: bool, // 软删除：进回收站，可恢复
}

#[derive(Default)]
struct Ledger {
    records: Vec<Record>,
    next_id: u32,
}

impl Ledger {
    fn add(&mut self, date: &str, kind: Kind, category: &str, amount_yuan: f64, note: &str) -> u32 {
        assert!(amount_yuan > 0.0, "金额必须为正");
        let id = self.next_id.max(1);
        self.next_id = id + 1;
        self.records.push(Record {
            id,
            date: date.to_string(),
            kind,
            category: category.to_string(),
            amount_fen: (amount_yuan * 100.0).round() as i64,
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

    /// month = "YYYY-MM"，返回 (收入分, 支出分)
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

    // ---- 持久化：TSV 一行一条，字段内转义 \t \n \\ ----
    fn save(&self, path: &PathBuf) -> std::io::Result<()> {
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
        fs::write(path, out)
    }

    fn load(path: &PathBuf) -> Ledger {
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
    format!("{:.2}", fen as f64 / 100.0)
}

fn data_path() -> PathBuf {
    env::var("XIAODIAN_DATA")
        .map(PathBuf::from)
        .unwrap_or_else(|_| PathBuf::from("ledger.tsv"))
}

fn usage() -> ! {
    eprintln!(
        "小店账本（Rust 版）\n\n用法:\n  xiaodian-zhangben add <income|expense> <分类> <金额元> [日期YYYY-MM-DD] [备注]\n  xiaodian-zhangben list              列出账单\n  xiaodian-zhangben balance           当前余额\n  xiaodian-zhangben summary <YYYY-MM> 月度汇总与分类统计\n  xiaodian-zhangben delete <id>       删除（进回收站）\n  xiaodian-zhangben restore <id>      从回收站恢复\n  xiaodian-zhangben trash             查看回收站\n\n数据文件: ledger.tsv（可用环境变量 XIAODIAN_DATA 指定路径）"
    );
    exit(2);
}

fn today() -> String {
    // 无第三方依赖取日期：用系统时间秒数换算（UTC，够记账用；可手动传日期覆盖）
    let secs = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0);
    let days = secs.div_euclid(86400);
    // civil-from-days 算法（Howard Hinnant）
    let z = days + 719468;
    let era = z.div_euclid(146097);
    let doe = z.rem_euclid(146097);
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = if m <= 2 { y + 1 } else { y };
    format!("{:04}-{:02}-{:02}", y, m, d)
}

fn main() {
    let args: Vec<String> = env::args().skip(1).collect();
    let path = data_path();
    let mut book = Ledger::load(&path);

    match args.first().map(|s| s.as_str()) {
        Some("add") => {
            if args.len() < 4 {
                usage();
            }
            let kind = Kind::parse(&args[1]).unwrap_or_else(|| usage());
            let amount: f64 = args[3].parse().unwrap_or_else(|_| {
                eprintln!("金额不对: {}", args[3]);
                exit(2);
            });
            let date = args.get(4).cloned().unwrap_or_else(today);
            let note = args.get(5).cloned().unwrap_or_default();
            let id = book.add(&date, kind, &args[2], amount, &note);
            book.save(&path).expect("保存失败");
            println!("已记一笔 #{} {} {} {} 元（{}）", id, kind.label(), args[2], yuan((amount * 100.0).round() as i64), date);
        }
        Some("list") => {
            for r in book.records.iter().filter(|r| !r.deleted) {
                println!("#{} {} {} {} {} 元 {}", r.id, r.date, r.kind.label(), r.category, yuan(r.amount_fen), r.note);
            }
            println!("当前余额: {} 元", yuan(book.balance_fen()));
        }
        Some("balance") => println!("当前余额: {} 元", yuan(book.balance_fen())),
        Some("summary") => {
            let month = args.get(1).cloned().unwrap_or_else(|| today()[..7].to_string());
            let (inc, exp) = book.monthly(&month);
            println!("{} 收入 {} / 支出 {} / 净 {}", month, yuan(inc), yuan(exp), yuan(inc - exp));
            for (kind, name) in [(Kind::Income, "收入分类"), (Kind::Expense, "支出分类")] {
                print!("{}:", name);
                for (k, v) in book.category_stats(kind) {
                    print!(" {}={}", k, yuan(v));
                }
                println!();
            }
        }
        Some("delete") | Some("restore") => {
            let restore = args[0] == "restore";
            let id: u32 = args.get(1).and_then(|s| s.parse().ok()).unwrap_or_else(|| usage());
            if book.set_deleted(id, !restore) {
                book.save(&path).expect("保存失败");
                println!("#{} 已{}", id, if restore { "恢复" } else { "移入回收站" });
            } else {
                eprintln!("没找到 #{}", id);
                exit(1);
            }
        }
        Some("trash") => {
            for r in book.records.iter().filter(|r| r.deleted) {
                println!("#{} {} {} {} {} 元 {}", r.id, r.date, r.kind.label(), r.category, yuan(r.amount_fen), r.note);
            }
        }
        _ => usage(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn balance_and_summary() {
        let mut book = Ledger::default();
        book.add("2026-12-01", Kind::Income, "烟酒销售", 1250.50, "");
        book.add("2026-12-03", Kind::Expense, "进货", 3200.00, "");
        let bad = book.add("2026-12-06", Kind::Expense, "进货", 99999.00, "手滑");
        book.set_deleted(bad, true);
        assert_eq!(book.balance_fen(), 125050 - 320000);
        assert_eq!(book.monthly("2026-12"), (125050, 320000));
        assert_eq!(book.category_stats(Kind::Expense)["进货"], 320000);
    }

    #[test]
    fn esc_roundtrip() {
        assert_eq!(unesc(&esc("a\tb\nc\\d")), "a\tb\nc\\d");
    }
}
