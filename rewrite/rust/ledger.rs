// 小店账本 · Rust 版（核心逻辑重写）
// 功能：记收入/支出、分类统计、月度汇总、软删除回收站、余额。
// 金额一律用「分」存整数，避免浮点误差——和原 App 一致。
// 编译：rustc -O ledger.rs -o ledger && ./ledger
use std::collections::BTreeMap;

#[derive(Clone, Copy, PartialEq)]
enum Kind {
    Income,
    Expense,
}

struct Record {
    id: u32,
    date: String, // YYYY-MM-DD
    kind: Kind,
    category: String, // 如：烟酒销售、进货、房租
    amount_fen: i64,  // 金额（分），恒为正
    note: String,
    deleted: bool, // 软删除：进回收站，可恢复
}

struct Ledger {
    records: Vec<Record>,
    next_id: u32,
}

impl Ledger {
    fn new() -> Self {
        Ledger { records: Vec::new(), next_id: 1 }
    }

    fn add(&mut self, date: &str, kind: Kind, category: &str,
           amount_yuan: f64, note: &str) -> u32 {
        assert!(amount_yuan > 0.0, "金额必须为正");
        let id = self.next_id;
        self.next_id += 1;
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

    fn soft_delete(&mut self, rid: u32) -> bool { self.set_deleted(rid, true) }
    #[allow(dead_code)]
    fn restore(&mut self, rid: u32) -> bool { self.set_deleted(rid, false) }

    fn balance_yuan(&self) -> f64 {
        let fen: i64 = self.records.iter()
            .filter(|r| !r.deleted)
            .map(|r| match r.kind {
                Kind::Income => r.amount_fen,
                Kind::Expense => -r.amount_fen,
            })
            .sum();
        fen as f64 / 100.0
    }

    /// month = "YYYY-MM"，返回 (收入, 支出, 净额)（元）
    fn monthly_summary(&self, month: &str) -> (f64, f64, f64) {
        let (mut inc, mut exp) = (0i64, 0i64);
        for r in &self.records {
            if r.deleted || !r.date.starts_with(month) { continue; }
            match r.kind {
                Kind::Income => inc += r.amount_fen,
                Kind::Expense => exp += r.amount_fen,
            }
        }
        (inc as f64 / 100.0, exp as f64 / 100.0, (inc - exp) as f64 / 100.0)
    }

    fn category_stats(&self, kind: Kind) -> BTreeMap<String, f64> {
        let mut agg: BTreeMap<String, i64> = BTreeMap::new();
        for r in &self.records {
            if !r.deleted && r.kind == kind {
                *agg.entry(r.category.clone()).or_insert(0) += r.amount_fen;
            }
        }
        agg.into_iter().map(|(k, v)| (k, v as f64 / 100.0)).collect()
    }

    fn recycle_bin_count(&self) -> usize {
        self.records.iter().filter(|r| r.deleted).count()
    }
}

fn main() {
    let mut book = Ledger::new();
    book.add("2026-12-01", Kind::Income, "烟酒销售", 1250.50, "周一营业额");
    book.add("2026-12-02", Kind::Income, "日用品销售", 486.00, "");
    book.add("2026-12-03", Kind::Expense, "进货", 3200.00, "补烟酒库存");
    book.add("2026-12-05", Kind::Expense, "房租", 2500.00, "");
    let bad = book.add("2026-12-06", Kind::Expense, "进货", 99999.00, "手滑多打一位");
    book.soft_delete(bad); // 进回收站，不计入统计

    let (inc, exp, net) = book.monthly_summary("2026-12");
    println!("== 小店账本 Rust 版 ==");
    println!("当前余额: {:.2} 元", book.balance_yuan());
    println!("2026-12 收入 {:.2} / 支出 {:.2} / 净 {:.2}", inc, exp, net);
    print!("收入分类:");
    for (k, v) in book.category_stats(Kind::Income) { print!(" {}={:.2}", k, v); }
    print!("\n支出分类:");
    for (k, v) in book.category_stats(Kind::Expense) { print!(" {}={:.2}", k, v); }
    println!("\n回收站条数: {}", book.recycle_bin_count());
    let _ = book.records.iter().map(|r| &r.note).count(); // 备注字段保留
}
