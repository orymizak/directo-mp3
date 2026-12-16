package com.directomp3.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.directomp3.R;
import com.directomp3.model.Song;

import java.util.ArrayList;
import java.util.List;

public class SongAdapter extends RecyclerView.Adapter<SongAdapter.ViewHolder> {

    public interface OnSongClickListener {
        void onSongClick(int position);
    }

    public interface OnSongLongClickListener {
        void onSongLongClick(int position);
    }

    private static final int VIEW_TYPE_LIST = 0;
    private static final int VIEW_TYPE_GRID = 1;

    private final List<Song> songs = new ArrayList<>();
    private final OnSongClickListener listener;
    @Nullable private List<String> searchHistoryEntries;
    private OnSongLongClickListener longClickListener;
    private int playingPosition = -1;
    private boolean gridMode = false;
    private boolean showIndex = true;

    /** Historial: sin índice numérico. */
    public void setShowIndex(boolean show) {
        if (showIndex == show) return;
        showIndex = show;
        notifyDataSetChanged();
    }

    public void setGridMode(boolean gridMode) {
        if (this.gridMode == gridMode) return;
        this.gridMode = gridMode;
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return searchHistoryEntries != null || !gridMode ? VIEW_TYPE_LIST : VIEW_TYPE_GRID;
    }

    /**
     * Botón rápido de la fila, decidido por la pantalla: ⭐ por defecto; en Configuración se
     * elige otra acción del menú (salvo en "Canciones").
     */
    public interface QuickButton {
        /** Icono, color y descripción del botón rápido para esa canción. */
        void bind(@NonNull Song song, @NonNull ImageButton button);
        void onClick(@NonNull Song song, @NonNull ImageButton button);
    }

    private QuickButton quick;

    public void setQuickButton(QuickButton q) {
        this.quick = q;
    }

    /** Vuelve a pintar el botón rápido de las filas visibles, sin re-enlazarlas (no pierde el foco). */
    public void refreshButtons(@NonNull RecyclerView list) {
        if (quick == null) return;
        for (int i = 0; i < list.getChildCount(); i++) {
            RecyclerView.ViewHolder h = list.getChildViewHolder(list.getChildAt(i));
            if (!(h instanceof ViewHolder)) continue;
            int pos = h.getBindingAdapterPosition();
            if (pos == RecyclerView.NO_POSITION || pos >= songs.size()) continue;
            quick.bind(songs.get(pos), ((ViewHolder) h).favorite);
        }
    }

    public SongAdapter(OnSongClickListener listener) {
        this.listener = listener;
    }

    public void setOnLongClickListener(OnSongLongClickListener l) {
        this.longClickListener = l;
    }

    public void setSongs(List<Song> newSongs) {
        searchHistoryEntries = null;
        songs.clear();
        if (newSongs != null) songs.addAll(newSongs);
        playingPosition = -1;
        notifyDataSetChanged();
    }

    /** Historial de búsquedas mostrado en Online: mismo tema que sus resultados. */
    private boolean onlineTiles;

    public void setOnlineTiles(boolean onlineTiles) {
        this.onlineTiles = onlineTiles;
    }

    /** Fondos de la fila según la sección (las filas se reciclan entre secciones). */
    private void applyTheme(@NonNull ViewHolder holder, boolean online) {
        applyTheme(holder, online, false);
    }

    private void applyTheme(@NonNull ViewHolder holder, boolean online, boolean animate) {
        if (holder.themedOnline == online) return;
        holder.themedOnline = online;
        View body = holder.grid ? holder.itemView : holder.itemView.findViewById(R.id.row_body);
        if (body != null) Fades.crossfadeBackground(body,
                online ? R.drawable.selector_row_fill : R.drawable.selector_row_fill_online,
                online ? R.drawable.selector_row_fill_online : R.drawable.selector_row_fill, animate);
        if (holder.grid) return;
        if (holder.thumb != null) Fades.crossfadeBackground(holder.thumb,
                online ? R.color.surface : R.color.online_tile,
                online ? R.color.online_tile : R.color.surface, animate);
        int button = online ? R.drawable.selector_row_button_online : R.drawable.selector_row_button;
        int fromButton = online ? R.drawable.selector_row_button : R.drawable.selector_row_button_online;
        if (holder.favorite != null) Fades.crossfadeBackground(holder.favorite, fromButton, button, animate);
        if (holder.more != null) Fades.crossfadeBackground(holder.more, fromButton, button, animate);
    }

    /**
     * Cambia el tema online de las filas ya visibles con el mismo fundido que el resto de la
     * sección (al terminar de deslizar hacia Online el historial pasa de gris a su tono).
     */
    public void fadeOnlineTiles(boolean online, @NonNull RecyclerView list) {
        retheme(online, list, true);
    }

    /** Igual, sin fundido (antes de fotografiar la sección al empezar a deslizar fuera de Online). */
    public void setOnlineTilesNow(boolean online, @NonNull RecyclerView list) {
        retheme(online, list, false);
    }

    /** Historial de Online ya visible con su tono (al filtrar no se vuelve a fundir). */
    public boolean isShowingOnlineHistory() {
        return onlineTiles && searchHistoryEntries != null;
    }

    private void retheme(boolean online, @NonNull RecyclerView list, boolean animate) {
        onlineTiles = online;
        if (list.getAdapter() != this) return;
        boolean themed = searchHistoryEntries != null && online;
        for (int i = 0; i < list.getChildCount(); i++) {
            RecyclerView.ViewHolder h = list.getChildViewHolder(list.getChildAt(i));
            if (h instanceof ViewHolder) applyTheme((ViewHolder) h, themed, animate);
        }
    }

