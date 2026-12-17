package com.example.videoplayer;

import android.view.MotionEvent;
import android.view.View;

import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

/** Spring-based touch feedback shared by every button. */
final class Fx {

    private Fx() {}

    /** Springs the scale of {@code target} down while {@code touched} is pressed and back with a bounce. */
    static void press(View touched, View target) {
        touched.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    scaleTo(target, 0.88f, 900f, 0.8f);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    scaleTo(target, 1f, 380f, 0.4f);
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    static void press(View v) {
        press(v, v);
    }

    static void scaleTo(View v, float to, float stiffness, float damping) {
        spring(v, R.id.tag_spring_sx, DynamicAnimation.SCALE_X, to, stiffness, damping);
        spring(v, R.id.tag_spring_sy, DynamicAnimation.SCALE_Y, to, stiffness, damping);
    }

    static void translateXTo(View v, float to, float stiffness, float damping) {
        spring(v, R.id.tag_spring_tx, DynamicAnimation.TRANSLATION_X, to, stiffness, damping);
    }

    private static void spring(View v, int tagId, DynamicAnimation.ViewProperty prop,
                               float to, float stiffness, float damping) {
        Object old = v.getTag(tagId);
        if (old instanceof SpringAnimation) ((SpringAnimation) old).cancel();
        SpringAnimation a = new SpringAnimation(v, prop);
        SpringForce f = new SpringForce(to);
        f.setStiffness(stiffness);
        f.setDampingRatio(damping);
        a.setSpring(f);
        v.setTag(tagId, a);
        a.start();
    }

    static void cancelSprings(View v) {
        for (int id : new int[]{R.id.tag_spring_sx, R.id.tag_spring_sy, R.id.tag_spring_tx}) {
            Object o = v.getTag(id);
            if (o instanceof SpringAnimation) ((SpringAnimation) o).cancel();
        }
    }
}
