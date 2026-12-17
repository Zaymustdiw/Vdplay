package com.example.videoplayer;

import android.app.Activity;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

/**
 * Every menu in the app. A liquid-glass card that lives inside the activity (so it can
 * blur and refract what is behind it), springs in from the bottom (portrait) or the right
 * (landscape) and follows the finger when dragged: let go fast or far enough and it flies
 * away, otherwise it springs back.
 */
final class GlassSheet {

    static final int ACCENT = 0xFF8FB4FF;

    private static GlassSheet current;

    private final Activity activity;
    private final boolean landscape;
    private final ViewGroup host;
    private final FrameLayout overlay;
    private final View scrim;
    private final Card card;
    private final LinearLayout header;
    private final MaxHeightScrollView scroll;
    private final LinearLayout content;
    private final int margin;

    private Runnable onDismiss;
    private boolean keyboard;
    private boolean dismissed;
    private boolean shown;
    private int prevSoftInput;
    private float size;
    private SpringAnimation spring;

    GlassSheet(Activity a, String title) {
        activity = a;
        margin = Util.dp(a, 12);
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        landscape = dm.widthPixels > dm.heightPixels;
        host = a.findViewById(android.R.id.content);

        overlay = new FrameLayout(a);
        scrim = new View(a);
        scrim.setBackgroundColor(Color.BLACK);
        scrim.setAlpha(0f);
        scrim.setOnClickListener(v -> dismiss());
        overlay.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        card = new Card(a);
        card.setCornerPx(Util.dp(a, 28));
        card.setBlurPx(Util.dp(a, 24));
        card.setDepthPx(Util.dp(a, 10));
        card.setTintColor(0xB30C0C10);
        card.setClickable(true);

        LinearLayout column = new LinearLayout(a);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, 0, 0, Util.dp(a, 10));

