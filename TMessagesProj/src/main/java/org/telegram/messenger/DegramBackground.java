package org.telegram.messenger;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Draws the DeGram background picture. Call draw(canvas, view) at the start of a view's
 * dispatchDraw(): it paints above the view's own background but below all of its children
 * (messages, dialogs, channels).
 */
public class DegramBackground {

    private static Bitmap bitmap;
    private static boolean failed;
    private static final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private static final RectF dst = new RectF();

    /** Picture opacity: 0..255. */
    public static final int ALPHA = 140;

    private static Bitmap get() {
        if (bitmap == null && !failed) {
            try {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = 2; // 1440 px wide source -> 720 px, plenty for a background
                bitmap = BitmapFactory.decodeResource(ApplicationLoader.applicationContext.getResources(), R.drawable.degram_bg, opts);
                paint.setAlpha(ALPHA);
            } catch (Throwable t) {
                FileLog.e(t);
            }
            if (bitmap == null) {
                failed = true;
            }
        }
        return bitmap;
    }

    public static void draw(Canvas canvas, View view) {
        final Bitmap b = get();
        if (b == null) {
            return;
        }
        final int w = view.getMeasuredWidth();
        final int h = view.getMeasuredHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        final float scale = Math.min(w / (float) b.getWidth(), h / (float) b.getHeight());
        final float dw = b.getWidth() * scale;
        final float dh = b.getHeight() * scale;
        final float left = (w - dw) / 2f;
        final float top = (h - dh) / 2f;
        dst.set(left, top, left + dw, top + dh);
        canvas.drawBitmap(b, null, dst, paint);
    }
}
