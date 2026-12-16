package com.directomp3.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;

import androidx.annotation.DrawableRes;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.directomp3.R;

import java.util.function.Consumer;

/**
 * Fundidos de fondo reutilizables (cambio de sección, etc.).
 *
 * <p>Se animan con un reloj propio (ValueAnimator), no con TransitionDrawable: esta solo arranca
 * al dibujarse, así que en una vista que se ocultaba en ese momento (buscador, drawer) el fundido
 * quedaba pendiente y se reproducía al volver a verse, antes del siguiente (rosa → gris → rosa).
 * Si llega un fundido nuevo a medias del anterior, parte del aspecto actual (sin saltos).
 */
public final class Fades {

    public static final int SECTION_MS = 280;

    private Fades() {}

    /**
     * Cambia el fondo de {@code v} de {@code fromRes} a {@code toRes} con un fundido. Los dos
     * selectores siguen recibiendo los estados (foco, seleccionado…) durante y después del fundido.
     */
    public static void crossfadeBackground(@NonNull View v, @DrawableRes int fromRes,
                                           @DrawableRes int toRes, boolean animate) {
        boolean wasRunning = cancel(v, R.id.tag_bg_fade);
        Drawable to = ContextCompat.getDrawable(v.getContext(), toRes);
        Drawable from = wasRunning && v.getBackground() != null ? v.getBackground()
                : ContextCompat.getDrawable(v.getContext(), fromRes);
        if (!animate || from == null || to == null) {
            v.setBackgroundResource(toRes);
            return;
        }
        run(v, R.id.tag_bg_fade, from, to.mutate(), !wasRunning, v::setBackground,
                () -> v.setBackgroundResource(toRes));
    }

    /**
     * Igual para una capa de un LayerDrawable (p. ej. el bloque del icono del drawer):
     * {@code host} es la vista que lo dibuja y guarda el fundido en curso.
     */
    public static void crossfadeLayer(@NonNull View host, @NonNull LayerDrawable layers, int index,
                                      @NonNull Drawable from, @NonNull Drawable to, boolean animate) {
        boolean wasRunning = cancel(host, R.id.tag_icon_fade);
        Drawable start = wasRunning ? layers.getDrawable(index) : from.mutate();
        Drawable end = to.mutate();
        Consumer<Drawable> set = d -> {
            layers.setDrawable(index, d);
            layers.setState(host.getDrawableState());
            host.invalidate();
        };
        if (!animate) {
            set.accept(end);
            return;
        }
        run(host, R.id.tag_icon_fade, start, end, !wasRunning, set, () -> set.accept(end));
    }

    /** Cancela el fundido en curso guardado en {@code tag}; true si había uno. */
    private static boolean cancel(@NonNull View v, @IdRes int tag) {
        Object o = v.getTag(tag);
        v.setTag(tag, null);
        if (!(o instanceof ValueAnimator)) return false;
        ValueAnimator a = (ValueAnimator) o;
        a.removeAllListeners();
        a.cancel();
        return true;
    }

    /**
     * {@code to} aparece sobre {@code from}. Si {@code fadeOutFrom}, {@code from} se apaga a la
     * vez (selectores con partes transparentes); un fundido congelado a medias no se toca.
     */
    private static void run(@NonNull View v, @IdRes int tag, @NonNull Drawable from,
                            @NonNull Drawable to, boolean fadeOutFrom,
                            @NonNull Consumer<Drawable> set, @NonNull Runnable onEnd) {
        if (fadeOutFrom) from = from.mutate();
        final Drawable under = from;
        LayerDrawable mix = new LayerDrawable(new Drawable[]{under, to});
        mix.setPaddingMode(LayerDrawable.PADDING_MODE_STACK); // sin sumar rellenos de capa
        to.setAlpha(0);
        set.accept(mix);
        mix.setState(v.getDrawableState());
        ValueAnimator a = ValueAnimator.ofInt(0, 255);
        a.setDuration(SECTION_MS);
        a.addUpdateListener(x -> {
            int alpha = (int) x.getAnimatedValue();
            to.setAlpha(alpha);
            if (fadeOutFrom) under.setAlpha(255 - alpha);
            v.invalidate();
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(@Nullable Animator animation) {
                if (v.getTag(tag) != a) return;
                v.setTag(tag, null);
                onEnd.run();
            }
        });
        v.setTag(tag, a);
        a.start();
    }
}
