package com.example.videoplayer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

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

    private static final int COLOR_PLAYED = 0xFF3B7BFF;
    private static final int COLOR_BUFFERED = 0xFFA0A0A0;
    private static final int COLOR_TRACK = 0xFF6E6E6E;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    private long duration;
    private long position;
    private long buffered;
    private long[] starts = new long[0];
    private boolean dragging;
    private Listener listener;

    public ChapterSeekBar(Context context) {
        this(context, null);
    }

    public ChapterSeekBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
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
                resolveSize((int) dp(40), heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float padL = dp(8);
        float w = getWidth() - 2 * padL;
        float cy = getHeight() / 2f;
        float th = dp(dragging ? 5 : 3);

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
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(playedX, cy, dp(dragging ? 10 : 8), paint);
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
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                if (listener != null) listener.onScrubStart();
                moveTo(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) moveTo(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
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
