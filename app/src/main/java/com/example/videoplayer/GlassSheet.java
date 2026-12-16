package com.example.videoplayer;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Frosted-glass popup used for every menu in the app: a translucent rounded card that
 * floats at the bottom (portrait) or on the right (landscape) and blurs what is behind it
 * on Android 12+. Rows are added with choice(), action() or view().
 */
final class GlassSheet {

    static final int ACCENT = 0xFF7FB0FF;

    private final Activity activity;
    private final Dialog dialog;
    private final LinearLayout content;
    private Runnable onDismiss;
    private boolean keyboard;

    GlassSheet(Activity a, String title) {
        activity = a;
        dialog = new Dialog(a, R.style.GlassDialog);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout wrapper = new FrameLayout(a);
        int m = Util.dp(a, 12);
        wrapper.setPadding(m, m, m, m);

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_glass_sheet);
        card.setPadding(0, Util.dp(a, 10), 0, Util.dp(a, 10));

        if (title != null) {
            TextView t = new TextView(a);
            t.setText(title);
            t.setTextSize(20);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextColor(Color.WHITE);
            t.setPadding(Util.dp(a, 24), Util.dp(a, 10), Util.dp(a, 24), Util.dp(a, 10));
            card.addView(t);
        }

        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        boolean landscape = dm.widthPixels > dm.heightPixels;
        int maxH = (int) (dm.heightPixels * (landscape ? 0.74f : 0.62f));
        MaxHeightScrollView sv = new MaxHeightScrollView(a, maxH);
        sv.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        sv.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        wrapper.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dialog.setContentView(wrapper);
        dialog.setOnDismissListener(d -> {
            if (onDismiss != null) onDismiss.run();
        });
    }

    GlassSheet onDismiss(Runnable r) {
        onDismiss = r;
        return this;
    }

    GlassSheet withKeyboard() {
        keyboard = true;
        return this;
    }

    void dismiss() {
        dialog.dismiss();
    }

    // ---- rows -------------------------------------------------------------

    GlassSheet choice(String label, boolean checked, Runnable onPick) {
        LinearLayout row = baseRow();
        ImageView check = new ImageView(activity);
        check.setImageResource(R.drawable.ic_check);
        check.setColorFilter(ACCENT);
        check.setVisibility(checked ? View.VISIBLE : View.INVISIBLE);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                Util.dp(activity, 22), Util.dp(activity, 22));
        cp.setMarginEnd(Util.dp(activity, 14));
        row.addView(check, cp);
        row.addView(text(label, checked), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> {
            dialog.dismiss();
            if (onPick != null) onPick.run();
        });
        content.addView(row);
        return this;
    }

    GlassSheet action(int iconRes, String label, Runnable onClick) {
        LinearLayout row = baseRow();
        ImageView icon = new ImageView(activity);
        icon.setImageResource(iconRes);
        icon.setColorFilter(ACCENT);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                Util.dp(activity, 22), Util.dp(activity, 22));
        ip.setMarginEnd(Util.dp(activity, 14));
        row.addView(icon, ip);
        TextView t = text(label, false);
        t.setTextColor(0xFFBBD2FF);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> {
            dialog.dismiss();
            if (onClick != null) onClick.run();
        });
        content.addView(row);
        return this;
    }

    GlassSheet view(View v) {
        content.addView(v);
        return this;
    }

    void show() {
        Window w = dialog.getWindow();
        if (w != null) {
            DisplayMetrics dm = activity.getResources().getDisplayMetrics();
            boolean landscape = dm.widthPixels > dm.heightPixels;
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.3f;
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            if (landscape) {
                lp.width = Math.min(Util.dp(activity, 440), dm.widthPixels * 55 / 100);
                lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            } else {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                lp.gravity = Gravity.BOTTOM;
            }
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            if (Build.VERSION.SDK_INT >= 31) {
                w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                lp.setBlurBehindRadius(Util.dp(activity, 22));
            }
            if (keyboard) {
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                        | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            w.setAttributes(lp);
        }
        dialog.show();
    }

    // ---- helpers ----------------------------------------------------------

    private LinearLayout baseRow() {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Util.dp(activity, 54));
        row.setPadding(Util.dp(activity, 24), 0, Util.dp(activity, 24), 0);
        row.setBackground(selectable(activity));
        return row;
    }

    private TextView text(String label, boolean strong) {
        TextView t = new TextView(activity);
        t.setText(label);
        t.setTextSize(16);
        t.setTextColor(Color.WHITE);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        if (strong) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static Drawable selectable(Context c) {
        TypedArray ta = c.obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackground});
        try {
            return ta.getDrawable(0);
        } finally {
            ta.recycle();
        }
    }

    static TextView chip(Context c, String text, boolean selected) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(Util.dp(c, 16), Util.dp(c, 9), Util.dp(c, 16), Util.dp(c, 9));
        setChipSelected(t, selected);
        return t;
    }

    static void setChipSelected(TextView t, boolean selected) {
        t.setBackgroundResource(selected ? R.drawable.bg_chip_on : R.drawable.bg_chip_off);
    }

    static TextView sectionLabel(Context c, String s) {
        TextView t = new TextView(c);
        t.setText(s.toUpperCase());
        t.setTextSize(12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(0xFF9EC0FF);
        t.setLetterSpacing(0.08f);
        t.setPadding(0, Util.dp(c, 18), 0, Util.dp(c, 8));
        return t;
    }

    private static final class MaxHeightScrollView extends ScrollView {
        private final int maxHeight;

        MaxHeightScrollView(Context c, int maxHeight) {
            super(c);
            this.maxHeight = maxHeight;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec,
                    MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST));
        }
    }
}
