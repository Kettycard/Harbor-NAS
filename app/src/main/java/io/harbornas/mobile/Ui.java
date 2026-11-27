package io.harbornas.mobile;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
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

final class Ui {
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final int WHITE = Color.WHITE;
    final Context context;
    final boolean dark;
    final int bg, surface, ink, quiet, faint, edge, primary, solid, tint, green, greenBg, warm, warmBg, danger, dangerBg;

    Ui(Context context, boolean dark) {
        this.context = context;
        this.dark = dark;
        bg = dark ? 0xFF101629 : 0xFFF3F6FC;
        surface = dark ? 0xFF1A2238 : WHITE;
        ink = dark ? 0xFFF0F3FF : 0xFF172340;
        quiet = dark ? 0xFFB8C4E1 : 0xFF506183;
        faint = dark ? 0xFF9DACC9 : 0xFF657597;
        edge = dark ? 0xFF2C3958 : 0xFFE1E7F3;
        primary = dark ? 0xFFABBAFF : 0xFF354CD8;
        solid = dark ? 0xFF465DE1 : 0xFF354CD8;
        tint = dark ? 0xFF2A396F : 0xFFE9EDFF;
        green = dark ? 0xFF83E3BD : 0xFF067151;
        greenBg = dark ? 0xFF183F37 : 0xFFE0F8EE;
        warm = dark ? 0xFFFFD38A : 0xFF915411;
        warmBg = dark ? 0xFF433321 : 0xFFFFF1DA;
        danger = dark ? 0xFFFFB4BE : 0xFFA62B44;
        dangerBg = dark ? 0xFF49283A : 0xFFFDE9ED;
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

    void tappable(View view, int fill, int border, int radius, Runnable action) {
        GradientDrawable background = border == 0 ? round(fill, radius) : outline(fill, border, radius);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x35BBC9FF : 0x2A4B65F0),
                background, round(WHITE, radius)));
        view.setFocusable(true);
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
        parent.addView(divider, new LinearLayout.LayoutParams(MATCH, dp(1)));
    }

    LinearLayout card() {
        LinearLayout result = vertical();
        result.setBackground(outline(surface, edge, 20));
        result.setClipToOutline(true);
        return result;
    }

    Graphics.Icon icon(String name, int color, float scale) { return new Graphics.Icon(context, name, color, scale); }

    View tile(String icon, int color, int fill) {
        View view = icon(icon, color, .52f);
        view.setBackground(round(fill, 13));
        return view;
    }

    View iconButton(String symbol, String label, int fill, Runnable action) {
        FrameLayout frame = new FrameLayout(context);
        frame.setContentDescription(label);
        tappable(frame, fill, fill == surface ? edge : 0, 14, action);
        View icon = icon(symbol, primary, .47f);
        frame.addView(icon, new FrameLayout.LayoutParams(MATCH, MATCH));
        return frame;
    }

    void iconButton(LinearLayout parent, String symbol, String label, int fill, Runnable action) {
        parent.addView(iconButton(symbol, label, fill, action), new LinearLayout.LayoutParams(dp(46), dp(46)));
    }

    View button(String label, boolean prominent, Runnable action) {
        TextView result = text(label, 14, prominent ? WHITE : primary, true);
        result.setGravity(Gravity.CENTER);
        result.setMinimumHeight(dp(48));
        padding(result, 12, 8, 12, 8);
        tappable(result, prominent ? solid : tint, 0, 13, action);
        return result;
    }

    TextView badge(String label, int text, int background) {
        TextView result = one(label, 12, text, true);
        padding(result, 10, 6, 10, 6);
        result.setBackground(round(background, 25));
        return result;
    }

    void chip(LinearLayout row, String value, boolean active, Runnable action) {
        TextView view = text(value, 13, active ? primary : quiet, active);
        view.setGravity(Gravity.CENTER);
        view.setMinimumHeight(dp(44));
        padding(view, 12, 5, 12, 5);
        tappable(view, active ? tint : surface, active ? 0 : edge, 12, action);
        view.setSelected(active);
        row.addView(view, new LinearLayout.LayoutParams(WRAP, WRAP));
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
        result.setMinHeight(dp(49));
        result.setBackground(outline(bg, edge, 13));
        padding(result, 13, 8, 13, 8);
        return result;
    }

    ProgressBar spinner() {
        ProgressBar result = new ProgressBar(context);
        result.setIndeterminateTintList(ColorStateList.valueOf(primary));
        return result;
    }
}
