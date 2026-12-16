package com.directomp3;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.directomp3.data.DownloadHelper;
import com.directomp3.online.ExtractedSource;
import com.directomp3.online.OnlineSourceExtractor;
import com.directomp3.online.OnlineTrack;
import com.directomp3.ui.Notice;
import java.io.File;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * Extraído de {@link MainActivity} (refactorización 15-12-2026): Descargas.
 * Accede a la actividad mediante {@code host}.
 */
final class DownloadsController {

    final MainActivity host;

    DownloadsController(MainActivity host) {
        this.host = host;
    }


    // ---- Descargas ----

    /**
     * Actividad viva: las descargas siguen aunque esta se recree (cambio de tamaño de interfaz,
     * idioma) y avisan a la que esté en pantalla, no a la que las empezó.
     */
    @Nullable static java.lang.ref.WeakReference<MainActivity> live;

    @Nullable
    static MainActivity liveActivity() {
        MainActivity a = live != null ? live.get() : null;
        return a == null || a.isFinishing() || a.isDestroyed() ? null : a;
    }

    /** Ejecuta en el hilo principal sobre la actividad viva (si hay). */
    static void onLive(@NonNull Consumer<MainActivity> r) {
        MainActivity a = liveActivity();
        if (a == null) return;
        a.runOnUiThread(() -> {
            MainActivity now = liveActivity();
            if (now != null) r.accept(now);
        });
    }

    /** Nombres de archivo posibles de una descarga: el antiguo "<título> - <canal>" y el actual. */
    @NonNull
    static String[] downloadNames(@NonNull String title, @NonNull String channel) {
        String[] clean = DownloadHelper.splitTitle(title, channel);
        return new String[]{title + " - " + channel, clean[1] + " - " + clean[0]};
    }

    /** ¿Esa canción online ya está descargada? */
    static boolean isDownloaded(@NonNull String title, @NonNull String channel) {
        return DownloadHelper.isDownloaded(downloadNames(title, channel));
    }

    void downloadOnlineTrack(@NonNull OnlineTrack track) {
        String[] names = downloadNames(track.title, track.artistOrChannel);
        // Descargas antiguas se guardaban como "<título> - <canal>".
        final String fileTitle = DownloadHelper.findExisting(names[0]) != null ? names[0] : names[1];
        // Primero "en curso": el archivo a medias ya existe en disco con su nombre final.
        if (DownloadHelper.isActive(track.pageUrl)) {
            Notice.makeText(host, R.string.download_in_progress, Toast.LENGTH_SHORT).show();
            return;
        }
        File existing = DownloadHelper.findExisting(fileTitle);
        if (existing != null) {
            Notice.makeText(host, host.getString(R.string.download_already, existing.getName()),
                    Toast.LENGTH_LONG).show();
            return;
        }
        final DownloadHelper.Active job = DownloadHelper.begin(track.pageUrl, track.title);
        if (job == null) {
            Notice.makeText(host, R.string.download_in_progress, Toast.LENGTH_SHORT).show();
            return;
        }
        Notice.makeText(host, R.string.download_starting, Toast.LENGTH_SHORT).show();
        host.rowActions.updateDownloadBadge();
        host.rowActions.refreshRowButtons();
        final Context app = host.getApplicationContext();
        final OnlineSourceExtractor extractor = host.onlineSourceExtractor;
        try {
            DownloadHelper.execute(() -> {
                if (!DownloadHelper.claim(job)) {
                    onLive(a -> Notice.makeText(a, R.string.download_cancelled, Toast.LENGTH_SHORT).show());
                    return;
                }
                try {
                    if (DownloadHelper.findExisting(fileTitle) != null) return;
                    ExtractedSource source = extractor.extract(track);
                    String[] tags = tagTitleArtist(track);
                    DownloadHelper.download(app, track.pageUrl, source.streamUrl, fileTitle, source.formatName,
                            track.thumbnailUrl, tags[0], tags[1],
                            new DownloadHelper.ProgressListener() {
                                @Override
                                public void onProgress(int percent) {
                                    DownloadHelper.setPercent(track.pageUrl, percent);
                                }

                                @Override
                                public void onComplete(@NonNull File file) {
                                    DownloadHelper.invalidateDownloaded();
                                    onLive(a -> {
                                        Notice.makeText(a, a.getString(R.string.download_complete, file.getName()),
                                                Toast.LENGTH_LONG).show();
                                        android.media.MediaScannerConnection.scanFile(a,
                                                new String[]{file.getAbsolutePath()}, null,
                                                (path, uri) -> onLive(MainActivity::startScan));
                                    });
                                }

                                @Override
                                public void onError(@NonNull String error) {
                                    onLive(a -> Notice.makeText(a,
                                            DownloadHelper.CANCELLED.equals(error)
                                                    ? a.getString(R.string.download_cancelled)
                                                    : a.getString(R.string.download_error, error),
                                            Toast.LENGTH_LONG).show());
                                }
                            });
                } catch (Exception e) {
                    onLive(a -> Notice.makeText(a, a.getString(R.string.download_error, OnlineSearch.errorText(e)),
                            Toast.LENGTH_LONG).show());
                } finally {
                    DownloadHelper.end(job);
                    onLive(a -> {
                        a.rowActions.updateDownloadBadge();
                        a.rowActions.refreshRowButtons();
                    });
                }
            });
        } catch (RejectedExecutionException ignored) {
            DownloadHelper.end(job);
            host.rowActions.updateDownloadBadge();
        }
    }

