# 小店账本 Android 版（Rust 核心）

手机版小店账本：核心逻辑全部用 Rust，上层是单 Activity Java 界面，
无第三方依赖，数据存在 App 私有目录的 `ledger.tsv`（与电脑版格式一致）。

- 包名：`com.yuanguangbb.ledger.rust`（与旧安卓版不同包名，可共存安装）
- 架构：arm64-v8a，最低 Android 7.0（API 24）
- 功能（v1.1.0，对齐原 Kotlin 版主要项）：底部五导航（首页/账单/商品/赊账/设置）、
  首页本月利润+收入/支出+季度起征点+税额估算、记一笔（分类/账户/日期/商品/数量/备注）、
  点账单改账、账单按天分组+搜索+筛选、回收站（恢复/彻底删/30天清理）、
  报表（按月切换/分类占比/近6个月利润柱状图/分享文本）、商品聚合（畅销滞销/压货估算）、
  赊账（记赊账同时记收入/收款/删客户连带）、设置（分类/账户管理、税务规则、CSV 导入导出）
- 未补：应用锁、单据照片、加密备份、PDF 导出、检查更新
- 数据：ledger.tsv（v2 十二字段，兼容旧七字段自动迁移）+ debts.tsv + settings.tsv

## 结构

```
android/
├── rust-core/                 # Rust 核心（与电脑版 src/main.rs 同一套逻辑）
│   ├── Cargo.toml             # crate-type = staticlib
│   └── src/lib.rs             # C ABI 通用接口 ledger_call(path, op, arg)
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
