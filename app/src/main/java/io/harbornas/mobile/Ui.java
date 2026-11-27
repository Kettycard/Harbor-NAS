package io.harbornas.mobile;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.function.IntConsumer;

final class Ui {
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final int WHITE = Color.WHITE;
    final Context context;
    final boolean dark;
    final int bg, surface, surfaceSolid, glassTop, glassBottom, glassBorder, dockBg, dockBorder;
    final int ink, quiet, faint, edge, fieldBg;
    final int primary, solid, tint, green, greenBg, warm, warmBg, purple, purpleBg, cyan, cyanBg, danger, dangerBg;

    Ui(Context context, boolean dark) {
        this.context = context;
        this.dark = dark;
        bg = dark ? 0xFF06080E : 0xFFF2F5FA;
        surface = dark ? 0xB81C1E26 : 0xCCFFFFFF;
        surfaceSolid = dark ? 0xFF1C1C1E : WHITE;
        glassTop = dark ? 0xCC242733 : 0xEBFFFFFF;
        glassBottom = dark ? 0xA6161820 : 0xB8FFFFFF;
        glassBorder = dark ? 0x29FFFFFF : 0xF0FFFFFF;
        dockBg = dark ? 0xDC161820 : 0xE0FFFFFF;
        dockBorder = dark ? 0x2EFFFFFF : 0xF5FFFFFF;
        ink = dark ? 0xFFF5F5F7 : 0xFF111827;
        quiet = dark ? 0xFF98989D : 0xFF636366;
        faint = dark ? 0xFF6E6E73 : 0xFF8E8E93;
        edge = dark ? 0x22FFFFFF : 0x1A000000;
        fieldBg = dark ? 0x26767680 : 0x12767680;
        primary = dark ? 0xFF0A84FF : 0xFF007AFF;
        solid = primary;
        tint = dark ? 0x2E0A84FF : 0x1F007AFF;
        green = dark ? 0xFF30D158 : 0xFF34C759;
        greenBg = dark ? 0x2630D158 : 0x1E34C759;
        warm = dark ? 0xFFFF9F0A : 0xFFFF9500;
        warmBg = dark ? 0x26FF9F0A : 0x1EFF9500;
        purple = dark ? 0xFFBF5AF2 : 0xFF5856D6;
        purpleBg = dark ? 0x26BF5AF2 : 0x1E5856D6;
        cyan = dark ? 0xFF64D2FF : 0xFF32ADE6;
        cyanBg = dark ? 0x2664D2FF : 0x1E32ADE6;
        danger = dark ? 0xFFFF453A : 0xFFFF3B30;
        dangerBg = dark ? 0x26FF453A : 0x1EFF3B30;
    }

    int dp(float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    LinearLayout column() { return new LinearLayout(context); }

    LinearLayout vertical() {
        LinearLayout result = column();
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    LinearLayout row() {
        LinearLayout result = column();
        result.setGravity(Gravity.CENTER_VERTICAL);
        return result;
    }

    TextView text(CharSequence value, int size, int color, boolean bold) {
        TextView result = new TextView(context);
        result.setText(value);
        result.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        result.setTextColor(color);
        result.setFontFeatureSettings("kern");
        result.setIncludeFontPadding(false);
        if (bold) result.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        result.setLineSpacing(dp(2), 1);
        return result;
    }

    TextView numeric(CharSequence value, int size, int color, boolean bold) {
        TextView result = text(value, size, color, bold);
        result.setFontFeatureSettings("tnum, kern");
        return result;
    }

    TextView one(CharSequence value, int size, int color, boolean bold) {
        TextView view = text(value, size, color, bold);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    GradientDrawable round(int color, int radius) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(color);
        result.setCornerRadius(dp(radius));
        return result;
    }

    GradientDrawable outline(int fill, int border, int radius) {
        GradientDrawable background = round(fill, radius);
        background.setStroke(dp(1), border);
        return background;
    }

    GradientDrawable gradient(int start, int end, int radius) {
        GradientDrawable result = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {start, end});
        result.setCornerRadius(dp(radius));
        return result;
    }

    Drawable glassDrawable(int radius) {
        GradientDrawable drawable = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[] {glassTop, glassBottom});
        drawable.setCornerRadius(dp(radius));
        drawable.setStroke(dp(1), glassBorder);
        return drawable;
    }

    Drawable dockDrawable(int radius) {
        GradientDrawable drawable = round(dockBg, radius);
        drawable.setStroke(dp(1), dockBorder);
        return drawable;
    }

