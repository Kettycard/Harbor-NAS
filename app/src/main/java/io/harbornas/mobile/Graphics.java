package io.harbornas.mobile;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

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
            canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
            canvas.scale(size / 24f, size / 24f);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.75f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            switch (type) {
                case "home":
                    path(canvas, 3, 10, 12, 3, 21, 10, 21, 21, 3, 21, 3, 10);
                    path(canvas, 9, 21, 9, 14, 15, 14, 15, 21);
                    break;
                case "folder":
                    path(canvas, 3, 6, 9, 6, 11, 8, 21, 8, 21, 19, 3, 19, 3, 6);
                    break;
                case "box":
                    path(canvas, 12, 3, 21, 8, 21, 16, 12, 21, 3, 16, 3, 8, 12, 3);
                    path(canvas, 3, 8, 12, 13, 21, 8);
                    path(canvas, 12, 13, 12, 21);
                    path(canvas, 8, 5, 16, 10);
                    break;
                case "settings":
                    path(canvas, 10, 3, 14, 3, 15, 6, 18, 6, 20, 9, 18, 12, 20, 15, 18, 18, 15, 18, 14, 21,
                            10, 21, 9, 18, 6, 18, 4, 15, 6, 12, 4, 9, 6, 6, 9, 6, 10, 3);
                    canvas.drawCircle(12, 12, 3, paint);
                    break;
                case "nas":
                    canvas.drawRoundRect(new RectF(3, 5, 21, 11), 1.6f, 1.6f, paint);
                    canvas.drawRoundRect(new RectF(3, 13, 21, 19), 1.6f, 1.6f, paint);
                    path(canvas, 6, 8, 10, 8);
                    path(canvas, 6, 16, 10, 16);
                    dot(canvas, 17, 8, 1);
                    dot(canvas, 17, 16, 1);
                    break;
                case "refresh":
                    canvas.drawArc(new RectF(4, 4, 20, 20), -50, 300, false, paint);
                    path(canvas, 20, 3, 20, 8, 15, 8);
                    break;
                case "search":
                    canvas.drawCircle(10.5f, 10.5f, 6, paint);
                    path(canvas, 15.5f, 15.5f, 21, 21);
                    break;
                case "plus":
                    path(canvas, 12, 5, 12, 19);
                    path(canvas, 5, 12, 19, 12);
                    break;
                case "chevron": path(canvas, 9, 6, 15, 12, 9, 18); break;
                case "back":
                    path(canvas, 11, 5, 4, 12, 11, 19);
                    path(canvas, 4, 12, 20, 12);
                    break;
                case "dots": dot(canvas, 5, 12, 1.5f); dot(canvas, 12, 12, 1.5f); dot(canvas, 19, 12, 1.5f); break;
                case "file":
                    path(canvas, 5, 3, 14, 3, 19, 8, 19, 21, 5, 21, 5, 3);
                    path(canvas, 14, 3, 14, 8, 19, 8);
                    path(canvas, 8, 12, 16, 12);
                    path(canvas, 8, 16, 14, 16);
                    break;
                case "image":
                    canvas.drawRoundRect(new RectF(3, 4, 21, 20), 2, 2, paint);
                    canvas.drawCircle(8, 9, 1.5f, paint);
                    path(canvas, 4, 18, 10, 13, 13, 16, 16, 11, 20, 17);
                    break;
                case "star":
                    path(canvas, 12, 3, 15, 9, 22, 10, 17, 15, 18, 21, 12, 18, 6, 21, 7, 15, 2, 10, 9, 9, 12, 3);
                    break;
                case "activity": path(canvas, 2, 13, 7, 13, 10, 5, 14, 19, 17, 10, 19, 13, 22, 13); break;
                case "upload":
                    path(canvas, 6, 10, 12, 4, 18, 10);
                    path(canvas, 12, 4, 12, 16);
                    path(canvas, 4, 15, 4, 20, 20, 20, 20, 15);
                    break;
                case "download":
                    path(canvas, 6, 10, 12, 16, 18, 10);
                    path(canvas, 12, 4, 12, 16);
                    path(canvas, 4, 16, 4, 20, 20, 20, 20, 16);
                    break;
                case "sort":
                    path(canvas, 3, 6, 16, 6);
                    path(canvas, 3, 12, 12, 12);
                    path(canvas, 3, 18, 8, 18);
                    path(canvas, 18, 10, 18, 20, 21, 17);
                    path(canvas, 15, 17, 18, 20);
                    break;
                case "lock":
                    canvas.drawRoundRect(new RectF(5, 10, 19, 21), 2, 2, paint);
                    canvas.drawArc(new RectF(8, 2, 16, 14), 180, 180, false, paint);
                    path(canvas, 8, 8, 8, 10);
                    path(canvas, 16, 8, 16, 10);
                    path(canvas, 12, 14, 12, 17);
                    break;
                case "warning":
                    path(canvas, 12, 3, 22, 20, 2, 20, 12, 3);
                    path(canvas, 12, 9, 12, 13);
                    dot(canvas, 12, 16.5f, 0.8f);
                    break;
                case "close":
                    path(canvas, 6, 6, 18, 18);
                    path(canvas, 6, 18, 18, 6);
                    break;
                case "eye":
                case "eye-off":
                    canvas.drawOval(new RectF(2, 7, 22, 17), paint);
                    canvas.drawCircle(12, 12, 3, paint);
                    if (type.equals("eye-off")) path(canvas, 4, 4, 20, 20);
                    break;
                default: break;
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
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        NasArt(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float scale = Math.min(getWidth() / 166f, getHeight() / 122f);
            canvas.save();
            canvas.translate((getWidth() - 166 * scale) / 2f, (getHeight() - 122 * scale) / 2f);
            canvas.scale(scale, scale);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(0.9f);
            paint.setColor(0x4FCDD6FF);
            canvas.drawCircle(99, 60, 51, paint);
            canvas.drawCircle(99, 60, 62, paint);
            canvas.drawOval(new RectF(24, 58, 163, 94), paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x503442A7);
            canvas.drawOval(new RectF(48, 99, 151, 115), paint);

            polygon(canvas, 0xFF7289F6, 51, 40, 77, 22, 148, 31, 125, 51);
            polygon(canvas, 0xFF22358C, 125, 51, 148, 31, 148, 85, 125, 104);
            polygon(canvas, 0xFF4B63D4, 51, 40, 125, 51, 125, 104, 51, 92);
            polygon(canvas, 0xFFABB9FF, 56, 47, 121, 56, 121, 98, 56, 88);
            polygon(canvas, 0xFF5267CB, 62, 54, 115, 62, 115, 75, 62, 67);
            polygon(canvas, 0xFF5267CB, 62, 71, 115, 79, 115, 92, 62, 84);
            paint.setColor(0xFFC8D3FF);
            canvas.drawRoundRect(new RectF(67, 59, 87, 62), 1.5f, 1.5f, paint);
            canvas.drawRoundRect(new RectF(67, 76, 87, 79), 1.5f, 1.5f, paint);
            paint.setColor(0xFF75FFE3);
            canvas.drawCircle(108, 67, 2.2f, paint);
            canvas.drawCircle(108, 84, 2.2f, paint);
            canvas.drawCircle(41, 28, 2.4f, paint);
            canvas.drawCircle(153, 52, 2.3f, paint);
            paint.setColor(0xCFDBE1FF);
            canvas.drawCircle(25, 69, 1.9f, paint);
            canvas.drawCircle(132, 13, 1.8f, paint);
            canvas.drawCircle(134, 109, 1.6f, paint);
            canvas.restore();
        }

        private void polygon(Canvas canvas, int color, float... points) {
            Path path = new Path();
            path.moveTo(points[0], points[1]);
            for (int index = 2; index < points.length; index += 2) path.lineTo(points[index], points[index + 1]);
            path.close();
            paint.setColor(color);
            canvas.drawPath(path, paint);
        }
    }
}
