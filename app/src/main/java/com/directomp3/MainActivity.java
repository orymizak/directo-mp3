package com.directomp3;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.documentfile.provider.DocumentFile;
import androidx.media3.common.Player;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.directomp3.data.DownloadHelper;
import com.directomp3.data.FavoritesManager;
import com.directomp3.data.HistoryManager;
import com.directomp3.data.PlaylistManager;
import com.directomp3.data.SearchHistoryStore;
import com.directomp3.data.SessionStore;
import com.directomp3.library.LibraryScanner;
import com.directomp3.library.UsbStorageHelper;
import com.directomp3.metadata.MetadataRepository;
import com.directomp3.model.LibraryFolder;
import com.directomp3.model.Song;
import com.directomp3.online.ExtractedSource;
import com.directomp3.online.NewPipeSourceExtractor;
import com.directomp3.online.OnlineSearchCoordinator;
import com.directomp3.online.OnlineSourceExtractor;
import com.directomp3.online.OnlineTrack;
import com.directomp3.player.PlayerController;
import com.directomp3.settings.AppSettings;
import com.directomp3.settings.SettingsActivity;
import com.directomp3.ui.FolderAdapter;
import com.directomp3.ui.Hud;
import com.directomp3.ui.Notice;
import com.directomp3.ui.OnlineTrackAdapter;
import com.directomp3.ui.PassThroughEditText;
import com.directomp3.ui.PlaylistAdapter;
import com.directomp3.ui.SongAdapter;
import com.directomp3.ui.ThumbnailLoader;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Pantalla principal de Directo MP3 para Android TV (Sony BRAVIA VU3, D-pad).
 *
 * - Biblioteca local (MediaStore) y USB (SAF con detección segura).
 * - Playlists, favoritos e historial (locales y online).
 * - Búsqueda online y extracción bajo demanda (NewPipe Extractor: YouTube, SoundCloud, Bandcamp),
 *   con continuación automática al siguiente resultado.
 * - Reproducción continua con Media3 / ExoPlayer en MusicService.
 * - Descargas opcionales con gestor de descargas en curso.
 */
public class MainActivity extends AppCompatActivity implements PlayerController.Listener {

    /** Ver {@link SectionSearch}. */
    final SectionSearch sectionSearch = new SectionSearch(this);


    /** Ver {@link SectionNav}. */
    final SectionNav sectionNav = new SectionNav(this);


    /** Ver {@link HistoryPlayback}. */
    final HistoryPlayback historyPlayback = new HistoryPlayback(this);


    /** Ver {@link RowActions}. */
    final RowActions rowActions = new RowActions(this);


    /** Ver {@link ContextMenus}. */
    final ContextMenus menus = new ContextMenus(this);


    /** Ver {@link AddSongsPicker}. */
    final AddSongsPicker addSongs = new AddSongsPicker(this);


    /** Ver {@link SelectionMode}. */
    final SelectionMode selection = new SelectionMode(this);


    /** Ver {@link ReorderMode}. */
    final ReorderMode reorder = new ReorderMode(this);


    /** Ver {@link OnlineSearch}. */
    final OnlineSearch onlineSearch = new OnlineSearch(this);


    /** Ver {@link PlayerScreen}. */
    final PlayerScreen playerScreen = new PlayerScreen(this);


    /** Ver {@link DownloadsController}. */
    final DownloadsController downloads = new DownloadsController(this);


    private final ExecutorService scanExecutor = Executors.newSingleThreadExecutor();
    final ExecutorService onlineExecutor = Executors.newSingleThreadExecutor();
    final ExecutorService prefetchExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService downloadExecutor = Executors.newSingleThreadExecutor();

    private final AtomicBoolean scanInProgress = new AtomicBoolean(false);
    final AtomicInteger onlineSearchGeneration = new AtomicInteger(0);
    final AtomicInteger autoplayGeneration = new AtomicInteger(0);

    private static final String KEY_USB_TREE = "usb_tree_uri";

    static final int MODE_SONGS = 0;
    static final int MODE_PLAYLISTS = 1;
    static final int MODE_ONLINE = 2;
    static final int MODE_FAVORITES = 3;
    static final int MODE_HISTORY = 4;
    static final String[] SECTION_KEYS = {"songs", "playlists", "online", "favorites", "history"};

    static final class SearchViewState {
        final int mode;
        final String query;
        @Nullable final String folderId;
        @Nullable final String playlistId;
        final List<OnlineTrack> onlineTracks;
        final String lastOnlineQuery;
        @Nullable final String lastOnlineError;
        final boolean lastOnlineNoProviders;
        final boolean onlineSearchCompleted;
        final boolean onlineHasMore;
        final boolean onlineMoreLoading;
        final int onlineGeneration;

        SearchViewState(MainActivity activity) {
            mode = activity.mode;
            query = activity.sectionQuery[mode];
            folderId = activity.openFolderId;
            playlistId = activity.openPlaylistId;
            onlineTracks = new ArrayList<>(activity.onlineTracks);
            lastOnlineQuery = activity.lastOnlineQuery;
            lastOnlineError = activity.lastOnlineError;
            lastOnlineNoProviders = activity.lastOnlineNoProviders;
            onlineSearchCompleted = activity.onlineSearchCompleted;
            onlineHasMore = activity.onlineHasMore;
            onlineMoreLoading = activity.onlineMoreLoading;
            onlineGeneration = activity.onlineSearchGeneration.get();
        }
    }

    AppSettings appSettings;
    private float appliedHudScale = 1f;
    MetadataRepository metadataRepository;
    OnlineSearchCoordinator onlineSearchCoordinator;
    OnlineSourceExtractor onlineSourceExtractor;
    FavoritesManager favoritesManager;
    HistoryManager historyManager;
    PlaylistManager playlistManager;
    SearchHistoryStore searchHistory;

    TextView statusText;
    TextView countText;
    /** Animación de carga única, a pantalla completa (centrada, sin fondo oscuro). */
    private com.directomp3.ui.MetroLoaderView globalLoader;
    boolean listLoading = false;
    RecyclerView listView;
    SongAdapter songAdapter;
    FolderAdapter folderAdapter;
    PlaylistAdapter playlistAdapter;
    OnlineTrackAdapter onlineAdapter;

    Button songsButton;
    Button playlistsButton;
    Button onlineButton;
    Button favoritesButton;
    Button historyButton;
    ImageButton scanButton;
    Button usbButton;
    private Button settingsButton;
    Button managerButton;
    Button refreshButton;
    Button backButton;
    View addSongsButton;
    View newPlaylistButton;
    LinearLayout onlineSearchBar;
    PassThroughEditText onlineQueryInput;
    ImageButton onlineSearchSubmit;
    ImageButton searchClearButton;

    private ImageView nowPlayingArt;
    private TextView nowPlayingTitle;
    private TextView nowPlayingArtist;
    private TextView progressText;
    TextView sectionTitle;
    // Móvil: barra superior (logo/volver + vista lista/íconos + dropdown), drawer y carrusel por swipe.
    boolean isMobileUi = false;
    @Nullable androidx.drawerlayout.widget.DrawerLayout drawerLayout;
    private boolean drawerTransitioning = false;
    @Nullable View topLogo;
    @Nullable View drawerLogo;
    @Nullable ImageButton topBackButton;
    @Nullable View menuButton;
    @Nullable View topSearchButton;
    boolean searchBarExpanded = false;
    @Nullable View contentFrame;
    boolean listIconsMode = false;
    static final String KEY_LIST_ICONS = "list_icons_view";
    @Nullable private com.directomp3.ui.BodySwipe sectionSwipe;
    /** Arrastrando entre secciones: la vecina ya está puesta; sin animación de entrada. */
    boolean sectionPeeking = false;
    @Nullable private android.os.Parcelable peekOriginState;
    private float swipeStartX = 0f;
    private float swipeStartY = 0f;
    private boolean swipeTracking = false;
    private boolean swipeActive = false;
    private float pSwipeStartX = 0f;
    private float pSwipeStartY = 0f;
    int pSwipeMode = 0;
    boolean pSwipeIgnore = false;
    @Nullable Runnable playerToggleList;
    @Nullable Runnable playerPrevTrack;
    @Nullable Runnable playerNextTrack;
    int playerArtDirection = 0;
    @Nullable String playerSwipeArtworkKey;
    int playerSwipeArtworkDirection;
    private int touchSlop = 24;
    ImageButton playPauseButton;
    View nowPlayingBoxView;
    @Nullable private View focusBeforeCompactTouch;
    @Nullable View compactPlayerReturnFocus;
    private boolean searchEditingBeforeCompactTouch = false;
    private ProgressBar nowPlayingProgress;
    private int cardBusyCount = 0;

    /** Obteniendo la fuente de audio: animación de carga global mientras dure. */
    void setCardBusy(boolean busy) {
        cardBusyCount = Math.max(0, cardBusyCount + (busy ? 1 : -1));
        updateLoader();
    }

    /**
     * Una sola animación de carga para toda la app, a pantalla completa (encima también del
     * reproductor). Al terminar no se corta: los puntos acaban su pasada.
     */
    void updateLoader() {
        if (globalLoader == null) return;
        // Canción local: no hay nada externo que cargar, sin puntos en el reproductor.
        boolean busy = listLoading || cardBusyCount > 0 || (playerPending != null && !playerPendingLocal);
        if (busy) {
            globalLoader.bringToFront();
            globalLoader.show();
        } else {
            globalLoader.hideGracefully();
        }
    }
    SessionStore sessionStore;
    private boolean sessionRestored = false;
    long sleepAtMs = 0L;
    static final int[] SLEEP_MINUTES = {0, 15, 30, 45, 60, 90};
    int sleepIndex = 0;

    // Reproductor a pantalla completa
    View playerOverlay;
    boolean playerListVisible = false;
    @Nullable Predicate<Song> playerPending;
    boolean playerPendingLocal = false;

