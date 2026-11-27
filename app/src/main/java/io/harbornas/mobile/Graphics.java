package io.harbornas.mobile;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class Graphics {
    private Graphics() { }

    static final class Icon extends View {
        private final String type;
        private final int color;
        private final float fraction;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(Context context, String type, int color, float fraction) {
            super(context);
            this.type = type;
            this.color = color;
            this.fraction = fraction;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight()) * fraction;
            canvas.save();
            canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            canvas.scale(size / 24f, size / 24f);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.85f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            switch (type) {
                case "home":
                    path(canvas, 3, 10.5f, 12, 3, 21, 10.5f, 21, 20.5f, 3, 20.5f, 3, 10.5f);
                    path(canvas, 9, 20.5f, 9, 13.5f, 15, 13.5f, 15, 20.5f);
                    break;
                case "folder":
                    path(canvas, 3, 6.5f, 9.2f, 6.5f, 11.2f, 8.5f, 21, 8.5f, 21, 19, 3, 19, 3, 6.5f);
                    break;
                case "box":
                    path(canvas, 12, 3, 20.5f, 7.8f, 20.5f, 16.2f, 12, 21, 3.5f, 16.2f, 3.5f, 7.8f, 12, 3);
                    path(canvas, 3.5f, 7.8f, 12, 12.6f, 20.5f, 7.8f);
                    path(canvas, 12, 12.6f, 12, 21);
                    break;
                case "settings":
                    path(canvas, 10, 3, 14, 3, 15, 6, 18, 6, 20, 9, 18, 12, 20, 15, 18, 18, 15, 18, 14, 21,
                            10, 21, 9, 18, 6, 18, 4, 15, 6, 12, 4, 9, 6, 6, 9, 6, 10, 3);
                    canvas.drawCircle(12, 12, 3, paint);
                    break;
                case "nas":
                    canvas.drawRoundRect(new RectF(3.5f, 4.5f, 20.5f, 10.5f), 2f, 2f, paint);
                    canvas.drawRoundRect(new RectF(3.5f, 13.5f, 20.5f, 19.5f), 2f, 2f, paint);
                    path(canvas, 6.5f, 7.5f, 10, 7.5f);
                    path(canvas, 6.5f, 16.5f, 10, 16.5f);
                    dot(canvas, 17, 7.5f, 1.1f);
                    dot(canvas, 17, 16.5f, 1.1f);
                    break;
                case "refresh":
                    canvas.drawArc(new RectF(4.5f, 4.5f, 19.5f, 19.5f), -45, 295, false, paint);
                    path(canvas, 19.5f, 3.5f, 19.5f, 8.5f, 14.5f, 8.5f);
                    break;
                case "search":
                    canvas.drawCircle(10.5f, 10.5f, 6, paint);
                    path(canvas, 15.2f, 15.2f, 20.5f, 20.5f);
                    break;
                case "plus":
                    path(canvas, 12, 5, 12, 19);
                    path(canvas, 5, 12, 19, 12);
                    break;
                case "chevron":
                    path(canvas, 9.5f, 6.5f, 15, 12, 9.5f, 17.5f);
                    break;
                case "back":
                    path(canvas, 14.5f, 5.5f, 8, 12, 14.5f, 18.5f);
                    break;
                case "dots":
                    dot(canvas, 5.5f, 12, 1.4f);
                    dot(canvas, 12, 12, 1.4f);
                    dot(canvas, 18.5f, 12, 1.4f);
                    break;
                case "file":
                    path(canvas, 5.5f, 3, 14, 3, 18.5f, 7.5f, 18.5f, 21, 5.5f, 21, 5.5f, 3);
                    path(canvas, 14, 3, 14, 7.5f, 18.5f, 7.5f);
                    path(canvas, 8.5f, 12, 15.5f, 12);
                    path(canvas, 8.5f, 16, 13.5f, 16);
                    break;
                case "image":
                    canvas.drawRoundRect(new RectF(3, 4, 21, 20), 2.5f, 2.5f, paint);
                    canvas.drawCircle(8.2f, 9, 1.5f, paint);
                    path(canvas, 4.5f, 18, 10, 13, 13, 16, 16.5f, 11.5f, 19.5f, 17);
                    break;
                case "star":
                    path(canvas, 12, 3, 15, 9, 21.5f, 10, 16.8f, 14.6f, 17.9f, 21, 12, 18, 6.1f, 21, 7.2f, 14.6f, 2.5f, 10, 9, 9, 12, 3);
                    break;
                case "star-fill":
                    paint.setStyle(Paint.Style.FILL);
                    Path starPath = new Path();
                    float[] pts = {12, 3, 15, 9, 21.5f, 10, 16.8f, 14.6f, 17.9f, 21, 12, 18, 6.1f, 21, 7.2f, 14.6f, 2.5f, 10, 9, 9};
                    starPath.moveTo(pts[0], pts[1]);
                    for (int i = 2; i < pts.length; i += 2) starPath.lineTo(pts[i], pts[i + 1]);
                    starPath.close();
                    canvas.drawPath(starPath, paint);
                    break;
                case "activity":
                    path(canvas, 2.5f, 13, 7, 13, 10, 5.5f, 14, 18.5f, 17, 10.5f, 19, 13, 21.5f, 13);
                    break;
                case "upload":
                    path(canvas, 7, 9.5f, 12, 4.5f, 17, 9.5f);
                    path(canvas, 12, 4.5f, 12, 15.5f);
                    path(canvas, 4.5f, 15.5f, 4.5f, 19.5f, 19.5f, 19.5f, 19.5f, 15.5f);
                    break;
                case "download":
                    path(canvas, 7, 10.5f, 12, 15.5f, 17, 10.5f);
                    path(canvas, 12, 4.5f, 12, 15.5f);
                    path(canvas, 4.5f, 15.5f, 4.5f, 19.5f, 19.5f, 19.5f, 19.5f, 15.5f);
                    break;
                case "sort":
                    path(canvas, 4, 6.5f, 16, 6.5f);
                    path(canvas, 4, 12, 12, 12);
                    path(canvas, 4, 17.5f, 8.5f, 17.5f);
                    path(canvas, 18, 10, 18, 19.5f);
                    path(canvas, 15, 16.5f, 18, 19.5f, 21, 16.5f);
                    break;
                case "lock":
                    canvas.drawRoundRect(new RectF(5, 10, 19, 20.5f), 2.5f, 2.5f, paint);
                    canvas.drawArc(new RectF(8, 3, 16, 14), 180, 180, false, paint);
                    path(canvas, 8, 8.5f, 8, 10);
                    path(canvas, 16, 8.5f, 16, 10);
                    dot(canvas, 12, 15.2f, 1.1f);
                    break;
                case "warning":
                    path(canvas, 12, 3.5f, 21.5f, 19.5f, 2.5f, 19.5f, 12, 3.5f);
                    path(canvas, 12, 9.5f, 12, 13.5f);
                    dot(canvas, 12, 16.5f, 0.9f);
                    break;
                case "close":
                    path(canvas, 6.5f, 6.5f, 17.5f, 17.5f);
                    path(canvas, 6.5f, 17.5f, 17.5f, 6.5f);
                    break;
                case "eye":
                case "eye-off":
                    canvas.drawOval(new RectF(2.5f, 7, 21.5f, 17), paint);
                    canvas.drawCircle(12, 12, 2.8f, paint);
                    if (type.equals("eye-off")) path(canvas, 4, 4, 20, 20);
                    break;
                case "disk":
                    canvas.drawRoundRect(new RectF(4, 4, 20, 20), 2.5f, 2.5f, paint);
                    canvas.drawCircle(12, 10.5f, 3.5f, paint);
                    path(canvas, 7.5f, 17, 12.5f, 17);
                    dot(canvas, 16.5f, 17, 1f);
                    break;
                case "network":
                    canvas.drawArc(new RectF(4, 5, 20, 21), -140, 100, false, paint);
                    canvas.drawArc(new RectF(7.5f, 8.5f, 16.5f, 17.5f), -140, 100, false, paint);
                    dot(canvas, 12, 16.5f, 1.3f);
                    break;
                case "power":
                    canvas.drawArc(new RectF(5, 5, 19, 19), -55, 290, false, paint);
                    path(canvas, 12, 3.5f, 12, 11.5f);
                    break;
                case "share":
                    path(canvas, 8, 7.5f, 12, 3.5f, 16, 7.5f);
                    path(canvas, 12, 3.5f, 12, 14.5f);
                    path(canvas, 6, 11.5f, 6, 20, 18, 20, 18, 11.5f);
                    break;
                case "trash":
                    path(canvas, 4.5f, 6.5f, 19.5f, 6.5f);
                    path(canvas, 9, 6.5f, 9.8f, 4, 14.2f, 4, 15, 6.5f);
                    path(canvas, 6.5f, 6.5f, 7.5f, 20, 16.5f, 20, 17.5f, 6.5f);
                    path(canvas, 10, 10.5f, 10, 16.5f);
                    path(canvas, 14, 10.5f, 14, 16.5f);
                    break;
                case "edit":
                    path(canvas, 4, 20, 8.5f, 19, 19, 8.5f, 15.5f, 5, 5, 15.5f, 4, 20);
                    path(canvas, 13.5f, 7, 17, 10.5f);
                    break;
                case "copy":
                    canvas.drawRoundRect(new RectF(8, 8, 19.5f, 19.5f), 2f, 2f, paint);
                    path(canvas, 16, 8, 16, 4.5f, 4.5f, 4.5f, 4.5f, 16, 8, 16);
                    break;
                case "move":
                    path(canvas, 3.5f, 6.5f, 9, 6.5f, 11, 8.5f, 20.5f, 8.5f, 20.5f, 18.5f, 3.5f, 18.5f, 3.5f, 6.5f);
                    path(canvas, 9, 13.5f, 15, 13.5f);
                    path(canvas, 12.5f, 11, 15, 13.5f, 12.5f, 16);
                    break;
                case "play":
                    path(canvas, 7.5f, 5, 18.5f, 12, 7.5f, 19, 7.5f, 5);
                    break;
                case "stop":
                    canvas.drawRoundRect(new RectF(6, 6, 18, 18), 2f, 2f, paint);
                    break;
                case "terminal":
                    canvas.drawRoundRect(new RectF(3.5f, 4.5f, 20.5f, 19.5f), 2.5f, 2.5f, paint);
                    path(canvas, 7.5f, 9, 10.5f, 12, 7.5f, 15);
                    path(canvas, 12.5f, 15, 16.5f, 15);
                    break;
                case "info":
                    canvas.drawCircle(12, 12, 9, paint);
                    path(canvas, 12, 11, 12, 16);
                    dot(canvas, 12, 8, 0.9f);
                    break;
                case "layers":
                    path(canvas, 12, 4, 21, 8.5f, 12, 13, 3, 8.5f, 12, 4);
                    path(canvas, 3, 12.5f, 12, 17, 21, 12.5f);
                    path(canvas, 3, 16.5f, 12, 21, 21, 16.5f);
                    break;
                case "external":
                    path(canvas, 14, 4.5f, 19.5f, 4.5f, 19.5f, 10);
                    path(canvas, 11, 13, 19.5f, 4.5f);
                    path(canvas, 18, 14, 18, 19.5f, 4.5f, 19.5f, 4.5f, 6, 10, 6);
                    break;
                default:
                    break;
            }
            canvas.restore();
        }

        private void path(Canvas canvas, float... points) {
            Path shape = new Path();
            shape.moveTo(points[0], points[1]);
            for (int index = 2; index < points.length; index += 2) shape.lineTo(points[index], points[index + 1]);
            canvas.drawPath(shape, paint);
        }

        private void dot(Canvas canvas, float x, float y, float radius) {
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(x, y, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
        }
    }

    static final class NasArt extends View {
        private final boolean dark;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        NasArt(Context context) {
            this(context, false);
        }

        NasArt(Context context, boolean dark) {
            super(context);
            this.dark = dark;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float scale = Math.min(getWidth() / 120f, getHeight() / 96f);
            canvas.save();
            canvas.translate((getWidth() - 120 * scale) / 2f, (getHeight() - 96 * scale) / 2f);
            canvas.scale(scale, scale);

            // Soft contact shadow
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(dark ? 0x60000000 : 0x1F1E3A5F);
            canvas.drawOval(new RectF(16, 80, 104, 90), paint);

            // Side 3D depth edge
            paint.setColor(dark ? 0xFF2C313D : 0xFFC8D0DE);
            canvas.drawRoundRect(new RectF(18, 14, 104, 82), 10, 10, paint);

            // Brushed aluminum body
            paint.setShader(new LinearGradient(14, 12, 14, 82,
                    dark ? 0xFF474E5E : 0xFFF7F9FC,
                    dark ? 0xFF2A2F3A : 0xFFD9E1EE,
                    Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(14, 12, 98, 82), 10, 10, paint);
            paint.setShader(null);

            // Specular highlight rim
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.2f);
            paint.setColor(dark ? 0x45FFFFFF : 0xE6FFFFFF);
            canvas.drawRoundRect(new RectF(14.6f, 12.6f, 97.4f, 81.4f), 9.5f, 9.5f, paint);

            // 4 Drive bays
            paint.setStyle(Paint.Style.FILL);
            for (int bay = 0; bay < 4; bay++) {
                float left = 22 + bay * 15f;
                float right = left + 12f;
                paint.setColor(dark ? 0xFF1E222B : 0xFF4E5768);
                canvas.drawRoundRect(new RectF(left, 20, right, 74), 2.5f, 2.5f, paint);

                // Bay handle slot
                paint.setColor(dark ? 0xFF333947 : 0xFF6B768B);
                canvas.drawRoundRect(new RectF(left + 2.2f, 24, right - 2.2f, 44), 1.4f, 1.4f, paint);

                // Drive green LED
                paint.setColor(0xFF34C759);
                canvas.drawCircle(left + 6f, 67, 1.5f, paint);
            }

            // Power button & status LED on right panel
            paint.setColor(dark ? 0xFF64D2FF : 0xFF007AFF);
            canvas.drawCircle(88.5f, 65, 2.4f, paint);
            paint.setColor(dark ? 0xFF6E778A : 0xFF94A3B8);
            canvas.drawRoundRect(new RectF(85.5f, 22, 91.5f, 24), 1f, 1f, paint);
            canvas.drawRoundRect(new RectF(85.5f, 27, 91.5f, 29), 1f, 1f, paint);
            canvas.drawRoundRect(new RectF(85.5f, 32, 91.5f, 34), 1f, 1f, paint);

            canvas.restore();
        }
    }

    static final class RingGauge extends View {
        private int percent = -1;
        private String centerText = "—";
        private String subText = "";
        private int startColor;
        private int endColor;
        private final int trackColor;
        private final int textColor;
        private final int subColor;
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();

        RingGauge(Context context, int startColor, int endColor, int trackColor, int textColor, int subColor) {
            super(context);
            this.startColor = startColor;
            this.endColor = endColor;
            this.trackColor = trackColor;
            this.textColor = textColor;
            this.subColor = subColor;
            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeCap(Paint.Cap.ROUND);
            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            textPaint.setFontFeatureSettings("tnum");
            subPaint.setTextAlign(Paint.Align.CENTER);
            subPaint.setFontFeatureSettings("tnum");
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setProgress(int percent, String centerText, String subText) {
            this.percent = Math.max(-1, Math.min(100, percent));
            this.centerText = centerText == null ? "—" : centerText;
            this.subText = subText == null ? "" : subText;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float size = Math.min(w, h);
            if (size <= 0) return;

            float stroke = size * 0.105f;
            float pad = stroke / 2f + 2f;
            float cx = w / 2f;
            float cy = h / 2f;
            float r = size / 2f - pad;
            oval.set(cx - r, cy - r, cx + r, cy + r);

            trackPaint.setStrokeWidth(stroke);
            trackPaint.setColor(trackColor);
            canvas.drawArc(oval, 0, 360, false, trackPaint);

            if (percent > 0) {
                int s = percent >= 85 ? 0xFFFF9500 : startColor;
                int e = percent >= 85 ? 0xFFFF3B30 : endColor;
                arcPaint.setStrokeWidth(stroke);
                canvas.save();
                canvas.rotate(-90f, cx, cy);
                arcPaint.setShader(new SweepGradient(cx, cy, new int[] {s, e, s}, new float[] {0f, 0.82f, 1f}));
                canvas.drawArc(oval, 0, Math.max(4f, 360f * percent / 100f), false, arcPaint);
                arcPaint.setShader(null);
                canvas.restore();
            }

            textPaint.setColor(textColor);
            textPaint.setTextSize(size * (subText.isEmpty() ? 0.24f : 0.21f));
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float baseOffset = -(fm.ascent + fm.descent) / 2f;
            if (subText.isEmpty()) {
                canvas.drawText(centerText, cx, cy + baseOffset, textPaint);
            } else {
                canvas.drawText(centerText, cx, cy - size * 0.06f + baseOffset, textPaint);
                subPaint.setColor(subColor);
                subPaint.setTextSize(size * 0.095f);
                Paint.FontMetrics sfm = subPaint.getFontMetrics();
                canvas.drawText(subText, cx, cy + size * 0.15f - (sfm.ascent + sfm.descent) / 2f, subPaint);
            }
        }
    }

    static final class WaveChart extends View {
        private final List<Long> samples = new ArrayList<>();
        private final int lineColor;
        private final int fillTop;
        private final Path linePath = new Path();
        private final Path fillPath = new Path();
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        WaveChart(Context context, int lineColor, int fillTop) {
            super(context);
            this.lineColor = lineColor;
            this.fillTop = fillTop;
            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeCap(Paint.Cap.ROUND);
            linePaint.setStrokeJoin(Paint.Join.ROUND);
            fillPaint.setStyle(Paint.Style.FILL);
            dotPaint.setStyle(Paint.Style.FILL);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setSamples(List<Long> values) {
            samples.clear();
            if (values != null) samples.addAll(values);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            float density = getResources().getDisplayMetrics().density;
            float padX = 4f * density;
            float padTop = 8f * density;
            float padBottom = 4f * density;
            float usableW = w - padX * 2f;
            float usableH = Math.max(1f, h - padTop - padBottom);

            List<Float> points = new ArrayList<>();
            if (samples.size() >= 2) {
                long max = 1024;
                for (long v : samples) if (v > max) max = v;
                for (long v : samples) points.add(Math.max(0f, Math.min(1f, (float) v / max)));
            } else {
                float base = samples.isEmpty() ? 0.16f : 0.28f;
                float[] wave = {base * 0.6f, base * 0.9f, base * 0.7f, base * 1.15f, base * 0.85f, base};
                for (float v : wave) points.add(v);
            }

            int n = points.size();
            float[] xs = new float[n];
            float[] ys = new float[n];
            for (int i = 0; i < n; i++) {
                xs[i] = padX + usableW * i / (n - 1);
                ys[i] = padTop + usableH * (1f - points.get(i) * 0.88f);
            }

            linePath.reset();
            fillPath.reset();
            linePath.moveTo(xs[0], ys[0]);
            fillPath.moveTo(xs[0], h);
            fillPath.lineTo(xs[0], ys[0]);

            for (int i = 1; i < n; i++) {
                float midX = (xs[i - 1] + xs[i]) / 2f;
                linePath.cubicTo(midX, ys[i - 1], midX, ys[i], xs[i], ys[i]);
                fillPath.cubicTo(midX, ys[i - 1], midX, ys[i], xs[i], ys[i]);
            }
            fillPath.lineTo(xs[n - 1], h);
            fillPath.close();

            fillPaint.setShader(new LinearGradient(0, padTop, 0, h, fillTop, 0x00000000, Shader.TileMode.CLAMP));
            canvas.drawPath(fillPath, fillPaint);
            fillPaint.setShader(null);

            linePaint.setStrokeWidth(2.2f * density);
            linePaint.setColor(lineColor);
            canvas.drawPath(linePath, linePaint);

            if (samples.size() >= 2) {
                dotPaint.setColor((lineColor & 0x00FFFFFF) | 0x44000000);
                canvas.drawCircle(xs[n - 1], ys[n - 1], 5.5f * density, dotPaint);
                dotPaint.setColor(lineColor);
                canvas.drawCircle(xs[n - 1], ys[n - 1], 2.8f * density, dotPaint);
            }
        }
    }

    static final class StorageBar extends View {
        private float[] ratios = new float[0];
        private int[] colors = new int[0];
        private int trackColor;
        private int gapColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final RectF rect = new RectF();

        StorageBar(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setSegments(float[] ratios, int[] colors, int trackColor, int gapColor) {
            this.ratios = ratios == null ? new float[0] : ratios;
            this.colors = colors == null ? new int[0] : colors;
            this.trackColor = trackColor;
            this.gapColor = gapColor;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            float radius = h / 2f;
            rect.set(0, 0, w, h);
            clip.reset();
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);

            paint.setColor(trackColor);
            canvas.drawRect(rect, paint);

            float gap = getResources().getDisplayMetrics().density * 1.6f;
            float x = 0f;
            for (int i = 0; i < ratios.length && i < colors.length; i++) {
                float segW = Math.max(0f, ratios[i] * w);
                if (segW <= 0.5f) continue;
                if (x > 0f && gapColor != 0) {
                    paint.setColor(gapColor);
                    canvas.drawRect(x, 0, Math.min(w, x + gap), h, paint);
                    x += gap;
                    segW = Math.max(0f, segW - gap);
                }
                paint.setColor(colors[i]);
                canvas.drawRect(x, 0, Math.min(w, x + segW), h, paint);
                x += segW;
            }
            canvas.restore();
        }
    }

    static final class AppleFileIcon extends View {
        private final boolean folder;
        private final String name;
        private final boolean dark;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        AppleFileIcon(Context context, boolean folder, String name, boolean dark) {
            super(context);
            this.folder = folder;
            this.name = name == null ? "" : name.toLowerCase(Locale.ROOT);
            this.dark = dark;
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            if (size <= 0) return;
            canvas.save();
            canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            canvas.scale(size / 40f, size / 40f);

            if (folder) {
                drawFolder(canvas);
            } else if (name.endsWith(".pdf")) {
                drawDocument(canvas, "PDF", 0xFFFF3B30, true);
            } else if (isImage(name)) {
                drawImageCard(canvas);
            } else if (isMedia(name)) {
                drawBadgeCard(canvas, 0xFFFF5E7E, 0xFFFF2D55, "▶");
            } else if (isArchive(name)) {
                drawBadgeCard(canvas, 0xFFFFB340, 0xFFFF9500, "ZIP");
            } else if (isText(name)) {
                drawDocument(canvas, "", 0xFF32ADE6, false);
            } else {
                drawDocument(canvas, "", 0xFF8E8E93, false);
            }
            canvas.restore();
        }

        private void drawFolder(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            Path back = new Path();
            back.moveTo(4, 10);
            back.quadTo(4, 7, 7, 7);
            back.lineTo(15, 7);
            back.lineTo(18, 10.5f);
            back.lineTo(33, 10.5f);
            back.quadTo(36, 10.5f, 36, 13.5f);
            back.lineTo(36, 30);
            back.quadTo(36, 33, 33, 33);
            back.lineTo(7, 33);
            back.quadTo(4, 33, 4, 30);
            back.close();
            paint.setColor(0xFF3A9BFF);
            canvas.drawPath(back, paint);

            paint.setShader(new LinearGradient(0, 12, 0, 33, 0xFF7AD0FF, 0xFF2384FF, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(4, 12, 36, 33), 4f, 4f, paint);
            paint.setShader(null);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(0.9f);
            paint.setColor(0x66FFFFFF);
            canvas.drawLine(5, 13, 35, 13, paint);
        }

        private void drawDocument(Canvas canvas, String tag, int accent, boolean showTag) {
            paint.setStyle(Paint.Style.FILL);
            Path page = new Path();
            page.moveTo(9, 4);
            page.lineTo(24, 4);
            page.lineTo(31, 11);
            page.lineTo(31, 34);
            page.quadTo(31, 36, 29, 36);
            page.lineTo(9, 36);
            page.quadTo(7, 36, 7, 34);
            page.lineTo(7, 6);
            page.quadTo(7, 4, 9, 4);
            page.close();
            paint.setColor(dark ? 0xFF2C2C2E : Color.WHITE);
            canvas.drawPath(page, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f);
            paint.setColor(dark ? 0x33FFFFFF : 0x1F000000);
            canvas.drawPath(page, paint);

            paint.setStyle(Paint.Style.FILL);
            Path corner = new Path();
            corner.moveTo(24, 4);
            corner.lineTo(24, 11);
            corner.lineTo(31, 11);
            corner.close();
            paint.setColor(dark ? 0xFF3A3A3C : 0xFFE5E5EA);
            canvas.drawPath(corner, paint);

            if (showTag) {
                paint.setColor(accent);
                canvas.drawRoundRect(new RectF(10, 22, 28, 32), 2.5f, 2.5f, paint);
                textPaint.setColor(Color.WHITE);
                textPaint.setTextSize(7f);
                canvas.drawText(tag, 19, 29.5f, textPaint);
            } else {
                paint.setColor(accent);
                canvas.drawRoundRect(new RectF(11, 15, 25, 17.5f), 1.2f, 1.2f, paint);
                paint.setColor(dark ? 0xFF636366 : 0xFFC7C7CC);
                canvas.drawRoundRect(new RectF(11, 20.5f, 27, 22.8f), 1.1f, 1.1f, paint);
                canvas.drawRoundRect(new RectF(11, 25.5f, 23, 27.8f), 1.1f, 1.1f, paint);
            }
        }

        private void drawImageCard(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(5, 5, 35, 35, 0xFF7B61FF, 0xFF32ADE6, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(5, 5, 35, 35), 8f, 8f, paint);
            paint.setShader(null);

            paint.setColor(0xEEFFFFFF);
            canvas.drawCircle(13.5f, 13.5f, 2.8f, paint);

            Path hills = new Path();
            hills.moveTo(8, 30);
            hills.lineTo(16.5f, 19.5f);
            hills.lineTo(22.5f, 26);
            hills.lineTo(26.5f, 21.5f);
            hills.lineTo(32, 30);
            hills.close();
            canvas.drawPath(hills, paint);
        }

        private void drawBadgeCard(Canvas canvas, int start, int end, String label) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(5, 5, 35, 35, start, end, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(new RectF(5, 5, 35, 35), 8f, 8f, paint);
            paint.setShader(null);
            textPaint.setColor(Color.WHITE);
            textPaint.setTextSize(label.length() > 1 ? 10.5f : 14f);
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            canvas.drawText(label, 20, 20 - (fm.ascent + fm.descent) / 2f, textPaint);
        }

        private static boolean isImage(String n) {
            return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
                    || n.endsWith(".gif") || n.endsWith(".webp") || n.endsWith(".heic") || n.endsWith(".bmp");
        }

        private static boolean isMedia(String n) {
            return n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".mov") || n.endsWith(".avi")
                    || n.endsWith(".mp3") || n.endsWith(".flac") || n.endsWith(".wav");
        }

        private static boolean isArchive(String n) {
            return n.endsWith(".zip") || n.endsWith(".tar") || n.endsWith(".gz") || n.endsWith(".tgz")
                    || n.endsWith(".7z") || n.endsWith(".rar");
        }

        private static boolean isText(String n) {
            return n.endsWith(".md") || n.endsWith(".txt") || n.endsWith(".json") || n.endsWith(".yaml")
                    || n.endsWith(".yml") || n.endsWith(".xml") || n.endsWith(".log") || n.endsWith(".sh") || n.endsWith(".conf");
        }
    }
}
