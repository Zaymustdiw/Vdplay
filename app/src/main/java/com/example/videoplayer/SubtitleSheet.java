package com.example.videoplayer;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The "Subtitle style" glass sheet: live preview plus size, font, colour, background, edge and position. */
final class SubtitleSheet {

    private SubtitleSheet() {}

    static void show(Activity a, SubtitleStyle st, Runnable onChange,
                     Runnable pickFont, Runnable onClosed) {
        GlassSheet sheet = new GlassSheet(a, "Subtitle style").onDismiss(onClosed);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Util.dp(a, 24), 0, Util.dp(a, 24), Util.dp(a, 14));

        // ---- live preview ----
        FrameLayout previewBox = new FrameLayout(a);
        previewBox.setBackgroundResource(R.drawable.bg_preview);
        TextView preview = new TextView(a);
        preview.setText("The quick brown fox jumps over the lazy dog");
        preview.setGravity(Gravity.CENTER);
        preview.setPadding(Util.dp(a, 8), Util.dp(a, 2), Util.dp(a, 8), Util.dp(a, 2));
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        pp.setMargins(Util.dp(a, 14), Util.dp(a, 26), Util.dp(a, 14), Util.dp(a, 26));
        previewBox.addView(preview, pp);
        box.addView(previewBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Runnable refresh = () -> {
            st.save(a);
            onChange.run();
            updatePreview(a, preview, st);
        };
        updatePreview(a, preview, st);

        // ---- size ----
        TextView sizeLabel = GlassSheet.sectionLabel(a, "Size  " + st.sizePct + "%");
        box.addView(sizeLabel);
        SeekBar sizeBar = seekBar(a, 200, st.sizePct - 50);
        sizeBar.setOnSeekBarChangeListener(new Watcher(p -> {
            st.sizePct = 50 + p;
            sizeLabel.setText("SIZE  " + st.sizePct + "%");
            refresh.run();
        }));
        box.addView(sizeBar);

        // ---- font ----
        box.addView(GlassSheet.sectionLabel(a, "Font"));
        List<TextView> fontChips = new ArrayList<>();
        LinearLayout fontRow = new LinearLayout(a);
        fontRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < SubtitleStyle.FONT_NAMES.length; i++) {
            final int idx = i;
            TextView chip = GlassSheet.chip(a, SubtitleStyle.FONT_NAMES[i], st.font == i);
            chip.setTypeface(android.graphics.Typeface.create(
                    SubtitleStyle.FONT_FAMILIES[i], android.graphics.Typeface.NORMAL));
            chip.setOnClickListener(v -> {
                st.font = idx;
                selectOnly(fontChips, idx);
                refresh.run();
            });
            fontChips.add(chip);
            addChip(a, fontRow, chip);
        }
        if (st.customPath != null) {
            final int customIdx = fontChips.size();
            TextView chip = GlassSheet.chip(a, st.customName == null ? "Custom" : st.customName,
                    st.font == -1);
            chip.setOnClickListener(v -> {
                st.font = -1;
                selectOnly(fontChips, customIdx);
                refresh.run();
            });
            fontChips.add(chip);
            addChip(a, fontRow, chip);
        }
        if (pickFont != null) {
            TextView addFont = GlassSheet.chip(a, "+ Add font file", false);
            addFont.setOnClickListener(v -> {
                sheet.dismiss();
                pickFont.run();
            });
            addChip(a, fontRow, addFont);
        }
        box.addView(scroll(a, fontRow));

        // ---- style toggles ----
        LinearLayout styleRow = new LinearLayout(a);
        styleRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView boldChip = GlassSheet.chip(a, "Bold", st.bold);
        boldChip.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        boldChip.setOnClickListener(v -> {
            st.bold = !st.bold;
            GlassSheet.setChipSelected(boldChip, st.bold);
            refresh.run();
        });
        TextView italicChip = GlassSheet.chip(a, "Italic", st.italic);
        italicChip.setTypeface(android.graphics.Typeface.defaultFromStyle(
                android.graphics.Typeface.ITALIC));
        italicChip.setOnClickListener(v -> {
            st.italic = !st.italic;
            GlassSheet.setChipSelected(italicChip, st.italic);
            refresh.run();
        });
        addChip(a, styleRow, boldChip);
        addChip(a, styleRow, italicChip);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = Util.dp(a, 10);
        box.addView(styleRow, sp);

