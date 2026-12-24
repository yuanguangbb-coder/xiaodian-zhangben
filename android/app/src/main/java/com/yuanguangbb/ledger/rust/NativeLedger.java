package com.yuanguangbb.ledger.rust;

/**
 * Rust 核心的 Java 入口。所有记账逻辑都在 Rust 里
 * （android/rust-core，编译为 libxiaodian_ledger.so），这里只做转发。
 * 数据文件是 App 私有目录下的 ledger.tsv（+ debts.tsv / settings.tsv）。
 */
public final class NativeLedger {
    static {
        System.loadLibrary("xiaodian_ledger");
    }

    private NativeLedger() {
    }

    /**
     * 通用接口：op 操作名，arg 参数（多字段用 \u001f 分隔），
     * 返回 TSV 文本（每行一条，字段用 \t 分隔），失败返回 "ERR\t原因"。
     */
    public static native String nativeCall(String path, String op, String arg);

    /** 当前余额（分）。 */
    public static native long nativeBalanceFen(String path);

    /** Rust 核心版本文本。 */
    public static native String nativeCoreVersion();
}
