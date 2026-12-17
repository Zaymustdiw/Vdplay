package com.example.videoplayer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import java.util.ArrayList;
import java.util.List;

/**
 * Seek bar that draws a gap at every chapter boundary, like the reference
 * player. With no chapters it is a plain bar. Reports scrubbing through Listener.
 */
public class ChapterSeekBar extends View {

    public interface Listener {
        void onScrubStart();

        void onScrubMove(long positionMs);

        void onScrubStop(long positionMs);
    }

    private static final int COLOR_PLAYED = 0xFF4C7DFF;
    private static final int COLOR_BUFFERED = 0x80FFFFFF;
    private static final int COLOR_TRACK = 0x40FFFFFF;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    private long duration;
    private long position;
    private long buffered;
    private long[] starts = new long[0];
    private boolean dragging;
    private Listener listener;

    // Spring-driven thumb: grows while held, stretches with finger speed.
    private final FloatValueHolder growValue = new FloatValueHolder(0f);
    private final FloatValueHolder stretchValue = new FloatValueHolder(0f);
    private SpringAnimation growSpring;
    private SpringAnimation stretchSpring;
    private float lastX;

    public ChapterSeekBar(Context context) {
        this(context, null);
    }

    public ChapterSeekBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        growSpring = new SpringAnimation(growValue);
        growSpring.setSpring(new SpringForce(0f).setStiffness(520f).setDampingRatio(0.5f));
        growSpring.setMinimumVisibleChange(0.002f);
        growSpring.addUpdateListener((a, v, vel) -> invalidate());
        stretchSpring = new SpringAnimation(stretchValue);
        stretchSpring.setSpring(new SpringForce(0f).setStiffness(300f).setDampingRatio(0.55f));
        stretchSpring.setMinimumVisibleChange(0.002f);
        stretchSpring.addUpdateListener((a, v, vel) -> invalidate());
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setChapters(long[] chapterStartsMs) {
        starts = chapterStartsMs == null ? new long[0] : chapterStartsMs;
        invalidate();
    }

    public void setState(long positionMs, long bufferedMs, long durationMs) {
        if (dragging) return;
        position = positionMs;
        buffered = bufferedMs;
        duration = durationMs;
        invalidate();
    }

    private float dp(float v) {
        return v * density;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(
                resolveSize((int) dp(200), widthSpec),
                resolveSize((int) dp(44), heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float padL = dp(8);
        float w = getWidth() - 2 * padL;
        float cy = getHeight() / 2f;
        float grow = growValue.getValue();
        float th = dp(3) + dp(3) * Math.max(0f, Math.min(1.4f, grow));

        // Segment boundaries: 0, each chapter start inside the media, duration.
        List<Long> bounds = new ArrayList<>();
        bounds.add(0L);
        if (duration > 0) {
            for (long s : starts) {
                if (s > 0 && s < duration) bounds.add(s);
            }
            bounds.add(duration);
        } else {
            bounds.add(1L);
        }
        long total = duration > 0 ? duration : 1;
        float gap = dp(2);
        float playedX = padL + w * (duration > 0 ? (float) position / total : 0f);
        float bufX = padL + w * (duration > 0 ? (float) buffered / total : 0f);

        for (int i = 0; i < bounds.size() - 1; i++) {
            float x0 = padL + w * bounds.get(i) / total + (i > 0 ? gap / 2 : 0);
            float x1 = padL + w * bounds.get(i + 1) / total
                    - (i < bounds.size() - 2 ? gap / 2 : 0);
            if (x1 <= x0) continue;
            drawBar(canvas, x0, x1, cy, th, COLOR_TRACK);
            if (bufX > x0) drawBar(canvas, x0, Math.min(x1, bufX), cy, th, COLOR_BUFFERED);
            if (playedX > x0) drawBar(canvas, x0, Math.min(x1, playedX), cy, th, COLOR_PLAYED);
        }

        if (duration > 0) {
            float r = dp(7) + dp(5) * grow;
            float st = stretchValue.getValue();
            float rx = r * (1f + st);
            float ry = r * (1f - st * 0.25f);
            if (grow > 0.02f) {
                paint.setColor(0x33FFFFFF);
                canvas.drawCircle(playedX, cy, r + dp(9) * Math.min(1f, grow), paint);
            }
            paint.setColor(0xFFFFFFFF);
            canvas.drawOval(playedX - rx, cy - ry, playedX + rx, cy + ry, paint);
        }
    }

    private void drawBar(Canvas c, float x0, float x1, float cy, float th, int color) {
        paint.setColor(color);
        c.drawRect(x0, cy - th / 2, x1, cy + th / 2, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (duration <= 0) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                lastX = e.getX();
                growSpring.animateToFinalPosition(1f);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                if (listener != null) listener.onScrubStart();
                moveTo(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    float dx = e.getX() - lastX;
                    lastX = e.getX();
                    float target = Math.max(-0.7f, Math.min(0.7f, dx / dp(10)));
                    stretchValue.setValue(Math.abs(target));
                    stretchSpring.animateToFinalPosition(0f);
                    moveTo(e.getX());
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    growSpring.animateToFinalPosition(0f);
                    stretchSpring.animateToFinalPosition(0f);
                    invalidate();
                    if (listener != null) listener.onScrubStop(position);
                }
                return true;
            default:
                return true;
        }
    }

    private void moveTo(float x) {
        float padL = dp(8);
        float w = getWidth() - 2 * padL;
        float frac = Math.max(0f, Math.min(1f, (x - padL) / w));
        position = (long) (frac * duration);
        invalidate();
        if (listener != null) listener.onScrubMove(position);
    }
}