    public void setSearchHistoryEntries(@NonNull List<String> entries) {
        searchHistoryEntries = new ArrayList<>(entries);
        songs.clear();
        playingPosition = -1;
        notifyDataSetChanged();
    }

    public void updateSong(@NonNull Song updated) {
        for (int i = 0; i < songs.size(); i++) {
            if (songs.get(i).equals(updated)) {
                songs.set(i, updated);
                notifyItemChanged(i);
                return;
            }
        }
    }

    public void setPlayingPosition(int position) {
        if (playingPosition == position) {
            return;
        }
        int old = playingPosition;
        playingPosition = position;
        if (old >= 0 && old < songs.size()) notifyItemChanged(old);
        if (playingPosition >= 0 && playingPosition < songs.size()) notifyItemChanged(playingPosition);
    }

    public Song getSong(int position) {
        return songs.get(position);
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layout = viewType == VIEW_TYPE_GRID ? R.layout.item_album : R.layout.item_song;
        View view = LayoutInflater.from(parent.getContext())
                .inflate(layout, parent, false);
        return new ViewHolder(view, viewType == VIEW_TYPE_GRID);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        applyTheme(holder, searchHistoryEntries != null && onlineTiles);
        if (searchHistoryEntries != null) {
            holder.index.setText(String.valueOf(position + 1));
            holder.index.setVisibility(View.VISIBLE);
            holder.thumb.setImageResource(R.drawable.ic_mdi_history);
            holder.title.setText(searchHistoryEntries.get(position));
            holder.subtitle.setVisibility(View.GONE);
            if (holder.duration != null) holder.duration.setVisibility(View.GONE);
            holder.favorite.setVisibility(View.GONE);
            holder.more.setVisibility(View.GONE);
            RowKeys.setRowSelected(holder.itemView, false, holder.favorite, holder.more);
            RowKeys.bind(holder.itemView, holder.favorite, holder.more);
            TextScroll.bindRow(holder.itemView, holder.title, holder.subtitle);
            holder.itemView.setOnClickListener(v -> {
                int adapterPosition = holder.getBindingAdapterPosition();
                if (adapterPosition != RecyclerView.NO_POSITION) listener.onSongClick(adapterPosition);
            });
            holder.itemView.setOnLongClickListener(v -> false);
            return;
        }

        Song song = songs.get(position);
        holder.index.setText(String.valueOf(position + 1));
        holder.index.setVisibility(showIndex ? View.VISIBLE : View.GONE);
        holder.title.setText(song.displayTitle());
        holder.subtitle.setText(song.displaySubtitle());
        holder.subtitle.setVisibility(View.VISIBLE);
        if (holder.duration != null) {
            holder.duration.setVisibility(View.VISIBLE);
            holder.duration.setText(song.formatDuration());
        }
        // Sin carátula conocida: usar la del propio archivo (MediaStore) si es contenido local.
        String art = com.directomp3.data.CustomCovers.songArt(holder.itemView.getContext(), song);
        ThumbnailLoader.getInstance().load(
                holder.itemView.getContext(),
                holder.thumb,
                art,
                R.drawable.ic_music);
        holder.favorite.setVisibility(View.VISIBLE);
        if (quick != null) quick.bind(song, holder.favorite);
        holder.favorite.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos == RecyclerView.NO_POSITION || pos >= songs.size() || quick == null) return;
            // En sitio, sin re-enlazar la fila (se perdía el foco).
            quick.onClick(songs.get(pos), holder.favorite);
        });
        RowKeys.setRowSelected(holder.itemView, position == playingPosition, holder.favorite, holder.more);
        holder.more.setVisibility(DeviceMode.isCompactPhone(holder.itemView.getContext()) ? View.GONE : View.VISIBLE);
        holder.more.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && longClickListener != null) {
                longClickListener.onSongLongClick(pos);
            }
        });
        RowKeys.bind(holder.itemView, holder.favorite, holder.more);
        TextScroll.bindRow(holder.itemView, holder.title, holder.subtitle);

        holder.itemView.setOnClickListener(v -> {
            int adapterPosition = holder.getBindingAdapterPosition();

            if (adapterPosition == RecyclerView.NO_POSITION) {
                return;
            }

            listener.onSongClick(adapterPosition);
        });
        holder.itemView.setOnLongClickListener(v -> {
            int adapterPosition = holder.getBindingAdapterPosition();
            if (adapterPosition == RecyclerView.NO_POSITION) return false;
            if (longClickListener != null) {
                longClickListener.onSongLongClick(adapterPosition);
                return true;
            }
            return false;
        });
    }

    @Override
    public int getItemCount() {
        return searchHistoryEntries != null ? searchHistoryEntries.size() : songs.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView index;
        final ImageView thumb;
        final TextView title;
        final TextView subtitle;
        final TextView duration;
        final ImageButton favorite;
        final ImageButton more;
        final boolean grid;
        boolean themedOnline;

        ViewHolder(@NonNull View itemView, boolean grid) {
            super(itemView);
            this.grid = grid;
            index = itemView.findViewById(R.id.row_index);
            if (grid) {
                thumb = itemView.findViewById(R.id.album_thumb);
                title = itemView.findViewById(R.id.album_title);
                subtitle = itemView.findViewById(R.id.album_subtitle);
                duration = null;
                favorite = itemView.findViewById(R.id.playlist_play);
                favorite.setVisibility(View.VISIBLE);
                more = itemView.findViewById(R.id.album_more);
            } else {
                thumb = itemView.findViewById(R.id.song_thumb);
                title = itemView.findViewById(R.id.song_title);
                subtitle = itemView.findViewById(R.id.song_subtitle);
                duration = itemView.findViewById(R.id.song_duration);
                favorite = itemView.findViewById(R.id.song_favorite);
                more = itemView.findViewById(R.id.song_more);
            }
        }
    }
}
