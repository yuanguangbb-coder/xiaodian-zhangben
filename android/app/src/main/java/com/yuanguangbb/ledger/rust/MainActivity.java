package com.yuanguangbb.ledger.rust;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 小店账本（Rust 核心版）单 Activity 界面。
 * 界面只负责输入和显示，记账/余额/汇总/删除全走 Rust 核心（NativeLedger）。
 */
public class MainActivity extends Activity {
    private String dataPath;
    private int kind = 1; // 1=收入 2=支出
    private TextView balanceView;
    private TextView summaryView;
    private TextView listView;
    private EditText categoryInput;
    private EditText amountInput;
    private EditText noteInput;
    private EditText deleteIdInput;
    private Button incomeBtn;
    private Button expenseBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dataPath = new File(getFilesDir(), "ledger.tsv").getAbsolutePath();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);

        TextView title = text("小店账本", 26, true);
        root.addView(title);
        TextView sub = text(NativeLedger.nativeCoreVersion() + " · 数据只存在本机", 13, false);
        sub.setTextColor(Color.GRAY);
        root.addView(sub);

        balanceView = text("", 22, true);
        balanceView.setPadding(0, dp(14), 0, dp(4));
        root.addView(balanceView);

        summaryView = text("", 15, false);
        root.addView(summaryView);

        LinearLayout kindRow = new LinearLayout(this);
        kindRow.setOrientation(LinearLayout.HORIZONTAL);
        kindRow.setPadding(0, dp(14), 0, dp(6));
        incomeBtn = new Button(this);
        incomeBtn.setText("收入");
        expenseBtn = new Button(this);
        expenseBtn.setText("支出");
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        kindRow.addView(incomeBtn, half);
        kindRow.addView(expenseBtn, half);
        root.addView(kindRow);
        incomeBtn.setOnClickListener(v -> setKind(1));
        expenseBtn.setOnClickListener(v -> setKind(2));

        categoryInput = input("分类，如：烟酒销售 / 进货 / 房租", false);
        amountInput = input("金额（元），如：1250.50", true);
        noteInput = input("备注（可不填）", false);
        root.addView(categoryInput);
        root.addView(amountInput);
        root.addView(noteInput);

        Button addBtn = new Button(this);
        addBtn.setText("记一笔");
        addBtn.setOnClickListener(v -> addRecord());
        root.addView(addBtn);

        LinearLayout deleteRow = new LinearLayout(this);
        deleteRow.setOrientation(LinearLayout.HORIZONTAL);
        deleteRow.setPadding(0, dp(8), 0, dp(6));
        deleteIdInput = input("要删除的编号，如：3", true);
        deleteIdInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        Button deleteBtn = new Button(this);
        deleteBtn.setText("删除进回收站");
        deleteBtn.setOnClickListener(v -> deleteRecord());
        deleteRow.addView(deleteIdInput, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        deleteRow.addView(deleteBtn);
        root.addView(deleteRow);

        TextView listTitle = text("账单（新到旧）", 17, true);
        listTitle.setPadding(0, dp(10), 0, dp(6));
        root.addView(listTitle);

        listView = text("", 15, false);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(listView);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        setKind(1);
        refresh();
    }

    private void setKind(int k) {
        kind = k;
        incomeBtn.setAlpha(k == 1 ? 1f : 0.45f);
        expenseBtn.setAlpha(k == 2 ? 1f : 0.45f);
    }

    private void addRecord() {
        String category = categoryInput.getText().toString().trim();
        String amountText = amountInput.getText().toString().trim();
        String note = noteInput.getText().toString().trim();
        if (category.isEmpty()) {
            toast("先填分类");
            return;
        }
        long amountFen;
        try {
            double yuan = Double.parseDouble(amountText);
            if (yuan <= 0) {
                toast("金额要大于 0");
                return;
            }
            amountFen = Math.round(yuan * 100);
        } catch (NumberFormatException e) {
            toast("金额不对，填数字如 1250.50");
            return;
        }
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        int id = NativeLedger.nativeAdd(dataPath, kind, category, amountFen, today, note);
        if (id < 0) {
            toast("记账失败");
            return;
        }
        toast("已记一笔 #" + id);
        amountInput.setText("");
        noteInput.setText("");
        refresh();
    }

    private void deleteRecord() {
        String text = deleteIdInput.getText().toString().trim();
        int id;
        try {
            id = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            toast("填要删除的编号");
            return;
        }
        int ok = NativeLedger.nativeSetDeleted(dataPath, id, 1);
        toast(ok == 1 ? "#" + id + " 已移入回收站" : "没找到 #" + id);
        if (ok == 1) {
            deleteIdInput.setText("");
            refresh();
        }
    }

    private void refresh() {
        long fen = NativeLedger.nativeBalanceFen(dataPath);
        balanceView.setText("当前余额：" + formatYuan(fen) + " 元");
        String month = new SimpleDateFormat("yyyy-MM", Locale.US).format(new Date());
        summaryView.setText(NativeLedger.nativeSummary(dataPath, month).trim());
        listView.setText(NativeLedger.nativeList(dataPath));
    }

    private static String formatYuan(long fen) {
        long abs = Math.abs(fen);
        return (fen < 0 ? "-" : "") + (abs / 100) + "."
                + String.format(Locale.US, "%02d", abs % 100);
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(sp);
        if (bold) {
            tv.setTypeface(tv.getTypeface(), android.graphics.Typeface.BOLD);
        }
        return tv;
    }

    private EditText input(String hint, boolean decimal) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setSingleLine(true);
        if (decimal) {
            et.setInputType(InputType.TYPE_CLASS_NUMBER
                    | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        }
        return et;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // 保持 View 引用，避免未使用导入告警
    @SuppressWarnings("unused")
    private View unused;
}
