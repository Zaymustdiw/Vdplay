package com.example.videoplayer;

import android.content.Context;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

/**
 * Floating liquid-glass tab bar. A glossy blob sits behind the selected icon; you can drag it
 * along the bar and it stretches with your finger's speed, then springs onto the nearest tab.
 * A tap on any icon sends the blob there.
 */
public class GlassNavBar extends LiquidGlassView {

    public interface Listener {
        /** @return true to keep this tab selected, false to snap back to the previous one. */
        boolean onItem(int index);
    }

    private final View blob;
    private final LinearLayout row;
    private final float density;
    private final int pad;

    private int count;
    private int selected;
    private int hover = -1;
    private float cellW;
    private float blobW;
    private boolean holding;
    private float grabOffset;
    private VelocityTracker tracker;
    private SpringAnimation moveSpring;
    private Listener listener;

    public GlassNavBar(Context context) {
        this(context, null);
    }

    public GlassNavBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        pad = Math.round(6 * density);

        blob = new View(context);
        blob.setBackgroundResource(R.drawable.bg_nav_blob);
        addView(blob, new LayoutParams(Math.round(60 * density),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));

        row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(pad, 0, pad, 0);
        addView(row, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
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
        refreshIcons(selected * 1f);
        layoutBlob();
        post(() -> placeBlob(selected, false));
    }

    public void setSelected(int index, boolean animate) {
        if (count == 0) return;
        selected = Math.max(0, Math.min(count - 1, index));
        if (!holding) placeBlob(selected, animate);
    }

    public int getSelectedIndex() {
        return selected;
    }

    // ---- layout -----------------------------------------------------------

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        layoutBlob();
    }

    /** Sizes the blob to one tab cell. Needs both the icons and the bar's size, in either order. */
    private void layoutBlob() {
        int w = getWidth();
        int h = getHeight();
        if (count == 0 || w <= 0 || h <= 0) return;
        cellW = (w - 2f * pad) / count;
        blobW = cellW - 6 * density;
        int ph = Math.round(7 * density);
        LayoutParams lp = (LayoutParams) blob.getLayoutParams();
        lp.width = Math.round(blobW);
        lp.height = h - 2 * ph;
        lp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        lp.topMargin = 0;
        lp.bottomMargin = 0;
        blob.setLayoutParams(lp);
        blob.setTranslationX(blobLeft(selected));
    }

    private float blobLeft(float cell) {
        return pad + cell * cellW + (cellW - blobW) / 2f;
    }

    private void placeBlob(int index, boolean animate) {
        if (cellW <= 0) {
            cellW = (getWidth() - 2f * pad) / Math.max(1, count);
            blobW = cellW - 6 * density;
        }
        float target = blobLeft(index);
        refreshIcons(index);
        if (!animate) {
            if (moveSpring != null) moveSpring.cancel();
            blob.setTranslationX(target);
            return;
        }
        springTo(target, 0f);
    }

    private void springTo(float target, float velocity) {
        if (moveSpring != null) moveSpring.cancel();
        SpringAnimation a = new SpringAnimation(blob, DynamicAnimation.TRANSLATION_X);
        SpringForce f = new SpringForce(target);
        f.setStiffness(420f);
        f.setDampingRatio(0.62f);
        a.setSpring(f);
        a.setStartVelocity(velocity);
        a.addUpdateListener((anim, value, v) -> {
            refreshIcons((value - pad - (cellW - blobW) / 2f) / cellW);
            blob.setScaleX(1f + Math.min(0.22f, Math.abs(v) / 9000f));
        });
        a.addEndListener((anim, canceled, value, v) -> {
            if (!canceled) blob.setScaleX(1f);
        });
        moveSpring = a;
        a.start();
    }

    /** Brightens the icons the blob is over. {@code at} is the blob's position in cell units. */
    private void refreshIcons(float at) {
        for (int i = 0; i < row.getChildCount(); i++) {
            float d = Math.min(1f, Math.abs(i - at));
            ((ImageView) row.getChildAt(i)).setImageAlpha(Math.round(255 * (0.62f + 0.38f * (1f - d))));
        }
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
                if (moveSpring != null) moveSpring.cancel();
                float left = blob.getTranslationX();
                boolean onBlob = e.getX() >= left && e.getX() <= left + blobW;
                // Grab the blob where it is touched; a tap elsewhere pulls it under the finger.
                grabOffset = onBlob ? e.getX() - left : blobW / 2f;
                hover = -1;
                Fx.scaleTo(blob, 1.14f, 700f, 0.7f);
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
                Fx.scaleTo(blob, 1f, 380f, 0.45f);
                float centre = blob.getTranslationX() + blobW / 2f + vel * 0.08f;
                int cell = Math.max(0, Math.min(count - 1,
                        (int) ((centre - pad) / cellW)));
                if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) cell = selected;
                int previous = selected;
                selected = cell;
                springTo(blobLeft(cell), vel);
                if (cell != previous || e.getActionMasked() == MotionEvent.ACTION_UP) {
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
        blob.setTranslationX(left);
        float at = (left - pad - (cellW - blobW) / 2f) / cellW;
        refreshIcons(at);
        int cell = Math.max(0, Math.min(count - 1, Math.round(at)));
        if (cell != hover) {
            if (hover != -1) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            hover = cell;
        }
    }
}