    Drawable backdrop() {
        return new Drawable() {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override public void draw(Canvas canvas) {
                android.graphics.Rect bounds = getBounds();
                float w = bounds.width();
                float h = bounds.height();
                if (w <= 0 || h <= 0) return;
                paint.setShader(new LinearGradient(0, 0, w, h,
                        dark ? 0xFF06080E : 0xFFF5F8FD,
                        dark ? 0xFF0B0F1A : 0xFFECF2FA,
                        Shader.TileMode.CLAMP));
                canvas.drawRect(bounds, paint);

                float r1 = Math.max(w, h) * 0.58f;
                paint.setShader(new RadialGradient(w * 0.14f, h * 0.08f, r1,
                        dark ? 0x2E1D4ED8 : 0x40A5D8FF, 0x00000000, Shader.TileMode.CLAMP));
                canvas.drawRect(bounds, paint);

                float r2 = Math.max(w, h) * 0.52f;
                paint.setShader(new RadialGradient(w * 0.90f, h * 0.28f, r2,
                        dark ? 0x240E7490 : 0x32C4B5FD, 0x00000000, Shader.TileMode.CLAMP));
                canvas.drawRect(bounds, paint);

                float r3 = Math.max(w, h) * 0.48f;
                paint.setShader(new RadialGradient(w * 0.22f, h * 0.86f, r3,
                        dark ? 0x1E312E81 : 0x2E99F6E4, 0x00000000, Shader.TileMode.CLAMP));
                canvas.drawRect(bounds, paint);
                paint.setShader(null);
            }

            @Override public void setAlpha(int alpha) { }
            @Override public void setColorFilter(ColorFilter colorFilter) { }
            @Override public int getOpacity() { return PixelFormat.OPAQUE; }
        };
    }

    void elevate(View view, float dpElevation) {
        view.setElevation(dp(dpElevation));
        if (Build.VERSION.SDK_INT >= 28) {
            int shadow = dark ? 0x66000000 : 0x221E3A5F;
            view.setOutlineAmbientShadowColor(shadow);
            view.setOutlineSpotShadowColor(shadow);
        }
    }

    void tappable(View view, int fill, int border, int radius, Runnable action) {
        GradientDrawable background = border == 0 ? round(fill, radius) : outline(fill, border, radius);
        tappable(view, background, radius, action);
    }

