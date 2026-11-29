package com.fuck.fanqie.hooks;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.fuck.fanqie.ai.AiClient;
import com.fuck.fanqie.ai.AiSettings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import de.robv.android.xposed.XposedBridge;

/**
 * 封面页 AI 解读的独立设置页：与插件设置页同一套分组卡片样式，承载于带标记的宿主 SettingsActivity 实例。
 * 每项修改即时保存（文本输入去抖），无“保存”按钮；配置与插件开关、DexKit 目标缓存独立。
 */
final class AiSettingsPage {
    static final String EXTRA = "com.fuck.fanqie.extra.AI_SETTINGS_PAGE";
    private static final String[][] PROVIDERS = {
            {"DeepSeek", "https://api.deepseek.com/v1"},
            {"通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1"},
            {"Kimi", "https://api.moonshot.cn/v1"},
            {"硅基流动", "https://api.siliconflow.cn/v1"},
            {"OpenRouter", "https://openrouter.ai/api/v1"},
            {"Ollama（本机）", "http://127.0.0.1:11434/v1"},
    };
    private static final Map<Activity, Runnable> FLUSHERS =
            Collections.synchronizedMap(new java.util.WeakHashMap<Activity, Runnable>());

    private AiSettingsPage() {
    }

    static boolean isAiPage(Activity activity) {
        Intent intent = activity.getIntent();
        return intent != null && intent.getBooleanExtra(EXTRA, false);
    }

    static void open(Activity from) {
        try {
            Intent intent = new Intent(from, from.getClass());
            intent.putExtra(PluginSettingsPage.EXTRA_PAGE, true);
            intent.putExtra(EXTRA, true);
            from.startActivity(intent);
        } catch (Throwable error) {
            HookUtils.logError("FQHook+AI: 打开 AI 设置页失败: ", error);
        }
    }

    /** 离开页面前写入尚在去抖中的文本修改。 */
    static void flush(Activity activity) {
        Runnable flusher = FLUSHERS.get(activity);
        if (flusher != null) flusher.run();
    }

    static String summary(Activity activity) {
        AiSettings ai = AiSettings.load(activity);
        if (!ai.enabled) return "未开启  ›";
        if (!ai.configured()) return "未配置  ›";
        String name = ai.model.length() > 18 ? ai.model.substring(0, 17) + "…" : ai.model;
        return name + " · 思考" + AiSettings.effortLabel(ai.effort) + "  ›";
    }

    /** 可编辑的配置草稿；每次修改都整体写回，校验失败时保留上次已保存值。 */
    private static final class Draft {
        boolean enabled;
        String url, key, model, effort;
        int max;
        List<String> models;
        Draft(AiSettings s) {
            enabled = s.enabled;
            url = s.baseUrl;
            key = s.apiKey;
            model = s.model;
            effort = s.effort;
            max = s.maxChapters;
            models = new ArrayList<>(s.models);
        }
        /** 返回 null 表示保存成功，否则为错误原因。 */
        String save(Activity activity) {
            try {
                AiSettings.save(activity, enabled, url, key, model, max, effort, models);
                return null;
            } catch (IllegalArgumentException error) {
                return error.getMessage();
            } catch (Throwable error) {
                HookUtils.logError("FQHook+AI: 保存 AI 配置失败: ", error);
                return "保存失败，请重试";
            }
        }
    }

    private static final class Ui {
        final Activity activity;
        final boolean dark;
        final int primary, secondary;
        final Handler main = new Handler(Looper.getMainLooper());
        Draft draft;
        TextView providerValue, modelValue, status, urlError, maxLabel;
        EditText url;
        final List<TextView> effortItems = new ArrayList<>();
        Runnable pendingSave;
        Ui(Activity activity, boolean dark, int primary, int secondary) {
            this.activity = activity;
            this.dark = dark;
            this.primary = primary;
            this.secondary = secondary;
        }
    }

