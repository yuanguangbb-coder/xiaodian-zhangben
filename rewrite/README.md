# 小店账本 · 核心逻辑四语言重写

把小店账本 App 的核心记账逻辑，用 Rust / Python / C++ / Java 各重写了一遍，
同一套功能、同一组测试数据、四版输出一致。

## 功能范围

- 记收入 / 支出（日期、分类、金额、备注）
- 金额用「分」存整数，避免浮点误差（与原 App 一致）
- 余额、月度汇总（收入 / 支出 / 净额）
- 分类统计
- 软删除回收站（删除先进回收站，可恢复，不计入统计）

> 这是核心逻辑重写，不含 Android 界面层；界面仍是 Kotlin + Compose。

## 运行

```bash
# Python
python3 python/ledger.py

# C++
g++ -std=c++17 -O2 cpp/ledger.cpp -o ledger && ./ledger

# Rust
rustc -O rust/ledger.rs -o ledger && ./ledger

# Java
cd java && javac Ledger.java && java Ledger
```

## 测试数据输出（四版一致）

```
当前余额: -3963.50 元
2026-12 收入 1736.50 / 支出 5700.00 / 净 -3963.50
回收站条数: 1
```
