package com.minicom.microadd;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Map;

/**
 * 參考 PocketPal AI 極簡對話介面風格的 Android App：
 *   - 頂部極簡標題列：顯示已載入的 .safetensors 模型名 + 「載入檔案」+ 「新對話」
 *   - 中間純白對話區：右側灰底圓角使用者氣泡，左側純淨回覆與毫秒延遲統計
 *   - 底部圓角膠囊輸入框 + 圓形發送按鈕
 */
public class MainActivity extends Activity {

    private static final int REQ_OPEN_SAFETENSORS = 1001;

    private TextView titleView;
    private TextView subtitleView;
    private LinearLayout chatContainer;
    private ScrollView chatScroll;
    private EditText inputEdit;

    private MicroAddEngine engine;
    private String currentModelName = "micro_add_57k.safetensors";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildPocketPalUI();
        loadBundledModel();
    }

    private void buildPocketPalUI() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setFitsSystemWindows(true);

        // 1. 頂部工具列（參考 PocketPal）
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(16), dp(12), dp(12), dp(12));
        topBar.setBackgroundColor(Color.WHITE);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleBox.setLayoutParams(titleLp);

        titleView = new TextView(this);
        titleView.setText("MicroAdd SafeTensors");
        titleView.setTextColor(Color.parseColor("#111111"));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        titleView.setTypeface(null, Typeface.BOLD);

        subtitleView = new TextView(this);
        subtitleView.setText("載入中...");
        subtitleView.setTextColor(Color.parseColor("#666666"));
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);

        titleBox.addView(titleView);
        titleBox.addView(subtitleView);
        topBar.addView(titleBox);

        TextView openBtn = makeTopAction("打開 .safetensors");
        openBtn.setOnClickListener(v -> openSafeTensorsPicker());
        topBar.addView(openBtn);

        TextView clearBtn = makeTopAction("新對話");
        clearBtn.setOnClickListener(v -> chatContainer.removeAllViews());
        topBar.addView(clearBtn);

        root.addView(topBar);

        View divider = new View(this);
        divider.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1));
        divider.setBackgroundColor(Color.parseColor("#EEEEEE"));
        root.addView(divider);

        // 2. 中間對話捲動區
        chatScroll = new ScrollView(this);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        );
        chatScroll.setLayoutParams(scrollLp);
        chatScroll.setBackgroundColor(Color.WHITE);

        chatContainer = new LinearLayout(this);
        chatContainer.setOrientation(LinearLayout.VERTICAL);
        chatContainer.setPadding(dp(16), dp(12), dp(16), dp(16));
        chatScroll.addView(chatContainer);
        root.addView(chatScroll);

        // 3. 底部 PocketPal 風格圓角輸入欄
        LinearLayout bottomWrap = new LinearLayout(this);
        bottomWrap.setOrientation(LinearLayout.HORIZONTAL);
        bottomWrap.setGravity(Gravity.CENTER_VERTICAL);
        bottomWrap.setPadding(dp(12), dp(8), dp(12), dp(12));
        bottomWrap.setBackgroundColor(Color.WHITE);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(16), dp(4), dp(6), dp(4));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Color.parseColor("#F3F4F6"));
        pillBg.setCornerRadius(dp(24));
        pill.setBackground(pillBg);
        pill.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        inputEdit = new EditText(this);
        inputEdit.setHint("輸入加法算式，例如 123+456");
        inputEdit.setHintTextColor(Color.parseColor("#999999"));
        inputEdit.setTextColor(Color.parseColor("#111111"));
        inputEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        inputEdit.setBackground(null);
        inputEdit.setSingleLine(true);
        inputEdit.setImeOptions(EditorInfo.IME_ACTION_SEND);
        inputEdit.setLayoutParams(new LinearLayout.LayoutParams(0, dp(42), 1f));
        inputEdit.setOnEditorActionListener((v, actionId, event) -> {
            handleSend();
            return true;
        });

        TextView sendBtn = new TextView(this);
        sendBtn.setText("↑");
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        sendBtn.setTypeface(null, Typeface.BOLD);
        sendBtn.setGravity(Gravity.CENTER);
        GradientDrawable sendBg = new GradientDrawable();
        sendBg.setColor(Color.parseColor("#111111"));
        sendBg.setShape(GradientDrawable.OVAL);
        sendBtn.setBackground(sendBg);
        sendBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        sendBtn.setOnClickListener(v -> handleSend());

        pill.addView(inputEdit);
        pill.addView(sendBtn);
        bottomWrap.addView(pill);
        root.addView(bottomWrap);

        setContentView(root);
    }

    private TextView makeTopAction(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#222222"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#F3F4F6"));
        bg.setCornerRadius(dp(14));
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.leftMargin = dp(6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void loadBundledModel() {
        try (InputStream is = getAssets().open("micro_add_57k.safetensors")) {
            loadSafeTensorsBytes("micro_add_57k.safetensors", readAllBytes(is));
        } catch (Exception e) {
            subtitleView.setText("未載入模型（點擊右上角打開 .safetensors）");
            addAssistantBubble("請點擊右上角「打開 .safetensors」選取權重檔。", "錯誤: " + e.getMessage());
        }
    }

    private void openSafeTensorsPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, REQ_OPEN_SAFETENSORS);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN_SAFETENSORS && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            String name = queryDisplayName(uri);
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                loadSafeTensorsBytes(name, readAllBytes(is));
            } catch (Exception e) {
                addAssistantBubble("無法讀取該檔案：" + e.getMessage(), name);
            }
        }
    }

    private void loadSafeTensorsBytes(String name, byte[] bytes) throws Exception {
        long t0 = System.nanoTime();
        Map<String, SafeTensorsLoader.Tensor> tensors = SafeTensorsLoader.load(bytes);
        double ms = (System.nanoTime() - t0) / 1e6;
        currentModelName = name;

        if (MicroAddEngine.isMicroAddModel(tensors)) {
            engine = new MicroAddEngine(tensors);
            subtitleView.setText(name + " · " + String.format("%,d", engine.getTotalParams()) + " 參數");
            addAssistantBubble(
                "已載入加法模型 " + name + "，直接輸入算式（如 123+456 或 999+1）即可！",
                String.format("解析耗時 %.1f ms · %d 張權重表 · 100%% 本地推論", ms, tensors.size())
            );
        } else {
            engine = null;
            long total = 0;
            StringBuilder sb = new StringBuilder("已成功解析 .safetensors（非 MicroAdd 結構，僅顯示檢視資訊）：\n");
            int shown = 0;
            for (SafeTensorsLoader.Tensor t : tensors.values()) {
                total += t.numElements();
                if (shown < 8) {
                    sb.append("• ").append(t.name).append(" [").append(t.dtype).append("]\n");
                    shown++;
                }
            }
            if (tensors.size() > 8) sb.append("... 共 ").append(tensors.size()).append(" 張張量");
            subtitleView.setText(name + " · " + String.format("%,d", total) + " 參數");
            addAssistantBubble(sb.toString().trim(), String.format("解析耗時 %.1f ms", ms));
        }
    }

    private void handleSend() {
        String text = inputEdit.getText().toString().trim();
        if (text.isEmpty()) return;
        inputEdit.setText("");
        addUserBubble(text);

        if (engine == null) {
            addAssistantBubble("目前載入的 .safetensors 不是 MicroAdd 加法模型，請重新選擇 micro_add_57k.safetensors。", currentModelName);
            return;
        }

        String clean = text.replace(" ", "").replace("=", "");
        String[] parts = clean.split("\\+");
        if (parts.length != 2) {
            addAssistantBubble("請輸入兩數相加格式，例如 123+456 或 999+1。", "格式提示");
            return;
        }
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            long t0 = System.nanoTime();
            String ans = engine.predictAddition(a, b);
            double ms = (System.nanoTime() - t0) / 1e6;
            addAssistantBubble(ans, String.format("%.2f 毫秒完成 · %s", ms, currentModelName));
        } catch (NumberFormatException e) {
            addAssistantBubble("目前僅支援 0~999 整數加法（不含小數點）。", "輸入提示");
        }
    }

    private void addUserBubble(String text) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.END);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        rowLp.topMargin = dp(10);
        row.setLayoutParams(rowLp);

        TextView bubble = new TextView(this);
        bubble.setText(text);
        bubble.setTextColor(Color.parseColor("#111111"));
        bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        bubble.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#F2F3F5"));
        bg.setCornerRadius(dp(18));
        bubble.setBackground(bg);

        row.addView(bubble);
        chatContainer.addView(row);
        scrollToBottom();
    }

    private void addAssistantBubble(String text, String meta) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(4);
        box.setLayoutParams(lp);

        TextView body = new TextView(this);
        body.setText(text);
        body.setTextColor(Color.parseColor("#111111"));
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        body.setLineSpacing(dp(2), 1.1f);
        box.addView(body);

        if (meta != null && !meta.isEmpty()) {
            TextView metaTv = new TextView(this);
            metaTv.setText(meta);
            metaTv.setTextColor(Color.parseColor("#888888"));
            metaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            metaTv.setPadding(0, dp(4), 0, 0);
            box.addView(metaTv);
        }

        chatContainer.addView(box);
        scrollToBottom();
    }

    private void scrollToBottom() {
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Exception ignored) {
        }
        return "custom.safetensors";
    }

    private static byte[] readAllBytes(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()
        ));
    }
}
