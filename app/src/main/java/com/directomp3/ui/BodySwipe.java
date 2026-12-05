package com.directomp3.ui;

import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;

import java.util.function.IntConsumer;
import java.util.function.Predicate;

/**
 * Deslizado horizontal sobre el cuerpo de una pantalla o modal para cambiar de sección.
 * Solo actúa si el gesto empieza dentro de {@code hitTarget} y es claramente horizontal.
 */
public final class BodySwipe {

    private final View hitTarget;
    private final View slideTarget;
    private final IntConsumer onStep;
    private final int touchSlop;
    private final float thresholdPx;
    private final Rect hitRect = new Rect();

    private boolean tracking = false;
    private boolean active = false;
    private float startX = 0f;
    private float startY = 0f;

    public BodySwipe(@NonNull View target, @NonNull IntConsumer onStep) {
        this(target, target, onStep);
    }

    public BodySwipe(@NonNull View hitTarget, @NonNull View slideTarget, @NonNull IntConsumer onStep) {
        this.hitTarget = hitTarget;
        this.slideTarget = slideTarget;
        this.onStep = onStep;
        this.touchSlop = ViewConfiguration.get(hitTarget.getContext()).getScaledTouchSlop();
        this.thresholdPx = 56f * hitTarget.getResources().getDisplayMetrics().density;
    }

    public boolean dispatch(@NonNull MotionEvent ev, @NonNull Predicate<MotionEvent> superDispatch) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            hitTarget.getGlobalVisibleRect(hitRect);
            tracking = hitRect.contains((int) ev.getRawX(), (int) ev.getRawY());
            active = false;
            startX = ev.getRawX();
            startY = ev.getRawY();
        } else if (action == MotionEvent.ACTION_MOVE && tracking) {
            float dx = ev.getRawX() - startX;
            float dy = ev.getRawY() - startY;
            if (!active && Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                active = true;
                MotionEvent cancel = MotionEvent.obtain(ev);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                superDispatch.test(cancel);
                cancel.recycle();
            }
            if (active) {
                slideTarget.setTranslationX(dx * 0.45f);
                return true;
            }
        } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && tracking) {
            boolean wasActive = active;
            float dx = ev.getRawX() - startX;
            tracking = false;
            active = false;
            if (wasActive) {
                slideTarget.setTranslationX(0f);
                if (action == MotionEvent.ACTION_UP && Math.abs(dx) > thresholdPx) {
                    onStep.accept(dx < 0 ? 1 : -1);
                }
                return true;
            }
        }
        return superDispatch.test(ev);
    }
}