    /**
     * Título y artista para las etiquetas del archivo: sin "(Official Video)" y separando
     * "Artista - Título" cuando el título lo trae; si no, el canal (sin " - Topic").
     */
    @NonNull
    static String[] tagTitleArtist(@NonNull OnlineTrack track) {
        return DownloadHelper.splitTitle(track.title, track.artistOrChannel);
    }

    /**
     * Gestor: solo las descargas en curso, con su progreso (se actualiza solo). Cada una lleva a
     * la derecha pausar/reanudar y cancelar. El modal se ajusta al contenido; el foco empieza en
     * "cancelar" del primer elemento (o en Cerrar si no hay ninguna).
     */
    void showDownloadManager() {
        com.directomp3.ui.Modals.Frame frame = com.directomp3.ui.Modals.custom(host,
                host.getString(R.string.download_manager_title));
        LinearLayout col = new LinearLayout(host);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView empty = frame.text(host.getString(R.string.download_manager_empty), 16, R.color.text2);
        int pad = frame.dp(12);
        empty.setPadding(0, pad, 0, pad);
        col.addView(empty);
        android.widget.ScrollView sv = new android.widget.ScrollView(host);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(col);
        frame.body().addView(sv);
        Button close = frame.addEnd(host.getString(R.string.close));
        close.setOnClickListener(v -> frame.dismiss());
        java.util.Map<String, View> rows = new java.util.LinkedHashMap<>();
        Runnable refresh = new Runnable() {
            @Override
            public void run() {
                if (!frame.isShowing()) return;
                List<DownloadHelper.Active> active = DownloadHelper.getActive();
                java.util.Set<String> keys = new java.util.HashSet<>();
                for (DownloadHelper.Active a : active) keys.add(a.key);
                // Quitar las terminadas (sin perder el foco: pasa a otra fila o a Cerrar).
                for (java.util.Iterator<java.util.Map.Entry<String, View>> it = rows.entrySet().iterator(); it.hasNext(); ) {
                    java.util.Map.Entry<String, View> e = it.next();
                    if (keys.contains(e.getKey())) continue;
                    if (e.getValue().hasFocus()) close.requestFocus();
                    col.removeView(e.getValue());
                    it.remove();
                }
                for (DownloadHelper.Active a : active) {
                    View row = rows.get(a.key);
                    if (row == null) {
                        row = downloadRow(frame, a);
                        col.addView(row);
                        rows.put(a.key, row);
                    }
                    String state = a.cancelled ? host.getString(R.string.download_cancelling)
                            : a.paused ? host.getString(R.string.download_paused)
                            : a.percent == -2 ? host.getString(R.string.download_waiting)
                            : a.percent < 0 ? host.getString(R.string.download_preparing)
                            : a.percent + " %";
                    TextView st = row.findViewWithTag("state");
                    if (st != null && !state.contentEquals(st.getText())) st.setText(state);
                    ImageButton pause = row.findViewWithTag("pause");
                    if (pause != null) {
                        pause.setImageResource(a.paused ? R.drawable.ic_play : R.drawable.ic_pause);
                        pause.setContentDescription(host.getString(a.paused ? R.string.download_resume : R.string.download_pause));
                    }
                }
                empty.setVisibility(active.isEmpty() ? View.VISIBLE : View.GONE);
                host.rowActions.updateDownloadBadge();
                host.handler.postDelayed(this, 700L);
            }
        };
        frame.onDismiss(() -> host.handler.removeCallbacks(refresh));
        // Primero mostrar y después llenar: refresh() no hace nada con el modal aún cerrado
        // (antes se llamaba antes de show() y el gestor salía siempre vacío).
        frame.show(0);
        refresh.run();
        View firstCancel = col.findViewWithTag("cancel");
        frame.focus(firstCancel != null ? firstCancel : close);
    }

