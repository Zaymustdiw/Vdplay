package com.example.videoplayer;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;

import androidx.media3.ui.CaptionStyleCompat;
import androidx.media3.ui.SubtitleView;

import java.io.File;

/** User-chosen subtitle appearance, saved between sessions and applied to the player's SubtitleView. */
final class SubtitleStyle {

    static final String[] FONT_NAMES = {
            "Default", "Medium", "Light", "Condensed", "Serif", "Mono", "Casual", "Cursive", "Black"};
    static final String[] FONT_FAMILIES = {
            "sans-serif", "sans-serif-medium", "sans-serif-light", "sans-serif-condensed",
            "serif", "monospace", "casual", "cursive", "sans-serif-black"};

    static final String[] BG_NAMES = {"None", "Light", "Dark", "Solid"};
    static final int[] BG_COLORS = {Color.TRANSPARENT, 0x66000000, 0xB3000000, 0xFF000000};

    static final String[] EDGE_NAMES = {"None", "Outline", "Shadow", "Raised"};
    static final int[] EDGE_TYPES = {
            CaptionStyleCompat.EDGE_TYPE_NONE,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
            CaptionStyleCompat.EDGE_TYPE_RAISED};

    static final int[] COLORS = {
            0xFFFFFFFF, 0xFFFFE066, 0xFF7DF9FF, 0xFF7CFC7C,
            0xFFFFA94D, 0xFFFF7EB6, 0xFFC8C8C8, 0xFF000000};

    static final int DEFAULT_SIZE = 100;
    static final int DEFAULT_POS = 8;

    int sizePct = DEFAULT_SIZE;   // 50..250
    int color = 0xFFFFFFFF;
    int bg = 0;                   // index into BG_*, default: no background
    int edge = 1;                 // index into EDGE_*, default: outline
    int font = 0;                 // index into FONT_*, or -1 for the custom font
    boolean bold;
    boolean italic;
    int posPct = DEFAULT_POS;     // distance from the bottom, 0..40
    boolean original;             // use the styling stored in the subtitle file
    String customPath;
    String customName;

    static SubtitleStyle load(Context c) {
        SharedPreferences p = Util.prefs(c);
        SubtitleStyle s = new SubtitleStyle();
        s.sizePct = p.getInt("sub_size", DEFAULT_SIZE);
        s.color = p.getInt("sub_color", 0xFFFFFFFF);
        s.bg = clamp(p.getInt("sub_bg", 0), 0, BG_COLORS.length - 1);
        s.edge = clamp(p.getInt("sub_edge", 1), 0, EDGE_TYPES.length - 1);
        s.font = p.getInt("sub_font", 0);
        s.bold = p.getBoolean("sub_bold", false);
        s.italic = p.getBoolean("sub_italic", false);
        s.posPct = p.getInt("sub_pos", DEFAULT_POS);
        s.original = p.getBoolean("sub_original", false);
        s.customPath = p.getString("sub_font_path", null);
        s.customName = p.getString("sub_font_name", null);
        if (s.customPath != null && !new File(s.customPath).exists()) {
            s.customPath = null;
            s.customName = null;
        }
        if (s.font == -1 && s.customPath == null) s.font = 0;
        return s;
    }

    void save(Context c) {
        Util.prefs(c).edit()
                .putInt("sub_size", sizePct)
                .putInt("sub_color", color)
                .putInt("sub_bg", bg)
                .putInt("sub_edge", edge)
                .putInt("sub_font", font)
                .putBoolean("sub_bold", bold)
                .putBoolean("sub_italic", italic)
                .putInt("sub_pos", posPct)
                .putBoolean("sub_original", original)
                .putString("sub_font_path", customPath)
                .putString("sub_font_name", customName)
                .apply();
    }

    /** Back to the defaults; keeps an imported custom font file available. */
    void reset() {
        sizePct = DEFAULT_SIZE;
        color = 0xFFFFFFFF;
        bg = 0;
        edge = 1;
        font = 0;
        bold = false;
        italic = false;
        posPct = DEFAULT_POS;
        original = false;
    }

    Typeface typeface() {
        Typeface base;
        if (font == -1 && customPath != null) {
            try {
                base = Typeface.createFromFile(customPath);
            } catch (Exception e) {
                base = Typeface.DEFAULT;
            }
        } else {
            base = Typeface.create(FONT_FAMILIES[clamp(font, 0, FONT_FAMILIES.length - 1)],
                    Typeface.NORMAL);
        }
        int style = (bold ? Typeface.BOLD : 0) | (italic ? Typeface.ITALIC : 0);
        return Typeface.create(base, style);
    }

    int backgroundColor() {
        return BG_COLORS[bg];
    }

    int edgeType() {
        return EDGE_TYPES[edge];
    }

    void applyTo(SubtitleView view) {
        if (view == null) return;
        view.setApplyEmbeddedStyles(original);
        view.setApplyEmbeddedFontSizes(original);
        view.setStyle(new CaptionStyleCompat(
                color, backgroundColor(), Color.TRANSPARENT, edgeType(), Color.BLACK, typeface()));
        view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * sizePct / 100f);
        view.setBottomPaddingFraction(posPct / 100f);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
