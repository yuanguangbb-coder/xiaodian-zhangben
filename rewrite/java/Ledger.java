// 小店账本 · Java 版（核心逻辑重写）
// 功能：记收入/支出、分类统计、月度汇总、软删除回收站、余额。
// 金额一律用「分」存整数，避免浮点误差——和原 App 一致。
// 编译运行：javac Ledger.java && java Ledger
import java.util.*;

public class Ledger {
    enum Kind { INCOME, EXPENSE }

    static class Record {
        int id;
        String date;      // YYYY-MM-DD
        Kind kind;
        String category;  // 如：烟酒销售、进货、房租
        long amountFen;   // 金额（分），恒为正
        String note;
        boolean deleted;  // 软删除：进回收站，可恢复
    }

    private final List<Record> records = new ArrayList<>();
    private int nextId = 1;

    int add(String date, Kind kind, String category, double amountYuan, String note) {
        if (amountYuan <= 0) throw new IllegalArgumentException("金额必须为正");
        Record r = new Record();
        r.id = nextId++;
        r.date = date;
        r.kind = kind;
        r.category = category;
        r.amountFen = Math.round(amountYuan * 100);
        r.note = note;
        records.add(r);
        return r.id;
    }

    private boolean setDeleted(int rid, boolean v) {
        for (Record r : records) {
            if (r.id == rid) { r.deleted = v; return true; }
        }
        return false;
    }

    boolean softDelete(int rid) { return setDeleted(rid, true); }
    boolean restore(int rid) { return setDeleted(rid, false); }

    double balanceYuan() {
        long fen = 0;
        for (Record r : records) {
            if (!r.deleted) fen += (r.kind == Kind.INCOME ? r.amountFen : -r.amountFen);
        }
        return fen / 100.0;
    }

    /** month = "YYYY-MM"，返回 {收入, 支出, 净额}（元） */
    double[] monthlySummary(String month) {
        long inc = 0, exp = 0;
        for (Record r : records) {
            if (r.deleted || !r.date.startsWith(month)) continue;
            if (r.kind == Kind.INCOME) inc += r.amountFen; else exp += r.amountFen;
        }
        return new double[]{inc / 100.0, exp / 100.0, (inc - exp) / 100.0};
    }

    Map<String, Double> categoryStats(Kind kind) {
        Map<String, Long> agg = new TreeMap<>();
        for (Record r : records) {
            if (!r.deleted && r.kind == kind) {
                agg.merge(r.category, r.amountFen, Long::sum);
            }
        }
        Map<String, Double> out = new TreeMap<>();
        agg.forEach((k, v) -> out.put(k, v / 100.0));
        return out;
    }

    long recycleBinCount() {
        return records.stream().filter(r -> r.deleted).count();
    }

    public static void main(String[] args) {
        Ledger book = new Ledger();
        book.add("2026-12-01", Kind.INCOME, "烟酒销售", 1250.50, "周一营业额");
        book.add("2026-12-02", Kind.INCOME, "日用品销售", 486.00, "");
        book.add("2026-12-03", Kind.EXPENSE, "进货", 3200.00, "补烟酒库存");
        book.add("2026-12-05", Kind.EXPENSE, "房租", 2500.00, "");
        int bad = book.add("2026-12-06", Kind.EXPENSE, "进货", 99999.00, "手滑多打一位");
        book.softDelete(bad); // 进回收站，不计入统计

        double[] s = book.monthlySummary("2026-12");
        System.out.println("== 小店账本 Java 版 ==");
        System.out.printf("当前余额: %.2f 元%n", book.balanceYuan());
        System.out.printf("2026-12 收入 %.2f / 支出 %.2f / 净 %.2f%n", s[0], s[1], s[2]);
        System.out.print("收入分类:");
        book.categoryStats(Kind.INCOME).forEach((k, v) -> System.out.printf(" %s=%.2f", k, v));
        System.out.print("\n支出分类:");
        book.categoryStats(Kind.EXPENSE).forEach((k, v) -> System.out.printf(" %s=%.2f", k, v));
        System.out.println("\n回收站条数: " + book.recycleBinCount());
    }
}
