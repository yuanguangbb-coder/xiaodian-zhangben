# 小店账本

给县城个体户、小卖部、烟酒店用的离线记账工具：记一笔、看余额、月度汇总、分类统计、回收站。
数据只存在本地文件里，不联网、不上传。

> 本仓库原为 Kotlin + Jetpack Compose + Room 的 Android App，
> 现已用 **Rust** 重写核心并替换为命令行版。旧版代码在 Git 历史中可查。

## 为什么用 Rust

- 跑得快：编译成单个可执行文件，启动即用，无运行时依赖
- 不出事：内存安全在编译期检查，记账工具最怕数据写坏
- 金额用「分」存整数，避免浮点误差（与原 App 口径一致）

## 快速开始

```bash
cargo build --release
./target/release/xiaodian-zhangben add income 烟酒销售 1250.50
./target/release/xiaodian-zhangben add expense 进货 3200 2026-12-03 补烟酒库存
./target/release/xiaodian-zhangben list
./target/release/xiaodian-zhangben summary 2026-12
```

## 命令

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

## 开发

```bash
cargo test
cargo run -- add income 日用品销售 486
```

零第三方依赖，仅用 Rust 标准库。