    void tappable(View view, Drawable background, int radius, Runnable action) {
        int ripple = dark ? 0x28FFFFFF : 0x18007AFF;
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), background, round(WHITE, radius)));
        view.setFocusable(true);
        view.setClickable(true);
        view.setOnClickListener(ignored -> action.run());
    }

    void padding(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    void add(LinearLayout parent, View view) { parent.addView(view, new LinearLayout.LayoutParams(MATCH, WRAP)); }
    void weighted(LinearLayout parent, View view) { parent.addView(view, new LinearLayout.LayoutParams(0, WRAP, 1)); }
    void gap(LinearLayout parent, int height) { parent.addView(new View(context), new LinearLayout.LayoutParams(1, dp(height))); }
    void space(LinearLayout parent, int width) { parent.addView(new View(context), new LinearLayout.LayoutParams(dp(width), 1)); }

    void line(LinearLayout parent) {
        View divider = new View(context);
        divider.setBackgroundColor(edge);
        int height = Math.max(1, Math.round(context.getResources().getDisplayMetrics().density * 0.6f));
        parent.addView(divider, new LinearLayout.LayoutParams(MATCH, height));
    }

    void insetLine(LinearLayout parent, int startDp) {
        View divider = new View(context);
        divider.setBackgroundColor(edge);
        int height = Math.max(1, Math.round(context.getResources().getDisplayMetrics().density * 0.6f));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, height);
        params.setMargins(dp(startDp), 0, dp(16), 0);
        parent.addView(divider, params);
    }

    LinearLayout card() {
        LinearLayout result = vertical();
        result.setBackground(glassDrawable(22));
        result.setClipToOutline(true);
        elevate(result, 5);
        return result;
    }

    LinearLayout solidCard() {
        LinearLayout result = vertical();
        result.setBackground(outline(surfaceSolid, glassBorder, 22));
        result.setClipToOutline(true);
        elevate(result, 8);
        return result;
    }

    Graphics.Icon icon(String name, int color, float scale) { return new Graphics.Icon(context, name, color, scale); }

    View tile(String icon, int color, int fill) {
        View view = icon(icon, color, .54f);
        view.setBackground(round(fill, 12));
        return view;
    }

    View squircle(String icon, int bgStart, int bgEnd) {
        FrameLayout box = new FrameLayout(context);
        box.setBackground(gradient(bgStart, bgEnd, 10));
        box.addView(icon(icon, WHITE, .56f), new FrameLayout.LayoutParams(MATCH, MATCH));
        return box;
    }

    View glassCircleButton(String symbol, String label, Runnable action) {
        FrameLayout frame = new FrameLayout(context);
        frame.setContentDescription(label);
        tappable(frame, glassDrawable(19), 19, action);
        elevate(frame, 3);
        frame.addView(icon(symbol, primary, .48f), new FrameLayout.LayoutParams(MATCH, MATCH));
        return frame;
    }

    void glassCircleButton(LinearLayout parent, String symbol, String label, Runnable action) {
        parent.addView(glassCircleButton(symbol, label, action), new LinearLayout.LayoutParams(dp(38), dp(38)));
    }

    View iconButton(String symbol, String label, int fill, Runnable action) {
        FrameLayout frame = new FrameLayout(context);
        frame.setContentDescription(label);
        tappable(frame, fill, fill == surface ? edge : 0, 14, action);
        View icon = icon(symbol, primary, .48f);
        frame.addView(icon, new FrameLayout.LayoutParams(MATCH, MATCH));
        return frame;
    }

    void iconButton(LinearLayout parent, String symbol, String label, int fill, Runnable action) {
        parent.addView(iconButton(symbol, label, fill, action), new LinearLayout.LayoutParams(dp(42), dp(42)));
    }

    View button(String label, boolean prominent, Runnable action) {
        TextView result = text(label, 15, prominent ? WHITE : primary, true);
        result.setGravity(Gravity.CENTER);
        result.setMinimumHeight(dp(48));
        padding(result, 16, 10, 16, 10);
        if (prominent) {
            tappable(result, gradient(primary, dark ? 0xFF0066CC : 0xFF005ED9, 16), 16, action);
            elevate(result, 4);
        } else {
            tappable(result, glassDrawable(16), 16, action);
        }
        return result;
    }

    TextView badge(String label, int text, int background) {
        TextView result = one(label, 12, text, true);
        padding(result, 10, 5, 10, 5);
        result.setBackground(round(background, 20));
        return result;
    }

    TextView pillBadge(String label, int textColor, int bgColor) {
        return badge(label, textColor, bgColor);
    }

    void chip(LinearLayout row, String value, boolean active, Runnable action) {
        TextView view = text(value, 13, active ? primary : quiet, active);
        view.setGravity(Gravity.CENTER);
        view.setMinimumHeight(dp(36));
        padding(view, 14, 6, 14, 6);
        if (active) {
            tappable(view, round(tint, 18), 18, action);
        } else {
            tappable(view, glassDrawable(18), 18, action);
        }
        view.setSelected(active);
        row.addView(view, new LinearLayout.LayoutParams(WRAP, WRAP));
    }

    LinearLayout segmented(String[] labels, int selectedIndex, IntConsumer onSelect) {
        LinearLayout track = row();
        track.setBackground(round(fieldBg, 14));
        padding(track, 3, 3, 3, 3);
        for (int index = 0; index < labels.length; index++) {
            final int target = index;
            boolean active = index == selectedIndex;
            TextView item = one(labels[index], 13, active ? ink : quiet, active);
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(dp(34));
            padding(item, 8, 5, 8, 5);
            if (active) {
                item.setBackground(round(dark ? 0xFF3A3A3C : WHITE, 11));
                elevate(item, 2);
            } else {
                tappable(item, Color.TRANSPARENT, 0, 11, () -> onSelect.accept(target));
            }
            item.setSelected(active);
            weighted(track, item);
        }
        return track;
    }

    EditText field(String hint, int type) {
        EditText result = new EditText(context);
        result.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        result.setTextColor(ink);
        result.setHintTextColor(faint);
        result.setInputType(type);
        result.setSingleLine(true);
        result.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        result.setHint(hint);
        result.setMinHeight(dp(46));
        result.setBackground(round(fieldBg, 13));
        padding(result, 14, 8, 14, 8);
        return result;
    }

    ProgressBar spinner() {
        ProgressBar result = new ProgressBar(context);
        result.setIndeterminateTintList(ColorStateList.valueOf(primary));
        return result;
    }
}