        header = new LinearLayout(a);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);
        View handle = new View(a);
        handle.setBackgroundResource(R.drawable.bg_handle);
        header.addView(handle, new LinearLayout.LayoutParams(Util.dp(a, 38), Util.dp(a, 4)));
        ((LinearLayout.LayoutParams) handle.getLayoutParams()).topMargin = Util.dp(a, 10);
        if (title != null) {
            TextView t = new TextView(a);
            t.setText(title);
            t.setTextSize(20);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextColor(Color.WHITE);
            t.setPadding(Util.dp(a, 24), Util.dp(a, 14), Util.dp(a, 24), Util.dp(a, 8));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            header.addView(t, tp);
        } else {
            header.addView(new View(a), new LinearLayout.LayoutParams(1, Util.dp(a, 8)));
        }
        column.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int maxH = (int) (dm.heightPixels * (landscape ? 0.62f : 0.58f));
        scroll = new MaxHeightScrollView(a, maxH);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams cp;
        if (landscape) {
            cp = new FrameLayout.LayoutParams(
                    Math.min(Util.dp(a, 420), dm.widthPixels * 55 / 100),
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
        } else {
            cp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        }
        cp.setMargins(margin, margin, margin, margin);
        overlay.addView(card, cp);
    }

    GlassSheet onDismiss(Runnable r) {
        onDismiss = r;
        return this;
    }

    GlassSheet withKeyboard() {
        keyboard = true;
        return this;
    }

    /** Closes the sheet that is open on this activity, if any. Returns true if one was. */
    static boolean dismissCurrent(Activity a) {
        GlassSheet s = current;
        if (s != null && s.activity == a && !s.dismissed) {
            s.dismiss();
            return true;
        }
        return false;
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
            dismiss();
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
        row.addView(text(label, false), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> {
            dismiss();
            if (onClick != null) onClick.run();
        });
        content.addView(row);
        return this;
    }

    GlassSheet view(View v) {
        content.addView(v);
        return this;
    }

    // ---- show / dismiss ---------------------------------------------------

    void show() {
        if (shown) return;
        shown = true;
        if (current != null && !current.dismissed) current.dismiss();
        current = this;

        if (keyboard) {
            prevSoftInput = activity.getWindow().getAttributes().softInputMode;
            activity.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }

        card.setVisibility(View.INVISIBLE);
        host.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View source = host.getChildAt(0);
        if (source == overlay) source = null;
        card.setSource(source);

        overlay.getViewTreeObserver().addOnGlobalLayoutListener(
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        if (card.getHeight() <= 0) return;
                        overlay.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                        if (dismissed) return;
                        size = landscape ? card.getWidth() + margin : card.getHeight() + margin;
                        setOffset(size);
                        card.setVisibility(View.VISIBLE);
                        settle(0f, 0f, false);
                        if (keyboard) focusFirstInput();
                    }
                });
    }

    void dismiss() {
        if (dismissed) return;
        dismissed = true;
        if (current == this) current = null;
        if (onDismiss != null) onDismiss.run();
        if (keyboard) {
            hideKeyboard();
            activity.getWindow().setSoftInputMode(prevSoftInput);
        }
        if (!shown || size <= 0) {
            finish();
            return;
        }
        settle(size, 0f, true);
    }

    private void finish() {
        if (spring != null) spring.cancel();
        card.setLive(false);
        if (overlay.getParent() == host) host.removeView(overlay);
    }

    private void setOffset(float t) {
        if (landscape) card.setTranslationX(t);
        else card.setTranslationY(t);
        float frac = size <= 0 ? 0f : Math.max(0f, Math.min(1f, t / size));
        scrim.setAlpha(0.42f * (1f - frac));
    }

    private float offset() {
        return landscape ? card.getTranslationX() : card.getTranslationY();
    }

    /** Springs the card to {@code target} (0 = open, size = gone), carrying the finger's velocity. */
    private void settle(float target, float velocity, boolean thenRemove) {
        if (spring != null) spring.cancel();
        DynamicAnimation.ViewProperty prop = landscape
                ? DynamicAnimation.TRANSLATION_X : DynamicAnimation.TRANSLATION_Y;
        SpringAnimation a = new SpringAnimation(card, prop);
        SpringForce f = new SpringForce(target);
        if (thenRemove) {
            f.setStiffness(450f);
            f.setDampingRatio(1f);
        } else {
            f.setStiffness(330f);
            f.setDampingRatio(0.78f);
        }
        a.setSpring(f);
        a.setStartVelocity(velocity);
        a.addUpdateListener((anim, value, v) -> setOffset(value));
        a.addEndListener((anim, canceled, value, v) -> {
            if (spring != anim) return;
            card.setLive(false);
            card.invalidate();
            if (thenRemove && !canceled) finish();
        });
        spring = a;
        card.setLive(true);
        a.start();
    }

    private void focusFirstInput() {
        EditText et = findEdit(content);
        if (et == null) return;
        et.requestFocus();
        InputMethodManager imm =
                (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT);
    }

    private static EditText findEdit(View v) {
        if (v instanceof EditText) return (EditText) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                EditText e = findEdit(g.getChildAt(i));
                if (e != null) return e;
            }
        }
        return null;
    }

    private void hideKeyboard() {
        InputMethodManager imm =
                (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(overlay.getWindowToken(), 0);
    }

    // ---- the draggable card -----------------------------------------------

    private final class Card extends LiquidGlassView {
        private final int slop;
        private VelocityTracker tracker;
        private boolean dragging;
        private boolean fromHeader;
        private float originRaw;
        private float originOffset;
        private float downRawX;
        private float downRawY;

        Card(Context c) {
            super(c);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        private void track(MotionEvent e) {
            if (tracker == null) tracker = VelocityTracker.obtain();
            tracker.addMovement(e);
        }

        private boolean maybeStart(MotionEvent e, boolean checkScroll) {
            float dx = e.getRawX() - downRawX;
            float dy = e.getRawY() - downRawY;
            boolean go;
            if (landscape) {
                go = fromHeader && dx > slop && dx > Math.abs(dy) * 1.2f;
            } else {
                go = dy > slop && dy > Math.abs(dx) * 1.2f
                        && (fromHeader || !checkScroll || !scroll.canScrollVertically(-1));
            }
            if (go) {
                dragging = true;
                if (spring != null) spring.cancel();
                originRaw = landscape ? e.getRawX() : e.getRawY();
                originOffset = offset();
                card.setLive(true);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            }
            return go;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    int[] loc = new int[2];
                    getLocationOnScreen(loc);
                    float localX = e.getRawX() - loc[0];
                    float localY = e.getRawY() - loc[1];
                    fromHeader = localY < header.getBottom()
                            || (landscape && localX < Util.dp(getContext(), 28));
                    dragging = false;
                    if (tracker != null) tracker.recycle();
                    tracker = null;
                    track(e);
                    return false;
                case MotionEvent.ACTION_MOVE:
                    track(e);
                    return !dragging && maybeStart(e, true);
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (tracker != null) {
                        tracker.recycle();
                        tracker = null;
                    }
                    return false;
                default:
                    return false;
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    int[] loc = new int[2];
                    getLocationOnScreen(loc);
                    fromHeader = e.getRawY() - loc[1] < header.getBottom()
                            || (landscape && e.getRawX() - loc[0] < Util.dp(getContext(), 28));
                    dragging = false;
                    if (tracker != null) tracker.recycle();
                    tracker = null;
                    track(e);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    track(e);
                    if (!dragging && !maybeStart(e, false)) return true;
                    float raw = landscape ? e.getRawX() : e.getRawY();
                    float t = originOffset + (raw - originRaw);
                    if (t < 0) t = t * 0.12f;
                    setOffset(t);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) {
                        float vel = 0f;
                        if (tracker != null) {
                            tracker.computeCurrentVelocity(1000);
                            vel = landscape ? tracker.getXVelocity() : tracker.getYVelocity();
                        }
                        float t2 = offset();
                        boolean away = e.getActionMasked() == MotionEvent.ACTION_UP
                                && (t2 > size * 0.35f || vel > 1200f) && vel > -600f;
                        if (away) dismiss2(vel);
                        else settle(0f, vel, false);
                    }
                    dragging = false;
                    if (tracker != null) {
                        tracker.recycle();
                        tracker = null;
                    }
                    return true;
                default:
                    return true;
            }
        }

        private void dismiss2(float vel) {
            if (dismissed) return;
            dismissed = true;
            if (current == GlassSheet.this) current = null;
            if (onDismiss != null) onDismiss.run();
            if (keyboard) {
                hideKeyboard();
                activity.getWindow().setSoftInputMode(prevSoftInput);
            }
            settle(size, Math.max(0f, vel), true);
        }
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
        t.setTextColor(0x99FFFFFF);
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
