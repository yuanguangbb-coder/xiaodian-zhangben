# 小店账本

给县城个体户、小卖部、烟酒店用的离线记账工具：记一笔、看余额、月度汇总、分类统计、回收站。
数据只存在本地，不联网、不上传。核心逻辑用 **Rust** 编写，电脑版和手机版共用同一套核心。

## 📱 手机版下载（安卓）

**[⬇️ 点这里下载最新版 APK](https://github.com/yuanguangbb-coder/xiaodian-zhangben/releases/latest)**

下载后点开安装即可（安卓 7.0 以上）。首次安装如提示未知来源，允许一下就行。
手机版核心为 Rust 编译的原生库，界面为安卓原生界面：记一笔、余额、本月汇总、分类统计、删除进回收站。

## 💻 电脑版（Rust 命令行）

```bash
git clone https://github.com/yuanguangbb-coder/xiaodian-zhangben.git
cd xiaodian-zhangben
cargo build --release
./target/release/xiaodian-zhangben add income 烟酒销售 1250.50
./target/release/xiaodian-zhangben add expense 进货 3200 2026-12-03 补烟酒库存
./target/release/xiaodian-zhangben list
./target/release/xiaodian-zhangben summary 2026-12
```

| 命令 | 说明 |
|---|---|
| `add <income\|expense> <分类> <金额元> [日期] [备注]` | 记一笔，日期默认今天 |
| `list` | 列出账单并显示余额 |
| `balance` | 当前余额 |
| `summary <YYYY-MM>` | 月度收入/支出/净额 + 分类统计 |
| `delete <id>` | 删除（进回收站，不计入统计） |
| `restore <id>` | 从回收站恢复 |
| `trash` | 查看回收站 |

数据文件默认 `ledger.tsv`（当前目录），可用环境变量 `XIAODIAN_DATA` 指定路径。
手机版数据存 App 私有目录，格式与电脑版一致。

## 为什么用 Rust

- 跑得快：编译成单个可执行文件 / 原生库，启动即用，无运行时依赖
- 不出事：内存安全在编译期检查，记账工具最怕数据写坏
- 金额用「分」存整数，避免浮点误差
- 一套核心两端共用：电脑命令行 `src/main.rs`，手机核心 `android/rust-core/`

## 项目结构

```
├── src/main.rs          # 电脑版（Rust 命令行）
├── Cargo.toml
└── android/             # 手机版
    ├── rust-core/       # Rust 核心（编译为 .so）
    ├── app/src/main/    # 安卓界面 + JNI 桥
    └── build.sh         # 构建脚本
```

## 开发

```bash
cargo test                       # 电脑版测试
cd android && ./build.sh         # 构建手机版 APK
```

零第三方依赖（电脑版仅用 Rust 标准库）。

> 本仓库原为 Kotlin + Jetpack Compose + Room 的 Android App，
> 现已用 Rust 重写。旧版代码与旧 APK 在 Git 历史和旧 Releases 中可查。
