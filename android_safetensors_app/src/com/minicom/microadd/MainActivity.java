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
import android.graphics.Path;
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
 * 精修版 PocketPal 風格極簡 Android SafeTensors 介面：
 *   - 56dp 單行頂部欄（單行截斷模型名 + 向量細線「模型」與「新對話」圖示）
 *   - 置中歡迎畫面 + 可點擊快捷算式膠囊（不把系統日誌塞在聊天室）
 *   - 精緻氣泡排版 + 一鍵複製回覆 + 底部浮動卡片（左 + 打開 .safetensors，右圓形發送鍵）
 */
public class MainActivity extends Activity {

    private static final int REQ_OPEN_SAFETENSORS = 1001;

    private TextView titleView;
    private TextView subtitleView;
    private LinearLayout chatContainer;
    private LinearLayout emptyStateView;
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
            w.setNavigationBarColor(Color.parseColor("#F8F9FA"));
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

        // 1. 頂部 56dp 單行標題欄（嚴格單行不換行，向量圖示）
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(12), dp(6), dp(12), dp(6));
        topBar.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(58)
        ));
        topBar.setBackgroundColor(Color.WHITE);

        View modelIconBtn = makeIconButton(new FolderIconDrawable(dpF(1.7f), Color.parseColor("#1F2937")), dp(40));
        modelIconBtn.setOnClickListener(v -> openSafeTensorsPicker());
        topBar.addView(modelIconBtn);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(8), 0, dp(8), 0);
        titleBox.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        titleView = new TextView(this);
        titleView.setText("MicroAdd");
        titleView.setTextColor(Color.parseColor("#111827"));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);

        subtitleView = new TextView(this);
        subtitleView.setText("loading...");
        subtitleView.setTextColor(Color.parseColor("#6B7280"));
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);

        titleBox.addView(titleView);
        titleBox.addView(subtitleView);
        topBar.addView(titleBox);

        View newChatBtn = makeIconButton(new NewChatIconDrawable(dpF(1.7f), Color.parseColor("#1F2937")), dp(40));
        newChatBtn.setOnClickListener(v -> resetConversation());
        topBar.addView(newChatBtn);

        root.addView(topBar);

        View divider = new View(this);
        divider.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1));
        divider.setBackgroundColor(Color.parseColor("#F1F3F5"));
        root.addView(divider);

        // 2. 中間區域：空狀態歡迎頁 + 對話捲動區
        FrameLayout centerWrap = new FrameLayout(this);
        centerWrap.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ));
        centerWrap.setBackgroundColor(Color.WHITE);

        chatScroll = new ScrollView(this);
        chatScroll.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));
        chatScroll.setVerticalScrollBarEnabled(false);

        chatContainer = new LinearLayout(this);
        chatContainer.setOrientation(LinearLayout.VERTICAL);
        chatContainer.setPadding(dp(20), dp(14), dp(20), dp(20));
        chatScroll.addView(chatContainer);
        centerWrap.addView(chatScroll);

        emptyStateView = buildEmptyState();
        centerWrap.addView(emptyStateView);
        root.addView(centerWrap);

        // 3. 底部 PocketPal 風格微圓角浮動輸入區
        LinearLayout composerCard = new LinearLayout(this);
        composerCard.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#F8F9FA"));
        cardBg.setCornerRadii(new float[]{dp(22), dp(22), dp(22), dp(22), 0, 0, 0, 0});
        cardBg.setStroke(1, Color.parseColor("#ECEEF2"));
        composerCard.setBackground(cardBg);
        composerCard.setPadding(dp(14), dp(10), dp(14), dp(12));
        composerCard.setElevation(dpF(6));

        inputEdit = new EditText(this);
        inputEdit.setHint("在此輸入加法算式，例如 123+456");
        inputEdit.setHintTextColor(Color.parseColor("#9CA3AF"));
        inputEdit.setTextColor(Color.parseColor("#111827"));
        inputEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        inputEdit.setBackground(null);
        inputEdit.setSingleLine(true);
        inputEdit.setPadding(dp(4), dp(6), dp(4), dp(10));
        inputEdit.setImeOptions(EditorInfo.IME_ACTION_SEND);
        inputEdit.setOnEditorActionListener((v, actionId, event) -> {
            handleSend(inputEdit.getText().toString());
            return true;
        });
        composerCard.addView(inputEdit);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);

        // 左側：+ 按鈕（開啟 .safetensors 檔案）
        View plusBtn = makeIconButton(new PlusIconDrawable(dpF(1.8f), Color.parseColor("#374151")), dp(36));
        plusBtn.setOnClickListener(v -> openSafeTensorsPicker());
        actionRow.addView(plusBtn);

        TextView chipHint = new TextView(this);
        chipHint.setText("SafeTensors 本地推論");
        chipHint.setTextColor(Color.parseColor("#6B7280"));
        chipHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        chipHint.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable chipBg = new GradientDrawable();
        chipBg.setColor(Color.parseColor("#ECEEF2"));
        chipBg.setCornerRadius(dp(14));
        chipHint.setBackground(chipBg);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        chipLp.leftMargin = dp(6);
        chipHint.setLayoutParams(chipLp);
        chipHint.setOnClickListener(v -> openSafeTensorsPicker());
        actionRow.addView(chipHint);

        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        actionRow.addView(spacer);

        // 右側：深色圓形發送鍵
        View sendBtn = makeCircleSendButton();
        sendBtn.setOnClickListener(v -> handleSend(inputEdit.getText().toString()));
        actionRow.addView(sendBtn);

        composerCard.addView(actionRow);
        root.addView(composerCard);

        setContentView(root);
    }

    private LinearLayout buildEmptyState() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(24), dp(28), dp(40));
        box.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));

        TextView badge = new TextView(this);
        badge.setText("+");
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(Color.parseColor("#111827"));
        badgeBg.setCornerRadius(dp(18));
        badge.setBackground(badgeBg);
        badge.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(56)));
        box.addView(badge);

        TextView heading = new TextView(this);
        heading.setText("MicroAdd 57K");
        heading.setTextColor(Color.parseColor("#111827"));
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setPadding(0, dp(16), 0, dp(6));
        box.addView(heading);

        TextView desc = new TextView(this);
        desc.setText("直接載入 .safetensors 權重，100% 離線算術推論");
        desc.setTextColor(Color.parseColor("#6B7280"));
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        desc.setGravity(Gravity.CENTER);
        box.addView(desc);

        // 快捷算式膠囊（兩排）
        LinearLayout row1 = makeQuickChipRow(new String[]{"123+456", "999+1", "999+999"});
        LinearLayout.LayoutParams r1Lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        r1Lp.topMargin = dp(22);
        row1.setLayoutParams(r1Lp);
        box.addView(row1);

        LinearLayout row2 = makeQuickChipRow(new String[]{"508+492", "88+99", "347+653"});
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        r2Lp.topMargin = dp(8);
        row2.setLayoutParams(r2Lp);
        box.addView(row2);

        return box;
    }

    private LinearLayout makeQuickChipRow(String[] exprs) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        for (String ex : exprs) {
            TextView tv = new TextView(this);
            tv.setText(ex);
            tv.setTextColor(Color.parseColor("#374151"));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tv.setPadding(dp(14), dp(8), dp(14), dp(8));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#F3F4F6"));
            bg.setCornerRadius(dp(16));
            tv.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.leftMargin = dp(4);
            lp.rightMargin = dp(4);
            tv.setLayoutParams(lp);
            tv.setOnClickListener(v -> handleSend(ex));
            row.addView(tv);
        }
        return row;
    }

    private View makeIconButton(Drawable icon, int sizePx) {
        FrameLayout btn = new FrameLayout(this);
        btn.setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
        View v = new View(this);
        int pad = dp(8);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(sizePx - pad * 2, sizePx - pad * 2, Gravity.CENTER);
        v.setLayoutParams(lp);
        v.setBackground(icon);
        btn.addView(v);
        return btn;
    }

    private View makeCircleSendButton() {
        FrameLayout btn = new FrameLayout(this);
        int sz = dp(38);
        btn.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#111827"));
        bg.setShape(GradientDrawable.OVAL);
        btn.setBackground(bg);

        View arrow = new View(this);
        int inner = dp(18);
        arrow.setLayoutParams(new FrameLayout.LayoutParams(inner, inner, Gravity.CENTER));
        arrow.setBackground(new ArrowUpIconDrawable(dpF(2.0f), Color.WHITE));
        btn.addView(arrow);
        return btn;
    }

    private void resetConversation() {
        chatContainer.removeAllViews();
        emptyStateView.setVisibility(View.VISIBLE);
        titleView.setText("MicroAdd");
    }

    private void loadBundledModel() {
        try (InputStream is = getAssets().open("micro_add_57k.safetensors")) {
            loadSafeTensorsBytes("micro_add_57k.safetensors", readAllBytes(is), false);
        } catch (Exception e) {
            subtitleView.setText("未載入模型（點擊左上角開啟）");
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
                Toast.makeText(this, "你選到的是網頁檔 (" + name + ")，請從 GitHub 點 Raw 下載真正的 .safetensors！", Toast.LENGTH_LONG).show();
                return;
            }
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                loadSafeTensorsBytes(name, readAllBytes(is), true);
            } catch (Exception e) {
                Toast.makeText(this, "檔案不是有效的 .safetensors（請確認下載的是 Raw 原始檔）", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void loadSafeTensorsBytes(String name, byte[] bytes, boolean notifyUser) throws Exception {
        Map<String, SafeTensorsLoader.Tensor> tensors = SafeTensorsLoader.load(bytes);
        currentModelName = name;

        if (MicroAddEngine.isMicroAddModel(tensors)) {
            engine = new MicroAddEngine(tensors);
            subtitleView.setText(name + " · " + String.format("%,d", engine.getTotalParams()) + " 參數");
            if (notifyUser) {
                Toast.makeText(this, "已切換模型：" + name, Toast.LENGTH_SHORT).show();
            }
        } else {
            engine = null;
            long total = 0;
            StringBuilder sb = new StringBuilder("已解析 .safetensors（共 " + tensors.size() + " 張權重表）：\n");
            int shown = 0;
            for (SafeTensorsLoader.Tensor t : tensors.values()) {
                total += t.numElements();
                if (shown < 6) {
                    sb.append("• ").append(t.name).append(" [").append(t.dtype).append("]\n");
                    shown++;
                }
            }
            subtitleView.setText(name + " · " + String.format("%,d", total) + " 參數");
            emptyStateView.setVisibility(View.GONE);
            addAssistantBubble(sb.toString().trim(), "檢視模式（非 MicroAdd 結構）");
        }
    }

    private void handleSend(String rawText) {
        String text = rawText.trim();
        if (text.isEmpty()) return;
        inputEdit.setText("");
        emptyStateView.setVisibility(View.GONE);
        titleView.setText(text);
        addUserBubble(text);

        if (engine == null) {
            addAssistantBubble("請先載入 micro_add_57k.safetensors 加法模型。", currentModelName);
            return;
        }

        String clean = text.replace(" ", "").replace("=", "");
        String[] parts = clean.split("\\+");
        if (parts.length != 2) {
            addAssistantBubble("請輸入兩數相加，例如 123+456 或 999+1。", "格式提示");
            return;
        }
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            long t0 = System.nanoTime();
            String ans = engine.predictAddition(a, b);
            double ms = (System.nanoTime() - t0) / 1e6;
            addAssistantBubble(ans, String.format("%.2f 毫秒 · %s", ms, currentModelName));
        } catch (NumberFormatException e) {
            addAssistantBubble("僅支援 0~999 整數加法（不含小數點）。", "輸入提示");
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
        lp.bottomMargin = dp(6);
        box.setLayoutParams(lp);

        TextView body = new TextView(this);
        body.setText(text);
        body.setTextColor(Color.parseColor("#111827"));
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        body.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        body.setLineSpacing(dp(3), 1.15f);
        box.addView(body);

        if (meta != null && !meta.isEmpty()) {
            LinearLayout metaRow = new LinearLayout(this);
            metaRow.setOrientation(LinearLayout.HORIZONTAL);
            metaRow.setGravity(Gravity.CENTER_VERTICAL);
            metaRow.setPadding(0, dp(6), 0, 0);

            TextView copyBtn = new TextView(this);
            copyBtn.setText("複製");
            copyBtn.setTextColor(Color.parseColor("#6B7280"));
            copyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            copyBtn.setPadding(dp(8), dp(2), dp(8), dp(2));
            GradientDrawable copyBg = new GradientDrawable();
            copyBg.setColor(Color.parseColor("#F3F4F6"));
            copyBg.setCornerRadius(dp(8));
            copyBtn.setBackground(copyBg);
            copyBtn.setOnClickListener(v -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("MicroAdd", text));
                    Toast.makeText(this, "已複製：" + text, Toast.LENGTH_SHORT).show();
                }
            });
            metaRow.addView(copyBtn);

            TextView metaTv = new TextView(this);
            metaTv.setText(meta);
            metaTv.setTextColor(Color.parseColor("#9CA3AF"));
            metaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            metaTv.setPadding(dp(8), 0, 0, 0);
            metaRow.addView(metaTv);

            box.addView(metaRow);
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
        return Math.round(dpF(v));
    }

    private float dpF(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    // ---- 簡潔向量細線圖示（零外部圖示資源依賴） ----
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

    private static class FolderIconDrawable extends StrokeIconDrawable {
        FolderIconDrawable(float strokePx, int color) { super(strokePx, color); }
        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height();
            Path p = new Path();
            p.moveTo(w * 0.12f, h * 0.25f);
            p.lineTo(w * 0.42f, h * 0.25f);
            p.lineTo(w * 0.50f, h * 0.35f);
            p.lineTo(w * 0.88f, h * 0.35f);
            p.lineTo(w * 0.88f, h * 0.78f);
            p.lineTo(w * 0.12f, h * 0.78f);
            p.close();
            c.drawPath(p, paint);
        }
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

    private static class PlusIconDrawable extends StrokeIconDrawable {
        PlusIconDrawable(float strokePx, int color) { super(strokePx, color); }
        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height();
            c.drawLine(w * 0.5f, h * 0.18f, w * 0.5f, h * 0.82f, paint);
            c.drawLine(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f, paint);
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
