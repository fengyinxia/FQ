package com.fuck.fanqie.ai;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.fuck.fanqie.HookTargets;
import com.fuck.fanqie.cache.CachedTargets;
import com.fuck.fanqie.hooks.BaseHook;
import com.fuck.fanqie.hooks.download.DownloadContentProcessor;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 阅读器封面页可见时，在 ReaderActivity 内容区叠加"AI 解读"悬浮按钮；翻离封面即隐藏。
 * 不改封面内部布局，避免与宿主固定高度的空间分配冲突。
 */
public final class AiCoverHooks extends BaseHook {
    private static final String TAG_BUTTON = "fq_ai_cover_button";
    private final CachedTargets cachedTargets;
    private final ChapterSource source;
    private Method nightMode;

    public AiCoverHooks(CachedTargets cachedTargets, ClassLoader hostClassLoader) {
        super(hostClassLoader);
        this.cachedTargets = cachedTargets;
        this.source = new ChapterSource(new DownloadContentProcessor(cachedTargets, hostClassLoader));
    }

    @Override
    public void apply() {
        try {
            Method visible = cachedTargets.method(HookTargets.KEY_COVER_LINE_VISIBLE_METHOD);
            Method invisible = cachedTargets.method(HookTargets.KEY_COVER_LINE_INVISIBLE_METHOD);
            if (visible == null || invisible == null || visible.getDeclaringClass() != invisible.getDeclaringClass()
                    || visible.getParameterTypes().length != 0 || invisible.getParameterTypes().length != 0) {
                XposedBridge.log("FQHook+AI: 封面可见性目标缺失或不兼容，AI 入口未安装");
                return;
            }
            Class<?> line = visible.getDeclaringClass();
            final Field activityField = uniqueField(line, Activity.class);
            final Field modelField = uniqueField(line, "com.dragon.read.reader.bookcover.c");
            if (activityField == null || modelField == null) {
                XposedBridge.log("FQHook+AI: 封面行缺少 Activity/封面模型字段，AI 入口未安装");
                return;
            }
            final Field infoField = uniqueField(modelField.getType(), "com.dragon.read.reader.bookcover.BookCoverInfo");
            if (infoField == null) {
                XposedBridge.log("FQHook+AI: 封面模型缺少 BookCoverInfo 字段，AI 入口未安装");
                return;
            }
            nightMode = cachedTargets.method(HookTargets.KEY_SKIN_NIGHT_METHOD);
            XposedBridge.hookMethod(visible, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable()) return;
                    try {
                        Activity activity = (Activity) activityField.get(param.thisObject);
                        Object model = modelField.get(param.thisObject);
                        Object info = model == null ? null : infoField.get(model);
                        String bookId = info == null ? null : string(info, "bookId");
                        if (activity == null || bookId == null || bookId.isEmpty()) return;
                        String bookName = string(info, "bookName");
                        activity.runOnUiThread(() -> showButton(activity, bookId, bookName));
                    } catch (Throwable error) {
                        XposedBridge.log("FQHook+AI: 显示 AI 入口失败: " + error);
                    }
                }
            });
            XposedBridge.hookMethod(invisible, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Activity activity = (Activity) activityField.get(param.thisObject);
                        if (activity != null) activity.runOnUiThread(() -> hideButton(activity));
                    } catch (Throwable error) {
                        XposedBridge.log("FQHook+AI: 隐藏 AI 入口失败: " + error);
                    }
                }
            });
            XposedBridge.log("FQHook+AI: 已安装封面 AI 入口: " + visible + " / " + invisible);
        } catch (Throwable error) {
            XposedBridge.log("FQHook+AI: 安装封面 AI 入口失败: " + error);
        }
    }

    private void showButton(Activity activity, String bookId, String bookName) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        // 开关即时读取：设置页保存后无需重启，下次翻到封面即生效。
        if (!AiSettings.load(activity).enabled) {
            hideButton(activity);
            return;
        }
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (!(content instanceof FrameLayout)) return;
        View existing = content.findViewWithTag(TAG_BUTTON);
        TextView button;
        if (existing instanceof TextView) {
            button = (TextView) existing;
        } else {
            button = new TextView(activity);
            button.setTag(TAG_BUTTON);
            button.setText("AI 解读");
            button.setTextSize(14);
            button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            button.setTextColor(Color.WHITE);
            button.setGravity(Gravity.CENTER);
            button.setContentDescription("AI 解读本书");
            int padH = dp(activity, 16);
            button.setPadding(padH, 0, padH, 0);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(0xE6FF6A3D);
            shape.setCornerRadius(dp(activity, 20));
            button.setBackground(shape);
            button.setElevation(dp(activity, 6));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, dp(activity, 40),
                    Gravity.END | Gravity.BOTTOM);
            lp.rightMargin = dp(activity, 16);
            // 避开封面底部"开始阅读"提示和系统导航栏。
            lp.bottomMargin = dp(activity, 120);
            content.addView(button, lp);
        }
        button.setOnClickListener(v -> new AiPanel(activity, bookId, bookName, source, isDark(activity)).show());
        button.setVisibility(View.VISIBLE);
        button.bringToFront();
    }

    private static void hideButton(Activity activity) {
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        View button = content.findViewWithTag(TAG_BUTTON);
        if (button != null) button.setVisibility(View.GONE);
    }

    private boolean isDark(Activity activity) {
        if (nightMode != null) {
            try { return Boolean.TRUE.equals(nightMode.invoke(null)); }
            catch (ReflectiveOperationException ignored) { /* 回退到系统夜间模式 */ }
        }
        return (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private static Field uniqueField(Class<?> owner, Class<?> type) {
        Field found = null;
        for (Field field : owner.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || !type.isAssignableFrom(field.getType())) continue;
            if (found != null) return null;
            found = field;
        }
        if (found != null) found.setAccessible(true);
        return found;
    }

    private static Field uniqueField(Class<?> owner, String typeName) {
        Field found = null;
        for (Field field : owner.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || !typeName.equals(field.getType().getName())) continue;
            if (found != null) return null;
            found = field;
        }
        if (found != null) found.setAccessible(true);
        return found;
    }

    private static String string(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            Object value = field.get(target);
            return value instanceof String ? (String) value : null;
        } catch (ReflectiveOperationException error) {
            return null;
        }
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
