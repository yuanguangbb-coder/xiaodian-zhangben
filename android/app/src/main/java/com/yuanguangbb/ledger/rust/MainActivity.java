package com.yuanguangbb.ledger.rust;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 小店账本手机版界面（对齐原 Kotlin 版 v0.10.0 风格与主要功能）。
 * 记账逻辑全部在 Rust 核心（NativeLedger.nativeCall），这里只做界面。
 */
public class MainActivity extends Activity {
    // 原版配色
    static final int BG = Color.rgb(0xEE, 0xF3, 0xF2);
    static final int CARD = Color.rgb(0xDF, 0xE9, 0xE8);
    static final int BLUE_CARD = Color.rgb(0xD3, 0xE6, 0xEC);
    static final int NAV_BG = Color.rgb(0xF3, 0xED, 0xF5);
    static final int CAPSULE = Color.rgb(0xDC, 0xE8, 0xE6);
    static final int INK = Color.rgb(0x1E, 0x2B, 0x2B);
    static final int SUB = Color.rgb(0x4A, 0x5A, 0x5A);
    static final int GREEN = Color.rgb(0x1B, 0x7A, 0x43);
    static final int RED = Color.rgb(0xC0, 0x39, 0x2B);
    static final String US = "\u001f";

    String dataPath;
    FrameLayout root;
    LinearLayout content;
    LinearLayout navBar;
    Button fab;
    int page = 0; // 0首页 1账单 2商品 3赊账 4设置
    String overlay = null; // report / trash
    int filterMode = 2; // 0本月 1上月 2全部
    String searchText = "";
    String reportMonth;

