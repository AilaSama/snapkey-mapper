package io.github.damienllado.snapkeymapper;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** A Material You tilted phone illustration; its screen and Snap Key glow adapt to the active Dynamic Color palette. */
final class PhoneView extends View {
    private static final int[] TILES = {0xFF4285F4, 0xFF34A853, 0xFFFBBC05, 0xFFEA4335, 0xFF8E6BF0, 0xFF2FD39A,
            0xFFE2557A, 0xFF5B8DEF, 0xFFF08A3E, 0xFF12A8A8, 0xFF1DB954, 0xFFD97757};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean listening;
    private float pulse;
    private LinearGradient screenGrad;
    private boolean screenGradNight;
    private final ObjectAnimator floatAnim;
    private final ValueAnimator glow = ValueAnimator.ofFloat(0, 1);

    PhoneView(Context c) {
        super(c);
        setRotationY(-24);
        setRotationX(8);
        setRotation(3);
        setCameraDistance(Ui.dp(c, 900));
        floatAnim = ObjectAnimator.ofFloat(this, "translationY", -Ui.dp(c, 4), Ui.dp(c, 4));
        floatAnim.setDuration(2600);
        floatAnim.setRepeatMode(ValueAnimator.REVERSE);
        floatAnim.setRepeatCount(ValueAnimator.INFINITE);
        floatAnim.start();
        glow.setDuration(1400);
        glow.setRepeatMode(ValueAnimator.REVERSE);
        glow.setRepeatCount(ValueAnimator.INFINITE);
        glow.setInterpolator(new LinearInterpolator());
        // Quantize updates (~28 steps per half-cycle) instead of blasting 120 FPS redraws
        glow.addUpdateListener(a -> {
            float v = (float) a.getAnimatedValue();
            if (Math.abs(v - pulse) >= 0.035f) {
                pulse = v;
                invalidate();
            }
        });
    }

    void setListening(boolean on) {
        listening = on;
        updateAnimState(getWindowVisibility() == VISIBLE);
        if (!on) pulse = 0;
        invalidate();
    }

    private void updateAnimState(boolean visible) {
        if (visible) {
            if (floatAnim.isPaused()) floatAnim.resume();
            else if (!floatAnim.isStarted()) floatAnim.start();
            if (listening) {
                if (glow.isPaused()) glow.resume();
                else if (!glow.isStarted()) glow.start();
            } else {
                glow.cancel();
            }
        } else {
            if (floatAnim.isRunning()) floatAnim.pause();
            if (glow.isRunning()) glow.pause();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateAnimState(visibility == VISIBLE);
    }

    @Override
    protected void onDetachedFromWindow() {
        floatAnim.cancel();
        glow.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        screenGrad = null;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight(), d = Ui.dp(getContext(), 1);
        float left = w * .22f, right = w * .86f, top = h * .04f, bottom = h * .96f;
        // body
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.night ? 0xFF111315 : 0xFF1E2220);
        r.set(left, top, right, bottom);
        canvas.drawRoundRect(r, 18 * d, 18 * d, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * d);
        paint.setColor(Ui.alpha(Ui.accent, 0x88));
        canvas.drawRoundRect(r, 18 * d, 18 * d, paint);
        // screen (cached Dynamic Color gradient)
        paint.setStyle(Paint.Style.FILL);
        r.set(left + 5 * d, top + 5 * d, right - 5 * d, bottom - 5 * d);
        if (screenGrad == null || screenGradNight != Ui.night) {
            int topCol = Ui.night ? Ui.primaryContainer : Ui.accent;
            int botCol = Ui.night ? Ui.bg : Ui.onPrimaryContainer;
            screenGrad = new LinearGradient(0, r.top, 0, r.bottom, topCol, botCol, Shader.TileMode.CLAMP);
            screenGradNight = Ui.night;
        }
        paint.setShader(screenGrad);
        canvas.drawRoundRect(r, 14 * d, 14 * d, paint);
        paint.setShader(null);
        // app tiles
        float cell = (r.width() - 8 * d) / 3, tile = cell - 7 * d, y0 = r.top + 22 * d;
        for (int i = 0; i < TILES.length; i++) {
            float x = r.left + 4 * d + (i % 3) * cell + 3.5f * d, y = y0 + (i / 3) * cell;
            if (y + tile > r.bottom - 6 * d) break;
            paint.setColor(TILES[i]);
            paint.setAlpha(listening ? 245 : 165);
            canvas.drawRoundRect(x, y, x + tile, y + tile, 8 * d, 8 * d, paint);
        }
        paint.setAlpha(255);
        // the Snap Key, upper left edge
        float ky0 = h * .20f, ky1 = h * .36f, kx = left - 1 * d;
        if (listening) {
            float rad = (26 + 14 * pulse) * d;
            paint.setShader(new RadialGradient(kx, (ky0 + ky1) / 2, rad, Ui.alpha(Ui.accent, 0x99), Ui.alpha(Ui.accent, 0x00), Shader.TileMode.CLAMP));
            canvas.drawCircle(kx, (ky0 + ky1) / 2, rad, paint);
            paint.setShader(null);
        }
        paint.setColor(listening ? Ui.accent : Ui.muted);
        canvas.drawRoundRect(kx - 3 * d, ky0, kx + 2 * d, ky1, 2.5f * d, 2.5f * d, paint);
    }
}
