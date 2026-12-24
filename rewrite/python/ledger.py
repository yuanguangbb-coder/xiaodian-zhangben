#!/usr/bin/env python3
"""小店账本 · Python 版（核心逻辑重写）
功能：记收入/支出、分类统计、月度汇总、软删除回收站、余额。
金额一律用「分」存整数，避免浮点误差——和原 App 一致。
"""
from dataclasses import dataclass, field
from collections import defaultdict


@dataclass
class Record:
    id: int
    date: str          # YYYY-MM-DD
    kind: str          # "income" / "expense"
    category: str      # 如：烟酒销售、进货、房租
    amount_fen: int    # 金额（分），恒为正
    note: str = ""
    deleted: bool = False  # 软删除：进回收站，可恢复


@dataclass
class Ledger:
    records: list = field(default_factory=list)
    _next_id: int = 1

    def add(self, date, kind, category, amount_yuan, note=""):
        assert kind in ("income", "expense"), "kind 只能是 income/expense"
        assert amount_yuan > 0, "金额必须为正"
        r = Record(self._next_id, date, kind, category,
                   round(amount_yuan * 100), note)
        self._next_id += 1
        self.records.append(r)
        return r.id

    def soft_delete(self, rid):
        for r in self.records:
            if r.id == rid:
                r.deleted = True
                return True
        return False

    def restore(self, rid):
        for r in self.records:
            if r.id == rid:
                r.deleted = False
                return True
        return False

    def _active(self):
        return [r for r in self.records if not r.deleted]

    def balance_yuan(self):
        fen = sum(r.amount_fen if r.kind == "income" else -r.amount_fen
                  for r in self._active())
        return fen / 100

    def monthly_summary(self, month):  # month = "YYYY-MM"
        inc = exp = 0
        for r in self._active():
            if r.date.startswith(month):
                if r.kind == "income":
                    inc += r.amount_fen
                else:
                    exp += r.amount_fen
        return {"income": inc / 100, "expense": exp / 100,
                "net": (inc - exp) / 100}

    def category_stats(self, kind):
        agg = defaultdict(int)
        for r in self._active():
            if r.kind == kind:
                agg[r.category] += r.amount_fen
        return {k: v / 100 for k, v in
                sorted(agg.items(), key=lambda x: -x[1])}


def demo():
    book = Ledger()
    book.add("2026-12-01", "income", "烟酒销售", 1250.50, "周一营业额")
    book.add("2026-12-02", "income", "日用品销售", 486.00)
    book.add("2026-12-03", "expense", "进货", 3200.00, "补烟酒库存")
    book.add("2026-12-05", "expense", "房租", 2500.00)
    bad = book.add("2026-12-06", "expense", "进货", 99999.00, "手滑多打一位")
    book.soft_delete(bad)  # 进回收站，不计入统计

    print("== 小店账本 Python 版 ==")
    print(f"当前余额: {book.balance_yuan():.2f} 元")
    s = book.monthly_summary("2026-12")
    print(f"2026-12 收入 {s['income']:.2f} / 支出 {s['expense']:.2f} / 净 {s['net']:.2f}")
    print("收入分类:", book.category_stats("income"))
    print("支出分类:", book.category_stats("expense"))
    print("回收站条数:", sum(1 for r in book.records if r.deleted))


if __name__ == "__main__":
    demo()
