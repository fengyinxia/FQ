package com.fuck.fanqie.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.robv.android.xposed.XposedBridge;

/**
 * 封面页 AI 解读：半屏底部抽屉聊天界面。
 * 抓手可上拉到全屏/下拉关闭；顶栏切换章节范围与模型；底部快捷指令、思考等级与输入框。
 * 网络与章节读取都在后台线程，同一面板内保持多轮对话。
 */
final class AiPanel {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "FQ-ai");
        thread.setDaemon(true);
        return thread;
    });
    private static final float HALF = 0.72f;
    private static final float FULL = 0.94f;

    private final Activity activity;
    private final String bookId;
    private final String coverBookName;
    private final ChapterSource source;
    private final boolean dark;
    private final Handler main = new Handler(Looper.getMainLooper());

    private Dialog dialog;
    private LinearLayout sheet;
    private LinearLayout messages;
    private ScrollView scroll;
    private TextView rangeChip;
    private TextView modelChip;
    private TextView effortChip;
    private TextView sendButton;
    private EditText input;
    private TextView statusLine;
    private final List<TextView> quickChips = new ArrayList<>();

    private AiSettings settings;
    private String model;
    private String effort;
    private ChapterSource.Catalog catalog;
    private int rangeStart = -1;
    private int rangeEnd = -1;
    /** 用户手动选过范围后，面板打开时的默认范围查找不再覆盖它。 */
    private boolean rangeChosen;
    private AiClient running;
    private final List<AiClient.Message> history = new ArrayList<>();
    private List<NovelAnalyzer.Loaded> loadedChapters;

    AiPanel(Activity activity, String bookId, String bookName, ChapterSource source, boolean dark) {
        this.activity = activity;
        this.bookId = bookId;
        this.coverBookName = bookName;
        this.source = source;
        this.dark = dark;
    }

    // ---- 配色 ----
    private int fg() { return dark ? 0xFFE8E8E8 : 0xFF222222; }
    private int sub() { return dark ? 0xFF9A9A9A : 0xFF888888; }
    private int bg() { return dark ? 0xFF1C1C1E : 0xFFFFFFFF; }
    private int line() { return dark ? 0x22FFFFFF : 0x14000000; }
    private int chipBg() { return dark ? 0x26FFFFFF : 0xFFF2F2F2; }
    private int aiBubble() { return dark ? 0xFF2C2C2E : 0xFFF5F5F5; }
    private int accent() { return 0xFFFF6A3D; }
    private int accentSoft() { return dark ? 0x33FF6A3D : 0xFFFFF1EC; }
    private int blueSoft() { return dark ? 0x333D63DD : 0xFFEEF3FF; }
    private int blue() { return dark ? 0xFF8FA8FF : 0xFF3D63DD; }

    void show() {
        settings = AiSettings.load(activity);
        if (!settings.configured()) {
            Toast.makeText(activity, "请先在 FQ 插件设置 → AI 解读 中填写接口地址、Key 并选择模型", Toast.LENGTH_LONG).show();
            return;
        }
        model = settings.model;
        effort = settings.effort;
        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout root = new FrameLayout(activity);
        View dim = new View(activity);
        dim.setOnClickListener(v -> dialog.dismiss());
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
        sheet = buildSheet();
        root.addView(sheet, new FrameLayout.LayoutParams(-1, sheetHeight(HALF), Gravity.BOTTOM));
        dialog.setContentView(root);
        dialog.setOnDismissListener(d -> cancelRunning());
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setDimAmount(0.35f);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.show();
        addAiMessage("你好，我可以帮你总结剧情、写前情提要、梳理人物关系，或回答关于这本书的任何问题。\n先确认上方的章节范围，然后点下方快捷按钮或直接提问。", null);
        loadCatalog();
    }

    private int sheetHeight(float ratio) {
        return Math.round(activity.getResources().getDisplayMetrics().heightPixels * ratio);
    }

    // ---- 布局 ----
    private LinearLayout buildSheet() {
        Context c = activity;
        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(bg());
        float r = dp(16);
        shape.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        panel.setBackground(shape);
        panel.setClickable(true);

        // 抓手：拖动调整高度，下拉到底关闭。
        FrameLayout grabArea = new FrameLayout(c);
        View grab = new View(c);
        GradientDrawable grabShape = new GradientDrawable();
        grabShape.setColor(dark ? 0x44FFFFFF : 0xFFDDDDDD);
        grabShape.setCornerRadius(dp(2));
        grab.setBackground(grabShape);
        grabArea.addView(grab, new FrameLayout.LayoutParams(dp(36), dp(4), Gravity.CENTER));
        grabArea.setOnTouchListener(new DragResize());
        panel.addView(grabArea, new LinearLayout.LayoutParams(-1, dp(18)));

        // 顶栏
        LinearLayout header = new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), 0, dp(8), dp(6));
        TextView title = text("AI 解读", 16, fg());
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(-2, -2));
        View spacer = new View(c);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        rangeChip = chip("读取目录…", chipBg(), fg());
        rangeChip.setOnClickListener(v -> pickRange());
        header.addView(rangeChip, chipParams(6));
        modelChip = chip(shortModel(model) + " ▾", chipBg(), fg());
        modelChip.setOnClickListener(v -> pickModel());
        header.addView(modelChip, chipParams(6));
        TextView close = text("✕", 17, sub());
        close.setPadding(dp(10), dp(4), dp(8), dp(4));
        close.setContentDescription("关闭");
        close.setOnClickListener(v -> dialog.dismiss());
        header.addView(close);
        panel.addView(header, new LinearLayout.LayoutParams(-1, -2));
        panel.addView(divider(), new LinearLayout.LayoutParams(-1, 1));

        // 消息区
        scroll = new ScrollView(c);
        scroll.setFillViewport(true);
        messages = new LinearLayout(c);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(dp(12), dp(10), dp(12), dp(10));
        scroll.addView(messages, new ScrollView.LayoutParams(-1, -2));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        statusLine = text("", 11, sub());
        statusLine.setPadding(dp(14), 0, dp(14), dp(2));
        statusLine.setVisibility(View.GONE);
        panel.addView(statusLine, new LinearLayout.LayoutParams(-1, -2));

        panel.addView(divider(), new LinearLayout.LayoutParams(-1, 1));

        // 底部：快捷指令 + 思考等级 + 新对话
        HorizontalScrollView quickScroll = new HorizontalScrollView(c);
        quickScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout quick = new LinearLayout(c);
        quick.setPadding(dp(12), dp(8), dp(12), 0);
        quick.setGravity(Gravity.CENTER_VERTICAL);
        addQuick(quick, "总结", NovelAnalyzer.PROMPT_SUMMARY);
        addQuick(quick, "前情提要", NovelAnalyzer.PROMPT_RECAP);
        addQuick(quick, "人物关系", NovelAnalyzer.PROMPT_CHARACTERS);
        effortChip = chip("思考 " + AiSettings.effortLabel(effort) + " ▾", blueSoft(), blue());
        effortChip.setOnClickListener(v -> pickEffort());
        quick.addView(effortChip, chipParams(6));
        TextView reset = chip("新对话", chipBg(), fg());
        reset.setOnClickListener(v -> resetConversation(true));
        quick.addView(reset, chipParams(0));
        quickScroll.addView(quick);
        panel.addView(quickScroll, new LinearLayout.LayoutParams(-1, -2));

        // 输入框
        LinearLayout inputRow = new LinearLayout(c);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(dp(12), dp(8), dp(12), dp(12));
        LinearLayout box = new LinearLayout(c);
        box.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(chipBg());
        boxBg.setCornerRadius(dp(22));
        box.setBackground(boxBg);
        box.setPadding(dp(14), dp(2), dp(4), dp(2));
        input = new EditText(c);
        input.setBackground(null);
        input.setHint("问点什么，例如：主角现在和谁结盟了？");
        input.setHintTextColor(sub());
        input.setTextColor(fg());
        input.setTextSize(14);
        input.setMaxLines(4);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        box.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        sendButton = text("↑", 17, Color.WHITE);
        sendButton.setGravity(Gravity.CENTER);
        sendButton.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        GradientDrawable sendBg = new GradientDrawable();
        sendBg.setShape(GradientDrawable.OVAL);
        sendBg.setColor(accent());
        sendButton.setBackground(sendBg);
        sendButton.setContentDescription("发送");
        sendButton.setOnClickListener(v -> onSend());
        box.addView(sendButton, new LinearLayout.LayoutParams(dp(34), dp(34)));
        inputRow.addView(box, new LinearLayout.LayoutParams(-1, -2));
        panel.addView(inputRow, new LinearLayout.LayoutParams(-1, -2));

        TextView notice = text("仅使用本地已缓存章节 · 正文会发送到你配置的模型服务", 10, sub());
        notice.setGravity(Gravity.CENTER);
        notice.setPadding(0, 0, 0, dp(8));
        panel.addView(notice, new LinearLayout.LayoutParams(-1, -2));
        return panel;
    }

    private void addQuick(LinearLayout row, String label, String prompt) {
        TextView chip = chip(label, accentSoft(), accent());
        chip.setOnClickListener(v -> send(label, prompt));
        row.addView(chip, chipParams(6));
        quickChips.add(chip);
    }

    /** 抓手拖动：松手时吸附到半屏或全屏，拖到很低则关闭。 */
    private final class DragResize implements View.OnTouchListener {
        private float startY;
        private int startHeight;
        @Override public boolean onTouch(View v, MotionEvent event) {
            ViewGroup.LayoutParams lp = sheet.getLayoutParams();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startY = event.getRawY();
                    startHeight = sheet.getHeight();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int h = Math.round(startHeight - (event.getRawY() - startY));
                    lp.height = Math.max(dp(160), Math.min(sheetHeight(FULL), h));
                    sheet.setLayoutParams(lp);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    int current = sheet.getHeight();
                    if (current < sheetHeight(0.35f)) { dialog.dismiss(); return true; }
                    lp.height = current > sheetHeight((HALF + FULL) / 2) ? sheetHeight(FULL) : sheetHeight(HALF);
                    sheet.setLayoutParams(lp);
                    return true;
                default:
                    return false;
            }
        }
    }

    // ---- 消息气泡 ----
    private void addUserMessage(String text) {
        TextView bubble = text(text, 14, Color.WHITE);
        bubble.setLineSpacing(dp(2), 1f);
        bubble.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(accent());
        float r = dp(14), s = dp(4);
        shape.setCornerRadii(new float[]{r, r, s, s, r, r, r, r});
        bubble.setBackground(shape);
        bubble.setTextIsSelectable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.END;
        lp.leftMargin = dp(48);
        lp.topMargin = dp(10);
        bubble.setMaxWidth(Math.round(activity.getResources().getDisplayMetrics().widthPixels * 0.78f));
        messages.addView(bubble, lp);
        scrollToBottom();
    }

    /** AI 消息：可折叠思考区 + 回答正文 + 复制。返回句柄供流式追加。 */
    private AiMessage addAiMessage(String text, String thinkingTitle) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView avatar = text("AI", 9, Color.WHITE);
        avatar.setGravity(Gravity.CENTER);
        avatar.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        GradientDrawable av = new GradientDrawable();
        av.setShape(GradientDrawable.OVAL);
        av.setColor(accent());
        avatar.setBackground(av);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(24), dp(24));
        avLp.rightMargin = dp(8);
        row.addView(avatar, avLp);

        LinearLayout bubble = new LinearLayout(activity);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(aiBubble());
        float r = dp(14), s = dp(4);
        shape.setCornerRadii(new float[]{s, s, r, r, r, r, r, r});
        bubble.setBackground(shape);

        AiMessage message = new AiMessage();
        message.thinkingHeader = text("", 11, sub());
        message.thinkingHeader.setVisibility(View.GONE);
        message.thinking = text("", 12, sub());
        message.thinking.setLineSpacing(dp(2), 1f);
        message.thinking.setPadding(dp(8), dp(2), 0, dp(6));
        message.thinking.setVisibility(View.GONE);
        message.thinkingHeader.setOnClickListener(v -> {
            message.expanded = !message.expanded;
            message.thinking.setVisibility(message.expanded ? View.VISIBLE : View.GONE);
            message.refreshHeader();
        });
        bubble.addView(message.thinkingHeader);
        bubble.addView(message.thinking);
        message.body = text(text == null ? "" : text, 14, fg());
        message.body.setLineSpacing(dp(3), 1f);
        message.body.setTextIsSelectable(true);
        bubble.addView(message.body);
        message.actions = text("复制", 11, sub());
        message.actions.setPadding(0, dp(6), 0, 0);
        message.actions.setVisibility(View.GONE);
        message.actions.setOnClickListener(v -> copy(message.body.getText()));
        bubble.addView(message.actions);

        int max = Math.round(activity.getResources().getDisplayMetrics().widthPixels * 0.82f);
        row.addView(bubble, new LinearLayout.LayoutParams(-2, -2));
        bubble.setMinimumWidth(dp(48));
        message.body.setMaxWidth(max - dp(56));
        message.thinking.setMaxWidth(max - dp(56));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(10);
        lp.rightMargin = dp(24);
        messages.addView(row, lp);
        scrollToBottom();
        return message;
    }

    private final class AiMessage {
        TextView thinkingHeader, thinking, body, actions;
        boolean expanded;
        long thinkStart;
        long thinkEnd;
        final StringBuilder answer = new StringBuilder();
        final StringBuilder reasoning = new StringBuilder();

        void appendReasoning(String text) {
            if (thinkStart == 0) thinkStart = SystemClock.elapsedRealtime();
            reasoning.append(text);
            thinking.setText(reasoning);
            thinkingHeader.setVisibility(View.VISIBLE);
            refreshHeader();
        }

        void appendAnswer(String text) {
            if (thinkStart != 0 && thinkEnd == 0) {
                thinkEnd = SystemClock.elapsedRealtime();
                refreshHeader();
            }
            answer.append(text);
            body.setText(answer);
        }

        void refreshHeader() {
            String arrow = expanded ? "▾ " : "▸ ";
            if (thinkEnd == 0) thinkingHeader.setText(arrow + "思考中…");
            else thinkingHeader.setText(arrow + "已思考 " + Math.max(1, (thinkEnd - thinkStart) / 1000) + " 秒");
        }

        void finish(String error) {
            if (thinkStart != 0 && thinkEnd == 0) {
                thinkEnd = SystemClock.elapsedRealtime();
                refreshHeader();
            }
            if (error != null) {
                if (answer.length() > 0) body.append("\n\n");
                body.append("⚠ " + error);
                body.setTextColor(answer.length() > 0 ? fg() : 0xFFE5484D);
            } else {
                actions.setVisibility(View.VISIBLE);
            }
        }
    }

    // ---- 发送 ----
    private void onSend() {
        if (running != null) {
            running.cancel();
            return;
        }
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        input.setText("");
        send(text, text);
    }

    /** label 显示在用户气泡中，prompt 为实际发送内容（快捷指令时二者不同）。 */
    private void send(String label, String prompt) {
        if (running != null) return;
        if (catalog == null || rangeStart < 0) {
            Toast.makeText(activity, "目录尚未就绪", Toast.LENGTH_SHORT).show();
            return;
        }
        final AiClient client = new AiClient(settings, model, effort);
        final NovelAnalyzer analyzer = new NovelAnalyzer(client, source, new SummaryCache(activity), bookId,
                catalog.bookName != null ? catalog.bookName : coverBookName);
        final List<ChapterSource.Chapter> range = new ArrayList<>(catalog.chapters.subList(rangeStart, rangeEnd + 1));
        final String rangeLabel = rangeText();
        // 快捷指令每一轮都带上当前范围：多轮对话里背景只在首轮注入，否则模型可能只沿用上一轮的印象。
        final String question = label.equals(prompt) ? prompt
                : prompt + "\n\n（本次范围：" + rangeLabel + "，共 " + range.size() + " 章。请完整覆盖范围内的各章，不要涉及范围之外的内容。）";
        running = client;
        setBusy(true);
        addUserMessage(label);
        final AiMessage reply = addAiMessage("", null);
        reply.body.setText("…");
        NovelAnalyzer.Progress progress = new NovelAnalyzer.Progress() {
            @Override public void onStatus(String text) { main.post(() -> showStatus(text)); }
            @Override public void onDelta(String text) {
                main.post(() -> {
                    if (reply.answer.length() == 0) reply.body.setText("");
                    reply.appendAnswer(text);
                    scrollToBottom();
                });
            }
            @Override public void onReasoning(String text) {
                main.post(() -> {
                    reply.appendReasoning(text);
                    scrollToBottom();
                });
            }
        };
        WORKER.execute(() -> {
            String error = null;
            try {
                if (loadedChapters == null) {
                    loadedChapters = analyzer.load(range, progress);
                    final List<NovelAnalyzer.Loaded> loaded = loadedChapters;
                    final String numbers = numbers(loaded);
                    final String skipped = skippedNumbers(range, loaded);
                    final String notice = skipped.isEmpty()
                            ? "已读取第 " + numbers + " 章，共 " + loaded.size() + " 章"
                            : "范围 " + rangeLabel + " 里只有第 " + numbers + " 章有本地缓存，本次只用这些章（未缓存：第 "
                                    + skipped + " 章）";
                    main.post(() -> addNotice(notice));
                }
                final List<NovelAnalyzer.Loaded> used = loadedChapters;
                // 只记章序号，不记标题和正文。
                XposedBridge.log("FQHook+AI: " + label + " 范围=" + rangeLabel + " 读取=" + used.size() + "/" + range.size()
                        + " 章序号=" + numbers(used) + (history.isEmpty() ? " 首轮" : " 续聊"));
                analyzer.send(loadedChapters, history, question, progress);
            } catch (Throwable throwable) {
                error = throwable.getMessage() == null ? throwable.getClass().getSimpleName() : throwable.getMessage();
                if (!client.cancelled()) XposedBridge.log("FQHook+AI: 分析失败: " + error);
            }
            final String message = client.cancelled() ? "已停止" : error;
            main.post(() -> {
                running = null;
                setBusy(false);
                showStatus(null);
                if (message != null && reply.answer.length() == 0) reply.body.setText("");
                reply.finish(message);
                scrollToBottom();
            });
        });
    }

    private void setBusy(boolean busy) {
        sendButton.setText(busy ? "■" : "↑");
        sendButton.setContentDescription(busy ? "停止" : "发送");
        for (TextView chip : quickChips) chip.setAlpha(busy ? 0.4f : 1f);
        rangeChip.setAlpha(busy ? 0.4f : 1f);
        modelChip.setAlpha(busy ? 0.4f : 1f);
        effortChip.setAlpha(busy ? 0.4f : 1f);
    }

    private void showStatus(String text) {
        if (text == null || text.isEmpty()) {
            statusLine.setVisibility(View.GONE);
        } else {
            statusLine.setText(text);
            statusLine.setVisibility(View.VISIBLE);
        }
    }

    private void resetConversation(boolean announce) {
        if (running != null) return;
        history.clear();
        loadedChapters = null;
        messages.removeAllViews();
        if (announce) addAiMessage("已开始新对话。范围：" + rangeText() + "。", null);
    }

    // ---- 范围 / 模型 / 思考等级 ----
    private void loadCatalog() {
        WORKER.execute(() -> {
            ChapterSource.Catalog result = source.catalog(bookId);
            main.post(() -> {
                if (dialog == null || !dialog.isShowing()) return;
                if (result == null || result.chapters.isEmpty()) {
                    rangeChip.setText("目录不可用");
                    showStatus("目录不可用：请先打开一次正文，或检查网络后重新打开");
                    return;
                }
                catalog = result;
                defaultRange();
            });
        });
    }

    /** 以最后一个已缓存章节为结尾往前取上限章数；缓存多为从头连续，用二分查找末端。 */
    private void defaultRange() {
        int max = settings.maxChapters;
        rangeEnd = catalog.chapters.size() - 1;
        rangeStart = Math.max(0, rangeEnd - max + 1);
        updateRangeChip();
        showStatus("正在查找已缓存章节…");
        WORKER.execute(() -> {
            List<ChapterSource.Chapter> list = catalog.chapters;
            int found = -1;
            if (cached(list.get(list.size() - 1))) {
                found = list.size() - 1;
            } else if (cached(list.get(0))) {
                int lo = 0, hi = list.size() - 1;
                while (hi - lo > 1) {
                    int mid = (lo + hi) >>> 1;
                    if (cached(list.get(mid))) lo = mid; else hi = mid;
                }
                found = lo;
            } else {
                for (int i = 1; i < Math.min(list.size(), 50); i++) if (cached(list.get(i))) { found = i; break; }
            }
            final int end = found;
            main.post(() -> {
                showStatus(null);
                if (end < 0) {
                    showStatus("本书还没有已缓存章节：阅读几章或使用下载功能后再来");
                    return;
                }
                if (running == null && history.isEmpty() && !rangeChosen) {
                    rangeEnd = end;
                    rangeStart = Math.max(0, end - max + 1);
                    updateRangeChip();
                }
            });
        });
    }

    private boolean cached(ChapterSource.Chapter chapter) {
        return source.text(bookId, chapter) != null;
    }

    private String rangeText() {
        return rangeStart < 0 ? "未选择" : "第 " + (rangeStart + 1) + "–" + (rangeEnd + 1) + " 章";
    }

    private void updateRangeChip() {
        rangeChip.setText((rangeStart + 1) + "–" + (rangeEnd + 1) + " 章 ▾");
    }

    private void pickRange() {
        if (catalog == null || running != null) return;
        int max = settings.maxChapters;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText from = numberField("起始章", rangeStart + 1);
        EditText to = numberField("结束章", rangeEnd + 1);
        box.addView(from);
        box.addView(to);
        TextView hint = new TextView(activity);
        hint.setText("共 " + catalog.chapters.size() + " 章，单次最多 " + max + " 章（可在插件设置调整）。未缓存的章节自动跳过。更改范围会开始新对话。");
        hint.setTextSize(12);
        box.addView(hint);
        new AlertDialog.Builder(activity).setTitle("章节范围").setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> {
                    try {
                        int a = Integer.parseInt(from.getText().toString().trim()) - 1;
                        int b = Integer.parseInt(to.getText().toString().trim()) - 1;
                        int size = catalog.chapters.size();
                        if (a < 0 || b < 0 || a >= size || b >= size || a > b) throw new NumberFormatException();
                        if (b - a + 1 > max) {
                            Toast.makeText(activity, "超过单次上限 " + max + " 章", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        boolean changed = a != rangeStart || b != rangeEnd;
                        rangeChosen = true;
                        rangeStart = a;
                        rangeEnd = b;
                        updateRangeChip();
                        if (changed && !history.isEmpty()) resetConversation(true);
                        else if (changed) loadedChapters = null;
                    } catch (NumberFormatException error) {
                        Toast.makeText(activity, "请输入 1–" + catalog.chapters.size() + " 之间的有效范围", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    /** 本次对话临时切换模型，不改设置中的默认值；列表来自设置页最近一次获取结果。 */
    private void pickModel() {
        if (running != null) return;
        List<String> list = new ArrayList<>(settings.models);
        if (!list.contains(model)) list.add(0, model);
        String[] items = list.toArray(new String[0]);
        int checked = list.indexOf(model);
        new AlertDialog.Builder(activity).setTitle("本次对话使用的模型")
                .setSingleChoiceItems(items, checked, (d, which) -> {
                    model = items[which];
                    modelChip.setText(shortModel(model) + " ▾");
                    d.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void pickEffort() {
        if (running != null) return;
        int checked = java.util.Arrays.asList(AiSettings.EFFORTS).indexOf(effort);
        new AlertDialog.Builder(activity).setTitle("思考等级")
                .setSingleChoiceItems(AiSettings.EFFORT_LABELS, Math.max(0, checked), (d, which) -> {
                    effort = AiSettings.EFFORTS[which];
                    effortChip.setText("思考 " + AiSettings.effortLabel(effort) + " ▾");
                    d.dismiss();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static String shortModel(String name) {
        if (name == null) return "";
        String value = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
        return value.length() > 16 ? value.substring(0, 15) + "…" : value;
    }

    // ---- 工具 ----
    private void copy(CharSequence text) {
        if (text == null || text.length() == 0) return;
        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("AI 解读", text));
            Toast.makeText(activity, "已复制", Toast.LENGTH_SHORT).show();
        }
    }

    private void cancelRunning() {
        AiClient client = running;
        if (client != null) client.cancel();
    }

    private void scrollToBottom() {
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    /** 面板内的灰色小字说明，插在本次提问气泡之前。 */
    private void addNotice(String value) {
        TextView notice = text(value, 11, sub());
        notice.setGravity(Gravity.CENTER);
        notice.setPadding(0, dp(6), 0, dp(2));
        messages.addView(notice, Math.max(0, messages.getChildCount() - 2), new LinearLayout.LayoutParams(-1, -2));
        scrollToBottom();
    }

    /** 把章节列表压成 "1–3、5" 这样的章序号；列表需按范围顺序排列。 */
    private static String numbers(List<NovelAnalyzer.Loaded> chapters) {
        StringBuilder builder = new StringBuilder();
        int i = 0;
        while (i < chapters.size()) {
            int j = i;
            while (j + 1 < chapters.size()
                    && chapters.get(j + 1).chapter.index == chapters.get(j).chapter.index + 1) j++;
            if (builder.length() > 0) builder.append("、");
            builder.append(chapters.get(i).chapter.index + 1);
            if (j > i) builder.append("–").append(chapters.get(j).chapter.index + 1);
            i = j + 1;
        }
        return builder.toString();
    }

    private static String skippedNumbers(List<ChapterSource.Chapter> range, List<NovelAnalyzer.Loaded> loaded) {
        List<NovelAnalyzer.Loaded> skipped = new ArrayList<>();
        for (ChapterSource.Chapter chapter : range) {
            boolean found = false;
            for (NovelAnalyzer.Loaded item : loaded) {
                if (item.chapter.id.equals(chapter.id)) {
                    found = true;
                    break;
                }
            }
            if (!found) skipped.add(new NovelAnalyzer.Loaded(chapter, ""));
        }
        return numbers(skipped);
    }

    private EditText numberField(String hint, int value) {
        EditText field = new EditText(activity);
        field.setHint(hint);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setText(String.valueOf(value));
        return field;
    }

    private View divider() {
        View view = new View(activity);
        view.setBackgroundColor(line());
        return view;
    }

    private TextView chip(String label, int background, int color) {
        TextView chip = text(label, 12, color);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setEllipsize(TextUtils.TruncateAt.END);
        chip.setPadding(dp(11), dp(5), dp(11), dp(5));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(background);
        shape.setCornerRadius(dp(14));
        chip.setBackground(shape);
        return chip;
    }

    private LinearLayout.LayoutParams chipParams(int rightMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(rightMargin);
        return lp;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
