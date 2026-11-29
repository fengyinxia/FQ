package com.fuck.fanqie.hooks;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Switch;
import android.widget.Toast;

import com.fuck.fanqie.BuildConfig;
import com.fuck.fanqie.PluginSettings;
import com.fuck.fanqie.DynamicItems;

import java.util.List;
import java.util.Set;
import java.util.HashSet;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** 宿主内单页设置；多选使用选择框，保存配置与运行配置分离。 */
final class PluginSettingsPage {
    static final String EXTRA_PAGE = "com.fuck.fanqie.extra.PLUGIN_SETTINGS_PAGE";
    private static Method nightMode;
    private static boolean lifecycleInstalled;
    private static final Map<Activity, Boolean> pageThemes = Collections.synchronizedMap(new java.util.WeakHashMap<Activity, Boolean>());

    private PluginSettingsPage() {
    }

    static boolean install(Method create, Method night, Method change) {
        nightMode = night;
        if (change != null) {
            XposedBridge.hookMethod(change, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable()) return;
                    Activity[] pages;
                    synchronized (pageThemes) { pages = pageThemes.keySet().toArray(new Activity[0]); }
                    for (Activity page : pages) page.runOnUiThread(() -> refreshTheme(page));
                }
            });
        }
        if (create == null || Modifier.isStatic(create.getModifiers())
                || !Activity.class.isAssignableFrom(create.getDeclaringClass())
                || create.getReturnType() != void.class
                || create.getParameterTypes().length != 1
                || create.getParameterTypes()[0] != android.os.Bundle.class) {
            XposedBridge.log("FQHook+Settings: 页面承载目标缺失或不兼容，跳过入口");
            return false;
        }
        XposedBridge.hookMethod(create, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable()) {
                    return;
                }
                Activity activity = (Activity) param.thisObject;
                if (!isPluginPage(activity) || activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                // 保留原 onCreate 初始化及生命周期，避免跳过 super 或留下未初始化宿主字段。
                // 只替换带独立标记的新实例；原设置列表仍保留在任务栈下一层。
                try {
                    installLifecycle(activity.getApplication());
                    render(activity);
                } catch (Throwable throwable) {
                    HookUtils.logError("FQHook+Settings: 设置页面创建失败: ", throwable);
                    activity.finish();
                }
            }
        });
        XposedBridge.log("FQHook+Settings: 已安装独立页面承载: " + create);
        return true;
    }

    static void open(Activity activity, Method create) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            activity.runOnUiThread(() -> open(activity, create));
            return;
        }
        if (activity.isFinishing() || activity.isDestroyed() || isPluginPage(activity)
                || !activity.hasWindowFocus()) {
            return;
        }
        try {
            Intent intent = new Intent(activity, create.getDeclaringClass());
            intent.putExtra(EXTRA_PAGE, true);
            activity.startActivity(intent);
        } catch (Throwable throwable) {
            HookUtils.logError("FQHook+Settings: 打开设置页面失败: ", throwable);
        }
    }

    private static boolean isPluginPage(Activity activity) {
        Intent intent = activity.getIntent();
        return intent != null && intent.getBooleanExtra(EXTRA_PAGE, false);
    }

    static boolean isDark(Activity activity) {
        if (nightMode != null) {
            try { return Boolean.TRUE.equals(nightMode.invoke(null)); }
            catch (ReflectiveOperationException error) { HookUtils.logError("FQHook+Settings: 宿主主题读取失败: ", error); }
        }
        return (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static void installLifecycle(android.app.Application application) {
        if (lifecycleInstalled) return;
        lifecycleInstalled = true;
        application.registerActivityLifecycleCallbacks(new android.app.Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity activity) {
                refreshTheme(activity);
                refreshAiSummary(activity);
            }
            @Override public void onActivityDestroyed(Activity activity) { pageThemes.remove(activity); }
            @Override public void onActivityCreated(Activity activity, android.os.Bundle state) { }
            @Override public void onActivityStarted(Activity activity) { }
            @Override public void onActivityPaused(Activity activity) {
                if (isPluginPage(activity) && AiSettingsPage.isAiPage(activity)) AiSettingsPage.flush(activity);
            }
            @Override public void onActivityStopped(Activity activity) { }
            @Override public void onActivitySaveInstanceState(Activity activity, android.os.Bundle state) { }
        });
    }

    private static void refreshTheme(Activity activity) {
        Boolean old = pageThemes.get(activity);
        if (old == null || !isPluginPage(activity) || activity.isFinishing() || activity.isDestroyed()
                || old == isDark(activity)) return;
        try {
            View content = activity.findViewById(android.R.id.content);
            ScrollView scroll = findScroll(content);
            int position = scroll == null ? 0 : scroll.getScrollY();
            render(activity);
            ScrollView next = findScroll(activity.findViewById(android.R.id.content));
            if (next != null) next.post(() -> next.scrollTo(0, position));
        } catch (Throwable error) { HookUtils.logError("FQHook+Settings: 主题刷新失败: ", error); }
    }

    private static ScrollView findScroll(View view) {
        if (view instanceof ScrollView) return (ScrollView) view;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                ScrollView result = findScroll(group.getChildAt(i));
                if (result != null) return result;
            }
        }
        return null;
    }

    private static void render(Activity activity) {
        boolean dark = isDark(activity);
        // 只调整带模块标记的独立SettingsActivity，不改宿主全局Theme或夜间配置。
        // 原生弹窗、Switch及底栏编辑器也从此Activity继承一致主题。
        activity.setTheme(dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        pageThemes.put(activity, dark);
        XposedBridge.log("FQHook+Settings: 设置页主题=" + (dark ? "dark" : "light"));
        int background = themeColor(activity, android.R.attr.colorBackground,
                dark ? Color.rgb(24, 24, 24) : Color.rgb(250, 250, 250));
        int primary = themeColor(activity, android.R.attr.textColorPrimary, dark ? Color.WHITE : Color.BLACK);
        int secondary = themeColor(activity, android.R.attr.textColorSecondary,
                dark ? Color.LTGRAY : Color.DKGRAY);

        if (AiSettingsPage.isAiPage(activity)) {
            activity.setContentView(AiSettingsPage.build(activity, dark, background, primary, secondary));
            activity.setTitle("封面页 AI 解读");
            XposedBridge.log("FQHook+AI: 已打开 AI 设置页面");
            return;
        }

        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(background);
        page.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        // 使用原 Activity 的内容区与系统栏适配，不覆盖 decor 或添加独立 Window。
        page.setFitsSystemWindows(true);

        LinearLayout toolbar = new LinearLayout(activity);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text(activity, "‹", 32, primary);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("返回番茄设置");
        back.setOnClickListener(view -> activity.finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(activity, 56), -1));
        TextView title = text(activity, "FQ 插件设置", 20, primary);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        // 工具栏按钮沿用 AI 页的胶囊样式。
        TextView restart = SettingsStyle.pill(activity, "重启", false, primary, dark, 13, 14, 6);
        restart.setContentDescription("重启宿主");
        restart.setOnClickListener(view -> new SettingsDialog.Builder(activity, dark, primary, secondary)
                .title("重启番茄？")
                .message("将关闭当前页面并应用已保存设置。")
                .negative("取消", null)
                .positive("重启", dialog -> {
                    restartHost(activity, restart);
                    return true;
                }).show());
        LinearLayout.LayoutParams restartParams = new LinearLayout.LayoutParams(-2, -2);
        restartParams.rightMargin = dp(activity, 12);
        toolbar.addView(restart, restartParams);
        page.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(activity, 56)));

        View divider = new View(activity);
        divider.setBackgroundColor(SettingsStyle.toolbarDivider(dark));
        page.addView(divider, new LinearLayout.LayoutParams(-1, dp(activity, 1)));

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 24));
        TextView status = text(activity, "", 13, secondary);
        status.setPadding(0, dp(activity, 4), 0, dp(activity, 12));
        body.addView(status, new LinearLayout.LayoutParams(-1, -2));
        updateStatus(status);
        for (String group : new String[]{"内容屏蔽", "UI 净化", "拓展"}) {
            addText(activity, body, group, 17, primary);
            LinearLayout card = card(activity, body, dark);
            for (PluginSettings.Option option : PluginSettings.OPTIONS) {
                if (group.equals(option.group)) setting(activity, card, option, status, primary, secondary, dark);
            }
        }
        addText(activity, body, "AI 解读", 17, primary);
        LinearLayout aiCard = card(activity, body, dark);
        aiSetting(activity, aiCard, primary, secondary, dark);
        addText(activity, body, "FQ " + BuildConfig.VERSION_NAME, 13, secondary);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        activity.setContentView(page);
        activity.setTitle("FQ 插件设置");
        XposedBridge.log("FQHook+Settings: 已打开功能设置页面");
    }

    static void restartHost(Activity activity, View button) {
        if (!button.isEnabled()) return;
        android.os.Handler handler = new android.os.Handler(Looper.getMainLooper());
        boolean[] pending = {true};
        Runnable timeout = () -> {
            if (!pending[0]) return;
            pending[0] = false;
            button.setEnabled(true);
            if (!activity.isDestroyed() && !activity.isFinishing() && activity.hasWindowFocus()) {
                Toast.makeText(activity, "重启未完成，请重试", Toast.LENGTH_SHORT).show();
            }
        };
        try {
            if (!DynamicItems.flushPending()) {
                XposedBridge.log("FQHook+Settings: 目录信息未保存，继续应用已保存设置");
                Toast.makeText(activity, "目录信息未保存，继续应用已保存设置", Toast.LENGTH_SHORT).show();
            }
            long deadline = android.os.SystemClock.elapsedRealtime()
                    + com.fuck.fanqie.RestartHostActivity.REQUEST_TIMEOUT_MS;
            android.os.ResultReceiver ready = new android.os.ResultReceiver(handler) {
                @Override protected void onReceiveResult(int result, android.os.Bundle data) {
                    if (result != 1 || !pending[0]) return;
                    if (android.os.SystemClock.elapsedRealtime() >= deadline) { timeout.run(); return; }
                    pending[0] = false;
                    handler.removeCallbacks(timeout);
                    XposedBridge.log("FQHook+Settings: 重启承接页就绪，退出宿主主进程");
                    android.os.Process.killProcess(android.os.Process.myPid());
                }
            };
            Intent intent = new Intent().setClassName("com.fuck.fanqie",
                    "com.fuck.fanqie.RestartHostActivity");
            intent.putExtra("restart_ready", ready);
            android.os.Bundle handshake = new android.os.Bundle();
            handshake.putBinder("host_lifetime", new android.os.Binder());
            handshake.putLong("deadline", deadline);
            intent.putExtra("restart_handshake", handshake);
            button.setEnabled(false);
            activity.startActivityForResult(intent, 0x4651);
            handler.postDelayed(timeout, Math.max(0, deadline - android.os.SystemClock.elapsedRealtime()));
        } catch (Throwable throwable) {
            pending[0] = false;
            handler.removeCallbacks(timeout);
            button.setEnabled(true);
            HookUtils.logError("FQHook+Settings: 重启失败，保留宿主进程: ", throwable);
            Toast.makeText(activity, "重启失败，请手动重启番茄", Toast.LENGTH_SHORT).show();
        }
    }

    private static LinearLayout card(Activity activity, LinearLayout body, boolean dark) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 16), dp(activity, 4), dp(activity, 16), dp(activity, 4));
        // 裁剪到卡片圆角，子行的按压水波纹不会溢出。
        card.setBackground(SettingsStyle.rounded(activity, SettingsStyle.cardFill(dark), 12));
        card.setClipToOutline(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(activity, 12);
        body.addView(card, params);
        return card;
    }

    private static void updateStatus(TextView status) {
        status.setText(PluginSettings.pending() ? "已保存，重启番茄后生效" : "修改后重启番茄生效");
    }

    private static void setting(Activity activity, LinearLayout card, PluginSettings.Option option,
                                TextView status, int primary, int secondary, boolean dark) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(activity, 56));
        TextView label = text(activity, option.title, 15, primary);
        label.setPadding(0, dp(activity, 12), dp(activity, 12), dp(activity, 12));
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        Map<String, Boolean> saved = PluginSettings.saved();
        if (option.navigation()) {
            TextView summary = text(activity, NavigationEditor.summary(), 13, secondary);
            summary.setTag("fq_nav_" + option.key);
            row.addView(summary, new LinearLayout.LayoutParams(-2, -2));
            row.setFocusable(true);
            row.setContentDescription(option.title);
            row.setOnClickListener(view -> NavigationEditor.open(activity, dark, primary, secondary, () -> {
                summary.setText(NavigationEditor.summary());
                updateStatus(status);
            }));
            SettingsStyle.ripple(row, dark);
        } else if (option.dynamic()) {
            TextView summary = text(activity, dynamicSummary(option), 13, secondary);
            row.addView(summary, new LinearLayout.LayoutParams(-2, -2));
            row.setFocusable(true);
            row.setContentDescription(option.title);
            row.setOnClickListener(view -> showDynamic(activity, option, summary, status, dark, primary, secondary));
            SettingsStyle.ripple(row, dark);
        } else if (option.multiple()) {
            TextView summary = text(activity, summary(option, saved), 13, secondary);
            row.addView(summary, new LinearLayout.LayoutParams(-2, -2));
            row.setFocusable(true);
            row.setContentDescription(option.title);
            row.setOnClickListener(view -> {
                Map<String, Boolean> current = PluginSettings.saved();
                boolean[] selected = new boolean[option.keys.length];
                for (int i = 0; i < selected.length; i++) selected[i] = current.get(option.keys[i]);
                new SettingsDialog.Builder(activity, dark, primary, secondary)
                        .title(option.title)
                        .multi(option.labels, selected)
                        .negative("取消", null)
                        .positive("保存", dialog -> {
                            Map<String, Boolean> changes = new HashMap<>();
                            for (int i = 0; i < selected.length; i++) changes.put(option.keys[i], selected[i]);
                            if (save(activity, changes)) {
                                summary.setText(summary(option, PluginSettings.saved()));
                                updateStatus(status);
                            }
                            return true;
                        }).show();
            });
            SettingsStyle.ripple(row, dark);
        } else {
            Switch control = new Switch(activity);
            control.setContentDescription(option.title);
            control.setChecked(saved.get(option.key));
            final boolean[] reverting = {false};
            control.setOnCheckedChangeListener((button, checked) -> {
                if (reverting[0]) return;
                if (!save(activity, Collections.singletonMap(option.key, checked))) {
                    reverting[0] = true;
                    button.setChecked(!checked);
                    reverting[0] = false;
                }
                updateStatus(status);
            });
            SettingsStyle.tintSwitch(control, dark);
            row.addView(control, new LinearLayout.LayoutParams(-2, -2));
        }
        addRow(activity, card, row, dark);
    }

    /** 分隔线只加在行与行之间，卡片底部不留悬空线。 */
    private static void addRow(Activity activity, LinearLayout card, View row, boolean dark) {
        if (card.getChildCount() > 0) card.addView(SettingsStyle.divider(activity, dark, 0, 0));
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private static final String AI_SUMMARY_TAG = "fq_ai_summary";

    /** AI 配置在独立设置页即时保存（下次翻到封面读取），不计入"重启后生效"的插件开关。 */
    private static void aiSetting(Activity activity, LinearLayout card, int primary, int secondary, boolean dark) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(activity, 56));
        TextView label = text(activity, "封面页 AI 解读", 15, primary);
        label.setPadding(0, dp(activity, 12), dp(activity, 12), dp(activity, 12));
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        TextView summary = text(activity, AiSettingsPage.summary(activity), 13, secondary);
        summary.setTag(AI_SUMMARY_TAG);
        row.addView(summary, new LinearLayout.LayoutParams(-2, -2));
        row.setFocusable(true);
        row.setContentDescription("封面页 AI 解读");
        row.setOnClickListener(view -> AiSettingsPage.open(activity));
        SettingsStyle.ripple(row, dark);
        addRow(activity, card, row, dark);
    }

    /** 从 AI 设置页返回时刷新摘要。 */
    private static void refreshAiSummary(Activity activity) {
        if (!isPluginPage(activity) || AiSettingsPage.isAiPage(activity)) return;
        View content = activity.findViewById(android.R.id.content);
        View summary = content == null ? null : content.findViewWithTag(AI_SUMMARY_TAG);
        if (summary instanceof TextView) ((TextView) summary).setText(AiSettingsPage.summary(activity));
    }
    private static String dynamicSummary(PluginSettings.Option option) {
        List<DynamicItems.Item> items = DynamicItems.list(option.key);
        Map<String, Boolean> saved = PluginSettings.saved();
        int selected = 0;
        for (String key : option.keys) if (saved.get(key)) selected++;
        for (DynamicItems.Item item : items) if (DynamicItems.selected(item)) selected++;
        int total = option.keys.length + items.size();
        return total == 0 ? "暂未发现  ›" : selected + "/" + total + "  ›";
    }

    private static void showDynamic(Activity activity, PluginSettings.Option option, TextView summary, TextView status,
                                     boolean dark, int primary, int secondary) {
        List<DynamicItems.Item> items = DynamicItems.list(option.key);
        if (items.isEmpty() && option.keys.length == 0) {
            new SettingsDialog.Builder(activity, dark, primary, secondary).title(option.title)
                    .message("请浏览" + ("mine".equals(option.key) ? "我的页" : DynamicItems.SEARCH.equals(option.key) ? "搜索结果页" : DynamicItems.BANNERS.equals(option.key) ? "书架，等待 Banner 数据加载" : DynamicItems.POPUPS.equals(option.key) ? "宿主相关页面，等待弹窗申请（所有类型均纳入识别，勾选才拦截）" : "top_tabs".equals(option.key) ? "书城顶部频道" : "书城推荐") + "后重试")
                    .positive("知道了", null).show();
            return;
        }
        int fixedCount = option.keys.length;
        String[] labels = new String[fixedCount + items.size()];
        boolean[] selected = new boolean[labels.length];
        Map<String, Boolean> saved = PluginSettings.saved();
        for (int i = 0; i < fixedCount; i++) {
            labels[i] = option.labels[i];
            selected[i] = saved.get(option.keys[i]);
        }
        for (int i = 0; i < items.size(); i++) {
            labels[fixedCount + i] = items.get(i).display();
            selected[fixedCount + i] = DynamicItems.selected(items.get(i));
        }
        new SettingsDialog.Builder(activity, dark, primary, secondary)
                .title(option.title + " · 勾选屏蔽")
                .multi(labels, selected)
                .negative("取消", null)
                .positive("保存", dialog -> {
                    try {
                        if (fixedCount > 0) {
                            Map<String, Boolean> changes = new HashMap<>();
                            for (int i = 0; i < fixedCount; i++) changes.put(option.keys[i], selected[i]);
                            PluginSettings.save(changes);
                        }
                        Set<String> blocked = new HashSet<>();
                        for (int i = 0; i < items.size(); i++) if (selected[fixedCount + i]) blocked.add(items.get(i).id);
                        if (!items.isEmpty()) DynamicItems.save(option.key, items, blocked);
                        summary.setText(dynamicSummary(option));
                        updateStatus(status);
                        XposedBridge.log("FQHook+Dynamic: 已保存 " + option.key + " 屏蔽选择，数量=" + blocked.size());
                    } catch (Throwable throwable) {
                        HookUtils.logError("FQHook+Dynamic: 选择保存失败: ", throwable);
                        Toast.makeText(activity, "保存失败，请重试", Toast.LENGTH_SHORT).show();
                    }
                    return true;
                }).show();
    }

    private static String summary(PluginSettings.Option option, Map<String, Boolean> values) {
        int count = 0;
        for (String key : option.keys) if (values.get(key)) count++;
        return count + "/" + option.keys.length + "  ›";
    }

    private static boolean save(Activity activity, Map<String, Boolean> changes) {
        try {
            PluginSettings.save(changes);
            XposedBridge.log("FQHook+Settings: 已保存配置，待重启生效: " + changes);
            return true;
        } catch (Throwable throwable) {
            HookUtils.logError("FQHook+Settings: 保存配置失败: ", throwable);
            Toast.makeText(activity, "保存失败，请重试", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private static TextView text(Activity activity, String value, int size, int color) {
        return SettingsStyle.text(activity, value, size, color);
    }

    private static void addText(Activity activity, LinearLayout body, String value, int size, int color) {
        TextView text = text(activity, value, size, color);
        text.setPadding(0, dp(activity, 8), 0, dp(activity, 12));
        text.setLineSpacing(dp(activity, 3), 1);
        body.addView(text, new LinearLayout.LayoutParams(-1, -2));
    }

    private static int themeColor(Activity activity, int attribute, int fallback) {
        TypedValue value = new TypedValue();
        if (activity.getTheme().resolveAttribute(attribute, value, true)) {
            if (value.resourceId != 0) {
                return activity.getResources().getColorStateList(value.resourceId, activity.getTheme()).getDefaultColor();
            }
            if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                return value.data;
            }
        }
        return fallback;
    }

    private static int dp(Activity activity, int value) {
        return SettingsStyle.dp(activity, value);
    }
}
