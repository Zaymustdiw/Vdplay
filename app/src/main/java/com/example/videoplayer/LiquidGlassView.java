package com.example.videoplayer;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.Build;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;

/**
 * A container drawn as liquid glass: a live blurred, edge-refracted copy of {@code source}
 * (Android 12+; refraction on 13+), a soft tint, a top sheen and a light rim. On older
 * phones it falls back to a translucent tint. Children are drawn on top, unaffected.
 *
 * The source must not contain this view. While something behind the glass is moving
 * (scrolling, video) call setLive(true) so the copy is refreshed every frame.
 */
public class LiquidGlassView extends FrameLayout {

    private static final String TAG = "LiquidGlass";

    private View source;
    private float cornerPx = -1f;
    private float blurPx;
    private float depthPx;
    private int tint;
    private boolean live;
    private boolean mirrorFailed;
    private GlassMirror mirror;

    private final Path clip = new Path();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    public LiquidGlassView(Context context) {
        this(context, null);
    }

    public LiquidGlassView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        blurPx = 10 * density;
        depthPx = 14 * density;
        tint = 0x40101014;
        if (attrs != null) {
            TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.LiquidGlassView);
            try {
                cornerPx = a.getDimension(R.styleable.LiquidGlassView_glassCorner, -1f);
                tint = a.getColor(R.styleable.LiquidGlassView_glassTint, tint);
                blurPx = a.getDimension(R.styleable.LiquidGlassView_glassBlur, blurPx);
                depthPx = a.getDimension(R.styleable.LiquidGlassView_glassDepth, depthPx);
            } finally {
                a.recycle();
            }
        }
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, density));
        setWillNotDraw(false);
        if (Build.VERSION.SDK_INT >= 31) mirror = new GlassMirror();
    }

    // ---- configuration ----------------------------------------------------

    public void setSource(View v) {
        source = v;
        invalidate();
    }

    public void setLive(boolean on) {
        live = on;
        invalidate();
    }

    public void setCornerPx(float px) {
        cornerPx = px;
        invalidate();
    }

    public void setBlurPx(float px) {
        blurPx = px;
        invalidate();
    }

    public void setDepthPx(float px) {
        depthPx = px;
        invalidate();
    }

    public void setTintColor(int color) {
        tint = color;
        invalidate();
    }

    // ---- drawing ----------------------------------------------------------

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        sheen.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0x33FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        rim.setShader(new LinearGradient(0, 0, w, h,
                new int[]{0xA6FFFFFF, 0x1AFFFFFF, 0x59FFFFFF}, new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float r = cornerPx < 0 ? h / 2f : Math.min(cornerPx, Math.min(w, h) / 2f);
        clip.reset();
        clip.addRoundRect(0, 0, w, h, r, r, Path.Direction.CW);

        boolean mirrored = false;
        if (mirror != null && source != null && !mirrorFailed && source.isAttachedToWindow()) {
            try {
                canvas.save();
                canvas.clipPath(clip);
                mirrored = mirror.draw(canvas, this, source, w, h, r, blurPx, depthPx);
                canvas.restore();
            } catch (Throwable t) {
                mirrorFailed = true;
                Log.w(TAG, "backdrop mirror failed, using tint only", t);
                try {
                    canvas.restore();
                } catch (Throwable ignored) {
                }
            }
        }

        canvas.save();
        canvas.clipPath(clip);
        if (!mirrored) {
            fill.setColor(0xB3202026);
            canvas.drawRect(0, 0, w, h, fill);
        }
        fill.setColor(tint);
        canvas.drawRect(0, 0, w, h, fill);
        canvas.drawRect(0, 0, w, h, sheen);
        canvas.restore();

        canvas.drawPath(clip, rim);

        if (live) postInvalidateOnAnimation();
    }
}
