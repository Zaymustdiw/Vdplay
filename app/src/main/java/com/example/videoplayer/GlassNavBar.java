package com.example.videoplayer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

/**
 * Floating liquid-glass tab bar. A glossy blob sits behind the selected icon; you can drag it
 * along the bar and it stretches with your finger's speed, then springs onto the nearest tab.
 * A tap on any icon sends the blob there. The blob is drawn by the bar itself (not a child
 * view) so its size and position are always exact.
 */
public class GlassNavBar extends LiquidGlassView {

    public interface Listener {
        /** @return true to keep this tab selected, false to snap back to the previous one. */
        boolean onItem(int index);
    }

    private final LinearLayout row;
    private final float density;
    private final int pad;
    private final Paint blobFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blobRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF blobRect = new RectF();

    // Blob state: left edge in px, grow (1 = rest), stretch (extra width factor).
    private final FloatValueHolder posValue = new FloatValueHolder(0f);
    private final FloatValueHolder growValue = new FloatValueHolder(1f);
    private SpringAnimation posSpring;
    private SpringAnimation growSpring;
    private float stretch;

    private int count;
    private int selected;
    private int hover = -1;
    private float cellW;
    private float blobW;
    private boolean holding;
    private float grabOffset;
    private VelocityTracker tracker;
    private Listener listener;

    public GlassNavBar(Context context) {
        this(context, null);
    }

    public GlassNavBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        pad = Math.round(6 * density);

        blobRim.setStyle(Paint.Style.STROKE);
        blobRim.setStrokeWidth(Math.max(1f, density));
        blobRim.setColor(0x59FFFFFF);

        row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(pad, 0, pad, 0);
        addView(row, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        growSpring = new SpringAnimation(growValue);
        growSpring.setSpring(new SpringForce(1f).setStiffness(600f).setDampingRatio(0.55f));
        growSpring.setMinimumVisibleChange(0.002f);
        growSpring.addUpdateListener((a, v, vel) -> invalidate());
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setIcons(int... drawables) {
        row.removeAllViews();
        count = drawables.length;
        for (int res : drawables) {
            ImageView iv = new ImageView(getContext());
            iv.setImageResource(res);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int p = Math.round(20 * density);
            iv.setPadding(p, p, p, p);
            iv.setColorFilter(0xFFFFFFFF);
            row.addView(iv, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        selected = Math.min(selected, Math.max(0, count - 1));
        measureCells();
        snapTo(selected);
    }

    public void setSelected(int index, boolean animate) {
        if (count == 0) return;
        selected = Math.max(0, Math.min(count - 1, index));
        if (holding) return;
        if (animate) springTo(blobLeft(selected), 0f);
        else snapTo(selected);
    }

    public int getSelectedIndex() {
        return selected;
    }

    // ---- geometry ---------------------------------------------------------

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        measureCells();
        if (!holding) snapTo(selected);
        blobFill.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0x4DFFFFFF, 0x26FFFFFF}, null, Shader.TileMode.CLAMP));
    }

    private void measureCells() {
        int w = getWidth();
        if (count == 0 || w <= 0) return;
        cellW = (w - 2f * pad) / count;
        blobW = cellW - 6 * density;
    }

    private float blobLeft(float cell) {
        return pad + cell * cellW + (cellW - blobW) / 2f;
    }

    private void snapTo(int cell) {
        if (posSpring != null) posSpring.cancel();
        posValue.setValue(blobLeft(cell));
        stretch = 0f;
        refreshIcons(cell);
        invalidate();
    }

    private void springTo(float target, float velocity) {
        if (posSpring != null) posSpring.cancel();
        SpringAnimation a = new SpringAnimation(posValue);
        a.setSpring(new SpringForce(target).setStiffness(420f).setDampingRatio(0.62f));
        a.setMinimumVisibleChange(0.5f);
        a.setStartVelocity(velocity);
        a.addUpdateListener((anim, value, v) -> {
            stretch = Math.min(0.22f, Math.abs(v) / 9000f);
            refreshIcons((value - pad - (cellW - blobW) / 2f) / cellW);
            invalidate();
        });
        a.addEndListener((anim, canceled, value, v) -> {
            if (!canceled) {
                stretch = 0f;
                invalidate();
            }
        });
        posSpring = a;
        a.start();
    }

    private void growTo(float target) {
        growSpring.getSpring().setFinalPosition(target);
        growSpring.start();
    }

    /** Brightens the icons the blob is over. {@code at} is the blob's position in cell units. */
    private void refreshIcons(float at) {
        for (int i = 0; i < row.getChildCount(); i++) {
            float d = Math.min(1f, Math.abs(i - at));
            ((ImageView) row.getChildAt(i)).setImageAlpha(Math.round(255 * (0.62f + 0.38f * (1f - d))));
        }
    }

    // ---- drawing ----------------------------------------------------------

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (count > 0 && blobW > 0) {
            float h = getHeight();
            float inset = 7 * density;
            float left = posValue.getValue();
            float cx = left + blobW / 2f;
            float cy = h / 2f;
            float g = growValue.getValue();
            float sx = g * (1f + stretch);
            float sy = g * (1f - stretch * 0.3f);
            blobRect.set(left, inset, left + blobW, h - inset);
            float r = blobRect.height() / 2f;
            canvas.save();
            canvas.scale(sx, sy, cx, cy);
            canvas.drawRoundRect(blobRect, r, r, blobFill);
            canvas.drawRoundRect(blobRect, r, r, blobRim);
            canvas.restore();
        }
        super.dispatchDraw(canvas);
    }

    // ---- touch ------------------------------------------------------------

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (count == 0 || cellW <= 0) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                holding = true;
                if (tracker != null) tracker.recycle();
                tracker = VelocityTracker.obtain();
                tracker.addMovement(e);
                if (posSpring != null) posSpring.cancel();
                float left = posValue.getValue();
                boolean onBlob = e.getX() >= left && e.getX() <= left + blobW;
                // Grab the blob where it is touched; a tap elsewhere pulls it under the finger.
                grabOffset = onBlob ? e.getX() - left : blobW / 2f;
                hover = -1;
                growTo(1.1f);
                dragTo(e.getX());
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (tracker != null) tracker.addMovement(e);
                dragTo(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                float vel = 0f;
                if (tracker != null) {
                    tracker.computeCurrentVelocity(1000);
                    vel = tracker.getXVelocity();
                    tracker.recycle();
                    tracker = null;
                }
                holding = false;
                growTo(1f);
                float centre = posValue.getValue() + blobW / 2f + vel * 0.08f;
                int cell = Math.max(0, Math.min(count - 1, (int) ((centre - pad) / cellW)));
                boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                if (!up) cell = selected;
                int previous = selected;
                selected = cell;
                springTo(blobLeft(cell), vel);
                if (up) {
                    boolean keep = listener == null || listener.onItem(cell);
                    if (!keep) {
                        selected = previous;
                        springTo(blobLeft(previous), 0f);
                    }
                }
                return true;
            }
            default:
                return true;
        }
    }

    private void dragTo(float x) {
        float min = blobLeft(0) - 6 * density;
        float max = blobLeft(count - 1) + 6 * density;
        float left = Math.max(min, Math.min(max, x - grabOffset));
        posValue.setValue(left);
        float at = (left - pad - (cellW - blobW) / 2f) / cellW;
        refreshIcons(at);
        invalidate();
        int cell = Math.max(0, Math.min(count - 1, Math.round(at)));
        if (cell != hover) {
            if (hover != -1) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            hover = cell;
        }
    }
}
