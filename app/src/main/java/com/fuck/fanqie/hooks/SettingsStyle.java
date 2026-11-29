package com.fuck.fanqie.hooks;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** 设置页、AI 页和弹窗共用的配色与控件样式；纯代码绘制，不依赖模块资源。 */
final class SettingsStyle {
    /** 强调色，沿用 AI 页的橙色。 */
    static final int ACCENT = 0xFFFF6A3D;
    static final int GREEN = 0xFF2E9E5B;
    static final int RED = 0xFFE5484D;

    private SettingsStyle() {
    }

    static int cardFill(boolean dark) { return dark ? 0x12FFFFFF : 0x08000000; }

    static int divider(boolean dark) { return dark ? 0x18FFFFFF : 0x10000000; }

    static int toolbarDivider(boolean dark) { return dark ? 0x33FFFFFF : 0x18000000; }

    /** 弹窗底色、分段控件选中底。 */
    static int surface(boolean dark) { return dark ? 0xFF3A3A3C : Color.WHITE; }

    /** 胶囊按钮底。 */
    static int tonal(boolean dark) { return dark ? 0x26FFFFFF : 0x12000000; }

    /** 分段控件、输入框底。 */
    static int fieldFill(boolean dark) { return dark ? 0x22FFFFFF : 0x0F000000; }

    static int rippleColor(boolean dark) { return dark ? 0x33FFFFFF : 0x1F000000; }

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context context, String value, float size, int color) {
        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        return text;
    }

    static GradientDrawable rounded(Context context, int color, int radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radiusDp));
        return shape;
    }

    /** 水波纹：fill 为空闲时的底色（透明则只有按压反馈），mask 圆角决定波纹范围。 */
    static RippleDrawable ripple(Context context, boolean dark, int fill, int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor(dark)),
                rounded(context, fill, radiusDp), rounded(context, Color.WHITE, radiusDp));
    }

    /** 给可点击的行加按压反馈；父卡片需裁剪圆角，这里用直角遮罩。 */
    static void ripple(View view, boolean dark) {
        view.setBackground(ripple(view.getContext(), dark, Color.TRANSPARENT, 0));
    }

    /** 胶囊按钮：filled 为强调色底白字，否则半透明底主文字色。 */
    static TextView pill(Context context, String value, boolean filled, int primary, boolean dark,
                         float size, int padHDp, int padVDp) {
        int color = filled ? Color.WHITE : primary;
        TextView pill = text(context, value, size, color);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(context, padHDp), dp(context, padVDp), dp(context, padHDp), dp(context, padVDp));
        pill.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{(color & 0x00FFFFFF) | 0x66000000, color}));
        pill.setBackground(ripple(context, dark, filled ? ACCENT : tonal(dark), 16));
        pill.setFocusable(true);
        return pill;
    }

    /** 分隔线，startDp/endDp 为两侧缩进；父容器须为 LinearLayout。 */
    static View divider(Context context, boolean dark, int startDp, int endDp) {
        View divider = new View(context);
        divider.setBackgroundColor(divider(dark));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(context, 1));
        params.setMargins(dp(context, startDp), 0, dp(context, endDp), 0);
        divider.setLayoutParams(params);
        return divider;
    }

    /** 开关选中色改为强调色，未选中保持灰色。 */
    static void tintSwitch(Switch control, boolean dark) {
        control.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{ACCENT, dark ? 0xFFB3B3B3 : 0xFF9E9E9E}));
        control.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{(ACCENT & 0x00FFFFFF) | 0x80000000, dark ? 0x33FFFFFF : 0x1F000000}));
    }

    /** 复选框、单选按钮选中色改为强调色。 */
    static void tintCheck(CompoundButton control, boolean dark) {
        control.setButtonTintList(new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                new int[]{dark ? 0x4DFFFFFF : 0x4D000000, ACCENT, dark ? 0x80FFFFFF : 0x8A000000}));
    }
}
