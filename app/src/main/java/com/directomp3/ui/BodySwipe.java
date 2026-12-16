package com.directomp3.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.function.IntConsumer;
import java.util.function.Predicate;

/**
 * Deslizado horizontal sobre el cuerpo de una pantalla o modal para cambiar de sección, con la
 * sección vecina a la vista mientras se arrastra (como un carrusel de páginas).
 *
 * <p>Al empezar el arrastre se fotografía el contenido actual (queda en la capa superpuesta del
 * padre y sigue al dedo) y se cambia de verdad a la sección vecina, que entra desde el borde.
 * Si se suelta antes del umbral, se vuelve a la sección de partida ({@code onStep} con el paso
 * contrario). {@code onStep} debe ser circular: +1 y luego -1 deja la misma sección.
 * Solo actúa si el gesto empieza dentro de {@code hitTarget} y es claramente horizontal.
 */
public final class BodySwipe {

    /** Avisos opcionales: guardar/restaurar el estado (desplazamiento) de la sección de partida. */
    public interface Listener {
        /**
         * Empieza a asomar la vecina (el contenido aún es la sección de partida). true si cambió
         * el aspecto del contenido (p. ej. a gris al salir de Online): la foto se funde al nuevo.
         */
        default boolean onPeekStart() { return false; }
        default void onPeekEnd(boolean committed) { }
    }

    private final View hitTarget;
    private final View slideTarget;
    private final IntConsumer onStep;
    private final int touchSlop;
    private final float thresholdPx;
    private final Rect hitRect = new Rect();
    @Nullable private Listener listener;

    private boolean tracking = false;
    private boolean active = false;
    private float startX = 0f;
    private float startY = 0f;
    /** Paso aplicado ahora mismo respecto de la sección de partida (-1, 0, +1). */
    private int shown = 0;
    @Nullable private BitmapDrawable snapshot;
    /** Segunda foto (contenido con su nuevo aspecto) que se funde sobre la primera. */
    @Nullable private BitmapDrawable snapshotFade;
    @Nullable private android.animation.ValueAnimator fadeAnim;
    @Nullable private ViewGroup overlayHost;
    private final Rect baseBounds = new Rect();
    private boolean settling = false;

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

    public BodySwipe setListener(@Nullable Listener l) {
        listener = l;
        return this;
    }

    /** Para Activity/Dialog.dispatchTouchEvent: consume el gesto o lo pasa a {@code superDispatch}. */
    public boolean dispatch(@NonNull MotionEvent ev, @NonNull Predicate<MotionEvent> superDispatch) {
        if (handle(ev, superDispatch)) return true;
        return superDispatch.test(ev);
    }