    static View build(Activity activity, boolean dark, int background, int primary, int secondary) {
        Ui ui = new Ui(activity, dark, primary, secondary);
        ui.draft = new Draft(AiSettings.load(activity));

        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(background);
        page.setFitsSystemWindows(true);

        LinearLayout toolbar = new LinearLayout(activity);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text(activity, "‹", 32, primary);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("返回");
        back.setOnClickListener(v -> {
            flushNow(ui);
            activity.finish();
        });
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(activity, 56), -1));
        TextView title = text(activity, "封面页 AI 解读", 20, primary);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        page.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(activity, 56)));
        View divider = new View(activity);
        divider.setBackgroundColor(dark ? 0x33FFFFFF : 0x18000000);
        page.addView(divider, new LinearLayout.LayoutParams(-1, dp(activity, 1)));

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 24));

        // 开关
        LinearLayout switchCard = card(ui, body, false);
        LinearLayout switchRow = row(ui);
        switchRow.addView(label(ui, "在封面页显示 AI 解读按钮"), new LinearLayout.LayoutParams(0, -2, 1));
        Switch enabled = new Switch(activity);
        SettingsStyle.tintSwitch(enabled, dark);
        enabled.setChecked(ui.draft.enabled);
        enabled.setContentDescription("在封面页显示 AI 解读按钮");
        enabled.setOnCheckedChangeListener((b, checked) -> {
            ui.draft.enabled = checked;
            String error = ui.draft.save(activity);
            if (error != null) Toast.makeText(activity, error, Toast.LENGTH_SHORT).show();
        });
        switchRow.addView(enabled);
        switchCard.addView(switchRow);

        // 连接
        caption(ui, body, "连接");
        LinearLayout connection = card(ui, body, true);
        LinearLayout providerRow = row(ui);
        SettingsStyle.ripple(providerRow, ui.dark);
        providerRow.addView(label(ui, "服务商"), new LinearLayout.LayoutParams(0, -2, 1));
        ui.providerValue = value(ui, "");
        providerRow.addView(ui.providerValue);
        providerRow.setOnClickListener(v -> pickProvider(ui));
        addRow(ui, connection, providerRow);

        LinearLayout urlBox = fieldBox(ui, "接口地址");
        ui.url = field(ui, ui.draft.url, "https://api.example.com/v1",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlBox.addView(ui.url);
        ui.urlError = text(activity, "", 12, SettingsStyle.RED);
        ui.urlError.setVisibility(View.GONE);
        urlBox.addView(ui.urlError);
        addRow(ui, connection, urlBox);
        ui.url.addTextChangedListener(watcher(() -> {
            ui.draft.url = ui.url.getText().toString();
            refreshProvider(ui);
            scheduleSave(ui);
        }));

        LinearLayout keyBox = fieldBox(ui, "API Key");
        LinearLayout keyLine = new LinearLayout(activity);
        keyLine.setGravity(Gravity.CENTER_VERTICAL);
        EditText key = field(ui, ui.draft.key, "sk-...", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyLine.addView(key, new LinearLayout.LayoutParams(0, -2, 1));
        TextView eye = text(activity, "显示", 13, SettingsStyle.ACCENT);
        eye.setPadding(dp(activity, 12), dp(activity, 6), 0, dp(activity, 6));
        eye.setOnClickListener(v -> {
            boolean hidden = key.getTransformationMethod() instanceof PasswordTransformationMethod;
            key.setTransformationMethod(hidden ? null : PasswordTransformationMethod.getInstance());
            key.setSelection(key.getText().length());
            eye.setText(hidden ? "隐藏" : "显示");
        });
        keyLine.addView(eye);
        keyBox.addView(keyLine);
        addRow(ui, connection, keyBox);
        key.addTextChangedListener(watcher(() -> {
            ui.draft.key = key.getText().toString();
            scheduleSave(ui);
        }));

        LinearLayout statusRow = row(ui);
        ui.status = text(activity, "", 13, secondary);
        statusRow.addView(ui.status, new LinearLayout.LayoutParams(0, -2, 1));
        TextView test = pill(ui, "测试连接", false);
        test.setOnClickListener(v -> testConnection(ui, test, null));
        statusRow.addView(test);
        addRow(ui, connection, statusRow);

        // 模型
        caption(ui, body, "模型");
        LinearLayout modelCard = card(ui, body, true);
        LinearLayout modelRow = row(ui);
        SettingsStyle.ripple(modelRow, ui.dark);
        modelRow.addView(label(ui, "默认模型"), new LinearLayout.LayoutParams(-2, -2));
        ui.modelValue = value(ui, "");
        ui.modelValue.setGravity(Gravity.END);
        modelRow.addView(ui.modelValue, new LinearLayout.LayoutParams(0, -2, 1));
        modelRow.setOnClickListener(v -> pickModel(ui, test));
        addRow(ui, modelCard, modelRow);

        LinearLayout effortRow = row(ui);
        effortRow.addView(label(ui, "思考等级"), new LinearLayout.LayoutParams(0, -2, 1));
        effortRow.addView(segmented(ui));
        addRow(ui, modelCard, effortRow);

        // 读取范围
        caption(ui, body, "读取范围");
        LinearLayout rangeCard = card(ui, body, true);
        LinearLayout rangeBox = new LinearLayout(activity);
        rangeBox.setOrientation(LinearLayout.VERTICAL);
        rangeBox.setPadding(0, dp(activity, 12), 0, dp(activity, 8));
        ui.maxLabel = label(ui, "");
        rangeBox.addView(ui.maxLabel);
        SeekBar seek = new SeekBar(activity);
        seek.setMax(AiSettings.MAX_CHAPTERS - AiSettings.MIN_CHAPTERS);
        seek.setProgress(ui.draft.max - AiSettings.MIN_CHAPTERS);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                ui.draft.max = progress + AiSettings.MIN_CHAPTERS;
                refreshMax(ui);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                String error = ui.draft.save(activity);
                if (error != null) Toast.makeText(activity, error, Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(-1, -2);
        seekLp.topMargin = dp(activity, 6);
        rangeBox.addView(seek, seekLp);
        TextView rangeHint = text(activity, "章节越多费用越高；书很长时会先逐章生成摘要并缓存。", 12, secondary);
        rangeHint.setPadding(0, dp(activity, 4), 0, 0);
        rangeBox.addView(rangeHint);
        rangeCard.addView(rangeBox);

        TextView notice = text(activity, "使用 OpenAI 兼容接口（/models 获取模型，/chat/completions 对话）。"
                + "思考等级“低/中/高”以 reasoning_effort 发送，“关”不发送；模型不支持时改为“关”。\n"
                + "只读取本地已缓存章节，正文会发送到你填写的服务，费用由该服务计算。Key 仅保存在番茄私有目录。"
                + "修改即时保存，翻到封面页即生效。", 12, secondary);
        notice.setLineSpacing(dp(activity, 3), 1f);
        notice.setPadding(dp(activity, 4), dp(activity, 16), dp(activity, 4), 0);
        body.addView(notice);

        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        refreshProvider(ui);
        refreshModel(ui);
        refreshEffort(ui);
        refreshMax(ui);
        initialStatus(ui);
        FLUSHERS.put(activity, () -> flushNow(ui));
        return page;
    }

    // ---- 交互 ----
    private static void scheduleSave(Ui ui) {
        if (ui.pendingSave != null) ui.main.removeCallbacks(ui.pendingSave);
        ui.pendingSave = () -> {
            ui.pendingSave = null;
            String error = ui.draft.save(ui.activity);
            boolean urlProblem = error != null && error.contains("接口地址");
            ui.urlError.setText(urlProblem ? error : "");
            ui.urlError.setVisibility(urlProblem ? View.VISIBLE : View.GONE);
            if (error != null && !urlProblem) Toast.makeText(ui.activity, error, Toast.LENGTH_SHORT).show();
        };
        ui.main.postDelayed(ui.pendingSave, 500);
    }

    private static void flushNow(Ui ui) {
        if (ui.pendingSave == null) return;
        ui.main.removeCallbacks(ui.pendingSave);
        ui.pendingSave.run();
    }

    private static void pickProvider(Ui ui) {
        String[] names = new String[PROVIDERS.length + 1];
        for (int i = 0; i < PROVIDERS.length; i++) names[i] = PROVIDERS[i][0];
        names[PROVIDERS.length] = "自定义";
        int current = providerIndex(ui.draft.url);
        new SettingsDialog.Builder(ui.activity, ui.dark, ui.primary, ui.secondary)
                .title("服务商")
                .single(names, current < 0 ? PROVIDERS.length : current, (dialog, which) -> {
                    dialog.dismiss();
                    if (which < PROVIDERS.length) {
                        ui.url.setText(PROVIDERS[which][1]);
                        ui.url.setSelection(ui.url.getText().length());
                        ui.draft.models.clear();
                        flushNow(ui);
                        refreshModel(ui);
                        ui.status.setTextColor(ui.secondary);
                        ui.status.setText("已切换服务商，请填写 Key 后测试连接");
                    } else {
                        ui.url.requestFocus();
                        ui.url.setSelection(ui.url.getText().length());
                    }
                })
                .negative("取消", null).show();
    }

    private static void testConnection(Ui ui, TextView button, Runnable then) {
        flushNow(ui);
        String baseUrl = ui.draft.url;
        String apiKey = ui.draft.key;
        button.setEnabled(false);
        button.setText("测试中…");
        ui.status.setTextColor(ui.secondary);
        ui.status.setText("正在连接…");
        new Thread(() -> {
            String error = null;
            List<String> models = null;
            try { models = AiClient.listModels(baseUrl, apiKey); }
            catch (Throwable throwable) { error = throwable.getMessage() == null ? throwable.toString() : throwable.getMessage(); }
            final List<String> fetched = models;
            final String message = error;
            ui.activity.runOnUiThread(() -> {
                if (ui.activity.isFinishing() || ui.activity.isDestroyed()) return;
                button.setEnabled(true);
                button.setText("测试连接");
                if (message != null) {
                    ui.status.setTextColor(SettingsStyle.RED);
                    ui.status.setText("● 连接失败：" + message);
                    return;
                }
                ui.draft.models = new ArrayList<>(fetched);
                if (ui.draft.model.isEmpty()) ui.draft.model = fetched.get(0);
                String saveError = ui.draft.save(ui.activity);
                if (saveError != null) Toast.makeText(ui.activity, saveError, Toast.LENGTH_SHORT).show();
                ui.status.setTextColor(SettingsStyle.GREEN);
                ui.status.setText("● 连接正常 · 获取到 " + fetched.size() + " 个模型");
                refreshModel(ui);
                XposedBridge.log("FQHook+AI: 测试连接成功，模型数=" + fetched.size());
                if (then != null) then.run();
            });
        }, "FQ-ai-models").start();
    }

    private static void pickModel(Ui ui, TextView testButton) {
        if (ui.draft.models.isEmpty()) {
            new SettingsDialog.Builder(ui.activity, ui.dark, ui.primary, ui.secondary)
                    .title("默认模型")
                    .message("还没有获取模型列表。可以先测试连接自动获取，也可以手动输入模型名。")
                    .neutral("手动输入", dialog -> {
                        manualModel(ui);
                        return true;
                    })
                    .positive("测试并获取", dialog -> {
                        testConnection(ui, testButton, () -> pickModel(ui, testButton));
                        return true;
                    })
                    .negative("取消", null).show();
            return;
        }
        LinearLayout box = new LinearLayout(ui.activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(ui.activity, 4), 0, dp(ui.activity, 4));
        EditText search = inputField(ui, "搜索模型", null);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, -2);
        searchParams.setMargins(dp(ui.activity, 20), 0, dp(ui.activity, 16), 0);
        box.addView(search, searchParams);
        LinearLayout rows = new LinearLayout(ui.activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        box.addView(rows, new LinearLayout.LayoutParams(-1, -2));
        Dialog[] shownDialog = new Dialog[1];
        List<String> ids = new ArrayList<>();
        Runnable filter = () -> {
            String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            ids.clear();
            rows.removeAllViews();
            for (String model : ui.draft.models) {
                if (!q.isEmpty() && !model.toLowerCase(Locale.ROOT).contains(q)) continue;
                if (!ids.isEmpty()) rows.addView(SettingsStyle.divider(ui.activity, ui.dark, 20, 16));
                SettingsDialog.Row row = new SettingsDialog.Row(ui.activity, ui.dark, ui.primary, model, false);
                row.control.setChecked(model.equals(ui.draft.model));
                row.layout.setOnClickListener(view -> {
                    ui.draft.model = model;
                    String error = ui.draft.save(ui.activity);
                    if (error != null) Toast.makeText(ui.activity, error, Toast.LENGTH_SHORT).show();
                    refreshModel(ui);
                    if (shownDialog[0] != null) shownDialog[0].dismiss();
                });
                rows.addView(row.layout, new LinearLayout.LayoutParams(-1, -2));
                ids.add(model);
            }
        };
        filter.run();
        search.addTextChangedListener(watcher(filter));
        shownDialog[0] = new SettingsDialog.Builder(ui.activity, ui.dark, ui.primary, ui.secondary)
                .title("默认模型（" + ui.draft.models.size() + " 个）").view(box).keyboard(true)
                .neutral("手动输入", dialog -> {
                    manualModel(ui);
                    return true;
                })
                .negative("取消", null).show();
    }

    private static void manualModel(Ui ui) {
        EditText input = inputField(ui, "模型名，例如 deepseek-chat", ui.draft.model);
        input.requestFocus();
        LinearLayout box = new LinearLayout(ui.activity);
        box.setPadding(dp(ui.activity, 20), dp(ui.activity, 4), dp(ui.activity, 16), dp(ui.activity, 4));
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));
        new SettingsDialog.Builder(ui.activity, ui.dark, ui.primary, ui.secondary)
                .title("手动输入模型").view(box).keyboard(true)
                .negative("取消", null)
                .positive("确定", dialog -> {
                    ui.draft.model = input.getText().toString().trim();
                    String error = ui.draft.save(ui.activity);
                    if (error != null) Toast.makeText(ui.activity, error, Toast.LENGTH_SHORT).show();
                    refreshModel(ui);
                    return true;
                }).show();
    }

    /** 弹窗内的输入框：与分段控件同一套半透明圆角底。 */
    private static EditText inputField(Ui ui, String hint, String value) {
        EditText field = new EditText(ui.activity);
        field.setSingleLine(true);
        field.setHint(hint);
        if (value != null) field.setText(value);
        field.setTextSize(15);
        field.setTextColor(ui.primary);
        field.setHintTextColor(ui.secondary);
        field.setPadding(dp(ui.activity, 12), dp(ui.activity, 8), dp(ui.activity, 12), dp(ui.activity, 8));
        field.setBackground(SettingsStyle.rounded(ui.activity, SettingsStyle.fieldFill(ui.dark), 8));
        return field;
    }

    private static View segmented(Ui ui) {
        LinearLayout seg = new LinearLayout(ui.activity);
        seg.setPadding(dp(ui.activity, 2), dp(ui.activity, 2), dp(ui.activity, 2), dp(ui.activity, 2));
        seg.setBackground(SettingsStyle.rounded(ui.activity, SettingsStyle.fieldFill(ui.dark), 8));
        for (int i = 0; i < AiSettings.EFFORTS.length; i++) {
            final String effort = AiSettings.EFFORTS[i];
            TextView item = text(ui.activity, AiSettings.EFFORT_LABELS[i], 13, ui.primary);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(ui.activity, 12), dp(ui.activity, 4), dp(ui.activity, 12), dp(ui.activity, 4));
            item.setTag(effort);
            item.setContentDescription("思考等级" + AiSettings.EFFORT_LABELS[i]);
            item.setOnClickListener(v -> {
                ui.draft.effort = effort;
                String error = ui.draft.save(ui.activity);
                if (error != null) Toast.makeText(ui.activity, error, Toast.LENGTH_SHORT).show();
                refreshEffort(ui);
            });
            seg.addView(item);
            ui.effortItems.add(item);
        }
        return seg;
    }

    // ---- 刷新 ----
    private static void refreshProvider(Ui ui) {
        int index = providerIndex(ui.draft.url);
        ui.providerValue.setText((index >= 0 ? PROVIDERS[index][0] : ui.draft.url.trim().isEmpty() ? "未选择" : "自定义") + "  ›");
    }

    private static void refreshModel(Ui ui) {
        String model = ui.draft.model.isEmpty() ? "未选择" : ui.draft.model;
        ui.modelValue.setText(model + "  ›");
    }

    private static void refreshEffort(Ui ui) {
        for (TextView item : ui.effortItems) {
            boolean on = item.getTag().equals(ui.draft.effort);
            item.setBackground(SettingsStyle.ripple(ui.activity, ui.dark,
                    on ? SettingsStyle.surface(ui.dark) : Color.TRANSPARENT, 6));
            item.setTextColor(on ? SettingsStyle.ACCENT : ui.primary);
            item.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private static void refreshMax(Ui ui) {
        ui.maxLabel.setText("单次最多 " + ui.draft.max + " 章");
    }

    private static void initialStatus(Ui ui) {
        ui.status.setTextColor(ui.secondary);
        if (ui.draft.url.isEmpty() || ui.draft.key.isEmpty()) ui.status.setText("填写地址和 Key 后测试连接");
        else if (ui.draft.models.isEmpty()) ui.status.setText("未测试");
        else ui.status.setText("未测试 · 已保存 " + ui.draft.models.size() + " 个模型");
    }

    private static int providerIndex(String url) {
        String normalized = url == null ? "" : url.trim();
        while (normalized.endsWith("/")) normalized = normalized.substring(0, normalized.length() - 1);
        for (int i = 0; i < PROVIDERS.length; i++) if (PROVIDERS[i][1].equalsIgnoreCase(normalized)) return i;
        return -1;
    }

    // ---- 样式 ----
    private static LinearLayout card(Ui ui, LinearLayout body, boolean captioned) {
        LinearLayout card = new LinearLayout(ui.activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(ui.activity, 16), dp(ui.activity, 4), dp(ui.activity, 16), dp(ui.activity, 4));
        // 裁剪到卡片圆角，子行的按压水波纹不会溢出。
        card.setBackground(SettingsStyle.rounded(ui.activity, SettingsStyle.cardFill(ui.dark), 12));
        card.setClipToOutline(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(ui.activity, captioned ? 6 : 12);
        body.addView(card, params);
        return card;
    }

    private static void caption(Ui ui, LinearLayout body, String value) {
        TextView caption = text(ui.activity, value, 13, ui.secondary);
        caption.setPadding(dp(ui.activity, 4), dp(ui.activity, 18), 0, 0);
        body.addView(caption);
    }

    private static LinearLayout row(Ui ui) {
        LinearLayout row = new LinearLayout(ui.activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(ui.activity, 52));
        return row;
    }

    private static void addRow(Ui ui, LinearLayout card, View row) {
        if (card.getChildCount() > 0) card.addView(SettingsStyle.divider(ui.activity, ui.dark, 0, 0));
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private static LinearLayout fieldBox(Ui ui, String title) {
        LinearLayout box = new LinearLayout(ui.activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(ui.activity, 10), 0, dp(ui.activity, 8));
        box.addView(text(ui.activity, title, 13, ui.secondary));
        return box;
    }

    private static EditText field(Ui ui, String value, String hint, int inputType) {
        EditText field = new EditText(ui.activity);
        field.setBackground(null);
        field.setPadding(0, dp(ui.activity, 4), 0, dp(ui.activity, 2));
        field.setSingleLine(true);
        field.setInputType(inputType);
        field.setTextSize(15);
        field.setTextColor(ui.primary);
        field.setHintTextColor(ui.secondary);
        field.setHint(hint);
        field.setText(value);
        return field;
    }

    private static TextView label(Ui ui, String value) {
        TextView label = text(ui.activity, value, 15, ui.primary);
        label.setPadding(0, dp(ui.activity, 12), dp(ui.activity, 12), dp(ui.activity, 12));
        return label;
    }

    private static TextView value(Ui ui, String value) {
        TextView view = text(ui.activity, value, 14, ui.secondary);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        return view;
    }

    private static TextView pill(Ui ui, String value, boolean filled) {
        return SettingsStyle.pill(ui.activity, value, filled, ui.primary, ui.dark, 13, 14, 6);
    }

    private static TextWatcher watcher(Runnable action) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) { action.run(); }
        };
    }

    private static TextView text(Activity activity, String value, int size, int color) {
        return SettingsStyle.text(activity, value, size, color);
    }

    private static int dp(Activity activity, int value) {
        return SettingsStyle.dp(activity, value);
    }
}
