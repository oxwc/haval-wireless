package au.h6gt.wireless;

import android.widget.ImageView;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Dynamic bottom-left sidebar Android Auto return button.
 * Matches the factory white-on-black sidebar icons and only appears on launcher Home
 * (when SideMenuManger hides the Home/Back button), hiding automatically inside AA,
 * during camera overlays, or whenever an inner screen shows the stock Home button.
 */
public final class AaReturnOverlay {
    private static final long SNOOZE_MS = 5000;

    private final Context ctx;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AaMarkView markView;
    private final ImageView bitmapView;
    private View view;
    private final WindowManager.LayoutParams lp;

    private boolean added;
    private boolean shouldBeVisible;
    private final Runnable reshowTask = () -> {
        if (shouldBeVisible) attachIfPermitted();
    };

    public AaReturnOverlay(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.wm = (WindowManager) this.ctx.getSystemService(Context.WINDOW_SERVICE);
        this.markView = new AaMarkView(this.ctx);
        this.bitmapView = new ImageView(this.ctx);
        this.bitmapView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        this.bitmapView.setPadding(10, 10, 10, 10);
        this.view = this.markView;

        this.lp = new WindowManager.LayoutParams(
                84,
                84,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        this.lp.gravity = Gravity.BOTTOM | Gravity.START;
        this.lp.x = -92;
        this.lp.y = 30;

        View.OnClickListener open = v -> {
            Intent i = new Intent(this.ctx, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            try { this.ctx.startActivity(i); } catch (Throwable ignored) {}
        };
        View.OnLongClickListener snooze = v -> {
            main.removeCallbacks(reshowTask);
            detach();
            if (shouldBeVisible) {
                main.postDelayed(reshowTask, SNOOZE_MS);
            }
            return true;
        };
        markView.setOnClickListener(open);
        markView.setOnLongClickListener(snooze);
        bitmapView.setOnClickListener(open);
        bitmapView.setOnLongClickListener(snooze);
    }

    public void show() {
        main.post(() -> {
            shouldBeVisible = true;
            main.removeCallbacks(reshowTask);
            android.graphics.Bitmap b = ThemeIcons.aaIcon(ctx);
            if (b != null) {
                bitmapView.setImageBitmap(b);
                view = bitmapView;
            } else {
                view = markView;
            }
            attachIfPermitted();
        });
    }

    public void hide() {
        main.post(() -> {
            shouldBeVisible = false;
            main.removeCallbacks(reshowTask);
            detach();
        });
    }

    private void attachIfPermitted() {
        if (added || wm == null) return;
        try {
            if (!Settings.canDrawOverlays(ctx)) {
                android.util.Log.w("H6GTWirelessAA", "overlay: cannot draw over");
                return;
            }
            wm.addView(view, lp);
            added = true;
            android.util.Log.i("H6GTWirelessAA", "overlay: attached");
        } catch (Throwable t) {
            android.util.Log.w("H6GTWirelessAA", "overlay: attach failed " + t);
        }
    }

    private void detach() {
        if (!added || wm == null) return;
        try {
            wm.removeViewImmediate(view);
        } catch (Throwable ignored) {}
        added = false;
    }


    /** Minimalist non-filled Android Auto mark: stroked outer triangle and inner chevron. */
    private static final class AaMarkView extends View {
        private final Path outer = new Path();
        private final Path inner = new Path();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        AaMarkView(Context context) {
            super(context);
            paint.setColor(0xFFF0F3F7);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(5f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            outer.moveTo(54, 6);
            outer.lineTo(9, 84);
            outer.lineTo(99, 84);
            outer.close();
            inner.moveTo(54, 38);
            inner.lineTo(20, 98);
            inner.lineTo(54, 86);
            inner.lineTo(88, 98);
            inner.close();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float scale = Math.min(w, h) / 108f;
            canvas.save();
            canvas.scale(scale, scale);
            canvas.drawPath(outer, paint);
            canvas.drawPath(inner, paint);
            canvas.restore();
        }
    }
}
