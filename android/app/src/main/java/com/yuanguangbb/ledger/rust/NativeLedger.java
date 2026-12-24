package com.yuanguangbb.ledger.rust;

/**
 * Rust 核心的 Java 入口。所有记账逻辑都在 Rust 里
 * （android/rust-core，编译为 libxiaodian_ledger.so），这里只做转发。
 * 数据文件是 App 私有目录下的 ledger.tsv，与电脑版格式一致。
 */
public final class NativeLedger {
    static {
        System.loadLibrary("xiaodian_ledger");
    }

    private NativeLedger() {
    }

    /** 记一笔。kind: 1=收入 2=支出；amountFen 金额（分）。成功返回 id，失败 -1。 */
    public static native int nativeAdd(String path, int kind, String category,
                                       long amountFen, String date, String note);

    /** 当前余额（分）。 */
    public static native long nativeBalanceFen(String path);

    /** 账单列表文本（新到旧）。 */
    public static native String nativeList(String path);

    /** 月度汇总文本，month = "YYYY-MM"。 */
    public static native String nativeSummary(String path, String month);

    /** 删除（进回收站）/恢复。deleted: 1=删除 0=恢复。成功返回 1。 */
    public static native int nativeSetDeleted(String path, int id, int deleted);

    /** Rust 核心版本文本。 */
    public static native String nativeCoreVersion();
}
