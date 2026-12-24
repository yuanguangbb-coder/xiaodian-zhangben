# 小店账本 Android 版（Rust 核心）

手机版小店账本：核心逻辑全部用 Rust，上层是单 Activity Java 界面，
无第三方依赖，数据存在 App 私有目录的 `ledger.tsv`（与电脑版格式一致）。

- 包名：`com.yuanguangbb.ledger.rust`（与旧安卓版不同包名，可共存安装）
- 架构：arm64-v8a，最低 Android 7.0（API 24）
- 功能：记一笔（收入/支出、分类、金额、备注）、当前余额、
  本月汇总与分类统计、账单列表、按编号删除进回收站

## 结构

```
android/
├── rust-core/                 # Rust 核心（与电脑版 src/main.rs 同一套逻辑）
│   ├── Cargo.toml             # crate-type = staticlib
│   └── src/lib.rs             # C ABI 导出：ledger_add / ledger_balance_fen /
│                              #   ledger_list / ledger_summary / ledger_set_deleted
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── cpp/jni_bridge.c       # JNI 桥：Java native 方法 -> Rust C ABI
│   └── java/com/yuanguangbb/ledger/rust/
│       ├── MainActivity.java  # 单 Activity 界面（代码布局，无资源文件）
│       └── NativeLedger.java  # System.loadLibrary + native 方法声明
└── build.sh                   # 手动构建脚本（不用 Gradle）
```

调用链：`MainActivity` → `NativeLedger`（JNI）→ `jni_bridge.c` → Rust 核心
`libxiaodian_ledger.so`（Rust 静态库 + JNI 桥链接而成）→ `ledger.tsv`。

## 构建

需要 JDK 17、Android SDK（platform 34 + build-tools 34）、NDK r26+、Rust。
工具默认放在 `~/workspace/tools/`，也可以用环境变量指定：
`JAVA_HOME`、`ANDROID_SDK`、`ANDROID_NDK`。

```bash
./build.sh                                  # 输出 build/xiaodian-zhangben-rust.apk
./build.sh ~/workspace/your_files/xiaodian-zhangben-rust.apk
```

脚本步骤：Rust 核心编译为 aarch64 静态库 → NDK clang 链接 JNI 桥生成
`lib/arm64-v8a/libxiaodian_ledger.so` → javac 编译界面 → d8 转 dex →
aapt2 打包 → zipalign → apksigner debug 签名。