        // ---- colour ----
        box.addView(GlassSheet.sectionLabel(a, "Text colour"));
        LinearLayout colorRow = new LinearLayout(a);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        List<View> swatches = new ArrayList<>();
        for (int c : SubtitleStyle.COLORS) {
            View sw = new View(a);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Util.dp(a, 38), Util.dp(a, 38));
            lp.setMarginEnd(Util.dp(a, 12));
            sw.setOnClickListener(v -> {
                st.color = c;
                paintSwatches(a, swatches, st.color);
                refresh.run();
            });
            swatches.add(sw);
            colorRow.addView(sw, lp);
        }
        paintSwatches(a, swatches, st.color);
        box.addView(scroll(a, colorRow));

        // ---- background ----
        box.addView(GlassSheet.sectionLabel(a, "Background"));
        box.addView(scroll(a, chipGroup(a, SubtitleStyle.BG_NAMES, st.bg, i -> {
            st.bg = i;
            refresh.run();
        })));

        // ---- edge ----
        box.addView(GlassSheet.sectionLabel(a, "Edge"));
        box.addView(scroll(a, chipGroup(a, SubtitleStyle.EDGE_NAMES, st.edge, i -> {
            st.edge = i;
            refresh.run();
        })));

        // ---- position ----
        TextView posLabel = GlassSheet.sectionLabel(a, "Height from bottom  " + st.posPct + "%");
        box.addView(posLabel);
        SeekBar posBar = seekBar(a, 40, st.posPct);
        posBar.setOnSeekBarChangeListener(new Watcher(p -> {
            st.posPct = p;
            posLabel.setText("HEIGHT FROM BOTTOM  " + p + "%");
            refresh.run();
        }));
        box.addView(posBar);

        // ---- original styling ----
        Switch original = new Switch(a);
        original.setText("Use styling from the subtitle file");
        original.setTextColor(0xE6FFFFFF);
        original.setTextSize(15);
        original.setChecked(st.original);
        original.setPadding(0, Util.dp(a, 8), 0, Util.dp(a, 8));
        original.setOnCheckedChangeListener((b, on) -> {
            st.original = on;
            refresh.run();
        });
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        op.topMargin = Util.dp(a, 16);
        box.addView(original, op);

        // ---- reset ----
        TextView reset = GlassSheet.chip(a, "Reset to default", false);
        reset.setOnClickListener(v -> {
            st.reset();
            refresh.run();
            sheet.dismiss();
            show(a, st, onChange, pickFont, onClosed);
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = Util.dp(a, 8);
        box.addView(reset, rp);

        sheet.view(box).show();
    }

    // ---- helpers ----------------------------------------------------------

    private interface IntConsumer {
        void accept(int v);
    }

    private static final class Watcher implements SeekBar.OnSeekBarChangeListener {
        private final IntConsumer consumer;

        Watcher(IntConsumer c) {
            consumer = c;
        }

        @Override
        public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
            if (fromUser) consumer.accept(p);
        }

        @Override
        public void onStartTrackingTouch(SeekBar s) {}

        @Override
        public void onStopTrackingTouch(SeekBar s) {}
    }

    private static SeekBar seekBar(Activity a, int max, int progress) {
        SeekBar s = new SeekBar(a);
        s.setMax(max);
        s.setProgress(progress);
        ColorStateList accent = ColorStateList.valueOf(0xFF5A94FF);
        s.setProgressTintList(accent);
        s.setThumbTintList(accent);
        s.setPadding(Util.dp(a, 4), 0, Util.dp(a, 4), 0);
        return s;
    }

    private static HorizontalScrollView scroll(Activity a, View child) {
        HorizontalScrollView h = new HorizontalScrollView(a);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(child);
        return h;
    }

    private static void addChip(Activity a, LinearLayout row, TextView chip) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(Util.dp(a, 8));
        row.addView(chip, lp);
    }

    private static void selectOnly(List<TextView> chips, int selected) {
        for (int i = 0; i < chips.size(); i++) {
            GlassSheet.setChipSelected(chips.get(i), i == selected);
        }
    }

    private static LinearLayout chipGroup(Activity a, String[] names, int selected,
                                          IntConsumer onPick) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        List<TextView> chips = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = GlassSheet.chip(a, names[i], i == selected);
            chip.setOnClickListener(v -> {
                selectOnly(chips, idx);
                onPick.accept(idx);
            });
            chips.add(chip);
            addChip(a, row, chip);
        }
        return row;
    }

    private static void paintSwatches(Activity a, List<View> swatches, int selectedColor) {
        for (int i = 0; i < swatches.size(); i++) {
            int c = SubtitleStyle.COLORS[i];
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(c);
            boolean sel = c == selectedColor;
            d.setStroke(Util.dp(a, sel ? 3 : 1), sel ? 0xFF7FB0FF : 0x66FFFFFF);
            swatches.get(i).setBackground(d);
        }
    }

    /** Approximates how the subtitle will look using the chosen font, colour and size. */
    private static void updatePreview(Activity a, TextView tv, SubtitleStyle st) {
        tv.setTypeface(st.typeface());
        tv.setTextColor(st.color);
        tv.setBackgroundColor(st.backgroundColor());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.min(40f, 15f * st.sizePct / 100f));
        float d = Util.dp(a, 1);
        switch (st.edge) {
            case 1:
                tv.setShadowLayer(d * 2.5f, 0, 0, Color.BLACK);
                break;
            case 2:
                tv.setShadowLayer(d * 2.5f, d * 2, d * 2, Color.BLACK);
                break;
            case 3:
                tv.setShadowLayer(1f, -d * 1.5f, -d * 1.5f, Color.BLACK);
                break;
            default:
                tv.setShadowLayer(0, 0, 0, Color.TRANSPARENT);
        }
    }
}
