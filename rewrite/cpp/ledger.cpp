// 小店账本 · C++ 版（核心逻辑重写）
// 功能：记收入/支出、分类统计、月度汇总、软删除回收站、余额。
// 金额一律用「分」存整数，避免浮点误差——和原 App 一致。
#include <algorithm>
#include <array>
#include <cassert>
#include <cmath>
#include <iostream>
#include <map>
#include <string>
#include <vector>

struct Record {
    int id;
    std::string date;      // YYYY-MM-DD
    std::string kind;      // "income" / "expense"
    std::string category;  // 如：烟酒销售、进货、房租
    long long amount_fen;  // 金额（分），恒为正
    std::string note;
    bool deleted = false;  // 软删除：进回收站，可恢复
};

class Ledger {
  public:
    int add(const std::string& date, const std::string& kind,
            const std::string& category, double amount_yuan,
            const std::string& note = "") {
        assert(kind == "income" || kind == "expense");
        assert(amount_yuan > 0);
        Record r{next_id_++, date, kind, category,
                 llround(amount_yuan * 100), note, false};
        records_.push_back(r);
        return r.id;
    }

    bool soft_delete(int rid) { return set_deleted(rid, true); }
    bool restore(int rid) { return set_deleted(rid, false); }

    double balance_yuan() const {
        long long fen = 0;
        for (const auto& r : records_)
            if (!r.deleted)
                fen += (r.kind == "income" ? r.amount_fen : -r.amount_fen);
        return fen / 100.0;
    }

    // month = "YYYY-MM"，返回 {收入, 支出, 净额}（元）
    std::array<double, 3> monthly_summary(const std::string& month) const {
        long long inc = 0, exp = 0;
        for (const auto& r : records_) {
            if (r.deleted || r.date.rfind(month, 0) != 0) continue;
            (r.kind == "income" ? inc : exp) += r.amount_fen;
        }
        return {inc / 100.0, exp / 100.0, (inc - exp) / 100.0};
    }

    std::map<std::string, double> category_stats(const std::string& kind) const {
        std::map<std::string, long long> agg;
        for (const auto& r : records_)
            if (!r.deleted && r.kind == kind) agg[r.category] += r.amount_fen;
        std::map<std::string, double> out;
        for (auto& [k, v] : agg) out[k] = v / 100.0;
        return out;
    }

    int recycle_bin_count() const {
        int n = 0;
        for (const auto& r : records_) n += r.deleted ? 1 : 0;
        return n;
    }

  private:
    bool set_deleted(int rid, bool v) {
        for (auto& r : records_)
            if (r.id == rid) { r.deleted = v; return true; }
        return false;
    }
    std::vector<Record> records_;
    int next_id_ = 1;
};

int main() {
    Ledger book;
    book.add("2026-12-01", "income", "烟酒销售", 1250.50, "周一营业额");
    book.add("2026-12-02", "income", "日用品销售", 486.00);
    book.add("2026-12-03", "expense", "进货", 3200.00, "补烟酒库存");
    book.add("2026-12-05", "expense", "房租", 2500.00);
    int bad = book.add("2026-12-06", "expense", "进货", 99999.00, "手滑多打一位");
    book.soft_delete(bad);  // 进回收站，不计入统计

    auto s = book.monthly_summary("2026-12");
    std::cout << "== 小店账本 C++ 版 ==\n";
    std::cout << "当前余额: " << book.balance_yuan() << " 元\n";
    std::cout << "2026-12 收入 " << s[0] << " / 支出 " << s[1]
              << " / 净 " << s[2] << "\n";
    std::cout << "收入分类:";
    for (auto& [k, v] : book.category_stats("income"))
        std::cout << " " << k << "=" << v;
    std::cout << "\n支出分类:";
    for (auto& [k, v] : book.category_stats("expense"))
        std::cout << " " << k << "=" << v;
    std::cout << "\n回收站条数: " << book.recycle_bin_count() << "\n";
    return 0;
}
