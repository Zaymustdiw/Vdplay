package com.example.videoplayer;

import android.graphics.Canvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.util.Log;
import android.view.View;

import androidx.annotation.RequiresApi;

/**
 * Draws a live, blurred and lens-refracted copy of another view into a glass view.
 * The copy is recorded into a RenderNode sized to the glass (so the GPU only blurs that
 * small area), blurred with a RenderEffect and, on Android 13+, bent at the edges with an
 * AGSL shader that also adds chromatic dispersion and a specular rim.
 */
@RequiresApi(31)
final class GlassMirror {

    private static final String TAG = "LiquidGlass";

    private static final String AGSL = ""
            + "uniform shader bg;\n"
            + "uniform float2 size;\n"
            + "uniform float radius;\n"
            + "uniform float depth;\n"
            + "\n"
            + "float sdBox(float2 p) {\n"
            + "    float2 hs = size * 0.5;\n"
            + "    float2 q = abs(p - hs) - hs + float2(radius);\n"
            + "    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - radius;\n"
            + "}\n"
            + "\n"
            + "half4 main(float2 p) {\n"
            + "    float d = sdBox(p);\n"
            + "    float2 e = float2(1.0, 0.0);\n"
            + "    float2 g = float2(sdBox(p + e.xy) - sdBox(p - e.xy),\n"
            + "                      sdBox(p + e.yx) - sdBox(p - e.yx));\n"
            + "    g = g / max(length(g), 0.0001);\n"
            + "    float inner = clamp(-d / depth, 0.0, 1.0);\n"
            + "    float bend = pow(1.0 - inner, 3.0);\n"
            + "    float2 off = -g * bend * depth * 1.5;\n"
            + "    half4 c = half4(bg.eval(p + off * 1.07).r,\n"
            + "                    bg.eval(p + off).g,\n"
            + "                    bg.eval(p + off * 0.93).b,\n"
            + "                    1.0);\n"
            + "    float rim = smoothstep(3.0, 0.0, -d);\n"
            + "    float lit = max(dot(g, normalize(float2(-0.55, -0.83))), 0.0);\n"
            + "    float spec = rim * (0.22 + 0.78 * lit);\n"
            + "    c.rgb = c.rgb * 1.06 + half3(spec * 0.5);\n"
            + "    return c;\n"
            + "}\n";

    private final RenderNode node = new RenderNode("liquid-glass");
    private final int[] glassPos = new int[2];
    private final int[] sourcePos = new int[2];

    private RenderEffect effect;
    private int lastW = -1;
    private int lastH = -1;
    private float lastRadius = -1f;
    private float lastBlur = -1f;
    private float lastDepth = -1f;
    private boolean shaderFailed;

    /** Returns true if the mirror was drawn. */
    boolean draw(Canvas canvas, View glass, View source, int w, int h,
                 float radius, float blur, float depth) {
        if (!canvas.isHardwareAccelerated()) return false;
        if (source.getWidth() <= 0 || source.getHeight() <= 0) return false;

        if (effect == null || w != lastW || h != lastH || radius != lastRadius
                || blur != lastBlur || depth != lastDepth) {
            build(w, h, radius, blur, depth);
            lastW = w;
            lastH = h;
            lastRadius = radius;
            lastBlur = blur;
            lastDepth = depth;
        }

        glass.getLocationInWindow(glassPos);
        source.getLocationInWindow(sourcePos);
        int dx = glassPos[0] - sourcePos[0];
        int dy = glassPos[1] - sourcePos[1];

        node.setPosition(0, 0, w, h);
        node.setRenderEffect(effect);
        Canvas rc = node.beginRecording(w, h);
        try {
            rc.translate(-dx, -dy);
            source.draw(rc);
        } finally {
            node.endRecording();
        }
        canvas.drawRenderNode(node);
        return true;
    }

    private void build(int w, int h, float radius, float blur, float depth) {
        RenderEffect blurEffect = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP);
        effect = blurEffect;
        if (Build.VERSION.SDK_INT >= 33 && !shaderFailed) {
            try {
                RuntimeShader shader = new RuntimeShader(AGSL);
                shader.setFloatUniform("size", (float) w, (float) h);
                shader.setFloatUniform("radius", radius);
                shader.setFloatUniform("depth", Math.max(2f, Math.min(depth, Math.min(w, h) * 0.38f)));
                RenderEffect liquid = RenderEffect.createRuntimeShaderEffect(shader, "bg");
                effect = RenderEffect.createChainEffect(liquid, blurEffect);
            } catch (Throwable t) {
                shaderFailed = true;
                Log.w(TAG, "AGSL refraction unavailable, using blur only", t);
            }
        }
    }
}
