package com.directomp3.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.directomp3.R;
import com.directomp3.model.LibraryFolder;

import java.util.ArrayList;
import java.util.List;

/** Lista de carpetas en la raíz de la biblioteca local/USB. */
public class FolderAdapter extends RecyclerView.Adapter<FolderAdapter.ViewHolder> {

    public interface Listener {
        void onFolderClick(@NonNull LibraryFolder folder);
        /** ▶: reproduce las canciones de la carpeta desde el principio y abre el reproductor. */
        void onPlay(@NonNull LibraryFolder folder);
        /** ⋮: menú de opciones de la carpeta (añadir a cola, añadir a playlist). */
        void onMenu(@NonNull LibraryFolder folder);
    }

    private static final int VIEW_TYPE_LIST = 0;
    private static final int VIEW_TYPE_GRID = 1;

    private final List<LibraryFolder> items = new ArrayList<>();
    private final Listener listener;
    private boolean gridMode = true;

    public FolderAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    public void setGridMode(boolean gridMode) {
        if (this.gridMode == gridMode) return;
        this.gridMode = gridMode;
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return gridMode ? VIEW_TYPE_GRID : VIEW_TYPE_LIST;
    }

    public void setFolders(@NonNull List<LibraryFolder> folders) {
        items.clear();
        items.addAll(folders);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layout = viewType == VIEW_TYPE_GRID ? R.layout.item_album : R.layout.item_album_list;
        View v = LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
        return new ViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder h, int position) {
        TextScroll.bindRow(h.itemView, h.title, h.subtitle);
        LibraryFolder f = items.get(position);
        h.index.setText(String.valueOf(position + 1));
        h.title.setText(f.name);
        int count = f.songs.size();
        h.subtitle.setText(count == 1
                ? h.itemView.getContext().getString(R.string.count_one_song)
                : h.itemView.getContext().getString(R.string.songs_count_only, count));
        String art = f.firstArtwork();
        ThumbnailLoader.getInstance().load(h.itemView.getContext(), h.thumb,
                art, R.drawable.ic_folder,
                ImageView.ScaleType.CENTER_INSIDE, ImageView.ScaleType.CENTER_CROP);
        h.itemView.setOnClickListener(v -> listener.onFolderClick(f));
        h.itemView.setOnLongClickListener(v -> { listener.onMenu(f); return true; });
        h.play.setVisibility(View.VISIBLE);
        h.download.setVisibility(View.GONE);
        h.more.setVisibility(DeviceMode.isCompactPhone(h.itemView.getContext()) ? View.GONE : View.VISIBLE);
        h.play.setOnClickListener(v -> listener.onPlay(f));
        h.more.setOnClickListener(v -> listener.onMenu(f));
        RowKeys.bind(h.itemView, h.play, h.more);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView index;
        final ImageView thumb;
        final TextView title;
        final TextView subtitle;
        final ImageButton play;
        final ImageButton download;
        final ImageButton more;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            index = itemView.findViewById(R.id.row_index);
            thumb = itemView.findViewById(R.id.album_thumb);
            title = itemView.findViewById(R.id.album_title);
            subtitle = itemView.findViewById(R.id.album_subtitle);
            play = itemView.findViewById(R.id.playlist_play);
            download = itemView.findViewById(R.id.playlist_download);
            more = itemView.findViewById(R.id.album_more);
        }
    }
}