    /**
     * true si el evento es del deslizado (consumido). {@code superDispatch} solo se usa para
     * mandar un CANCEL a las vistas cuando el gesto se vuelve horizontal.
     */
    public boolean handle(@NonNull MotionEvent ev, @NonNull Predicate<MotionEvent> superDispatch) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (settling) return true; // animación de cierre en curso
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
                drag(dx);
                return true;
            }
        } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && tracking) {
            boolean wasActive = active;
            float dx = ev.getRawX() - startX;
            tracking = false;
            active = false;
            if (wasActive) {
                release(dx, action == MotionEvent.ACTION_UP && Math.abs(dx) > thresholdPx);
                return true;
            }
        }
        return false;
    }

    private int width() {
        return Math.max(1, slideTarget.getWidth());
    }

    /**
     * Distancia entre una sección y su vecina: el ancho más el margen que la rodea dentro del
     * padre (su relleno lateral), para que entre ambas quede el mismo hueco que con el borde.
     */
    private int page() {
        int gap = 0;
        if (slideTarget.getParent() instanceof View) {
            View parent = (View) slideTarget.getParent();
            gap = slideTarget.getLeft() + Math.max(0, parent.getWidth() - slideTarget.getRight());
        }
        return width() + Math.max(0, gap);
    }

    private void drag(float dx) {
        int want = dx < 0 ? 1 : (dx > 0 ? -1 : shown);
        if (want != 0 && want != shown) {
            if (snapshot == null && !takeSnapshot()) {
                // Sin foto posible: comportamiento simple (solo desplazar).
                slideTarget.setTranslationX(dx * 0.45f);
                return;
            }
            if (shown == 0 && listener != null && listener.onPeekStart()) fadeSnapshot();
            onStep.accept(want - shown);
            shown = want;
        }
        if (snapshot == null) {
            slideTarget.setTranslationX(dx * 0.45f);
            return;
        }
        place(dx);
    }

    /** Foto del contenido actual a la capa superpuesta del padre. */
    private boolean takeSnapshot() {
        if (!(slideTarget.getParent() instanceof ViewGroup)) return false;
        int w = slideTarget.getWidth();
        int h = slideTarget.getHeight();
        if (w <= 0 || h <= 0) return false;
        try {
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            float tx = slideTarget.getTranslationX();
            slideTarget.setTranslationX(0f);
            slideTarget.draw(new Canvas(bmp));
            slideTarget.setTranslationX(tx);
            overlayHost = (ViewGroup) slideTarget.getParent();
            baseBounds.set(slideTarget.getLeft(), slideTarget.getTop(),
                    slideTarget.getLeft() + w, slideTarget.getTop() + h);
            snapshot = new BitmapDrawable(slideTarget.getResources(), bmp);
            snapshot.setBounds(baseBounds);
            overlayHost.getOverlay().add(snapshot);
            return true;
        } catch (OutOfMemoryError | RuntimeException e) {
            snapshot = null;
            overlayHost = null;
            return false;
        }
    }

    /** Foto del contenido ya cambiado, encima de la primera y fundiéndose (mismo tiempo que el fondo). */
    private void fadeSnapshot() {
        if (snapshot == null || overlayHost == null) return;
        try {
            Bitmap bmp = Bitmap.createBitmap(baseBounds.width(), baseBounds.height(), Bitmap.Config.ARGB_8888);
            float tx = slideTarget.getTranslationX();
            slideTarget.setTranslationX(0f);
            slideTarget.draw(new Canvas(bmp));
            slideTarget.setTranslationX(tx);
            BitmapDrawable fade = new BitmapDrawable(slideTarget.getResources(), bmp);
            fade.setBounds(snapshot.getBounds());
            fade.setAlpha(0);
            overlayHost.getOverlay().add(fade);
            snapshotFade = fade;
            android.animation.ValueAnimator a = android.animation.ValueAnimator.ofInt(0, 255);
            a.setDuration(Fades.SECTION_MS);
            a.addUpdateListener(v -> {
                fade.setAlpha((int) v.getAnimatedValue());
                if (overlayHost != null) overlayHost.invalidate();
            });
            fadeAnim = a;
            a.start();
        } catch (OutOfMemoryError | RuntimeException e) {
            snapshotFade = null;
        }
    }

    /** La foto sigue al dedo; la sección vecina entra por el lado contrario. */
    private void place(float dx) {
        BitmapDrawable snap = snapshot;
        if (snap == null) return;
        int off = Math.round(dx);
        snap.setBounds(baseBounds.left + off, baseBounds.top, baseBounds.right + off, baseBounds.bottom);
        if (snapshotFade != null) snapshotFade.setBounds(snap.getBounds());
        slideTarget.setTranslationX(dx + shown * page());
        if (overlayHost != null) overlayHost.invalidate();
    }

    private void release(float dx, boolean commit) {
        if (snapshot == null) {
            slideTarget.animate().cancel();
            slideTarget.setTranslationX(0f);
            if (commit) onStep.accept(dx < 0 ? 1 : -1);
            return;
        }
        // Soltar hacia el lado de la sección que se ve: si el dedo volvió al otro lado, no cambia.
        boolean toPeek = commit && (dx < 0 ? 1 : -1) == shown;
        float from = dx;
        float to = toPeek ? -shown * page() : 0f;
        settling = true;
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(from, to);
        anim.setDuration(Math.max(120, Math.min(260, (long) (Math.abs(to - from) / page() * 320))));
        anim.setInterpolator(new android.view.animation.DecelerateInterpolator());
        anim.addUpdateListener(a -> place((float) a.getAnimatedValue()));
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                finish(toPeek);
            }
        });
        anim.start();
    }

    private void finish(boolean committed) {
        BitmapDrawable snap = snapshot;
        BitmapDrawable fade = snapshotFade;
        if (fadeAnim != null) {
            fadeAnim.cancel();
            fadeAnim = null;
        }
        if (fade != null) fade.setAlpha(255);
        if (!committed && shown != 0) {
            // Volver a la sección de partida; la foto (en su sitio) tapa el cambio un instante.
            if (snap != null) snap.setBounds(baseBounds);
            if (fade != null) fade.setBounds(baseBounds);
            onStep.accept(-shown);
        }
        shown = 0;
        slideTarget.setTranslationX(0f);
        if (listener != null) listener.onPeekEnd(committed);
        slideTarget.post(() -> {
            if (overlayHost != null && snap != null) overlayHost.getOverlay().remove(snap);
            if (overlayHost != null && fade != null) overlayHost.getOverlay().remove(fade);
            if (snapshotFade == fade) snapshotFade = null;
            if (snapshot == snap) {
                snapshot = null;
                overlayHost = null;
            }
            settling = false;
        });
    }
}
