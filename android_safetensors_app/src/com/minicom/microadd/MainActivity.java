package com.minicom.microadd;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Map;

/**
 * 極簡純淨版 SafeTensors 對話介面（全 App 僅 3 個明確控制項，零多餘裝飾）：
 *   1. 頂部模型名稱列（點擊直接選擇 / 切換 .safetensors）
 *   2. 頂部右側新對話圖示（清空對話）
 *   3. 底部單行輸入框 + 發送鍵（中間對話區保持純白乾淨）
 */
public class MainActivity extends Activity {

    private static final int REQ_OPEN_SAFETENSORS = 1001;

    private TextView modelNameView;
    private TextView modelMetaView;
    private LinearLayout chatContainer;
    private ScrollView chatScroll;
    private EditText inputEdit;

    private MicroAddEngine engine;
    private String currentModelName = "micro_add_57k.safetensors";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            buildUI();
            setupLightSystemBars();
            loadBundledModel();
        } catch (Throwable t) {
            TextView err = new TextView(this);
            err.setPadding(32, 96, 32, 32);
            err.setTextColor(Color.RED);
            err.setText("啟動錯誤：\n" + android.util.Log.getStackTraceString(t));
            setContentView(err);
        }
    }

    @SuppressWarnings("deprecation")
    private void setupLightSystemBars() {
        try {
            Window w = getWindow();
            w.setStatusBarColor(Color.WHITE);
            w.setNavigationBarColor(Color.WHITE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController ctrl = w.getInsetsController();
                if (ctrl != null) {
                    ctrl.setSystemBarsAppearance(
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    );
                }
            } else {
                w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            }
        } catch (Throwable ignored) {
        }
    }

    private void buildUI() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setFitsSystemWindows(true);

        // 1. 頂部 56dp 極簡欄：左側點擊模型名稱選檔，右側一個新對話圖示
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(16), dp(6), dp(12), dp(6));
        topBar.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(56)
        ));
        topBar.setBackgroundColor(Color.WHITE);

        LinearLayout modelPickerArea = new LinearLayout(this);
        modelPickerArea.setOrientation(LinearLayout.VERTICAL);
        modelPickerArea.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        modelPickerArea.setOnClickListener(v -> openSafeTensorsPicker());

        modelNameView = new TextView(this);
        modelNameView.setText("選擇 .safetensors ▾");
        modelNameView.setTextColor(Color.parseColor("#111827"));
        modelNameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        modelNameView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        modelNameView.setSingleLine(true);
        modelNameView.setEllipsize(TextUtils.TruncateAt.MIDDLE);

        modelMetaView = new TextView(this);
        modelMetaView.setText("");
        modelMetaView.setTextColor(Color.parseColor("#888888"));
        modelMetaView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        modelMetaView.setSingleLine(true);
        modelMetaView.setEllipsize(TextUtils.TruncateAt.END);

        modelPickerArea.addView(modelNameView);
        modelPickerArea.addView(modelMetaView);
        topBar.addView(modelPickerArea);

        View newChatBtn = makeIconButton(new NewChatIconDrawable(dpF(1.7f), Color.parseColor("#1F2937")), dp(40));
        newChatBtn.setOnClickListener(v -> chatContainer.removeAllViews());
        topBar.addView(newChatBtn);

        root.addView(topBar);

        View divider = new View(this);
        divider.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1));
        divider.setBackgroundColor(Color.parseColor("#F1F3F5"));
        root.addView(divider);

        // 2. 中間純白對話區（完全無任何裝飾與多餘按鈕）
        chatScroll = new ScrollView(this);
        chatScroll.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ));
        chatScroll.setBackgroundColor(Color.WHITE);
        chatScroll.setVerticalScrollBarEnabled(false);

        chatContainer = new LinearLayout(this);
        chatContainer.setOrientation(LinearLayout.VERTICAL);
        chatContainer.setPadding(dp(20), dp(12), dp(20), dp(16));
        chatScroll.addView(chatContainer);
        root.addView(chatScroll);

        // 3. 底部極簡單行輸入欄：只有輸入框 + 發送鍵
        LinearLayout bottomWrap = new LinearLayout(this);
        bottomWrap.setOrientation(LinearLayout.HORIZONTAL);
        bottomWrap.setGravity(Gravity.CENTER_VERTICAL);
        bottomWrap.setPadding(dp(14), dp(8), dp(14), dp(12));
        bottomWrap.setBackgroundColor(Color.WHITE);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(16), dp(5), dp(6), dp(5));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Color.parseColor("#F3F4F6"));
        pillBg.setCornerRadius(dp(24));
        pill.setBackground(pillBg);
        pill.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        inputEdit = new EditText(this);
        inputEdit.setHint("輸入訊息");
        inputEdit.setHintTextColor(Color.parseColor("#9CA3AF"));
        inputEdit.setTextColor(Color.parseColor("#111827"));
        inputEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        inputEdit.setBackground(null);
        inputEdit.setSingleLine(true);
        inputEdit.setImeOptions(EditorInfo.IME_ACTION_SEND);
        inputEdit.setLayoutParams(new LinearLayout.LayoutParams(0, dp(38), 1f));
        inputEdit.setOnEditorActionListener((v, actionId, event) -> {
            handleSend(inputEdit.getText().toString());
            return true;
        });

        View sendBtn = makeCircleSendButton();
        sendBtn.setOnClickListener(v -> handleSend(inputEdit.getText().toString()));

        pill.addView(inputEdit);
        pill.addView(sendBtn);
        bottomWrap.addView(pill);
        root.addView(bottomWrap);

        setContentView(root);
    }

    private View makeIconButton(Drawable icon, int sizePx) {
        FrameLayout btn = new FrameLayout(this);
        btn.setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
        View v = new View(this);
        int pad = dp(9);
        v.setLayoutParams(new FrameLayout.LayoutParams(sizePx - pad * 2, sizePx - pad * 2, Gravity.CENTER));
        v.setBackground(icon);
        btn.addView(v);
        return btn;
    }

    private View makeCircleSendButton() {
        FrameLayout btn = new FrameLayout(this);
        int sz = dp(36);
        btn.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#111827"));
        bg.setShape(GradientDrawable.OVAL);
        btn.setBackground(bg);

        View arrow = new View(this);
        int inner = dp(17);
        arrow.setLayoutParams(new FrameLayout.LayoutParams(inner, inner, Gravity.CENTER));
        arrow.setBackground(new ArrowUpIconDrawable(dpF(2.0f), Color.WHITE));
        btn.addView(arrow);
        return btn;
    }

    private void loadBundledModel() {
        try (InputStream is = getAssets().open("micro_add_57k.safetensors")) {
            loadSafeTensorsBytes("micro_add_57k.safetensors", readAllBytes(is), false);
        } catch (Exception e) {
            modelNameView.setText("點擊選擇 .safetensors ▾");
            modelMetaView.setText("尚未載入模型");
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
            if (name.toLowerCase().endsWith(".mht") || name.toLowerCase().endsWith(".html") || name.toLowerCase().endsWith(".htm")) {
                Toast.makeText(this, "這不是 .safetensors 原始檔（是網頁檔），請從 GitHub 點 Raw 下載", Toast.LENGTH_LONG).show();
                return;
            }
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                loadSafeTensorsBytes(name, readAllBytes(is), true);
            } catch (Exception e) {
                Toast.makeText(this, "無法解析為 .safetensors 檔案", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void loadSafeTensorsBytes(String name, byte[] bytes, boolean notifyUser) throws Exception {
        Map<String, SafeTensorsLoader.Tensor> tensors = SafeTensorsLoader.load(bytes);
        currentModelName = name;
        modelNameView.setText(name + " ▾");

        if (MicroAddEngine.isMicroAddModel(tensors)) {
            engine = new MicroAddEngine(tensors);
            modelMetaView.setText(String.format("%,d 參數 · 點擊上方切換檔案", engine.getTotalParams()));
            if (notifyUser) {
                Toast.makeText(this, "已載入：" + name, Toast.LENGTH_SHORT).show();
            }
        } else {
            engine = null;
            long total = 0;
            for (SafeTensorsLoader.Tensor t : tensors.values()) total += t.numElements();
            modelMetaView.setText(String.format("%,d 參數 · %d 張張量（非加法模型）", total, tensors.size()));
            if (notifyUser) {
                Toast.makeText(this, "已解析但非 MicroAdd 結構", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void handleSend(String rawText) {
        String text = rawText.trim();
        if (text.isEmpty()) return;
        inputEdit.setText("");
        addUserBubble(text);

        if (engine == null) {
            addAssistantBubble("請點擊上方模型名稱，載入 micro_add_57k.safetensors。", null);
            return;
        }

        String clean = text.replace(" ", "").replace("=", "");
        String[] parts = clean.split("\\+");
        if (parts.length != 2) {
            addAssistantBubble("請輸入加法算式，例如 123+456", null);
            return;
        }
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            long t0 = System.nanoTime();
            String ans = engine.predictAddition(a, b);
            double ms = (System.nanoTime() - t0) / 1e6;
            addAssistantBubble(ans, String.format("%.2f 毫秒", ms));
        } catch (NumberFormatException e) {
            addAssistantBubble("僅支援 0~999 整數加法", null);
        }
    }

    private void addUserBubble(String text) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.END);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        rowLp.topMargin = dp(16);
        row.setLayoutParams(rowLp);

        TextView bubble = new TextView(this);
        bubble.setText(text);
        bubble.setTextColor(Color.parseColor("#111827"));
        bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        bubble.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#F3F4F6"));
        bg.setCornerRadius(dp(20));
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
        lp.topMargin = dp(12);
        lp.bottomMargin = dp(4);
        box.setLayoutParams(lp);

        TextView body = new TextView(this);
        body.setText(text);
        body.setTextColor(Color.parseColor("#111827"));
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        body.setOnLongClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("MicroAdd", text));
                Toast.makeText(this, "已複製", Toast.LENGTH_SHORT).show();
            }
            return true;
        });
        box.addView(body);

        if (meta != null && !meta.isEmpty()) {
            TextView metaTv = new TextView(this);
            metaTv.setText(meta);
            metaTv.setTextColor(Color.parseColor("#9CA3AF"));
            metaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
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

    private int dp(int v) { return Math.round(dpF(v)); }

    private float dpF(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private abstract static class StrokeIconDrawable extends Drawable {
        protected final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        StrokeIconDrawable(float strokePx, int color) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokePx);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private static class NewChatIconDrawable extends StrokeIconDrawable {
        NewChatIconDrawable(float strokePx, int color) { super(strokePx, color); }
        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height();
            RectF r = new RectF(w * 0.16f, h * 0.20f, w * 0.80f, h * 0.84f);
            c.drawRoundRect(r, w * 0.12f, w * 0.12f, paint);
            c.drawLine(w * 0.48f, h * 0.52f, w * 0.86f, h * 0.14f, paint);
        }
    }

    private static class ArrowUpIconDrawable extends StrokeIconDrawable {
        ArrowUpIconDrawable(float strokePx, int color) { super(strokePx, color); }
        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height();
            c.drawLine(w * 0.5f, h * 0.82f, w * 0.5f, h * 0.20f, paint);
            c.drawLine(w * 0.22f, h * 0.46f, w * 0.5f, h * 0.18f, paint);
            c.drawLine(w * 0.78f, h * 0.46f, w * 0.5f, h * 0.18f, paint);
        }
    }
}