    PlayerController playerController;
    final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (playerController != null && playerController.isConnected()) {
                if (playerController.isPlaying()) {
                    playerController.notifyState();
                }
            }
            updateUpNext();
            if (sleepAtMs > 0 && System.currentTimeMillis() >= sleepAtMs) {
                sleepAtMs = 0L;
                sleepIndex = 0;
                fadeOutThenPause();
                showSleepBlackout();
            }
            long delay = (playerController != null && playerController.isPlaying()) ? 500L : 1000L;
            handler.postDelayed(this, delay);
        }
    };

    List<Song> allSongs = new ArrayList<>();
    List<Song> shownSongs = new ArrayList<>();
    List<OnlineTrack> onlineTracks = new ArrayList<>();
    int mode = MODE_SONGS;
    @Nullable String openFolderId = null;
    @Nullable String openPlaylistId = null;
    /** Búsqueda aplicada en cada sección (cada sección tiene la suya). */
    final String[] sectionQuery = {"", "", "", "", ""};
    boolean showingSearchHistory = false;
    String lastOnlineQuery = "";
    String lastOnlineError = null;
    boolean lastOnlineNoProviders = false;
    boolean onlineSearchCompleted = false;
    boolean onlineHasMore = false;
    boolean onlineMoreLoading = false;
    @Nullable
    String lastNowPlayingArtKey = "__init__";

    // Continuación automática de resultados online
    @Nullable List<OnlineTrack> autoplayList = null;
    int autoplayIndex = -1;
    @Nullable private String lastCurrentKey = null;

    private ActivityResultLauncher<Intent> usbFolderLauncher;
    /** Selector de imagen para la carátula personalizada; {@link #pendingCoverKey} = a quién va. */
    ActivityResultLauncher<String> coverPickerLauncher;
    @Nullable String pendingCoverKey;
    private ActivityResultLauncher<String> permissionLauncher;
    private ActivityResultLauncher<String> notificationLauncher;
    private boolean receiversRegistered = false;

    private final BroadcastReceiver usbStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            boolean wasUsbVisible = usbButton != null && usbButton.getVisibility() == View.VISIBLE;
            boolean hasRemovable = updateUsbButtonVisibility();

            if (Intent.ACTION_MEDIA_UNMOUNTED.equals(action)
                    || Intent.ACTION_MEDIA_EJECT.equals(action)
                    || Intent.ACTION_MEDIA_REMOVED.equals(action)
                    || Intent.ACTION_MEDIA_BAD_REMOVAL.equals(action)
                    || UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                if (!hasRemovable && (wasUsbVisible || hasUsbSongsInLibrary())) {
                    Notice.makeText(MainActivity.this, R.string.usb_disconnected_notice,
                            Toast.LENGTH_SHORT).show();
                    startScan();
                }
            } else if (Intent.ACTION_MEDIA_MOUNTED.equals(action)
                    || UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                if (hasRemovable && getSavedUsbTreeUri() != null) {
                    startScan();
                }
            }
        }
    };

    /**
     * Pantalla de "apagado" del temporizador: negro con el logo abajo a la derecha (firma de la
     * familia). Es una ventana propia para quedar por encima de cualquier modal abierto.
     */
    @Nullable private android.app.Dialog sleepBlackout;

    private void showSleepBlackout() {
        if (sleepBlackout != null || isFinishing() || isDestroyed()) return;
        FrameLayout black = new FrameLayout(this);
        black.setBackgroundColor(0xFF000000);
        black.setClickable(true);
        black.setOnClickListener(v -> hideSleepBlackout());
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo_transparent);
        logo.setAlpha(0.5f);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_END);
        float d = getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams((int) (150 * d), (int) (40 * d),
                android.view.Gravity.BOTTOM | android.view.Gravity.END);
        lp.rightMargin = (int) (40 * d);
        lp.bottomMargin = (int) (32 * d);
        black.addView(logo, lp);
        android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.setContentView(black);
        dlg.setCancelable(false);
        // Cualquier tecla "enciende": quita la pantalla negra (sin hacer nada más).
        dlg.setOnKeyListener((di, code, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_UP) hideSleepBlackout();
            return true;
        });
        sleepBlackout = dlg;
        dlg.show();
        // La pantalla puede apagarse sola (salvapantallas/reposo del TV).
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (dlg.getWindow() != null) {
            dlg.getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void hideSleepBlackout() {
        if (sleepBlackout == null) return;
        try { sleepBlackout.dismiss(); } catch (Exception ignored) { }
        sleepBlackout = null;
    }

    /** Fin del temporizador: la música baja en un fundido breve (3 s) y luego se pausa. */
    private void fadeOutThenPause() {
        if (playerController == null) return;
        if (!playerController.isPlaying()) {
            playerController.pause();
            return;
        }
        final int steps = 30;
        final long stepMs = 100L;
        for (int i = 1; i <= steps; i++) {
            final int n = i;
            handler.postDelayed(() -> {
                if (playerController == null) return;
                if (n < steps) {
                    float t = 1f - n / (float) steps;
                    playerController.setVolume(t * t);
                } else {
                    playerController.pause();
                    playerController.setVolume(1f);
                }
            }, i * stepMs);
        }
    }

    /** Últimos 15 s: aviso abajo a la derecha con la siguiente canción y la cuenta atrás. */
    private boolean upNextShown = false;

    private void updateUpNext() {
        String text = null;
        if (playerController != null && playerController.isConnected() && playerController.isPlaying()) {
            long dur = playerController.getDurationMs();
            long left = dur - playerController.getCurrentPositionMs();
            if (dur > 0 && left > 0 && left <= 15_000L) {
                Song next = playerController.getNextSong();
                String title = next != null ? next.displayTitle() : null;
                if (title == null && autoplayList != null && autoplayIndex + 1 < autoplayList.size()) {
                    title = autoplayList.get(autoplayIndex + 1).title;
                }
                if (title != null) text = getString(R.string.up_next, title, (int) Math.ceil(left / 1000.0));
            }
        }
        if (text != null) {
            Notice.corner(this, text);
            upNextShown = true;
        } else if (upNextShown) {
            Notice.corner(this, null);
            upNextShown = false;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        appliedHudScale = Hud.apply(this);
        super.onCreate(savedInstanceState);
        // Caché de imágenes HQ: en modo "sesión" se vacía al empezar (cubre los cierres en que el
        // sistema mata el proceso sin onDestroy); en 1/7 días borra lo caducado.
        if (savedInstanceState == null) ThumbnailLoader.purgeHqCacheAsync(this);
        com.directomp3.ui.DeviceMode.applyOrientation(this);
        if (getWindow() != null) {
            if (com.directomp3.ui.DeviceMode.isTv(this)) {
                getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                        | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
            } else {
                getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
                getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
            }
        }
        DownloadsController.live = new java.lang.ref.WeakReference<>(this);
        setContentView(R.layout.activity_main);

        appSettings = new AppSettings(this);
        metadataRepository = new MetadataRepository(this);
        onlineSearchCoordinator = new OnlineSearchCoordinator(this);
        onlineSourceExtractor = new NewPipeSourceExtractor();
        favoritesManager = new FavoritesManager(this);
        historyManager = new HistoryManager(this);
        playlistManager = new PlaylistManager(this);
        searchHistory = new SearchHistoryStore(this);
        sessionStore = new SessionStore(this);

        statusText = findViewById(R.id.status_text);
        countText = findViewById(R.id.count_text);
        globalLoader = new com.directomp3.ui.MetroLoaderView(this);
        globalLoader.setVisibility(View.GONE);
        globalLoader.setFocusable(false);
        ((ViewGroup) findViewById(android.R.id.content)).addView(globalLoader,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        Math.round(8 * getResources().getDisplayMetrics().density),
                        android.view.Gravity.CENTER));
        listView = findViewById(R.id.list_view);
        listView.setLayoutManager(new LinearLayoutManager(this));

        songsButton = findViewById(R.id.songs_button);
        playlistsButton = findViewById(R.id.playlists_button);
        onlineButton = findViewById(R.id.online_button);
        favoritesButton = findViewById(R.id.favorites_button);
        historyButton = findViewById(R.id.history_button);
        scanButton = findViewById(R.id.scan_button);
        usbButton = findViewById(R.id.usb_button);
        settingsButton = findViewById(R.id.settings_button);
        managerButton = findViewById(R.id.manager_button);
        refreshButton = findViewById(R.id.refresh_button);
        backButton = findViewById(R.id.back_button);
        addSongsButton = findViewById(R.id.add_songs_button);
        newPlaylistButton = findViewById(R.id.new_playlist_button);
        if (newPlaylistButton instanceof Button) {
            ((Button) newPlaylistButton).setText("＋  " + getString(R.string.playlist_new));
        }
        newPlaylistButton.setOnClickListener(v -> createPlaylist());
        addSongsButton.setOnClickListener(v -> {
            if (openPlaylistId != null) addSongs.showSongPicker(openPlaylistId);
        });
        onlineSearchBar = findViewById(R.id.online_search_bar);
        onlineQueryInput = findViewById(R.id.online_query_input);
        onlineSearchSubmit = findViewById(R.id.online_search_submit);
        searchClearButton = findViewById(R.id.search_clear_button);
        sectionTitle = findViewById(R.id.section_title);
        isMobileUi = !com.directomp3.ui.DeviceMode.isTv(this);
        // Si la raíz toma el foco (teclado físico/ESC), Android la cubría con su resaltado gris.
        View mainRootView = findViewById(R.id.main_root);
        if (mainRootView != null && android.os.Build.VERSION.SDK_INT >= 26) {
            mainRootView.setDefaultFocusHighlightEnabled(false);
        }
        touchSlop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();

        drawerLayout = findViewById(R.id.drawer_layout);
        drawerLogo = findViewById(R.id.drawer_logo);

        if (drawerLayout != null) {
            drawerLayout.addDrawerListener(new androidx.drawerlayout.widget.DrawerLayout.SimpleDrawerListener() {
                @Override
                public void onDrawerStateChanged(int newState) {
                    drawerTransitioning =
                            newState != androidx.drawerlayout.widget.DrawerLayout.STATE_IDLE;
                }
            });
        }
        
        topLogo = findViewById(R.id.top_logo);
        topBackButton = findViewById(R.id.top_back_button);
        menuButton = findViewById(R.id.menu_button);
        // Colores de la sección desde el arranque (antes solo al cambiar de sección).
        getWindow().getDecorView().post(sectionNav::applySectionColors);
        topSearchButton = findViewById(R.id.top_search_button);
        contentFrame = findViewById(R.id.content_frame);
        if (isMobileUi) {
            // Sin esto, en táctil el buscador toma el foco al abrir y parece activo siempre.
            View mr = findViewById(R.id.main_root);
            if (mr != null) {
                mr.setFocusable(true);
                mr.setFocusableInTouchMode(true);
                mr.requestFocus();
            }
        }

        nowPlayingArt = findViewById(R.id.now_playing_art);
        nowPlayingTitle = findViewById(R.id.now_playing_title);
        nowPlayingArtist = findViewById(R.id.now_playing_artist);
        progressText = findViewById(R.id.progress_text);
        playPauseButton = findViewById(R.id.now_playing_play);
        nowPlayingBoxView = findViewById(R.id.now_playing_box);
        if (isMobileUi) {
            if (nowPlayingBoxView != null) nowPlayingBoxView.setFocusableInTouchMode(false);
            if (playPauseButton != null) playPauseButton.setFocusableInTouchMode(false);
        }
        nowPlayingProgress = findViewById(R.id.now_playing_progress);
        // Nombre largo: desplazamiento suave de ida y vuelta.
        com.directomp3.ui.TextScroll.always(nowPlayingTitle);
        com.directomp3.ui.TextScroll.always(nowPlayingArtist);

        songAdapter = new SongAdapter(sectionNav::onSongClicked);
        songAdapter.setQuickButton(new SongAdapter.QuickButton() {
            @Override
            public void bind(@NonNull Song song, @NonNull ImageButton button) {
                rowActions.bindQuickButton(button, rowActions.quickFor(song), song, null);
            }

            @Override
            public void onClick(@NonNull Song song, @NonNull ImageButton button) {
                rowActions.runQuick(button, rowActions.quickFor(song), song, null);
            }
        });
        songAdapter.setOnLongClickListener(position -> {
            if (position < 0 || position >= shownSongs.size()) return;
            menus.showSongMenu(shownSongs.get(position));
        });

        folderAdapter = new FolderAdapter(new FolderAdapter.Listener() {
            @Override
            public void onFolderClick(@NonNull LibraryFolder folder) {
                sectionNav.openFolder(folder.id, true);
            }

            @Override
            public void onPlay(@NonNull LibraryFolder folder) {
                sectionNav.playFolder(folder);
            }

            @Override
            public void onMenu(@NonNull LibraryFolder folder) {
                sectionNav.showFolderMenu(folder);
            }
        });

        playlistAdapter = new PlaylistAdapter(new PlaylistAdapter.Listener() {
            @Override
            public void onPlaylistClick(@NonNull PlaylistManager.Playlist playlist) {
                openPlaylist(playlist.id, true);
            }

            @Override
            public void onPlaylistLongClick(@NonNull PlaylistManager.Playlist playlist) {
                reorder.showPlaylistMenu(playlist);
            }

            @Override
            public void onPlay(@NonNull PlaylistManager.Playlist playlist) {
                rowActions.playPlaylist(playlist);
            }

            @Override
            public void bindDownload(@NonNull PlaylistManager.Playlist playlist, @NonNull ImageButton button) {
                rowActions.bindPlaylistDownload(playlist, button);
            }

            @Override
            public void onDownload(@NonNull PlaylistManager.Playlist playlist, @NonNull ImageButton button) {
                rowActions.downloadPlaylist(playlist, button);
            }
        });

        onlineAdapter = new OnlineTrackAdapter((position, track) -> historyPlayback.playOnlineSearchSequence(position));
        onlineAdapter.setQuickButton(new OnlineTrackAdapter.QuickButton() {
            @Override
            public void bind(@NonNull OnlineTrack track, @NonNull ImageButton button) {
                rowActions.bindQuickButton(button, rowActions.quickFor(track), null, track);
            }

            @Override
            public void onClick(@NonNull OnlineTrack track, @NonNull ImageButton button) {
                rowActions.runQuick(button, rowActions.quickFor(track), null, track);
            }
        });
        onlineAdapter.setOnMoreClickListener((position, track) -> menus.showOnlineMenu(track));
        // El tono lo pone SectionNav.paintSectionTheme (gris → rosa al entrar en Online).
        onlineAdapter.setOnlineTiles(false);

        listView.setAdapter(songAdapter);

        // Menú lateral con el diseño de las filas (TV/landscape y drawer móvil).
        for (Button b : new Button[]{songsButton, favoritesButton, playlistsButton, onlineButton,
                historyButton, usbButton}) {
            if (b != null) styleNavIcon(b);
        }
        if (isMobileUi) {
            listIconsMode = getSharedPreferences(AppSettings.PREFS_NAME, MODE_PRIVATE)
                    .getBoolean(KEY_LIST_ICONS, false);
            sectionNav.applyListViewMode();
        }
        // La sección inicial también se marca (antes solo al cambiar de sección).
        sectionNav.selectNav();
        // Número de elementos de cada sección, dentro del botón del menú (a la derecha).
        if (songsButton != null) sectionNav.navCounts[MODE_SONGS] = sectionNav.attachCount(songsButton);
        if (playlistsButton != null) sectionNav.navCounts[MODE_PLAYLISTS] = sectionNav.attachCount(playlistsButton);
        if (onlineButton != null) sectionNav.navCounts[MODE_ONLINE] = sectionNav.attachCount(onlineButton);
        if (favoritesButton != null) sectionNav.navCounts[MODE_FAVORITES] = sectionNav.attachCount(favoritesButton);
        if (historyButton != null) sectionNav.navCounts[MODE_HISTORY] = sectionNav.attachCount(historyButton);
        // Descargas en curso: número a la derecha del botón del gestor, en el color de acento.
        if (managerButton != null) {
            rowActions.managerCount = sectionNav.attachCount(managerButton);
            rowActions.managerCount.paint.setColor(ContextCompat.getColor(this, R.color.accent));
        }

        sectionNav.setupMobileMenu();
        sectionNav.bindNav(songsButton, MODE_SONGS, sectionNav::showSongs);
        sectionNav.bindNav(playlistsButton, MODE_PLAYLISTS, this::showPlaylists);
        sectionNav.bindNav(onlineButton, MODE_ONLINE, onlineSearch::showOnlineSearch);
        sectionNav.bindNav(favoritesButton, MODE_FAVORITES, this::showFavorites);
        sectionNav.bindNav(historyButton, MODE_HISTORY, this::showHistory);
        if (scanButton != null) scanButton.setOnClickListener(v -> refreshLibrary());
        if (usbButton != null) usbButton.setOnClickListener(v -> pickUsbFolder());
        if (settingsButton != null) {
            settingsButton.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        }
        if (managerButton != null) managerButton.setOnClickListener(v -> downloads.showDownloadManager());
        if (refreshButton != null) refreshButton.setOnClickListener(v -> refreshLibrary());
        View.OnClickListener backClick = v -> {
            if (mode == MODE_SONGS && openFolderId != null) {
                sectionNav.showSongs();
                if (songsButton != null) songsButton.requestFocus();
                return;
            }
            showPlaylists();
            if (playlistsButton != null) playlistsButton.requestFocus();
        };
        backButton.setOnClickListener(backClick);
        if (topBackButton != null) topBackButton.setOnClickListener(backClick);

        sectionSearch.setupSearchBar();
        // Se dispara antes que el OnFocusChangeListener de la vista que gana el foco.
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener(
                (oldF, newF) -> {
                    sectionNav.previousFocus = oldF;
                    boolean compactTouchFocus = focusBeforeCompactTouch != null
                            && sectionNav.isCompactPlayerView(newF);
                    if (!compactTouchFocus && sectionNav.isSearchInteractionView(oldF)
                            && !sectionNav.isSearchInteractionView(newF)) {
                        if (searchBarExpanded) {
                            sectionNav.setSearchBarExpanded(false);
                        } else if (showingSearchHistory) {
                            showingSearchHistory = false;
                            sectionSearch.rerenderSection();
                        }
                    }
                });

        if (nowPlayingBoxView != null) {
            nowPlayingBoxView.setOnClickListener(v -> {
                compactPlayerReturnFocus = focusBeforeCompactTouch;
                if (onlineQueryInput != null) onlineQueryInput.stopEditing();
                playerScreen.showPlayerDialog();
            });
            // OK mantenido sobre la tarjeta: cerrar la reproducción.
            nowPlayingBoxView.setOnLongClickListener(v -> {
                closePlayback();
                return true;
            });
        }
        if (playPauseButton != null) {
            playPauseButton.setOnClickListener(v -> {
                if (playerController != null) playerController.togglePlayPause();
                View returnFocus = focusBeforeCompactTouch;
                if (returnFocus != null && returnFocus.isShown()) {
                    returnFocus.requestFocus();
                    if (returnFocus == onlineQueryInput && searchEditingBeforeCompactTouch) {
                        onlineQueryInput.startEditing();
                    }
                }
            });
        }
        permissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (granted) {
                        startScan();
                    } else {
                        showError(getString(R.string.permission_denied));
                        requestNotificationPermission();
                    }
                });
        // Android 13+: sin este permiso la notificación multimedia / pantalla de bloqueo no se muestra.
        notificationLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> { });

        coverPickerLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(), uri -> {
                    String key = pendingCoverKey;
                    pendingCoverKey = null;
                    if (uri == null || key == null) return;
                    new Thread(() -> {
                        boolean ok = com.directomp3.data.CustomCovers.set(this, key, uri);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            if (ok) reorder.onCustomCoverChanged();
                            else showError(getString(R.string.cover_custom_error));
                        });
                    }, "custom-cover").start();
                });

        usbFolderLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
                    Uri treeUri = result.getData().getData();
                    if (treeUri == null) return;
                    try {
                        getContentResolver().takePersistableUriPermission(treeUri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (SecurityException ignored) {
                        // Sin permiso persistente, la carpeta solo vale en esta sesión.
                    }
                    getSharedPreferences(AppSettings.PREFS_NAME, MODE_PRIVATE).edit()
                            .putString(KEY_USB_TREE, treeUri.toString()).apply();
                    startScan();
                });

        playerController = new PlayerController(this, this);
        playerController.connect();
        handler.post(progressRunnable);

        registerUsbReceivers();
        getSharedPreferences(AppSettings.PREFS_NAME, MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(hudListener);
        syncUiWithSettings();
        sectionNav.updateRefreshActionVisibility();
        updateUsbButtonVisibility();
        showEmpty();
        startScan();
        SharedPreferences main = getSharedPreferences(AppSettings.PREFS_NAME, MODE_PRIVATE);
        if (main.getBoolean(AppSettings.KEY_JUST_RESET, false)) {
            main.edit().remove(AppSettings.KEY_JUST_RESET).apply();
            handler.postDelayed(() -> Notice.makeText(this, R.string.reset_all_done, Toast.LENGTH_LONG).show(), 600);
        }
        // Nueva versión en GitHub Releases: aviso unos segundos después de abrir (sin estorbar el arranque).
        handler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) com.directomp3.update.UpdatePrompt.checkOnLaunch(this);
        }, 4000);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Math.abs(appSettings.getHudScale() - appliedHudScale) > 0.01f) {
            recreate();
            return;
        }
        if (metadataRepository != null) metadataRepository.syncPreferences();
        syncUiWithSettings();
        rowActions.updateDownloadBadge();
        // Configuración pudo cambiar la función rápida o activar/desactivar las descargas.
        rowActions.refreshRowButtons();
        boolean previousUsb = usbButton != null && usbButton.getVisibility() == View.VISIBLE;
        boolean currentUsb = updateUsbButtonVisibility();
        if (previousUsb && !currentUsb && hasUsbSongsInLibrary()) {
            startScan();
        } else if (!previousUsb && currentUsb && getSavedUsbTreeUri() != null) {
            startScan();
        }
    }

    /** Tamaño de interfaz cambiado en Configuración: se aplica ya, aunque el modal siga abierto. */
    private final SharedPreferences.OnSharedPreferenceChangeListener hudListener = (prefs, key) -> {
        if (AppSettings.KEY_HUD_SCALE.equals(key)
                && Math.abs(appSettings.getHudScale() - appliedHudScale) > 0.01f) {
            handler.post(this::recreate);
        }
    };

    @Override
    protected void onDestroy() {
        getSharedPreferences(AppSettings.PREFS_NAME, MODE_PRIVATE)
                .unregisterOnSharedPreferenceChangeListener(hudListener);
        Notice.corner(this, null);
        hideSleepBlackout();
        unregisterUsbReceivers();
        handler.removeCallbacks(progressRunnable);
        handler.removeCallbacks(rowActions.downloadBadgeTick);
        playerScreen.hidePlayerDialog(false);
        scanExecutor.shutdownNow();
        onlineExecutor.shutdownNow();
        prefetchExecutor.shutdownNow();
        downloadExecutor.shutdownNow();
        if (metadataRepository != null) metadataRepository.shutdown();
        if (onlineSearchCoordinator != null) onlineSearchCoordinator.shutdown();
        if (playerController != null) playerController.disconnect();
        if (isFinishing()) ThumbnailLoader.purgeHqCacheAsync(this);
        super.onDestroy();
    }

    boolean downloadsAvailable() {
        return appSettings.isOnlineSearchEnabled() && appSettings.isDownloadsEnabled();
    }

    private void syncUiWithSettings() {
        boolean onlineEnabled = appSettings.isOnlineSearchEnabled();
        if (onlineButton != null) onlineButton.setVisibility(onlineEnabled ? View.VISIBLE : View.GONE);
        if (managerButton != null) managerButton.setVisibility(downloadsAvailable() ? View.VISIBLE : View.GONE);
        sectionNav.updateNavFocusEdges();
        if (!onlineEnabled && mode == MODE_ONLINE) {
            if (songsButton != null && ((onlineButton != null && onlineButton.hasFocus())
                    || onlineQueryInput.hasFocus() || onlineSearchSubmit.hasFocus())) {
                songsButton.requestFocus();
            }
            sectionNav.showSongs();
        }
    }

    // ---- Detección segura de USB ----

    private void registerUsbReceivers() {
        if (receiversRegistered) return;
        IntentFilter mediaFilter = new IntentFilter();
        mediaFilter.addAction(Intent.ACTION_MEDIA_MOUNTED);
        mediaFilter.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        mediaFilter.addAction(Intent.ACTION_MEDIA_EJECT);
        mediaFilter.addAction(Intent.ACTION_MEDIA_REMOVED);
        mediaFilter.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        mediaFilter.addDataScheme("file");
        ContextCompat.registerReceiver(this, usbStateReceiver, mediaFilter, ContextCompat.RECEIVER_EXPORTED);

        IntentFilter usbDeviceFilter = new IntentFilter();
        usbDeviceFilter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        usbDeviceFilter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        ContextCompat.registerReceiver(this, usbStateReceiver, usbDeviceFilter, ContextCompat.RECEIVER_EXPORTED);
        receiversRegistered = true;
    }

    private void unregisterUsbReceivers() {
        if (!receiversRegistered) return;
        try {
            unregisterReceiver(usbStateReceiver);
        } catch (IllegalArgumentException ignored) {
            // El receptor ya no estaba registrado.
        }
        receiversRegistered = false;
    }

    private boolean updateUsbButtonVisibility() {
        boolean available = UsbStorageHelper.hasMountedRemovableStorage(this);
        if (usbButton != null) {
            if (!available && usbButton.hasFocus() && scanButton != null) scanButton.requestFocus();
            usbButton.setVisibility(available ? View.VISIBLE : View.GONE);
            sectionNav.updateNavFocusEdges();
        }
        return available;
    }

    @Nullable
    private String getSavedUsbTreeUri() {
        return getSharedPreferences(AppSettings.PREFS_NAME, MODE_PRIVATE).getString(KEY_USB_TREE, null);
    }

    private boolean hasUsbSongsInLibrary() {
        for (Song s : allSongs) {
            if ("usb".equals(s.source)) return true;
        }
        return false;
    }

    void pickUsbFolder() {
        if (!updateUsbButtonVisibility()) {
            Notice.makeText(this, R.string.usb_not_available, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent pickerIntent = UsbStorageHelper.createOpenDocumentTreeIntent(this);
        if (pickerIntent == null) {
            Notice.makeText(this, R.string.usb_picker_unavailable, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            usbFolderLauncher.launch(pickerIntent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Notice.makeText(this, R.string.usb_picker_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    // ---- Biblioteca ----

    private String audioPermission() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    /** Pide POST_NOTIFICATIONS (API 33+) una vez resuelto el permiso de audio, para no solapar diálogos. */
    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33 || notificationLauncher == null) return;
        if (com.directomp3.ui.DeviceMode.isTv(this)) return;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) return;
        SharedPreferences prefs = getSharedPreferences(AppSettings.PREFS_NAME, MODE_PRIVATE);
        if (prefs.getBoolean("notif_permission_asked", false)) return;
        prefs.edit().putBoolean("notif_permission_asked", true).apply();
        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
    }

    void startScan() {
        if (ContextCompat.checkSelfPermission(this, audioPermission()) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(audioPermission());
            return;
        }
        requestNotificationPermission();
        if (!scanInProgress.compareAndSet(false, true)) return;
        if (mode == MODE_SONGS) setLoading(true, getString(R.string.loading));

        try {
            final Context appContext = getApplicationContext();
            scanExecutor.execute(() -> {
                try {
                    List<Song> found = new ArrayList<>(LibraryScanner.scanMediaStore(appContext));
                    SharedPreferences prefs = appContext.getSharedPreferences(AppSettings.PREFS_NAME, MODE_PRIVATE);
                    String tree = prefs.getString(KEY_USB_TREE, null);
                    if (tree != null && UsbStorageHelper.hasMountedRemovableStorage(appContext)) {
                        Uri treeUri = Uri.parse(tree);
                        try {
                            List<Song> usb = LibraryScanner.scanDocumentTree(appContext, treeUri);
                            for (Song song : usb) {
                                boolean duplicate = false;
                                for (Song existing : found) {
                                    if (existing.uri.equals(song.uri)) {
                                        duplicate = true;
                                        break;
                                    }
                                }
                                if (!duplicate) found.add(song);
                            }
                        } catch (Exception e) {
                            if (!UsbStorageHelper.hasPersistedReadPermission(appContext, treeUri)) {
                                prefs.edit().remove(KEY_USB_TREE).apply();
                            }
                            runOnUiThread(() -> {
                                if (!isFinishing() && !isDestroyed()) {
                                    Notice.makeText(MainActivity.this, getString(R.string.usb_folder_error),
                                            Toast.LENGTH_SHORT).show();
                                }
                            });
                        }
                    }
                    List<Song> enrichedFromCache = metadataRepository.applyCachedMetadata(found);
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) onScanFinished(enrichedFromCache);
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed() && mode == MODE_SONGS) {
                            showError(getString(R.string.scan_error) + ": " + e.getMessage());
                        }
                    });
                } finally {
                    scanInProgress.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            scanInProgress.set(false);
            if (!isFinishing() && !isDestroyed() && mode == MODE_SONGS) {
                setLoading(false, null);
                showError(getString(R.string.scan_error));
            }
        }
    }

    /**
     * "Actualizar sección": pide a Android indexar la carpeta de descargas (por si una
     * descarga terminó sin indexarse, p. ej. si la app se cerró) y vuelve a escanear.
     */
    void refreshLibrary() {
        File[] files = DownloadHelper.getDownloadDir().listFiles();
        if (files == null || files.length == 0) {
            startScan();
            return;
        }
        setLoading(true, getString(R.string.loading));
        final Context app = getApplicationContext();
        final boolean online = appSettings.isOnlineSearchEnabled();
        try {
            downloadExecutor.execute(() -> {
                // 1) Descargas antiguas sin etiquetas: título, artista y carátula dentro del archivo.
                List<File> pending = new ArrayList<>();
                for (File f : files) {
                    String n = f.getName().toLowerCase(Locale.ROOT);
                    if ((n.endsWith(".m4a") || n.endsWith(".mp3")) && !n.contains(".retag.")
                            && !DownloadHelper.hasTagsAndCover(f)) pending.add(f);
                }
                int done = 0, tagged = 0;
                for (File f : pending) {
                    done++;
                    final int shown = done, all = pending.size();
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) statusText.setText(getString(R.string.refresh_tagging, shown, all));
                    });
                    String base = f.getName().replaceAll("\\.[^.]+$", "");
                    String[] ta = DownloadHelper.parseDownloadName(base);
                    byte[] cover = null;
                    File coverDir = DownloadHelper.getCoverDir(app);
                    File saved = coverDir == null ? null : new File(coverDir, base + ".jpg");
                    if (saved != null && saved.exists() && saved.length() > 0) {
                        try {
                            cover = DownloadHelper.squareJpeg(java.nio.file.Files.readAllBytes(saved.toPath()));
                        } catch (Exception ignored) { }
                    }
                    if (cover == null && online) {
                        // Sin carátula guardada: buscar la canción y usar su miniatura.
                        OnlineSearchCoordinator.SearchOutcome r = onlineSearchCoordinator.search(ta[1] + " " + ta[0]);
                        for (OnlineTrack t : r.tracks) {
                            if (t.thumbnailUrl == null) continue;
                            cover = DownloadHelper.fetchCoverJpeg(app, t.thumbnailUrl);
                            if (cover != null) break;
                        }
                    }
                    if (DownloadHelper.retag(app, f, ta[0], ta[1], cover)) tagged++;
                }
                final int count = tagged;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (count > 0) Notice.makeText(this, getString(R.string.refresh_tagged, count), Toast.LENGTH_LONG).show();
                    // 2) Reindexar la carpeta de descargas (por si alguna quedó fuera) y escanear.
                    File[] now = DownloadHelper.getDownloadDir().listFiles();
                    if (now == null || now.length == 0) { startScan(); return; }
                    String[] paths = new String[now.length];
                    for (int i = 0; i < now.length; i++) paths[i] = now[i].getAbsolutePath();
                    AtomicInteger left = new AtomicInteger(paths.length);
                    android.media.MediaScannerConnection.scanFile(this, paths, null, (path, uri) -> {
                        if (left.decrementAndGet() == 0) {
                            runOnUiThread(() -> {
                                if (!isFinishing() && !isDestroyed()) startScan();
                            });
                        }
                    });
                });
            });
        } catch (RejectedExecutionException e) {
            startScan();
        }
    }

    private void onScanFinished(List<Song> found) {
        allSongs = new ArrayList<>(found);
        setLoading(false, null);
        sectionNav.updateNavCounts();
        if (mode != MODE_ONLINE) sectionSearch.rerenderSection();
        metadataRepository.enrichLibraryAsync(allSongs, this::onSongEnriched);
        tryRestoreSession(0);
    }

    /** Retoma la última cola local (en pausa) si no hay nada sonando. */
    private void tryRestoreSession(int attempt) {
        if (sessionRestored || isFinishing() || isDestroyed()) return;
        if (playerController == null || !playerController.isConnected()) {
            if (attempt < 10) handler.postDelayed(() -> tryRestoreSession(attempt + 1), 500L);
            return;
        }
        sessionRestored = true;
        if (!playerController.getQueue().isEmpty()) return;
        SessionStore.Session s = sessionStore.load();
        if (s == null) return;
        List<Song> songs = new ArrayList<>();
        int index = 0;
        for (int i = 0; i < s.uris.size(); i++) {
            Song local = sectionNav.findLocalSong(s.uris.get(i));
            if (local == null) continue;
            if (i == s.index) index = songs.size();
            songs.add(local);
        }
        if (!songs.isEmpty()) playerController.restoreQueue(songs, index, s.positionMs);
    }

    void onSongEnriched(@NonNull Song updated) {
        if (isFinishing() || isDestroyed()) return;
        boolean anyChanged = false;
        for (int i = 0; i < allSongs.size(); i++) {
            if (allSongs.get(i).equals(updated)) {
                allSongs.set(i, updated);
                anyChanged = true;
                break;
            }
        }
        if (!anyChanged) return;
        for (int i = 0; i < shownSongs.size(); i++) {
            if (shownSongs.get(i).equals(updated)) {
                shownSongs.set(i, updated);
                if (listView.getAdapter() == songAdapter) songAdapter.updateSong(updated);
                break;
            }
        }
        if (playerController != null) playerController.updateSongMetadata(updated);
    }

    /** Texto dibujado a la derecha del botón (como drawableEnd), alineado al borde. */
    static final class CountDrawable extends android.graphics.drawable.Drawable {
        final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        String text = "";

        @Override
        public void draw(@NonNull android.graphics.Canvas c) {
            if (text.isEmpty()) return;
            android.graphics.Rect b = getBounds();
            float y = b.exactCenterY() - (paint.descent() + paint.ascent()) / 2f;
            c.drawText(text, b.right - paint.measureText(text), y, paint);
        }

        @Override public int getIntrinsicWidth() { return (int) Math.ceil(paint.measureText(text)); }
        @Override public int getIntrinsicHeight() { return (int) Math.ceil(paint.descent() - paint.ascent()); }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(@Nullable android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    // ---- Favoritos ----

    void showFavorites() {
        sectionNav.enterMode(MODE_FAVORITES);
        String q = sectionQuery[MODE_FAVORITES].toLowerCase(Locale.ROOT);
        List<Song> favSongs = new ArrayList<>();
        for (FavoritesManager.Entry e : favoritesManager.getEntries()) {
            Song s = sectionNav.songFromEntry(e);
            if (s == null || !SectionNav.matchesQuery(q, s.title, s.artist, s.album)) continue;
            favSongs.add(s);
        }
        sectionNav.showSongList(favSongs, favSongs.isEmpty() ? "" : sectionNav.countLabel(favSongs.size(), R.string.count_one_favorite, R.string.favorites_count),
                R.string.no_favorites, false);
    }

    // ---- Historial ----

    void showHistory() {
        sectionNav.enterMode(MODE_HISTORY);
        String q = sectionQuery[MODE_HISTORY].toLowerCase(Locale.ROOT);
        List<Song> histSongs = new ArrayList<>();
        for (HistoryManager.HistoryEntry entry : historyManager.getAll()) {
            Song s = historySong(entry);
            if (!SectionNav.matchesQuery(q, s.title, s.artist, s.album)) continue;
            histSongs.add(s);
        }
        sectionNav.showSongList(histSongs, histSongs.isEmpty() ? "" : getString(R.string.history_count, histSongs.size()),
                R.string.no_history, false);
    }

    /** Canción de una entrada del historial: online, local o "borrada" (se busca online). */
    @NonNull
    Song historySong(@NonNull HistoryManager.HistoryEntry entry) {
        boolean online = !"local".equals(entry.provider)
                && (entry.originalUrl.startsWith("http://") || entry.originalUrl.startsWith("https://"));
        if (online) {
            return sectionNav.onlineSavedSong(entry.originalUrl, entry.title, entry.artist, entry.provider,
                    entry.durationMs, entry.artworkUrl);
        }
        Song local = sectionNav.findLocalSong(entry.uri);
        return local != null ? local : sectionNav.missingSong(entry);
    }

    /** ¿Esa entrada del historial es la canción actual? (local por URI; online por página). */
    static boolean historyMatches(@NonNull HistoryManager.HistoryEntry e, @Nullable Song current) {
        if (current == null) return false;
        if (current.pageUrl != null) return current.pageUrl.equals(e.originalUrl);
        return current.uri.toString().equals(e.uri);
    }

    @Override
    public void onNextRequested() {
        if (historyPlayback.seqList == null || (historyPlayback.seqNext < 0 && !historyPlayback.seqExtracting)) return;
        historyPlayback.seqNextRequested = true;
        historyPlayback.extendSequence();
    }

    @Override
    public void onPreviousRequested() {
        if (historyPlayback.seqList == null || (historyPlayback.seqPrev < 0 && !historyPlayback.seqPrepending)) return;
        historyPlayback.seqPreviousRequested = true;
        historyPlayback.extendSequenceBackward();
    }

    // ---- Playlists ----

    void showPlaylists() {
        sectionNav.enterMode(MODE_PLAYLISTS);
        setLoading(false, null);
        String q = sectionQuery[MODE_PLAYLISTS].toLowerCase(Locale.ROOT);
        List<PlaylistManager.Playlist> list = new ArrayList<>();
        for (PlaylistManager.Playlist p : playlistManager.getAll()) {
            if (SectionNav.matchesQuery(q, p.name)) list.add(p);
        }
        sectionNav.updateNavCounts();
        countText.setText(sectionNav.countLabel(list.size(), R.string.count_one_playlist, R.string.playlists_count));
        if (list.isEmpty()) {
            sectionNav.parkFocusBeforeHidingList();
            listView.setVisibility(View.GONE);
            statusText.setVisibility(View.VISIBLE);
            statusText.setText(q.isEmpty() ? getString(R.string.playlists_empty)
                    : getString(R.string.online_search_empty, sectionQuery[MODE_PLAYLISTS]));
            return;
        }
        sectionNav.swapAdapter(playlistAdapter);
        playlistAdapter.setPlaylists(list);
        statusText.setVisibility(View.GONE);
        listView.setVisibility(View.VISIBLE);
    }

    /** "+ Nueva playlist" (junto a la lupa): pide el nombre, la crea y la enfoca. */
    private void createPlaylist() {
        reorder.promptPlaylistName(null, name -> {
            PlaylistManager.Playlist created = playlistManager.create(name);
            sectionQuery[MODE_PLAYLISTS] = "";
            sectionSearch.loadSectionQuery();
            showPlaylists();
            // Foco en la playlist recién creada.
            listView.post(() -> {
                int at = -1;
                List<PlaylistManager.Playlist> all = playlistManager.getAll();
                for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(created.id)) at = i;
                if (at < 0) return;
                final int pos = at;
                listView.scrollToPosition(pos);
                listView.post(() -> {
                    RecyclerView.ViewHolder h = listView.findViewHolderForAdapterPosition(pos);
                    if (h != null) h.itemView.requestFocus();
                });
            });
        });
    }

    /**
     * Botón del menú lateral con el diseño de las filas: el icono, blanco, dentro de un bloque
     * cuadrado rosa del alto del botón, pegado al borde izquierdo.
     */
    private void styleNavIcon(@NonNull Button b) {
        android.graphics.drawable.Drawable[] cd = b.getCompoundDrawablesRelative();
        if (cd[0] == null) return;
        int size = b.getLayoutParams().height;
        if (size <= 0) size = Math.round(36 * getResources().getDisplayMetrics().density);
        android.graphics.drawable.Drawable icon = cd[0].mutate();
        // Filtro (no tinte): TextView reaplica su tinte a los compuestos y lo borraría.
        icon.setColorFilter(new android.graphics.PorterDuffColorFilter(
                ContextCompat.getColor(this, R.color.text), android.graphics.PorterDuff.Mode.SRC_IN));
        // Como el índice de las filas: rosa solo en la sección activa (o con el cursor encima).
        android.graphics.drawable.Drawable box = ContextCompat.getDrawable(this, R.drawable.selector_index);
        if (box == null) return;
        box = box.mutate();
        android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{box, icon});
        int inset = Math.round(size * 0.27f);
        ld.setLayerInset(1, inset, inset, inset, inset);
        ld.setBounds(0, 0, size, size);
        b.setCompoundDrawableTintList(null);
        b.setCompoundDrawablesRelative(ld, cd[1], cd[2], cd[3]);
    }

    void openPlaylist(@NonNull String id, boolean focusFirst) {
        PlaylistManager.Playlist p = playlistManager.get(id);
        if (p == null) {
            showPlaylists();
            return;
        }
        if (mode != MODE_PLAYLISTS) sectionNav.enterMode(MODE_PLAYLISTS);
        openPlaylistId = id;
        sectionNav.selectNav();
        if (!searchBarExpanded) {
            addSongsButton.setVisibility(View.VISIBLE);
            if (newPlaylistButton.hasFocus()) addSongsButton.requestFocus();
        }
        newPlaylistButton.setVisibility(View.GONE);
        sectionNav.setTopBarSubheader(p.name);
        String q = sectionQuery[MODE_PLAYLISTS].toLowerCase(Locale.ROOT);
        List<Song> songs = new ArrayList<>();
        for (FavoritesManager.Entry e : p.entries) {
            Song s = sectionNav.songFromEntry(e);
            if (s == null || !SectionNav.matchesQuery(q, s.title, s.artist, s.album)) continue;
            songs.add(s);
        }
        sectionNav.showSongList(songs, sectionNav.countLabel(songs.size(), R.string.count_one_song, R.string.playlist_songs_count),
                R.string.playlist_empty, focusFirst);
    }

    /** Filas del selector "Añadir canciones": casilla a la derecha; ◀ ▶ cambian de sección. */
    final class PickerRows extends android.widget.BaseAdapter {
        private final ListView list;
        private final List<FavoritesManager.Entry> items;
        private final java.util.Map<String, FavoritesManager.Entry> checked;
        @Nullable private final java.util.function.IntConsumer switchTo;
        private final int section;

        PickerRows(@NonNull ListView list, @NonNull List<FavoritesManager.Entry> items,
                   @NonNull java.util.Map<String, FavoritesManager.Entry> checked,
                   @Nullable java.util.function.IntConsumer switchTo, int section) {
            this.list = list;
            this.items = items;
            this.checked = checked;
            this.switchTo = switchTo;
            this.section = section;
        }

        /** Sección vacía: una sola fila que lo dice (así ◀ ▶ siguen funcionando). */
        @Override public int getCount() { return Math.max(1, items.size()); }
        @Override public Object getItem(int i) { return i < items.size() ? items.get(i) : null; }
        @Override public long getItemId(int i) { return i; }

        @NonNull
        @Override
        public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
            View v = convertView != null ? convertView
                    : LayoutInflater.from(MainActivity.this).inflate(R.layout.item_picker_row, parent, false);
            boolean emptyRow = items.isEmpty();
            FavoritesManager.Entry e = emptyRow ? null : items.get(position);
            ((TextView) v.findViewById(R.id.row_index)).setText(emptyRow ? "" : String.valueOf(position + 1));
            TextView t = v.findViewById(R.id.row_text);
            TextView sub = v.findViewById(R.id.row_subtext);
            String[] names = emptyRow ? null : Song.splitLocal(e.title, e.artist);
            t.setText(emptyRow ? getString(R.string.picker_empty) : names[0]);
            t.setTextColor(ContextCompat.getColor(MainActivity.this, emptyRow ? R.color.text2 : R.color.text));
            boolean showArtist = !emptyRow && !names[1].isEmpty();
            sub.setText(showArtist ? names[1] : "");
            sub.setVisibility(showArtist ? View.VISIBLE : View.GONE);
            v.findViewById(R.id.row_check).setVisibility(emptyRow ? View.INVISIBLE : View.VISIBLE);
            v.setActivated(!emptyRow && checked.containsKey(e.key));
            v.setOnClickListener(x -> { if (!emptyRow) list.performItemClick(x, position, position); });
            com.directomp3.ui.TextScroll.bindRow(v, t, sub);
            v.setOnKeyListener((x, code, ev) -> {
                // OK marca/desmarca al pulsar, sin esperar al clic: el texto largo de la fila
                // empieza a desplazarse, la lista se vuelve a maquetar y Android cancelaba el
                // clic pendiente (solo funcionaba en filas cortas). Se consume también al soltar
                // para que el ListView no lo trate como suyo (movía el foco a otra fila).
                if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
                        || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0 && !emptyRow) {
                        list.performItemClick(x, position, position);
                    }
                    return true;
                }
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (switchTo != null) switchTo.accept(section + (code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1));
                    return true;
                }
                return false;
            });
            return v;
        }
    }

    // ---- Selección múltiple ----

    /** Acción de la selección múltiple (botón de la barra inferior). */
    static final class MultiAction {
        final String label;
        final Consumer<List<Song>> run;
        MultiAction(@NonNull String label, @NonNull Consumer<List<Song>> run) {
            this.label = label;
            this.run = run;
        }
    }

    interface NameCallback { void onName(@NonNull String name); }

    // ---- Cerrar reproducción ----

    private void closePlayback() {
        if (playerController == null) return;
        boolean hadFocus = nowPlayingBoxView != null && nowPlayingBoxView.hasFocus();
        autoplayList = null;
        autoplayGeneration.incrementAndGet();
        historyPlayback.cancelSequence();
        playerController.stopAndClear();
        sessionStore.clear();
        if (hadFocus && songsButton != null) songsButton.requestFocus();
        Notice.makeText(this, R.string.playback_closed, Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int touchAction = ev.getActionMasked();
        if (touchAction == MotionEvent.ACTION_DOWN) {
            View focused = getCurrentFocus();
            focusBeforeCompactTouch = isMobileUi && PlayerScreen.isTouchInside(ev, nowPlayingBoxView)
                    && sectionNav.isSearchInteractionView(focused) ? focused : null;
            searchEditingBeforeCompactTouch = focusBeforeCompactTouch == onlineQueryInput
                    && onlineQueryInput.isEditing();
        } else if (touchAction == MotionEvent.ACTION_CANCEL) {
            focusBeforeCompactTouch = null;
            searchEditingBeforeCompactTouch = false;
        }
        if (playerOverlay != null) {
            playerScreen.notePlayerInteraction();
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                boolean wasHidden = playerScreen.hudHidden;
                playerScreen.bumpHud(); // mostrar si estaba oculto y reiniciar la cuenta de 5 s
                // El toque que solo despierta los controles no acciona lo que haya debajo.
                playerScreen.swallowTouch = wasHidden;
                if (isMobileUi) {
                    pSwipeStartX = ev.getRawX();
                    pSwipeStartY = ev.getRawY();
                    pSwipeMode = 0;
                    pSwipeIgnore = playerScreen.swallowTouch
                            || PlayerScreen.isTouchInside(ev, playerOverlay.findViewById(R.id.player_progress_bar))
                            || (playerListVisible
                            && PlayerScreen.isTouchInside(ev, playerOverlay.findViewById(R.id.player_list_view)));
                }
            } else if (a == MotionEvent.ACTION_MOVE || a == MotionEvent.ACTION_POINTER_DOWN) {
                if (!playerScreen.swallowTouch) playerScreen.bumpHud();
            }
            if (playerScreen.swallowTouch) {
                if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) playerScreen.swallowTouch = false;
                return true;
            }
            if (isMobileUi && !pSwipeIgnore) {
                if (a == MotionEvent.ACTION_MOVE) {
                    float dx = ev.getRawX() - pSwipeStartX;
                    float dy = ev.getRawY() - pSwipeStartY;
                    if (pSwipeMode == 0) {
                        if (!playerListVisible && Math.abs(dx) > touchSlop
                                && Math.abs(dx) > Math.abs(dy) * 1.3f) {
                            pSwipeMode = 1;
                            MotionEvent cancel = MotionEvent.obtain(ev);
                            cancel.setAction(MotionEvent.ACTION_CANCEL);
                            super.dispatchTouchEvent(cancel);
                            cancel.recycle();
                        } else if (Math.abs(dy) > touchSlop
                                && Math.abs(dy) > Math.abs(dx) * 1.3f) {
                            pSwipeMode = 2;
                            MotionEvent cancel = MotionEvent.obtain(ev);
                            cancel.setAction(MotionEvent.ACTION_CANCEL);
                            super.dispatchTouchEvent(cancel);
                            cancel.recycle();
                        }
                    }
                    if (pSwipeMode == 1) {
                        View artPanel = playerOverlay.findViewById(R.id.player_art_panel);
                        int direction = dx < 0 ? -1 : 1;
                        if (playerScreen.prepareSwipeArtwork(direction)) playerScreen.moveSwipeArtwork(dx);
                        else if (artPanel != null) artPanel.setTranslationX(dx * 0.45f);
                        return true;
                    } else if (pSwipeMode == 2) {
                        if (playerListVisible && playerScreen.playerListPanel != null && dy > 0) {
                            playerScreen.playerListPanel.setTranslationY(dy * 0.6f);
                        } else if (!playerListVisible && dy > 0) {
                            playerOverlay.setTranslationY(dy * 0.6f);
                        }
                        return true;
                    }
                } else if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)
                        && pSwipeMode != 0) {
                    int modeHit = pSwipeMode;
                    float dx = ev.getRawX() - pSwipeStartX;
                    float dy = ev.getRawY() - pSwipeStartY;
                    pSwipeMode = 0;
                    if (modeHit == 1) {
                        View artPanel = playerOverlay.findViewById(R.id.player_art_panel);
                        if (a == MotionEvent.ACTION_UP && Math.abs(dx) > sectionNav.dp(56)) {
                            int direction = dx < 0 ? -1 : 1;
                            boolean previewReady = direction == playerSwipeArtworkDirection
                                    && playerSwipeArtworkKey != null
                                    && playerScreen.songForSwipeDirection(direction) != null;
                            int nav = playerScreen.navStep(direction, !previewReady);
                            if (nav >= 0) {
                                // Navegación diferida: solo título y carátula hasta confirmar.
                                if (nav == 1 && previewReady) {
                                    playerScreen.completeSwipeArtwork(direction);
                                } else {
                                    playerScreen.clearSwipeArtwork(true);
                                    if (artPanel != null) {
                                        artPanel.animate().translationX(0f).setDuration(150).start();
                                    }
                                    if (nav == 1 && playerScreen.playerNavPreview != null) playerScreen.loadNavArt(playerScreen.playerNavPreview);
                                }
                            } else if (previewReady) {
                                playerArtDirection = direction;
                                // Terminar ya el deslizado: la carátula siguiente queda puesta
                                // aunque la canción tarde en cambiar (online: extracción).
                                playerScreen.completeSwipeArtwork(direction);
                            } else {
                                playerScreen.clearSwipeArtwork(true);
                                if (artPanel != null) {
                                    artPanel.animate().translationX(0f).setDuration(150).start();
                                }
                            }
                            if (nav >= 0) {
                                // ya resuelto arriba
                            } else if (playerScreen.swipeJumpsInSequence(direction) && historyPlayback.seqList != null) {
                                // No está en la cola: salta directo, sin esperar la extracción
                                // anterior (la nueva cancela la que estaba en curso).
                                List<Song> list = historyPlayback.seqList;
                                int target = playerScreen.sequenceSwipeIndex(direction);
                                playerArtDirection = direction;
                                if (!previewReady) {
                                    playerScreen.clearSwipeArtwork(true);
                                }
                                if (artPanel != null) {
                                    artPanel.animate().translationX(0f).setDuration(150).start();
                                }
                                historyPlayback.playSequence(list, target);
                            } else if (direction < 0 && playerNextTrack != null
                                    && playerScreen.songForSwipeDirection(direction) != null) {
                                playerNextTrack.run();
                            } else if (direction > 0 && playerPrevTrack != null
                                    && playerScreen.songForSwipeDirection(direction) != null) {
                                playerPrevTrack.run();
                            } else {
                                playerScreen.clearSwipeArtwork(true);
                            }
                        } else {
                            playerScreen.clearSwipeArtwork(true);
                            if (artPanel != null) {
                                artPanel.animate().translationX(0f).setDuration(150).start();
                            }
                        }
                    } else if (modeHit == 2) {
                        if (playerListVisible) {
                            if (a == MotionEvent.ACTION_UP && dy > sectionNav.dp(56)) {
                                if (playerToggleList != null) playerToggleList.run();
                            } else if (playerScreen.playerListPanel != null) {
                                playerScreen.playerListPanel.animate().translationY(0f).setDuration(150).start();
                            }
                        } else {
                            if (a == MotionEvent.ACTION_UP && dy > sectionNav.dp(64)) {
                                playerScreen.hidePlayerDialog(true);
                            } else {
                                playerOverlay.animate().translationY(0f).setDuration(150).start();
                                if (a == MotionEvent.ACTION_UP && dy < -sectionNav.dp(56)) {
                                    if (playerToggleList != null) playerToggleList.run();
                                }
                            }
                        }
                    }
                    return true;
                }
            }
        }
        if (drawerLayout != null
                && (drawerTransitioning
                || drawerLayout.isDrawerVisible(androidx.core.view.GravityCompat.START))) {
            if (swipeActive && contentFrame != null) {
                contentFrame.setTranslationX(0f);
            }
            swipeTracking = false;
            swipeActive = false;
            return super.dispatchTouchEvent(ev);
        }
        if (playerOverlay == null && isMobileUi && contentFrame != null) {
            if (sectionSwipe == null) {
                // Arrastre entre secciones con la vecina a la vista (BodySwipe).
                sectionSwipe = new com.directomp3.ui.BodySwipe(contentFrame, contentFrame, sectionNav::stepSection)
                        .setListener(new com.directomp3.ui.BodySwipe.Listener() {
                            @Override public boolean onPeekStart() {
                                sectionPeeking = true;
                                peekOriginState = listView != null && listView.getLayoutManager() != null
                                        ? listView.getLayoutManager().onSaveInstanceState() : null;
                                /* DEUDA TÉCNICA (ver docs/DEUDA-TEMA-ONLINE.md):
                                if (mode != MODE_ONLINE) return false;
                                // Saliendo de Online: a gris en cuanto empieza el arrastre (si se
                                // suelta sin cambiar, onPeekEnd devuelve el tono con el mismo fundido).
                                if (listView != null) {
                                    songAdapter.setOnlineTilesNow(false, listView);
                                    onlineAdapter.retheme(false, listView, false);
                                }
                                sectionNav.paintSectionTheme(false);
                                return true;
                                */
                                return false;
                            }
                            @Override public void onPeekEnd(boolean committed) {
                                sectionPeeking = false;
                                // DEUDA TÉCNICA (ver docs/DEUDA-TEMA-ONLINE.md):
                                // sectionNav.applySectionColors();
                                android.os.Parcelable state = peekOriginState;
                                peekOriginState = null;
                                if (!committed && state != null && listView != null) {
                                    // De vuelta en la sección de partida: mismo desplazamiento.
                                    listView.post(() -> {
                                        if (listView.getLayoutManager() != null) {
                                            listView.getLayoutManager().onRestoreInstanceState(state);
                                        }
                                    });
                                }
                            }
                        });
            }
            if (sectionSwipe.handle(ev, e -> super.dispatchTouchEvent(e))) return true;
        }
        boolean hideKeyboardAfterClick = touchAction == MotionEvent.ACTION_UP && isMobileUi
                && playerOverlay == null && searchBarExpanded && onlineQueryInput.hasFocus()
                && onlineQueryInput.isEditing() && !PlayerScreen.isTouchInside(ev, onlineSearchBar)
                && !PlayerScreen.isTouchInside(ev, nowPlayingBoxView);
        boolean handled = super.dispatchTouchEvent(ev);
        if (touchAction == MotionEvent.ACTION_UP || touchAction == MotionEvent.ACTION_CANCEL) {
            focusBeforeCompactTouch = null;
            searchEditingBeforeCompactTouch = false;
        }
        if (hideKeyboardAfterClick && playerOverlay == null && searchBarExpanded
                && onlineQueryInput.hasFocus()) {
            onlineQueryInput.stopEditing();
        }
        return handled;
    }

    /**
     * Filas enfocables que sí disparan el OnItemClickListener (clic con D-pad o táctil). La que
     * suena va "activada" (índice iluminado, como en las listas principales); se usa activated
     * y no selected porque ListView reescribe el estado selected de sus filas.
     */
    final class PlayerRows extends ArrayAdapter<String> {
        private final ListView list;
        int playing = -1;

        PlayerRows(@NonNull ListView list, @NonNull List<String> labels) {
            super(MainActivity.this, R.layout.item_player_row, R.id.row_text, labels);
            this.list = list;
        }

        @NonNull
        @Override
        public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
            // Sin super.getView: ArrayAdapter vuelve a poner el texto en cada maquetado, y con el
            // título desplazándose eso reiniciaba la fila (parte del parpadeo de títulos largos).
            View v = convertView != null ? convertView
                    : LayoutInflater.from(MainActivity.this).inflate(R.layout.item_player_row, parent, false);
            TextView text = v.findViewById(R.id.row_text);
            String label = String.valueOf(getItem(position));
            if (!label.contentEquals(text.getText())) text.setText(label);
            TextView index = v.findViewById(R.id.row_index);
            String n = String.valueOf(position + 1);
            if (!n.contentEquals(index.getText())) index.setText(n);
            v.setActivated(position == playing);
            v.setOnClickListener(x -> list.performItemClick(x, position, getItemId(position)));
            com.directomp3.ui.TextScroll.bindRow(v, text);
            return v;
        }
    }

    // ---- Estados ----

    void setLoading(boolean loading, @Nullable String message) {
        // Animación global; al terminar no se corta: los puntos acaban su pasada.
        listLoading = loading;
        updateLoader();
        if (loading) {
            statusText.setVisibility(View.VISIBLE);
            statusText.setText(message != null ? message : getString(R.string.loading));
            sectionNav.parkFocusBeforeHidingList();
            listView.setVisibility(View.GONE);
        }
    }

    private void showEmpty() {
        setLoading(false, null);
        statusText.setVisibility(View.VISIBLE);
        statusText.setText(R.string.empty_library_detail);
        countText.setText("");
        sectionNav.parkFocusBeforeHidingList();
            listView.setVisibility(View.GONE);
    }

    void showError(String message) {
        setLoading(false, null);
        statusText.setVisibility(View.VISIBLE);
        statusText.setText(message);
        countText.setText("");
        sectionNav.parkFocusBeforeHidingList();
            listView.setVisibility(View.GONE);
        if (scanButton != null) scanButton.requestFocus();
        else onlineSearchSubmit.requestFocus();
    }

    // ---- Reproducción (PlayerController.Listener) ----

    void markPlayingRow() {
        if (playerController == null || listView.getAdapter() != songAdapter) return;
        Song current = playerController.getCurrentSong();
        int index = -1;
        if (current != null) {
            for (int i = 0; i < shownSongs.size(); i++) {
                Song s = shownSongs.get(i);
                if (s.equals(current) || (current.pageUrl != null && current.pageUrl.equals(s.pageUrl))) {
                    index = i;
                    break;
                }
            }
        }
        songAdapter.setPlayingPosition(index);
    }

    void updateGridSpacing() {
        if (listView == null) return;

        // Evita acumular decoraciones al cambiar de modo.
        for (int i = listView.getItemDecorationCount() - 1; i >= 0; i--) {
            listView.removeItemDecorationAt(i);
        }

        // El historial de búsquedas y la sección Historial usan lista aunque esté el modo íconos.
        if (!isMobileUi || !listIconsMode
                || !(listView.getLayoutManager() instanceof GridLayoutManager)) return;

        final int spacing = Math.round(4 * getResources().getDisplayMetrics().density) / 2;

        listView.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
                                    @NonNull RecyclerView parent,
                                    @NonNull RecyclerView.State state) {

                int position = parent.getChildAdapterPosition(view);
                if (position == RecyclerView.NO_POSITION) return;

                if (!(parent.getLayoutManager() instanceof GridLayoutManager)) return;
                int columns = ((GridLayoutManager) parent.getLayoutManager()).getSpanCount();
                int column = position % columns;

                outRect.left = column == 0 ? 0 : spacing;
                outRect.right = column == columns - 1 ? 0 : spacing;
                outRect.top = spacing;
                outRect.bottom = spacing;
            }
        });
    }

    @Override
    public void onStateChanged(boolean isPlaying, Song current, long positionMs, long durationMs) {
        if (nowPlayingBoxView != null) {
            boolean show = current != null;
            if (!show && nowPlayingBoxView.hasFocus() && songsButton != null) songsButton.requestFocus();
            boolean wasShown = nowPlayingBoxView.getVisibility() == View.VISIBLE;
            nowPlayingBoxView.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show && !wasShown && isMobileUi) {
                nowPlayingBoxView.setAlpha(0f);
                nowPlayingBoxView.setTranslationY(sectionNav.dp(40));
                nowPlayingBoxView.animate().alpha(1f).translationY(0f).setDuration(240).start();
            }
            sectionNav.updateNavFocusEdges();
        }
        String key = current == null ? null : current.favoriteKey();
        if (!Objects.equals(key, lastCurrentKey)) {
            lastCurrentKey = key;
            onlineSearch.onCurrentSongChanged(current);
            markPlayingRow();
            sectionNav.updateNavCounts();
        }
        if (!isPlaying && current != null && playerController != null) {
            sessionStore.save(playerController.getQueue(), playerController.getQueuePosition(), positionMs);
        }
        if (nowPlayingProgress != null) {
            nowPlayingProgress.setProgress(durationMs > 0
                    ? (int) Math.min(1000, positionMs * 1000 / durationMs) : 0);
        }
        if (current != null) {
            // Solo si cambia: volver a poner el mismo texto reinicia el carrusel.
            String dt = current.displayTitle();
            String ds = current.displaySubtitle();
            if (!dt.contentEquals(nowPlayingTitle.getText())) nowPlayingTitle.setText(dt);
            if (!ds.contentEquals(nowPlayingArtist.getText())) nowPlayingArtist.setText(ds);
            if (playPauseButton != null) {
                playPauseButton.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
                playPauseButton.setContentDescription(getString(isPlaying ? R.string.pause : R.string.play));
            }
            progressText.setText(formatTime(positionMs) + " / " + formatTime(durationMs));
            String art = com.directomp3.data.CustomCovers.songArt(MainActivity.this, current);
            boolean artworkEnabled = appSettings.isArtworkEnabled();
            String artKey = art == null ? "" : art;
            if (artworkEnabled && !Objects.equals(lastNowPlayingArtKey, artKey)) {
                lastNowPlayingArtKey = artKey;
                ThumbnailLoader loader = ThumbnailLoader.getInstance();
                loader.setCurrentSource(this, art);
                loader.load(this, nowPlayingArt, art, R.drawable.art_placeholder, 448);

                java.util.List<String> nextArt = new java.util.ArrayList<>();
                java.util.List<String> previousArt = new java.util.ArrayList<>();
                java.util.List<Song> queue = playerController.getQueue();
                int pos = playerController.getQueuePosition();
                if (!queue.isEmpty() && pos >= 0) {
                    Song actualNext = playerController.getNextSong();
                    if (actualNext != null) {
                        String next = com.directomp3.data.CustomCovers.songArt(MainActivity.this, actualNext);
                        if (next != null) nextArt.add(next);
                    }
                    for (int i = 1; i <= 4; i++) {
                        int index = pos + i;
                        if (index < queue.size()) {
                            Song nearbySong = queue.get(index);
                            String nearbyArt = com.directomp3.data.CustomCovers.songArt(MainActivity.this, nearbySong);
                            if (nearbyArt != null) nextArt.add(nearbyArt);
                        }
                    }
                    for (int i = 1; i <= 2 && pos - i >= 0; i++) {
                        Song nearbySong = queue.get(pos - i);
                        String nearbyArt = com.directomp3.data.CustomCovers.songArt(MainActivity.this, nearbySong);
                        if (nearbyArt != null) previousArt.add(nearbyArt);
                    }
                }
                java.util.List<String> nearby = new java.util.ArrayList<>(6);
                nearby.addAll(nextArt.subList(0, Math.min(2, nextArt.size())));
                nearby.addAll(previousArt.subList(0, Math.min(1, previousArt.size())));
                nearby.addAll(nextArt.subList(Math.min(2, nextArt.size()),
                        Math.min(4, nextArt.size())));
                nearby.addAll(previousArt.subList(Math.min(1, previousArt.size()), previousArt.size()));
                loader.preloadSources(this, nearby);
            }
            if (!artworkEnabled && lastNowPlayingArtKey != null) {
                lastNowPlayingArtKey = null;
                ThumbnailLoader.getInstance().setCurrentSource(this, null);
                nowPlayingArt.setImageResource(R.drawable.art_placeholder);
            }
        } else {
            nowPlayingTitle.setText(R.string.no_song_playing);
            nowPlayingArtist.setText("");
            if (playPauseButton != null) {
                playPauseButton.setImageResource(R.drawable.ic_play);
                playPauseButton.setContentDescription(getString(R.string.play));
            }
            progressText.setText("");
            if (lastNowPlayingArtKey != null) {
                lastNowPlayingArtKey = null;
                ThumbnailLoader.getInstance().setCurrentSource(this, null);
                nowPlayingArt.setImageResource(R.drawable.art_placeholder);
            }
        }
    }

    @Override
    public void onError(String message) {
        // Error de reproducción: se avisa, pero no se oculta la biblioteca.
        playerScreen.clearPlayerPending();
        Notice.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    String formatTime(long ms) {
        if (ms <= 0) return "0:00";
        long totalSeconds = ms / 1000;
        return String.format(Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60);
    }

    // ---- Teclas: multimedia, atrás ----

    @Nullable
    View currentNavButton() {
        switch (mode) {
            case MODE_PLAYLISTS: return playlistsButton;
            case MODE_ONLINE: return onlineButton;
            case MODE_FAVORITES: return favoritesButton;
            case MODE_HISTORY: return historyButton;
            default: return songsButton;
        }
    }

    /**
     * Teclas globales.
     * Reproductor: si los controles están ocultos, la primera tecla solo los muestra (no
     * acciona el botón enfocado); navegar por la lista no los muestra, solo cuando el cursor
     * pasa a un control; Atrás oculta los controles y, si ya están ocultos, cierra.
     * Pantalla principal: izquierda hacia el menú lleva a la sección actual; arriba desde la
     * lista va al campo de búsqueda; abajo en la última fila se queda ahí.
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int k = event.getKeyCode();
        if (sleepBlackout != null) {
            // Cualquier tecla "enciende": quita la pantalla negra (sin hacer nada más).
            if (event.getAction() == KeyEvent.ACTION_UP) hideSleepBlackout();
            return true;
        }
        if (playerOverlay != null) {
            playerScreen.notePlayerInteraction();
            if (event.getAction() == KeyEvent.ACTION_UP && k == playerScreen.swallowKeyUp) {
                playerScreen.swallowKeyUp = -1;
                return true;
            }
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    if (!com.directomp3.ui.DeviceMode.isTv(this) || playerScreen.hudHidden) playerScreen.hidePlayerDialog(true);
                    else playerScreen.setHudVisible(false);
                }
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                View f = getCurrentFocus();
                boolean inList = f != null && playerScreen.playerListPanel != null && isInside(f, playerScreen.playerListPanel);
                if (inList && k == KeyEvent.KEYCODE_DPAD_LEFT) {
                    // Izquierda: desde la primera pestaña o desde cualquier fila, siempre al ojo.
                    View target = null;
                    if (f == firstPlayerTab()) target = playerScreen.playerEye;
                    else if (playerScreen.playerListView != null && (f == playerScreen.playerListView || isInside(f, playerScreen.playerListView))) target = playerScreen.playerEye;
                    if (target != null) {
                        target.requestFocus();
                        playerScreen.bumpHud();
                        return true;
                    }
                }
                if (inList) {
                    playerScreen.bumpPlayerList();
                    boolean r = super.dispatchKeyEvent(event);
                    View nf = getCurrentFocus();
                    if (nf != null && playerScreen.playerListPanel != null && !isInside(nf, playerScreen.playerListPanel)) playerScreen.bumpHud();
                    return r;
                }
                // A la lista solo se entra hacia la derecha desde el ojo tachado y desde
                // "avanzar 10 s"; desde otros botones no se cae en ella.
                int pdir = k == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT
                        : k == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT
                        : k == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP
                        : k == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN : 0;
                // En la barra de progreso ◀ ▶ son retroceder/adelantar: no se filtran (antes, con
                // la lista abierta, ▶ "apuntaba" a la lista y se descartaba sin adelantar).
                boolean onBar = f != null && f.getId() == R.id.player_progress_bar
                        && (pdir == View.FOCUS_LEFT || pdir == View.FOCUS_RIGHT);
                if (!playerScreen.hudHidden && f != null && pdir != 0 && playerScreen.playerListPanel != null && !onBar
                        && !(pdir == View.FOCUS_RIGHT && (f == playerScreen.playerEye || f == playerScreen.playerSeekForward))) {
                    View next = f.focusSearch(pdir);
                    if (next != null && isInside(next, playerScreen.playerListPanel)) {
                        playerScreen.bumpHud();
                        if (pdir == View.FOCUS_DOWN && playerScreen.hudTop != null && isInside(f, playerScreen.hudTop)) {
                            View bar = playerOverlay.findViewById(R.id.player_progress_bar);
                            if (bar != null) bar.requestFocus();
                        }
                        return true;
                    }
                }
                boolean wasHidden = playerScreen.hudHidden;
                playerScreen.bumpHud();
                boolean nav = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN
                        || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT
                        || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                        || k == KeyEvent.KEYCODE_NUMPAD_ENTER;
                if (wasHidden && nav) {
                    playerScreen.swallowKeyUp = k;
                    return true;
                }
            }
            return super.dispatchKeyEvent(event);
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            View f = getCurrentFocus();
            // En TV: pasar de "Biblioteca" (menú lateral) a la derecha entra al primer elemento de la lista.
            if (!isMobileUi && f != null && k == KeyEvent.KEYCODE_DPAD_RIGHT && isNavButton(f)) {
                if (listView.getVisibility() == View.VISIBLE) {
                    View first = listView.getChildAt(0);
                    if (first != null) {
                        first.requestFocus();
                        return true;
                    }
                }
                if (onlineSearchBar.getVisibility() == View.VISIBLE) {
                    onlineQueryInput.requestFocus();
                    return true;
                }
            }
            if (f != null && k == KeyEvent.KEYCODE_DPAD_DOWN && showingSearchHistory
                    && listView.getVisibility() == View.VISIBLE && isInside(f, onlineSearchBar)) {
                onlineQueryInput.stopEditing();
                sectionNav.focusFirstRow();
                return true;
            }
            if (f != null && (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN)
                    && isInside(f, listView)) {
                View row = f;
                while (row.getParent() != listView && row.getParent() instanceof View) row = (View) row.getParent();
                int pos = listView.getChildAdapterPosition(row);
                RecyclerView.Adapter<?> ad = listView.getAdapter();
                if (k == KeyEvent.KEYCODE_DPAD_DOWN && ad != null && pos == ad.getItemCount() - 1) {
                    return true; // última fila (p. ej. "Ver más resultados"): se queda
                }
                if (k == KeyEvent.KEYCODE_DPAD_UP && pos == 0 && onlineSearchBar.getVisibility() == View.VISIBLE) {
                    // Subir desde el cuerpo de la primera fila vuelve directo al buscador;
                    // desde los botones derechos (⭐/⋮) sube libremente a la columna superior (lupa/actualizar).
                    if (!isMobileUi && f == row) {
                        onlineQueryInput.requestFocus();
                        return true;
                    }
                    View next = f.focusSearch(View.FOCUS_UP);
                    if (next == null || isNavButton(next) || next == nowPlayingBoxView || next == playPauseButton) {
                        onlineQueryInput.requestFocus();
                        return true;
                    }
                }
            }
            if (f != null && k == KeyEvent.KEYCODE_DPAD_DOWN && listView.getVisibility() != View.VISIBLE
                    && (f == onlineQueryInput || isInside(f, onlineSearchBar))) {
                return true; // sección vacía: el buscador es lo último; abajo no sale al menú
            }
            if (f != null && k == KeyEvent.KEYCODE_DPAD_UP && (f == onlineQueryInput || isInside(f, onlineSearchBar))) {
                // Arriba desde el buscador: permite subir libremente al tile superior más cercano;
                // solo interviene si el foco espacial escaparía hacia el menú lateral o no encuentra destino.
                View next = f.focusSearch(View.FOCUS_UP);
                if (next == null || isNavButton(next) || next == nowPlayingBoxView || next == playPauseButton) {
                    View target = null;
                    if (backButton.getVisibility() == View.VISIBLE) target = backButton;
                    else if (newPlaylistButton.getVisibility() == View.VISIBLE) target = newPlaylistButton;
                    else if (addSongsButton.getVisibility() == View.VISIBLE) target = addSongsButton;
                    else if (refreshButton != null && refreshButton.getVisibility() == View.VISIBLE) target = refreshButton;
                    else if (managerButton != null && managerButton.getVisibility() == View.VISIBLE) target = managerButton;
                    else target = settingsButton;
                    if (target != null) target.requestFocus();
                    return true;
                }
            }
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && k == KeyEvent.KEYCODE_DPAD_RIGHT
                && !isMobileUi && settingsButton != null && settingsButton.getVisibility() == View.VISIBLE) {
            // ▶ en el borde derecho (nada más a la derecha): a Configuración. Simétrico de ◀,
            // que lleva al reproductor. El buscador conserva ▶ para mover el cursor.
            View f = getCurrentFocus();
            if (f != null && f != settingsButton && !(f instanceof android.widget.EditText)
                    && !hasRowButtonToRight(f) && f.focusSearch(View.FOCUS_RIGHT) == null) {
                settingsButton.requestFocus();
                return true;
            }
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && k == KeyEvent.KEYCODE_DPAD_LEFT) {
            View f = getCurrentFocus();
            // Botones dentro de una fila (⭐, ⋮): su propia navegación vuelve a la fila.
            if (f != null && f.getParent() != listView && isInside(f, listView)) {
                return super.dispatchKeyEvent(event);
            }
            // ◀ desde el menú lateral: a la tarjeta del reproductor (si hay algo sonando).
            if (f != null && (isNavButton(f) || f == usbButton) && nowPlayingBoxView != null
                    && nowPlayingBoxView.getVisibility() == View.VISIBLE) {
                nowPlayingBoxView.requestFocus();
                return true;
            }
            if (f != null) {
                View next = f.focusSearch(View.FOCUS_LEFT);
                View nav = currentNavButton();
                boolean toCard = (next == nowPlayingBoxView || next == playPauseButton)
                        && f != nowPlayingBoxView && f != playPauseButton;
                if (((next == songsButton || next == playlistsButton || next == onlineButton
                        || next == favoritesButton || next == historyButton) && next != nav
                        && !isNavButton(f)) || toCard) {
                    nav.requestFocus();
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Nullable
    private View firstPlayerTab() {
        if (playerScreen.playerTabs == null) return null;
        for (View t : playerScreen.playerTabs) if (t.getVisibility() == View.VISIBLE) return t;
        return null;
    }

    /**
     * En una fila de lista, ¿queda a la derecha del foco algún botón visible (⭐, ⋮)? Entonces
     * ▶ no está en el borde: lo resuelve RowKeys. Solo desde el último botón se sube a Configuración.
     */
    private boolean hasRowButtonToRight(@NonNull View f) {
        if (listView == null || !isInside(f, listView)) return false;
        View row = f;
        while (row.getParent() != listView && row.getParent() instanceof View) row = (View) row.getParent();
        Object tag = row.getTag(R.id.tag_row_buttons);
        if (!(tag instanceof View[])) return false;
        View[] buttons = (View[]) tag;
        int from = 0;
        if (f != row) {
            from = -1;
            for (int i = 0; i < buttons.length; i++) if (buttons[i] == f) from = i + 1;
            if (from < 0) return false;
        }
        for (int i = from; i < buttons.length; i++) {
            if (buttons[i].getVisibility() == View.VISIBLE) return true;
        }
        return false;
    }

    static boolean isInside(@NonNull View v, @Nullable View ancestor) {
        if (ancestor == null) return false;
        android.view.ViewParent p = v.getParent();
        while (p instanceof View) {
            if (p == ancestor) return true;
            p = p.getParent();
        }
        return false;
    }

    boolean isNavButton(@NonNull View v) {
        return v == songsButton || v == playlistsButton || v == onlineButton
                || v == favoritesButton || v == historyButton || v == usbButton;
    }

    @Override
    public boolean onKeyDown(int keyCode, @NonNull KeyEvent event) {
        if (playerController != null) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    playerController.togglePlayPause();
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PLAY:
                    if (!playerController.isPlaying()) playerController.togglePlayPause();
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PAUSE:
                case KeyEvent.KEYCODE_MEDIA_STOP:
                    playerController.pause();
                    return true;
                case KeyEvent.KEYCODE_MEDIA_NEXT:
                    playerController.next();
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                    playerController.previous();
                    return true;
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                    playerController.seekRelative(10_000);
                    return true;
                case KeyEvent.KEYCODE_MEDIA_REWIND:
                    playerController.seekRelative(-10_000);
                    return true;
                default:
                    break;
            }
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (drawerLayout != null
                    && drawerLayout.isDrawerOpen(androidx.core.view.GravityCompat.START)) {
                drawerLayout.closeDrawer(androidx.core.view.GravityCompat.START);
                return true;
            }
            if (playerOverlay != null) {
                playerScreen.hidePlayerDialog(true);
                return true;
            }
            if (searchBarExpanded) {
                sectionNav.setSearchBarExpanded(false);
                return true;
            }
            if (showingSearchHistory && !sectionSearch.isOnlineRestingHistory()) {
                showingSearchHistory = false;
                sectionSearch.rerenderSection();
                return true;
            }
            if (mode == MODE_SONGS && openFolderId != null) {
                sectionNav.showSongs();
                if (songsButton != null) songsButton.requestFocus();
                return true;
            }
            if (mode == MODE_PLAYLISTS && openPlaylistId != null) {
                showPlaylists();
                if (playlistsButton != null) playlistsButton.requestFocus();
                return true;
            }
            if (mode != MODE_SONGS) {
                sectionNav.showSongs();
                if (songsButton != null) songsButton.requestFocus();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }
}