    // 设置缓存
    long taxThresholdFen = 0;
    long taxRateBp = 100;
    long quarterFen = 30000000L;
    List<String> incomeCats = new ArrayList<>();
    List<String> expenseCats = new ArrayList<>();
    List<String> accounts = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dataPath = new File(getFilesDir(), "ledger.tsv").getAbsolutePath();
        reportMonth = monthOf(new Date());
        loadSettings();

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(18), dp(18), dp(110));
        scroll.addView(content);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        fab = new Button(this);
        fab.setText("＋  记一笔");
        fab.setTextSize(16);
        fab.setTextColor(INK);
        fab.setBackground(round(BLUE_CARD, 18));
        fab.setElevation(dp(6));
        fab.setPadding(dp(22), dp(10), dp(22), dp(10));
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.setMargins(0, 0, dp(18), dp(92));
        root.addView(fab, fabLp);
        fab.setOnClickListener(v -> showAddDialog(null));

        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(NAV_BG);
        navBar.setPadding(dp(6), dp(8), dp(6), dp(14));
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        navLp.gravity = Gravity.BOTTOM;
        root.addView(navBar, navLp);

        setContentView(root);
        refresh();
    }

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    GradientDrawable round(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    String call(String op, String arg) {
        String r = NativeLedger.nativeCall(dataPath, op, arg == null ? "" : arg);
        return r == null ? "" : r;
    }

    String join(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(US);
            sb.append(parts[i] == null ? "" : parts[i]);
        }
        return sb.toString();
    }

    Map<String, String> kv(String text) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length >= 2) m.put(f[0], f[1]);
        }
        return m;
    }

    List<String[]> rows(String text, String tag) {
        List<String[]> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            if (line.isEmpty()) continue;
            String[] f = line.split("\t", -1);
            if (f[0].equals(tag)) out.add(f);
        }
        return out;
    }

    String yuan(long fen) {
        long a = Math.abs(fen);
        return (fen < 0 ? "-" : "") + (a / 100) + "." + String.format(Locale.US, "%02d", a % 100);
    }

    String money(long fen) {
        return "¥" + yuan(fen);
    }

    long parseFen(String yuanText) {
        try {
            double v = Double.parseDouble(yuanText.trim());
            return Math.round(v * 100);
        } catch (Exception e) {
            return -1;
        }
    }

    String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    String monthOf(Date d) {
        return new SimpleDateFormat("yyyy-MM", Locale.US).format(d);
    }

    String monthAdd(String month, int delta) {
        int y = Integer.parseInt(month.substring(0, 4));
        int m = Integer.parseInt(month.substring(5, 7));
        int total = y * 12 + (m - 1) + delta;
        return String.format(Locale.US, "%04d-%02d", total / 12, total % 12 + 1);
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    void loadSettings() {
        String text = call("settings_get", "");
        incomeCats.clear();
        expenseCats.clear();
        accounts.clear();
        for (String line : text.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 2) continue;
            switch (f[0]) {
                case "threshold_fen": taxThresholdFen = parseLong(f[1], 0); break;
                case "rate_bp": taxRateBp = parseLong(f[1], 100); break;
                case "quarter_fen": quarterFen = parseLong(f[1], 30000000L); break;
                case "income_cat": incomeCats.add(f[1]); break;
                case "expense_cat": expenseCats.add(f[1]); break;
                case "account": accounts.add(f[1]); break;
            }
        }
        if (incomeCats.isEmpty()) incomeCats.add("销售收入");
        if (expenseCats.isEmpty()) expenseCats.add("进货");
        if (accounts.isEmpty()) accounts.add("现金");
    }

    long parseLong(String s, long def) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return def; }
    }

    // ---------- 通用控件 ----------
    TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    LinearLayout card(int color) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(color, 18));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(7), 0, dp(7));
        c.setLayoutParams(lp);
        return c;
    }

    Button chipBtn(String s, boolean selected) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(14);
        b.setTextColor(INK);
        b.setBackground(round(selected ? CAPSULE : Color.WHITE, 16));
        b.setPadding(dp(16), dp(6), dp(16), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(8), 0);
        b.setLayoutParams(lp);
        return b;
    }

    EditText input(String hint, String value, boolean number) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        e.setTextSize(16);
        e.setTextColor(INK);
        e.setBackground(round(Color.WHITE, 12));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (number) e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5));
        e.setLayoutParams(lp);
        return e;
    }

    void label(LinearLayout parent, String s) {
        TextView t = text(s, 13, SUB, false);
        t.setPadding(0, dp(10), 0, dp(2));
        parent.addView(t);
    }

    Spinner spinner(List<String> items, String selected) {
        Spinner sp = new Spinner(this);
        List<String> list = new ArrayList<>(items);
        if (selected != null && !selected.isEmpty() && !list.contains(selected)) list.add(0, selected);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, list);
        sp.setAdapter(ad);
        if (selected != null) {
            int i = list.indexOf(selected);
            if (i >= 0) sp.setSelection(i);
        }
        sp.setBackground(round(Color.WHITE, 12));
        sp.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(5), 0, dp(5));
        sp.setLayoutParams(lp);
        return sp;
    }

    // ---------- 导航与刷新 ----------
    void refresh() {
        buildNav();
        content.removeAllViews();
        if ("report".equals(overlay)) { pageReport(); return; }
        if ("trash".equals(overlay)) { pageTrash(); return; }
        switch (page) {
            case 0: pageHome(); break;
            case 1: pageRecords(); break;
            case 2: pageProducts(); break;
            case 3: pageDebts(); break;
            default: pageSettings(); break;
        }
    }

    void buildNav() {
        navBar.removeAllViews();
        String[] icons = {"⌂", "☰", "▦", "◉", "⚙"};
        String[] names = {"首页", "账单", "商品", "赊账", "设置"};
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            TextView icon = text(icons[i], 20, INK, false);
            icon.setGravity(Gravity.CENTER);
            icon.setPadding(dp(18), dp(3), dp(18), dp(3));
            if (page == i && overlay == null) icon.setBackground(round(CAPSULE, 16));
            TextView name = text(names[i], 13, INK, page == i && overlay == null);
            name.setGravity(Gravity.CENTER);
            item.addView(icon);
            item.addView(name);
            item.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            item.setOnClickListener(v -> { page = idx; overlay = null; refresh(); });
            navBar.addView(item);
        }
        fab.setVisibility(overlay == null ? View.VISIBLE : View.GONE);
    }

    // ---------- 首页 ----------
    void pageHome() {
        String month = monthOf(new Date());
        Map<String, String> h = kv(call("home", month));
        long income = parseLong(h.get("income"), 0);
        long expense = parseLong(h.get("expense"), 0);
        long profit = parseLong(h.get("profit"), 0);
        long quarterIncome = parseLong(h.get("quarter_income"), 0);
        long quarterLimit = parseLong(h.get("quarter_limit"), quarterFen);
        long tax = parseLong(h.get("tax"), 0);
        int monthNum = Integer.parseInt(month.substring(5, 7));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView title = text(monthNum + "月利润", 16, SUB, false);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView reportLink = text("看报表 ›", 16, SUB, false);
        reportLink.setOnClickListener(v -> { overlay = "report"; reportMonth = month; refresh(); });
        top.addView(title);
        top.addView(reportLink);
        content.addView(top);

        TextView big = text(money(profit), 42, INK, true);
        big.setPadding(0, dp(4), 0, dp(10));
        content.addView(big);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(halfCard("收入", money(income), GREEN, true));
        row.addView(halfCard("支出", money(expense), RED, false));
        content.addView(row);

        LinearLayout q = card(CARD);
        q.addView(text("第" + h.getOrDefault("quarter", "1") + "季度 · 增值税起征点", 15, SUB, false));
        TextView qv = text("已收入 " + money(quarterIncome) + " / " + money(quarterLimit), 18, INK, true);
        qv.setPadding(0, dp(8), 0, dp(4));
        q.addView(qv);
        long remain = quarterLimit - quarterIncome;
        q.addView(text(remain > 0 ? "距起征点还剩 " + money(remain) : "已超过起征点", 15, SUB, false));
        TextView qn = text("仅适用于小规模纳税人，按账本收入粗略对比，不等于申报销售额。请以当地税务局规定为准。", 13, SUB, false);
        qn.setPadding(0, dp(8), 0, 0);
        q.addView(qn);
        content.addView(q);

        LinearLayout t = card(BLUE_CARD);
        t.addView(text("本月税额估算", 16, INK, false));
        TextView tv = text(money(tax), 30, INK, true);
        tv.setPadding(0, dp(6), 0, dp(4));
        t.addView(tv);
        t.addView(text("按设置里的规则估算，仅供参考。请以当地税务局最新规定为准。", 13, SUB, false));
        content.addView(t);

        TextView bal = text("当前余额 " + money(parseLong(h.get("balance"), 0)), 14, SUB, false);
        bal.setPadding(0, dp(10), 0, 0);
        content.addView(bal);
    }

    LinearLayout halfCard(String name, String value, int color, boolean left) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 18));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(left ? 0 : dp(6), dp(7), left ? dp(6) : 0, dp(7));
        c.setLayoutParams(lp);
        c.addView(text(name, 15, color, false));
        TextView v = text(value, 20, INK, true);
        v.setPadding(0, dp(6), 0, 0);
        c.addView(v);
        return c;
    }

    // ---------- 账单 ----------
    void pageRecords() {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        EditText search = input("搜备注、分类、账户、商品", searchText, false);
        search.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button searchBtn = chipBtn("搜索", false);
        searchBtn.setOnClickListener(v -> { searchText = search.getText().toString().trim(); refresh(); });
        top.addView(search);
        top.addView(searchBtn);
        content.addView(top);

        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        filters.setPadding(0, dp(8), 0, dp(4));
        String[] fnames = {"本月", "上月", "全部"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            Button b = chipBtn(fnames[i], filterMode == i);
            b.setOnClickListener(v -> { filterMode = idx; refresh(); });
            filters.addView(b);
        }
        TextView delAll = text("一键删除全部", 14, SUB, false);
        delAll.setPadding(dp(10), dp(8), 0, 0);
        delAll.setOnClickListener(v -> confirm("一键删除全部",
                "全部账单会进回收站，30天内可恢复。确定吗？", () -> {
                    call("delete_all", today());
                    toast("已全部移入回收站");
                    refresh();
                }));
        filters.addView(delAll);
        content.addView(filters);

        String month = filterMode == 0 ? monthOf(new Date())
                : filterMode == 1 ? monthAdd(monthOf(new Date()), -1) : "";
        List<String[]> recs = rows(call("records", join(month, searchText, today())), "R");
        if (recs.isEmpty()) {
            TextView empty = text("还没有账目。点右下角「记一笔」开始记账。", 16, SUB, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(120), 0, 0);
            content.addView(empty);
            return;
        }
        String curDay = null;
        long dayInc = 0, dayExp = 0;
        LinearLayout dayBox = null;
        for (String[] r : recs) {
            if (!r[2].equals(curDay)) {
                if (dayBox != null) finishDay(dayBox, dayInc, dayExp);
                curDay = r[2];
                dayInc = 0; dayExp = 0;
                TextView dayTitle = text(curDay, 15, SUB, true);
                dayTitle.setPadding(0, dp(14), 0, dp(2));
                content.addView(dayTitle);
                dayBox = new LinearLayout(this);
                dayBox.setOrientation(LinearLayout.VERTICAL);
                content.addView(dayBox);
            }
            long amt = parseLong(r[5], 0);
            if ("income".equals(r[3])) dayInc += amt; else dayExp += amt;
            dayBox.addView(recordRow(r, false));
        }
        if (dayBox != null) finishDay(dayBox, dayInc, dayExp);
    }

    void finishDay(LinearLayout box, long inc, long exp) {
        TextView s = text("当天小计  收入 " + money(inc) + " · 支出 " + money(exp), 13, SUB, false);
        s.setPadding(dp(4), dp(2), 0, dp(4));
        box.addView(s);
    }

    // r: R id date kind category amount note account product qty customer
    View recordRow(String[] r, boolean inTrash) {
        LinearLayout row = card(Color.WHITE);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        boolean income = "income".equals(r[3]);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        StringBuilder title = new StringBuilder(r[4]);
        if (!r[8].isEmpty()) {
            title.append(" · ").append(r[8]);
            if (!"0".equals(r[9])) title.append(" ×").append(r[9]);
        }
        left.addView(text(title.toString(), 16, INK, true));
        StringBuilder sub = new StringBuilder(r[2]).append(" · ").append(r[7]);
        if (!r[6].isEmpty()) sub.append(" · ").append(r[6]);
        if (!r[10].isEmpty()) sub.append(" · ").append(r[10]);
        left.addView(text(sub.toString(), 13, SUB, false));
        row.addView(left);
        TextView amt = text((income ? "+" : "-") + money(parseLong(r[5], 0)), 17,
                income ? GREEN : RED, true);
        row.addView(amt);
        if (inTrash) {
            Button restore = chipBtn("恢复", false);
            restore.setOnClickListener(v -> { call("restore", r[1]); toast("已恢复"); refresh(); });
            Button purge = chipBtn("彻底删", false);
            purge.setOnClickListener(v -> confirm("彻底删除", "删了就找不回来了，确定吗？",
                    () -> { call("purge", r[1]); refresh(); }));
            row.addView(restore);
            row.addView(purge);
        } else {
            row.setOnClickListener(v -> showAddDialog(r));
            row.setOnLongClickListener(v -> {
                confirm("删除这笔账", "会进回收站，30天内可恢复。", () -> {
                    call("delete", join(r[1], today()));
                    toast("已移入回收站");
                    refresh();
                });
                return true;
            });
        }
        return row;
    }

    void confirm(String title, String msg, Runnable onOk) {
        new AlertDialog.Builder(this)
                .setTitle(title).setMessage(msg)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> onOk.run())
                .show();
    }

    // ---------- 记一笔 / 改账 ----------
    void showAddDialog(String[] existing) {
        boolean edit = existing != null;
        final boolean[] income = {edit ? "income".equals(existing[3]) : true};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(6));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        LinearLayout kindRow = new LinearLayout(this);
        kindRow.setOrientation(LinearLayout.HORIZONTAL);
        Button inBtn = chipBtn("收入", income[0]);
        Button outBtn = chipBtn("支出", !income[0]);
        kindRow.addView(inBtn);
        kindRow.addView(outBtn);
        box.addView(kindRow);

        label(box, "金额（元）");
        EditText amount = input("0.00", edit ? yuan(parseLong(existing[5], 0)) : "", true);
        box.addView(amount);

        label(box, "分类");
        Spinner catSp = spinner(income[0] ? incomeCats : expenseCats,
                edit ? existing[4] : null);
        box.addView(catSp);
        EditText customCat = input("自定义分类（填了优先用这个）", "", false);
        box.addView(customCat);

        label(box, "账户");
        Spinner accSp = spinner(accounts, edit ? existing[7] : "现金");
        box.addView(accSp);

        label(box, "日期");
        final String[] date = {edit ? existing[2] : today()};
        Button dateBtn = chipBtn(date[0], false);
        dateBtn.setOnClickListener(v -> {
            String[] p = date[0].split("-");
            new DatePickerDialog(this, (view, y, m, d) -> {
                date[0] = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d);
                dateBtn.setText(date[0]);
            }, Integer.parseInt(p[0]), Integer.parseInt(p[1]) - 1,
                    Integer.parseInt(p[2])).show();
        });
        box.addView(dateBtn);

        label(box, "商品（可选）");
        EditText product = input("如：可乐", edit ? existing[8] : "", false);
        box.addView(product);
        label(box, "数量（可选）");
        EditText qty = input("如：10", edit && !"0".equals(existing[9]) ? existing[9] : "", true);
        box.addView(qty);
        label(box, "备注");
        EditText note = input("备注", edit ? existing[6] : "", false);
        box.addView(note);

        Runnable refreshKind = () -> {
            inBtn.setBackground(round(income[0] ? CAPSULE : Color.WHITE, 16));
            outBtn.setBackground(round(!income[0] ? CAPSULE : Color.WHITE, 16));
            List<String> cats = income[0] ? incomeCats : expenseCats;
            catSp.setAdapter(new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_dropdown_item, cats));
        };
        inBtn.setOnClickListener(v -> { income[0] = true; refreshKind.run(); });
        outBtn.setOnClickListener(v -> { income[0] = false; refreshKind.run(); });

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(edit ? "改账" : "记一笔")
                .setView(sv)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    long fen = parseFen(amount.getText().toString());
                    if (fen <= 0) { toast("金额不对"); return; }
                    String cat = customCat.getText().toString().trim();
                    if (cat.isEmpty()) cat = String.valueOf(catSp.getSelectedItem());
                    String fields = join(income[0] ? "income" : "expense", cat,
                            String.valueOf(fen), date[0], note.getText().toString().trim(),
                            String.valueOf(accSp.getSelectedItem()),
                            product.getText().toString().trim(),
                            qty.getText().toString().trim().isEmpty() ? "0"
                                    : String.valueOf((long) Double.parseDouble(qty.getText().toString().trim())),
                            edit ? existing[10] : "");
                    String r = call("add", fields);
                    if (edit) {
                        String[] parts = fields.split(US, -1);
                        String[] all = new String[parts.length + 1];
                        all[0] = existing[1];
                        System.arraycopy(parts, 0, all, 1, parts.length);
                        r = call("update", join(all));
                    }
                    if (r.startsWith("OK")) { toast("已保存"); refresh(); }
                    else toast(r.replace("ERR\t", ""));
                });
        if (edit) {
            b.setNeutralButton("删除", (d, w) -> {
                call("delete", join(existing[1], today()));
                toast("已移入回收站");
                refresh();
            });
        }
        b.show();
    }

    // ---------- 商品 ----------
    void pageProducts() {
        content.addView(text("商品", 22, INK, true));
        List<String[]> prods = rows(call("products", today()), "P");
        if (prods.isEmpty()) {
            TextView e = text("还没有商品数据。记一笔时填上商品和数量，这里就会统计销量、库存和压货。", 15, SUB, false);
            e.setPadding(0, dp(40), 0, 0);
            content.addView(e);
            return;
        }
        long totalStockValue = 0;
        for (String[] p : prods) totalStockValue += parseLong(p[7], 0);
        LinearLayout sum = card(BLUE_CARD);
        sum.addView(text("压货估算（库存 × 进货均价）", 15, SUB, false));
        sum.addView(text(money(totalStockValue), 26, INK, true));
        content.addView(sum);
        for (String[] p : prods) {
            // P name soldQty revenue buyQty cost stock stockValue tag lastSold
            LinearLayout c = card(Color.WHITE);
            String title = p[1] + (p[8].isEmpty() ? "" : "  · " + p[8]);
            c.addView(text(title, 17, INK, true));
            c.addView(text("卖出 " + p[2] + " 件 · 收入 " + money(parseLong(p[3], 0))
                    + " · 毛利 " + money(parseLong(p[3], 0) - parseLong(p[5], 0)), 14, SUB, false));
            c.addView(text("进货 " + p[4] + " 件 · 成本 " + money(parseLong(p[5], 0))
                    + " · 库存约 " + p[6] + " 件 · 压货 " + money(parseLong(p[7], 0)), 14, SUB, false));
            if (!p[9].isEmpty()) c.addView(text("最近卖出 " + p[9], 13, SUB, false));
            content.addView(c);
        }
    }

    // ---------- 赊账 ----------
    void pageDebts() {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("赊账", 22, INK, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button add = chipBtn("＋ 记赊账", true);
        add.setOnClickListener(v -> showDebtDialog());
        top.addView(title);
        top.addView(add);
        content.addView(top);

        String text = call("debts", "");
        List<String[]> customers = rows(text, "C");
        List<String[]> debts = rows(text, "D");
        long total = 0;
        for (String[] c : customers) total += parseLong(c[2], 0);
        LinearLayout sum = card(BLUE_CARD);
        sum.addView(text("还没收回的欠款", 15, SUB, false));
        sum.addView(text(money(total), 28, INK, true));
        content.addView(sum);

        if (customers.isEmpty() && debts.isEmpty()) {
            TextView e = text("还没有赊账。点右上角「记赊账」添加。", 15, SUB, false);
            e.setPadding(0, dp(30), 0, 0);
            content.addView(e);
            return;
        }
        for (String[] c : customers) {
            LinearLayout row = card(CARD);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = text(c[1] + "  欠 " + money(parseLong(c[2], 0)), 16, INK, true);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button del = chipBtn("删客户", false);
            del.setOnClickListener(v -> confirm("删除客户 " + c[1],
                    "他的赊账记录会删掉，对应收入账单进回收站。确定吗？", () -> {
                        call("customer_delete", join(c[1], today()));
                        refresh();
                    }));
            row.addView(name);
            row.addView(del);
            content.addView(row);
        }
        TextView sub = text("赊账明细", 15, SUB, true);
        sub.setPadding(0, dp(12), 0, dp(2));
        content.addView(sub);
        for (String[] d : debts) {
            // D id customer amount date note settled
            boolean settled = "1".equals(d[6]);
            LinearLayout row = card(Color.WHITE);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            left.addView(text(d[2] + "  " + money(parseLong(d[3], 0))
                    + (settled ? "（已还）" : ""), 16, settled ? SUB : INK, true));
            left.addView(text(d[4] + (d[5].isEmpty() ? "" : " · " + d[5]), 13, SUB, false));
            row.addView(left);
            Button settle = chipBtn(settled ? "撤销收款" : "收款", !settled);
            settle.setOnClickListener(v -> { call("debt_settle", d[1]); refresh(); });
            row.addView(settle);
            content.addView(row);
        }
    }

    void showDebtDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(6));
        label(box, "客户");
        EditText customer = input("如：老王", "", false);
        box.addView(customer);
        label(box, "金额（元）");
        EditText amount = input("0.00", "", true);
        box.addView(amount);
        label(box, "备注");
        EditText note = input("如：两条烟", "", false);
        box.addView(note);
        TextView hint = text("记赊账会同时记一笔收入（销售收入 / 赊账账户），收款只冲欠款。", 13, SUB, false);
        hint.setPadding(0, dp(8), 0, 0);
        box.addView(hint);
        new AlertDialog.Builder(this)
                .setTitle("记赊账").setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    long fen = parseFen(amount.getText().toString());
                    String name = customer.getText().toString().trim();
                    if (name.isEmpty() || fen <= 0) { toast("客户和金额都要填对"); return; }
                    String r = call("debt_add", join(name, String.valueOf(fen), today(),
                            note.getText().toString().trim()));
                    if (r.startsWith("OK")) { toast("已记赊账"); refresh(); }
                    else toast(r.replace("ERR\t", ""));
                }).show();
    }

    // ---------- 报表 ----------
    void pageReport() {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Button back = chipBtn("‹ 返回", false);
        back.setOnClickListener(v -> { overlay = null; refresh(); });
        TextView title = text("报表", 22, INK, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button share = chipBtn("分享", true);
        share.setOnClickListener(v -> shareReport());
        top.addView(back);
        top.addView(title);
        top.addView(share);
        content.addView(top);

        LinearLayout monthRow = new LinearLayout(this);
        monthRow.setOrientation(LinearLayout.HORIZONTAL);
        monthRow.setGravity(Gravity.CENTER);
        monthRow.setPadding(0, dp(10), 0, dp(4));
        Button prev = chipBtn("‹ 上月", false);
        prev.setOnClickListener(v -> { reportMonth = monthAdd(reportMonth, -1); refresh(); });
        TextView mLabel = text(reportMonth, 18, INK, true);
        mLabel.setPadding(dp(14), 0, dp(14), 0);
        Button next = chipBtn("下月 ›", false);
        next.setOnClickListener(v -> { reportMonth = monthAdd(reportMonth, 1); refresh(); });
        monthRow.addView(prev);
        monthRow.addView(mLabel);
        monthRow.addView(next);
        content.addView(monthRow);

        String text = call("report", reportMonth);
        Map<String, String> kv = kv(text);
        long inc = parseLong(kv.get("income"), 0);
        long exp = parseLong(kv.get("expense"), 0);
        LinearLayout sum = card(CARD);
        sum.addView(text("收入 " + money(inc) + " · 支出 " + money(exp), 16, INK, false));
        sum.addView(text("利润 " + money(parseLong(kv.get("profit"), 0)), 28, INK, true));
        content.addView(sum);

        content.addView(sectionTitle("支出分类占比"));
        List<String[]> expCats = rows(text, "exp_cat");
        if (expCats.isEmpty()) content.addView(text("本月无支出", 14, SUB, false));
        for (String[] c : expCats) {
            long v = parseLong(c[2], 0);
            String pct = exp > 0 ? String.format(Locale.US, "%.1f%%", v * 100.0 / exp) : "-";
            content.addView(text(c[1] + "  " + money(v) + "  (" + pct + ")", 15, INK, false));
        }
        content.addView(sectionTitle("收入来源"));
        List<String[]> incCats = rows(text, "inc_cat");
        if (incCats.isEmpty()) content.addView(text("本月无收入", 14, SUB, false));
        for (String[] c : incCats) {
            content.addView(text(c[1] + "  " + money(parseLong(c[2], 0)), 15, INK, false));
        }

        content.addView(sectionTitle("近6个月利润"));
        List<String[]> months = rows(text, "month_profit");
        ProfitChart chart = new ProfitChart(this, months);
        chart.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(190)));
        LinearLayout chartCard = card(Color.WHITE);
        chartCard.addView(chart);
        content.addView(chartCard);
    }

    TextView sectionTitle(String s) {
        TextView t = text(s, 16, INK, true);
        t.setPadding(0, dp(16), 0, dp(6));
        return t;
    }

    void shareReport() {
        String text = call("report", reportMonth);
        Map<String, String> kv = kv(text);
        StringBuilder sb = new StringBuilder();
        sb.append("小店账本 ").append(reportMonth).append(" 报表\n");
        sb.append("收入 ").append(money(parseLong(kv.get("income"), 0)))
                .append(" · 支出 ").append(money(parseLong(kv.get("expense"), 0)))
                .append(" · 利润 ").append(money(parseLong(kv.get("profit"), 0))).append("\n");
        sb.append("\n支出分类：\n");
        for (String[] c : rows(text, "exp_cat")) {
            sb.append(c[1]).append(" ").append(money(parseLong(c[2], 0))).append("\n");
        }
        sb.append("\n收入来源：\n");
        for (String[] c : rows(text, "inc_cat")) {
            sb.append(c[1]).append(" ").append(money(parseLong(c[2], 0))).append("\n");
        }
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, "小店账本 " + reportMonth + " 报表");
        intent.putExtra(Intent.EXTRA_TEXT, sb.toString());
        startActivity(Intent.createChooser(intent, "分享报表"));
    }

    static class ProfitChart extends View {
        final List<String[]> months;
        final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint axis = new Paint(Paint.ANTI_ALIAS_FLAG);

        ProfitChart(android.content.Context ctx, List<String[]> months) {
            super(ctx);
            this.months = months;
            label.setColor(SUB);
            label.setTextSize(30f);
            label.setTextAlign(Paint.Align.CENTER);
            axis.setColor(Color.rgb(0xC9, 0xD4, 0xD2));
            axis.setStrokeWidth(2f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (months.isEmpty()) return;
            long max = 1;
            for (String[] m : months) max = Math.max(max, Math.abs(parseStatic(m[2])));
            float w = getWidth();
            float h = getHeight();
            float baseY = h * 0.72f;
            float slot = w / months.size();
            float barW = slot * 0.5f;
            canvas.drawLine(0, baseY, w, baseY, axis);
            for (int i = 0; i < months.size(); i++) {
                long v = parseStatic(months.get(i)[2]);
                float bh = (float) (Math.abs(v) * 1.0 / max) * h * 0.55f;
                float x = slot * i + (slot - barW) / 2;
                bar.setColor(v >= 0 ? GREEN : RED);
                if (v >= 0) canvas.drawRect(x, baseY - bh, x + barW, baseY, bar);
                else canvas.drawRect(x, baseY, x + barW, baseY + bh, bar);
                String mm = months.get(i)[1].substring(5) + "月";
                canvas.drawText(mm, slot * i + slot / 2, h - 8, label);
            }
        }

        static long parseStatic(String s) {
            try { return Long.parseLong(s); } catch (Exception e) { return 0; }
        }
    }

    // ---------- 回收站 ----------
    void pageTrash() {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Button back = chipBtn("‹ 返回", false);
        back.setOnClickListener(v -> { overlay = null; refresh(); });
        TextView title = text("回收站", 22, INK, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(back);
        top.addView(title);
        content.addView(top);
        content.addView(text("删除的账单在这里，30天后自动清理。", 14, SUB, false));
        List<String[]> recs = rows(call("trash", join("", "", today())), "R");
        if (recs.isEmpty()) {
            TextView e = text("回收站是空的。", 15, SUB, false);
            e.setPadding(0, dp(40), 0, 0);
            content.addView(e);
            return;
        }
        for (String[] r : recs) content.addView(recordRow(r, true));
    }

    // ---------- 设置 ----------
    void pageSettings() {
        content.addView(text("设置", 22, INK, true));

        LinearLayout tax = card(CARD);
        tax.addView(text("税务规则", 17, INK, true));
        label(tax, "每月免税额（元）");
        EditText threshold = input("0", yuan(taxThresholdFen), true);
        tax.addView(threshold);
        label(tax, "税率（%）");
        EditText rate = input("1", String.valueOf(taxRateBp / 100.0), true);
        tax.addView(rate);
        label(tax, "季度增值税起征点（元）");
        EditText quarter = input("300000", yuan(quarterFen), true);
        tax.addView(quarter);
        Button saveTax = chipBtn("保存税务规则", true);
        saveTax.setOnClickListener(v -> {
            long th = parseFen(threshold.getText().toString());
            long qu = parseFen(quarter.getText().toString());
            double ratePct;
            try { ratePct = Double.parseDouble(rate.getText().toString().trim()); }
            catch (Exception e) { ratePct = -1; }
            if (th < 0 || qu <= 0 || ratePct < 0) { toast("税务规则填得不对"); return; }
            String r = call("settings_set", join(String.valueOf(th),
                    String.valueOf(Math.round(ratePct * 100)), String.valueOf(qu)));
            if (r.startsWith("OK")) { loadSettings(); toast("已保存"); refresh(); }
            else toast("保存失败");
        });
        tax.addView(saveTax);
        content.addView(tax);

        content.addView(listManager("收入分类", "income_cat", incomeCats));
        content.addView(listManager("支出分类", "expense_cat", expenseCats));
        content.addView(listManager("账户", "account", accounts));

        LinearLayout tools = card(CARD);
        tools.addView(text("数据", 17, INK, true));
        Button trashBtn = chipBtn("回收站", false);
        trashBtn.setOnClickListener(v -> { overlay = "trash"; refresh(); });
        tools.addView(trashBtn);
        Button exportBtn = chipBtn("导出 CSV 备份", false);
        exportBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("text/csv");
            intent.putExtra(Intent.EXTRA_TITLE, "xiaodian-ledger-backup.csv");
            startActivityForResult(intent, 41);
        });
        tools.addView(exportBtn);
        Button importBtn = chipBtn("导入 CSV 备份", false);
        importBtn.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, 42);
        });
        tools.addView(importBtn);
        content.addView(tools);

        LinearLayout about = card(BLUE_CARD);
        about.addView(text("关于", 17, INK, true));
        about.addView(text("小店账本 v1.1.0（Rust 版）", 15, INK, false));
        about.addView(text(NativeLedger.nativeCoreVersion() + " · 数据只存在手机本地", 14, SUB, false));
        content.addView(about);
    }

    LinearLayout listManager(String title, String type, List<String> items) {
        LinearLayout c = card(Color.WHITE);
        c.addView(text(title, 17, INK, true));
        for (String name : new ArrayList<>(items)) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));
            TextView t = text(name, 15, INK, false);
            t.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button del = chipBtn("删除", false);
            del.setOnClickListener(v -> {
                String r = call("list_delete", join(type, name));
                if (r.startsWith("OK")) { loadSettings(); refresh(); }
                else toast(r.replace("ERR\t", ""));
            });
            row.addView(t);
            row.addView(del);
            c.addView(row);
        }
        LinearLayout addRow = new LinearLayout(this);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        EditText newName = input("新增" + title, "", false);
        newName.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button add = chipBtn("添加", true);
        add.setOnClickListener(v -> {
            String name = newName.getText().toString().trim();
            if (name.isEmpty()) { toast("先填名字"); return; }
            String r = call("list_add", join(type, name));
            if (r.startsWith("OK")) { loadSettings(); refresh(); }
            else toast(r.replace("ERR\t", ""));
        });
        addRow.addView(newName);
        addRow.addView(add);
        c.addView(addRow);
        return c;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            if (requestCode == 41) {
                String csv = call("export_csv", "");
                OutputStream os = getContentResolver().openOutputStream(uri);
                os.write(csv.getBytes(StandardCharsets.UTF_8));
                os.close();
                toast("备份已导出");
            } else if (requestCode == 42) {
                InputStream is = getContentResolver().openInputStream(uri);
                BufferedReader br = new BufferedReader(
                        new InputStreamReader(is, StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append("\n");
                br.close();
                String r = call("import_csv", sb.toString());
                String[] f = r.split("\t", -1);
                if (f.length >= 3 && "OK".equals(f[0])) {
                    toast("导入 " + f[1] + " 条，跳过重复 " + f[2] + " 条");
                } else {
                    toast("导入失败");
                }
                refresh();
            }
        } catch (Exception e) {
            toast("操作失败：" + e.getMessage());
        }
    }
}
