package com.fuck.fanqie.hooks;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 插件设置统一弹窗：与设置页同一套圆角、字号和橙色强调，纯代码绘制，不依赖模块资源或宿主类。
 * 按钮回调返回 true 表示点击后关闭弹窗，返回 false 保持打开（用于校验失败）。
 */
final class SettingsDialog {
    interface Click {
        /** 返回 true 关闭弹窗，false 保持打开。 */
        boolean onClick(Dialog dialog);
    }

    interface Pick {
        void onPick(Dialog dialog, int which);
    }

    private SettingsDialog() {
    }

    /** 内容区超过上限高度后滚动，弹窗不会占满整屏。 */
    static final class CappedScrollView extends ScrollView {
        private final int maxHeight;

        CappedScrollView(Context context, int maxHeight) {
            super(context);
            this.maxHeight = maxHeight;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int limit = maxHeight;
            if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
                limit = Math.min(limit, MeasureSpec.getSize(heightSpec));
            }
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(Math.max(0, limit), MeasureSpec.AT_MOST));
        }
    }

    /** 自定义内容区的滚动容器，上限高度与内置列表一致。 */
    static ScrollView scrolling(Activity activity, View content) {
        ScrollView scroll = new CappedScrollView(activity, Math.round(
                activity.getResources().getDisplayMetrics().heightPixels * 0.5f));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        return scroll;
    }

    /** 多选/单选行：左侧文字，右侧复选框或单选按钮。 */
    static final class Row {
        final LinearLayout layout;
        final CompoundButton control;

        Row(Activity activity, boolean dark, int primary, String label, boolean multi) {
            layout = new LinearLayout(activity);
            layout.setGravity(Gravity.CENTER_VERTICAL);
            layout.setMinimumHeight(SettingsStyle.dp(activity, 52));
            layout.setPadding(SettingsStyle.dp(activity, 20), SettingsStyle.dp(activity, 8),
                    SettingsStyle.dp(activity, 16), SettingsStyle.dp(activity, 8));
            SettingsStyle.ripple(layout, dark);
            TextView text = SettingsStyle.text(activity, label, 15, primary);
            text.setPadding(0, 0, SettingsStyle.dp(activity, 12), 0);
            layout.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
            control = multi ? new CheckBox(activity) : new RadioButton(activity);
            control.setPadding(0, 0, 0, 0);
            control.setContentDescription(label);
            SettingsStyle.tintCheck(control, dark);
            layout.addView(control, new LinearLayout.LayoutParams(-2, -2));
        }
    }

    static final class Builder {
        private final Activity activity;
        private final boolean dark;
        private final int primary;
        private final int secondary;
        private String title;
        private String message;
        private String positive;
        private String negative;
        private String neutral;
        private Click onPositive;
        private Click onNegative;
        private Click onNeutral;
        private boolean cancelable = true;
        private boolean keyboard;
        private Runnable onDismiss;
        private View custom;
        private String[] labels;
        private boolean[] checked;
        private boolean multi;
        private Pick onPick;

        Builder(Activity activity, boolean dark, int primary, int secondary) {
            this.activity = activity;
            this.dark = dark;
            this.primary = primary;
            this.secondary = secondary;
        }

        Builder title(String value) {
            title = value;
            return this;
        }

        Builder message(String value) {
            message = value;
            return this;
        }

        /** 多选：勾选状态直接写回 states，保存时读取。 */
        Builder multi(String[] items, boolean[] states) {
            labels = items;
            checked = states;
            multi = true;
            onPick = null;
            return this;
        }

        /** 单选：点选即回调，由调用方决定是否关闭。 */
        Builder single(String[] items, int current, Pick pick) {
            labels = items;
            checked = new boolean[items.length];
            if (current >= 0 && current < items.length) checked[current] = true;
            multi = false;
            onPick = pick;
            return this;
        }

        Builder view(View content) {
            custom = content;
            return this;
        }

        Builder positive(String text, Click click) {
            positive = text;
            onPositive = click;
            return this;
        }

        Builder negative(String text, Click click) {
            negative = text;
            onNegative = click;
            return this;
        }

        Builder neutral(String text, Click click) {
            neutral = text;
            onNeutral = click;
            return this;
        }

        Builder cancelable(boolean value) {
            cancelable = value;
            return this;
        }

        /** 打开时直接弹出键盘（内容含输入框时）。 */
        Builder keyboard(boolean value) {
            keyboard = value;
            return this;
        }

        Builder onDismiss(Runnable value) {
            onDismiss = value;
            return this;
        }

        Dialog show() {
            Dialog dialog = build();
            dialog.show();
            Window window = dialog.getWindow();
            if (window != null) {
                // 沿用扫描弹窗的做法：圆角底 + 裁剪内容，宽度不超过屏幕减去两侧留白。
                window.setBackgroundDrawable(SettingsStyle.rounded(activity, SettingsStyle.surface(dark), 20));
                window.getDecorView().setClipToOutline(true);
                int width = Math.min(SettingsStyle.dp(activity, 320),
                        activity.getResources().getDisplayMetrics().widthPixels - SettingsStyle.dp(activity, 48));
                window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (keyboard) {
                    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
                }
            }
            return dialog;
        }

        private Dialog build() {
            Dialog dialog = new Dialog(activity);
            LinearLayout page = new LinearLayout(activity);
            page.setOrientation(LinearLayout.VERTICAL);
            boolean content = labels != null || custom != null;
            boolean actions = positive != null || negative != null || neutral != null;
            if (title != null) {
                TextView view = SettingsStyle.text(activity, title, 17, primary);
                view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                view.setPadding(SettingsStyle.dp(activity, 20), SettingsStyle.dp(activity, 18),
                        SettingsStyle.dp(activity, 20), SettingsStyle.dp(activity, message == null && !content ? 6 : 8));
                page.addView(view, new LinearLayout.LayoutParams(-1, -2));
            }
            if (message != null) {
                TextView view = SettingsStyle.text(activity, message, 14, secondary);
                view.setLineSpacing(SettingsStyle.dp(activity, 2), 1);
                view.setPadding(SettingsStyle.dp(activity, 20), SettingsStyle.dp(activity, 4),
                        SettingsStyle.dp(activity, 20), SettingsStyle.dp(activity, content || actions ? 8 : 4));
                page.addView(view, new LinearLayout.LayoutParams(-1, -2));
            }
            if (labels != null) {
                LinearLayout rows = new LinearLayout(activity);
                rows.setOrientation(LinearLayout.VERTICAL);
                List<Row> list = new ArrayList<>();
                for (int i = 0; i < labels.length; i++) {
                    final int index = i;
                    if (i > 0) rows.addView(SettingsStyle.divider(activity, dark, 20, 16));
                    Row row = new Row(activity, dark, primary, labels[i], multi);
                    row.control.setChecked(checked[i]);
                    row.control.setOnCheckedChangeListener((button, value) -> checked[index] = value);
                    row.layout.setOnClickListener(view -> {
                        if (multi) row.control.toggle();
                        else pick(dialog, list, index);
                    });
                    rows.addView(row.layout, new LinearLayout.LayoutParams(-1, -2));
                    list.add(row);
                }
                page.addView(scrolling(activity, rows), new LinearLayout.LayoutParams(-1, -2));
            } else if (custom != null) {
                page.addView(custom instanceof ScrollView ? custom : scrolling(activity, custom),
                        new LinearLayout.LayoutParams(-1, -2));
            }
            if (actions) {
                LinearLayout bar = new LinearLayout(activity);
                bar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                bar.setPadding(SettingsStyle.dp(activity, 16), SettingsStyle.dp(activity, 8),
                        SettingsStyle.dp(activity, 20), SettingsStyle.dp(activity, 16));
                if (neutral != null) bar.addView(button(dialog, neutral, false, onNeutral));
                if (negative != null) bar.addView(button(dialog, negative, false, onNegative));
                if (positive != null) bar.addView(button(dialog, positive, true, onPositive));
                page.addView(bar, new LinearLayout.LayoutParams(-1, -2));
            }
            dialog.setContentView(page);
            dialog.setCancelable(cancelable);
            dialog.setCanceledOnTouchOutside(cancelable);
            if (onDismiss != null) dialog.setOnDismissListener(ignored -> onDismiss.run());
            return dialog;
        }

        private void pick(Dialog dialog, List<Row> rows, int index) {
            for (int i = 0; i < rows.size(); i++) rows.get(i).control.setChecked(i == index);
            if (onPick != null) onPick.onPick(dialog, index);
        }

        private TextView button(Dialog dialog, String text, boolean filled, Click click) {
            TextView pill = SettingsStyle.pill(activity, text, filled, primary, dark, 14, 16, 8);
            pill.setContentDescription(text);
            pill.setOnClickListener(view -> {
                if (click == null || click.onClick(dialog)) dialog.dismiss();
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.leftMargin = SettingsStyle.dp(activity, 8);
            pill.setLayoutParams(params);
            return pill;
        }
    }
}