    /** Fila del gestor: título · estado, y a la derecha ⏸/▶ y ✕ (cuadrados, como en las listas). */
    @NonNull
    View downloadRow(@NonNull com.directomp3.ui.Modals.Frame frame, @NonNull DownloadHelper.Active a) {
        int h = frame.dp(48);
        LinearLayout row = new LinearLayout(host);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        // Ancho del modal; el nombre se encoge (peso 1) para que ⏸/✕ siempre quepan.
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = frame.dp(4);
        row.setLayoutParams(rlp);
        LinearLayout info = new LinearLayout(host);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(android.view.Gravity.CENTER_VERTICAL);
        info.setBackgroundColor(ContextCompat.getColor(host, R.color.item));
        info.setPadding(frame.dp(14), 0, frame.dp(14), 0);
        TextView title = frame.text(a.title, 15, R.color.text);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setMaxWidth(frame.dp(300));
        TextView state = frame.text("", 13, R.color.text2);
        state.setTag("state");
        info.addView(title);
        info.addView(state);
        row.addView(info, new LinearLayout.LayoutParams(0, h, 1f));
        ImageButton pause = squareButton(R.drawable.ic_pause, R.string.download_pause);
        pause.setTag("pause");
        pause.setOnClickListener(v -> {
            boolean paused = DownloadHelper.togglePause(a.key);
            Notice.makeText(host, paused ? R.string.download_paused : R.string.download_resumed,
                    Toast.LENGTH_SHORT).show();
        });
        ImageButton cancel = squareButton(R.drawable.ic_clear, R.string.download_cancel);
        cancel.setTag("cancel");
        cancel.setOnClickListener(v -> {
            DownloadHelper.cancel(a.key);
            host.rowActions.updateDownloadBadge();
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(h, h);
        blp.setMarginStart(frame.dp(4));
        row.addView(pause, blp);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(h, h);
        clp.setMarginStart(frame.dp(4));
        row.addView(cancel, clp);
        // El nombre se desplaza solo mientras el cursor está en ⏸/✕ de esa fila.
        com.directomp3.ui.TextScroll.bindGroup(row, title, pause, cancel);
        return row;
    }

    @NonNull
    ImageButton squareButton(int icon, int desc) {
        ImageButton b = new ImageButton(host);
        b.setId(View.generateViewId());
        b.setImageResource(icon);
        b.setBackgroundResource(R.drawable.selector_icon);
        b.setImageTintList(ContextCompat.getColorStateList(host, R.color.item_text));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int p = Math.round(13 * host.getResources().getDisplayMetrics().density);
        b.setPadding(p, p, p, p);
        b.setContentDescription(host.getString(desc));
        b.setFocusable(true);
        return b;
    }
}
