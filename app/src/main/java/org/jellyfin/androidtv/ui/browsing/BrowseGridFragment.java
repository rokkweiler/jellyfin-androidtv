package org.jellyfin.androidtv.ui.browsing;

import static org.koin.java.KoinJavaComponent.inject;

import android.os.Bundle;
import android.os.Handler;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.FrameLayout;
import android.widget.RelativeLayout;
import android.widget.PopupMenu;
import android.widget.PopupWindow;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.leanback.widget.BaseGridView;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.GridLayoutManager;
import android.graphics.Rect;
import androidx.leanback.widget.FocusHighlight;
import androidx.leanback.widget.OnItemViewClickedListener;
import androidx.leanback.widget.OnItemViewSelectedListener;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.Row;
import androidx.leanback.widget.RowPresenter;
import androidx.leanback.widget.VerticalGridPresenter;
import androidx.lifecycle.Lifecycle;

import org.jellyfin.androidtv.R;
import org.jellyfin.androidtv.constant.ChangeTriggerType;
import org.jellyfin.androidtv.constant.CustomMessage;
import org.jellyfin.androidtv.constant.Extras;
import org.jellyfin.androidtv.constant.GridDirection;
import org.jellyfin.androidtv.constant.ImageType;
import org.jellyfin.androidtv.constant.PosterSize;
import org.jellyfin.androidtv.constant.QueryType;
import org.jellyfin.androidtv.data.model.FilterOptions;
import org.jellyfin.androidtv.data.querying.GetUserViewsRequest;
import org.jellyfin.androidtv.data.repository.CustomMessageRepository;
import org.jellyfin.androidtv.data.service.BackgroundService;
import org.jellyfin.androidtv.databinding.HorizontalGridBrowseBinding;
import org.jellyfin.androidtv.databinding.PopupEmptyBinding;
import org.jellyfin.androidtv.preference.LibraryPreferences;
import org.jellyfin.androidtv.preference.PreferencesRepository;
import org.jellyfin.androidtv.ui.AlphaPickerView;
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem;
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher;
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter;
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapterHelperKt;
import org.jellyfin.androidtv.ui.poster.LibraryPosterGrid;
import org.jellyfin.androidtv.ui.poster.PosterGridLayout;
import org.jellyfin.androidtv.ui.poster.PosterGridState;
import org.jellyfin.androidtv.ui.presentation.CardPresenter;
import org.jellyfin.androidtv.ui.presentation.HorizontalGridPresenter;
import org.jellyfin.androidtv.util.CoroutineUtils;
import org.jellyfin.androidtv.util.DeviceModeKt;
import org.jellyfin.androidtv.util.ImageHelper;
import org.jellyfin.androidtv.util.InfoLayoutHelper;
import org.jellyfin.androidtv.util.KeyProcessor;
import org.jellyfin.androidtv.util.Utils;
import org.jellyfin.androidtv.util.apiclient.EmptyResponse;
import org.jellyfin.sdk.api.client.ApiClient;
import org.jellyfin.sdk.model.api.BaseItemDto;
import org.jellyfin.sdk.model.api.BaseItemKind;
import org.jellyfin.sdk.model.api.CollectionType;
import org.jellyfin.sdk.model.api.ItemSortBy;
import org.jellyfin.sdk.model.api.SortOrder;

import java.text.MessageFormat;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import kotlin.Lazy;
import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.serialization.json.Json;
import timber.log.Timber;

public class BrowseGridFragment extends Fragment implements View.OnKeyListener {
    private final static int CHUNK_SIZE_MINIMUM = 25;

    private String mainTitle;
    private FragmentActivity mActivity;
    private BaseRowItem mCurrentItem;
    private CompositeClickedListener mClickedListener = new CompositeClickedListener();
    private CompositeSelectedListener mSelectedListener = new CompositeSelectedListener();
    private final Handler mHandler = new Handler();
    private int mCardHeight;
    private BrowseRowDef mRowDef;
    private CardPresenter mCardPresenter;

    private boolean justLoaded = true;
    private PosterSize mPosterSizeSetting = PosterSize.MED;
    private ImageType mImageType = ImageType.POSTER;
    private GridDirection mGridDirection = GridDirection.HORIZONTAL;
    private boolean determiningPosterSize = false;
    private boolean handheld;
    private boolean sharedToolbar() { return getArguments() != null && getArguments().getBoolean("MainFilmsTab"); }

    private UUID mParentId;
    private BaseItemDto mFolder;
    private LibraryPreferences libraryPreferences;

    private HorizontalGridBrowseBinding binding;
    private ItemRowAdapter mAdapter;
    private Presenter mGridPresenter;
    private Presenter.ViewHolder mGridViewHolder;
    private BaseGridView mGridView;
    private RecyclerView mTouchGrid;
    private ItemBridgeAdapter mTouchAdapter;
    private LibraryPosterGrid mPosterGrid;
    private boolean mFocusFirst = false; // after sorting
    private final PosterGridState mPosterGridState = new PosterGridState();
    private int mSelectedPosition = -1;
    private int mGridHeight = -1;
    private int mGridWidth = -1;
    private int mGridItemSpacingHorizontal = 0;
    private int mGridItemSpacingVertical = 0;
    private int mGridPaddingLeft = 0;
    private int mGridPaddingTop = 0;

    private final Lazy<BackgroundService> backgroundService = inject(BackgroundService.class);
    private final Lazy<PreferencesRepository> preferencesRepository = inject(PreferencesRepository.class);
    private final Lazy<CustomMessageRepository> customMessageRepository = inject(CustomMessageRepository.class);
    private final Lazy<ItemLauncher> itemLauncher = inject(ItemLauncher.class);
    private final Lazy<KeyProcessor> keyProcessor = inject(KeyProcessor.class);
    private final Lazy<ApiClient> api = inject(ApiClient.class);

    private int mCardsScreenEst = 0;
    private int mCardsScreenStride = 0;
    private double mCardFocusScale = 1.15; // 115%, just a default we use the resource card_scale_focus otherwise
    private final int MIN_NUM_CARDS = 5; // minimum number of visible cards we allow, this results in more empty space
    private final double CARD_SPACING_PCT = 1.18; // 100% expressed as relative to the padding_left/top, which depends on the mCardFocusScale and AspectRatio
    private final double CARD_SPACING_HORIZONTAL_BANNER_PCT = 0.5; // 50% allow horizontal card overlapping for banners, otherwise spacing is too large
    private final int VIEW_SELECT_UPDATE_DELAY = 250; // delay in ms until we update the top-row info for a selected item

    private boolean mDirty = true; // CardHeight, RowDef or GridSize changed

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // init with some working defaults
        DisplayMetrics display = requireContext().getResources().getDisplayMetrics();
        // top + bottom in dp, elements scale with density so adjust accordingly
        mGridHeight = Math.round(display.heightPixels / getResources().getDisplayMetrics().density - 130.6f);
        mGridWidth = Math.round(display.widthPixels / getResources().getDisplayMetrics().density);
        if (sharedToolbar()) mGridHeight = Math.max(100, Math.round(display.heightPixels / getResources().getDisplayMetrics().density - 56));


        mActivity = getActivity();
        handheld = DeviceModeKt.isHandheldDevice(requireContext());

        mFolder = Json.Default.decodeFromString(BaseItemDto.Companion.serializer(), getArguments().getString(Extras.Folder));
        mParentId = mFolder.getId();
        mainTitle = mFolder.getName();
        mCardFocusScale = handheld ? 1.0 : getResources().getFraction(R.fraction.card_scale_focus, 1, 1);

        sortOptions = new HashMap<>();
        {
            boolean isTvShows = mFolder.getCollectionType() == CollectionType.TVSHOWS;

            sortOptions.put(0, new SortOption(getString(R.string.lbl_name), ItemSortBy.SORT_NAME, SortOrder.ASCENDING));
            if (isTvShows) {
                sortOptions.put(1, new SortOption(getString(R.string.lbl_date_show_added), ItemSortBy.DATE_CREATED, SortOrder.DESCENDING));
            } else {
                sortOptions.put(1, new SortOption(getString(R.string.lbl_date_added), ItemSortBy.DATE_CREATED, SortOrder.DESCENDING));
            }
            sortOptions.put(2, new SortOption(getString(R.string.lbl_premier_date), ItemSortBy.PREMIERE_DATE, SortOrder.DESCENDING));
            sortOptions.put(3, new SortOption(getString(R.string.lbl_rating), ItemSortBy.OFFICIAL_RATING, SortOrder.ASCENDING));
            sortOptions.put(4, new SortOption(getString(R.string.lbl_community_rating), ItemSortBy.COMMUNITY_RATING, SortOrder.DESCENDING));
            sortOptions.put(5, new SortOption(getString(R.string.lbl_critic_rating), ItemSortBy.CRITIC_RATING, SortOrder.DESCENDING));

            if (isTvShows) {
                sortOptions.put(6, new SortOption(getString(R.string.lbl_last_played), ItemSortBy.SERIES_DATE_PLAYED, SortOrder.DESCENDING));
                sortOptions.put(7, new SortOption(getString(R.string.lbl_date_episode_added), ItemSortBy.DATE_LAST_CONTENT_ADDED, SortOrder.DESCENDING));
            } else {
                sortOptions.put(6, new SortOption(getString(R.string.lbl_last_played), ItemSortBy.DATE_PLAYED, SortOrder.DESCENDING));
                if (mFolder.getCollectionType() == CollectionType.MOVIES) {
                    sortOptions.put(7, new SortOption(getString(R.string.lbl_runtime), ItemSortBy.RUNTIME, SortOrder.ASCENDING));
                }
            }
        }

        setupQueries();
        if (supportsStarrSort()) sortOptions.put(STARR_SORT_ID, new SortOption("Starr Rating", ItemSortBy.SORT_NAME, SortOrder.ASCENDING, true));
        setupEventListeners();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = HorizontalGridBrowseBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (handheld) configureHandheldGrid();
        configureCompactGrid();
        binding.title.setText(mainTitle);
        if (libraryPreferences != null) {
            showGrid();
            return;
        }

        binding.statusText.setText(R.string.lbl_loading_elipses);
        BrowseGridFragmentHelperKt.loadLibraryPreferences(this, preferencesRepository.getValue(), Objects.requireNonNull(mFolder.getDisplayPreferencesId()), this::onLibraryPreferencesLoaded);
    }

    private void onLibraryPreferencesLoaded(LibraryPreferences preferences) {
        if (binding == null) return;
        View viewport = binding.rowsFragment;
        if (!handheld && !viewport.isLaidOut()) {
            // Cached preferences arrive before the first layout. Wait for the real size, otherwise
            // the grid is built and requested for an estimated size and then immediately again.
            OneShotPreDrawListener.add(viewport, () -> {
                if (binding != null && binding.rowsFragment == viewport && isAdded()) applyLibraryPreferences(preferences);
            });
            return;
        }
        applyLibraryPreferences(preferences);
    }

    private void applyLibraryPreferences(LibraryPreferences preferences) {
        libraryPreferences = preferences;
        mPosterSizeSetting = libraryPreferences.get(LibraryPreferences.Companion.getPosterSize());
        mImageType = libraryPreferences.get(LibraryPreferences.Companion.getImageType());
        mGridDirection = libraryPreferences.get(LibraryPreferences.Companion.getGridDirection());

        if (mGridDirection.equals(GridDirection.VERTICAL))
            setGridPresenter(new VerticalGridPresenter(handheld ? FocusHighlight.ZOOM_FACTOR_NONE : FocusHighlight.ZOOM_FACTOR_LARGE, false));
        else
            setGridPresenter(new HorizontalGridPresenter(handheld ? FocusHighlight.ZOOM_FACTOR_NONE : FocusHighlight.ZOOM_FACTOR_LARGE));

        setDefaultGridRowCols(mPosterSizeSetting, mImageType);
        setAutoCardGridValues();
        binding.statusText.setText(null);
        showGrid();
    }

    private void showGrid() {
        if (handheld && binding.rowsFragment.getWidth() > 0 && binding.rowsFragment.getHeight() > 0) {
            updateHandheldViewport(binding.rowsFragment.getWidth(), binding.rowsFragment.getHeight());
        }
        createGrid();
        loadGrid();
        addTools();
    }

    private void configureCompactGrid() {
        binding.statusText.setVisibility(View.GONE);
        binding.counter.setVisibility(View.GONE);
        RelativeLayout.LayoutParams rows = (RelativeLayout.LayoutParams) binding.rowsFragment.getLayoutParams();
        rows.removeRule(RelativeLayout.ABOVE);
        rows.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
        rows.bottomMargin = Utils.convertDpToPixel(requireContext(), 4);
        if (sharedToolbar()) {
            binding.clock.setVisibility(View.GONE);
            binding.npBug.setVisibility(View.GONE);
            binding.toolBar.setVisibility(View.GONE);

            // No persistent selected-item header; the focused card owns its metadata.
            binding.title.setVisibility(View.GONE);
            binding.infoRow.setVisibility(View.GONE);
            rows.removeRule(RelativeLayout.BELOW);
            rows.addRule(RelativeLayout.ALIGN_PARENT_TOP);
            rows.topMargin = 0;
        }
        binding.rowsFragment.setLayoutParams(rows);
        // The poster page clips itself, and lets the top row be drawn over the tabs
        if (sharedToolbar() && !handheld) return;
        // Outer viewport is a hard clip boundary. The inner Leanback grid may
        // draw into its padding for focus scaling, but never beyond this frame.
        binding.getRoot().setClipChildren(true);
        binding.rowsFragment.setClipChildren(true);
        binding.rowsFragment.setClipToPadding(true);
        binding.rowsFragment.addOnLayoutChangeListener((v, left, top, right, bottom, ol, ot, or, ob) -> {
            if (right > left && bottom > top) v.setClipBounds(new Rect(0, 0, right - left, bottom - top));
        });
        if (!handheld) {
            binding.rowsFragment.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if (binding == null || binding.rowsFragment != v || right <= left || bottom <= top) return;
                float density = getResources().getDisplayMetrics().density;
                int width = Math.max(1, (int)((right - left) / density));
                int height = Math.max(1, (int)((bottom - top) / density));
                if (width == mGridWidth && height == mGridHeight) return;
                mGridWidth = width;
                mGridHeight = height;
                if (mGridView != null) v.post(() -> {
                    if (binding == null || binding.rowsFragment != v || !isAdded() || mGridView == null) return;
                    unbindGrid();
                    setDefaultGridRowCols(mPosterSizeSetting, mImageType);
                    setAutoCardGridValues();
                    mDirty = true;
                    createGrid();
                    loadGrid();
                });
            });
        }
    }

    private void configureHandheldGrid() {
        int margin = Utils.convertDpToPixel(requireContext(), 12);
        RelativeLayout.LayoutParams title = (RelativeLayout.LayoutParams) binding.title.getLayoutParams();
        title.setMarginStart(margin);
        title.removeRule(RelativeLayout.START_OF);
        title.addRule(RelativeLayout.START_OF, R.id.clock);
        title.topMargin = Utils.convertDpToPixel(requireContext(), 8);
        binding.title.setMinHeight(Utils.convertDpToPixel(requireContext(), 44));
        binding.title.setGravity(Gravity.CENTER_VERTICAL);
        RelativeLayout.LayoutParams clock = (RelativeLayout.LayoutParams) binding.clock.getLayoutParams();
        clock.removeRule(RelativeLayout.ALIGN_TOP);
        clock.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        clock.setMarginEnd(Utils.convertDpToPixel(requireContext(), 8));
        clock.topMargin = Utils.convertDpToPixel(requireContext(), 4);
        binding.clock.setLayoutParams(clock);
        binding.title.setLayoutParams(title);
        binding.title.setTextSize(24);
        binding.npBug.setVisibility(View.GONE);
        RelativeLayout.LayoutParams info = (RelativeLayout.LayoutParams) binding.infoRow.getLayoutParams();
        info.removeRule(RelativeLayout.START_OF);
        info.removeRule(RelativeLayout.ALIGN_START);
        info.addRule(RelativeLayout.ALIGN_PARENT_START);
        info.width = ViewGroup.LayoutParams.MATCH_PARENT;
        info.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        info.topMargin = Utils.convertDpToPixel(requireContext(), 4);
        info.setMarginStart(margin);
        info.setMarginEnd(margin);
        binding.infoRow.setMinimumHeight(Utils.convertDpToPixel(requireContext(), 48));
        binding.infoRow.setLayoutParams(info);

        // Put the tools on their own line, not on top of ratings and metadata.
        RelativeLayout.LayoutParams tools = (RelativeLayout.LayoutParams) binding.toolBar.getLayoutParams();
        tools.addRule(RelativeLayout.BELOW, R.id.infoRow);
        tools.width = ViewGroup.LayoutParams.MATCH_PARENT;
        tools.setMarginStart(margin);
        tools.setMarginEnd(margin);
        binding.toolBar.setLayoutParams(tools);
        RelativeLayout.LayoutParams rows = (RelativeLayout.LayoutParams) binding.rowsFragment.getLayoutParams();
        rows.addRule(RelativeLayout.BELOW, R.id.toolBar);
        binding.rowsFragment.setLayoutParams(rows);
        binding.rowsFragment.setClipChildren(true);
        binding.rowsFragment.setClipToPadding(true);
        binding.statusText.setSingleLine(true);
        binding.statusText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        RelativeLayout.LayoutParams status = (RelativeLayout.LayoutParams) binding.statusText.getLayoutParams();
        status.addRule(RelativeLayout.START_OF, R.id.counter);
        binding.statusText.setLayoutParams(status);

        // React to rotation and real available content size, not full display pixels.
        binding.rowsFragment.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (binding == null || binding.rowsFragment != v) return;
            int width = right - left, height = bottom - top;
            if (width <= 0 || height <= 0) return;
            int previousWidth = mGridWidth, previousHeight = mGridHeight;
            updateHandheldViewport(width, height);
            if (mTouchGrid != null && (previousWidth != mGridWidth || (mGridDirection == GridDirection.HORIZONTAL && previousHeight != mGridHeight))) {
                // Rebuild outside the current layout pass.
                v.post(() -> {
                    if (binding == null || binding.rowsFragment != v || !isAdded() || mTouchGrid == null) return;
                    unbindGrid();
                    setDefaultGridRowCols(mPosterSizeSetting, mImageType);
                    setAutoCardGridValues();
                    mDirty = true;
                    createGrid();
                    loadGrid();
                });
            }
        });
    }

    private void updateHandheldViewport(int width, int height) {
        float density = getResources().getDisplayMetrics().density;
        int newWidth = Math.max(1, (int) (width / density));
        int newHeight = Math.max(1, (int) (height / density));
        if (newWidth == mGridWidth && newHeight == mGridHeight) return;
        mGridWidth = newWidth;
        mGridHeight = newHeight;
        if (mGridPresenter != null) {
            setDefaultGridRowCols(mPosterSizeSetting, mImageType);
            setAutoCardGridValues();
        }
    }

    @Override
    public boolean onKey(View v, int keyCode, KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_UP) return false;
        return keyProcessor.getValue().handleKey(keyCode, mCurrentItem, mActivity);
    }

    @Override
    public void onDestroyView() {
        BrowseGridFragmentHelperKt.clearLibraryToolbar(this);
        super.onDestroyView();

        unbindGrid();
        binding = null;
    }

    private void unbindGrid() {
        if (mTouchGrid != null) {
            mTouchGrid.setAdapter(null);
            mTouchAdapter.setAdapter(null);
            mTouchGrid.clearOnScrollListeners();
            mTouchAdapter = null;
            mTouchGrid = null;
        }
        if (mPosterGrid != null) {
            mPosterGrid.setAdapter(null);
            mPosterGrid = null;
        }
        if (mGridViewHolder == null) return;

        mGridView.setOnChildViewHolderSelectedListener(null);
        mGridPresenter.onUnbindViewHolder(mGridViewHolder);
        mGridViewHolder = null;
        mGridView = null;
    }

    private void createGrid() {
        if (handheld) {
            createTouchGrid();
            return;
        }
        if (sharedToolbar()) {
            createPosterGrid();
            return;
        }
        mGridViewHolder = mGridPresenter.onCreateViewHolder(binding.rowsFragment);
        if (mGridViewHolder instanceof HorizontalGridPresenter.ViewHolder) {
            mGridView = ((HorizontalGridPresenter.ViewHolder) mGridViewHolder).getGridView();
            mGridView.setGravity(Gravity.CENTER_VERTICAL);
            int inset = Math.max(mGridPaddingLeft, Utils.convertDpToPixel(requireContext(), 14));
            mGridView.setPadding(inset, mGridPaddingTop, inset, mGridPaddingTop); // leave room for scaled edge posters
        } else if (mGridViewHolder instanceof VerticalGridPresenter.ViewHolder) {
            mGridView = ((VerticalGridPresenter.ViewHolder) mGridViewHolder).getGridView();
            mGridView.setGravity(Gravity.CENTER_HORIZONTAL);
            mGridView.setPadding(mGridPaddingLeft, mGridPaddingTop, mGridPaddingLeft, mGridPaddingTop); // prevent initial card cutoffs
        }
        if (handheld) {
            mGridView.setPadding(mGridPaddingLeft, mGridPaddingTop, mGridPaddingLeft, mGridPaddingTop);
            mGridView.setClipChildren(true);
            mGridView.setClipToPadding(true);
        }
        mGridView.setClipChildren(false);
        mGridView.setClipToPadding(false);
        mGridView.setAnimateChildLayout(false);
        mGridView.setHorizontalSpacing(mGridItemSpacingHorizontal);
        mGridView.setVerticalSpacing(mGridItemSpacingVertical);
        mGridView.setFocusable(true);
        mGridView.setOnUnhandledKeyListener(event -> BrowseGridFragmentHelperKt.moveGridFocus(mGridView, event));
        binding.rowsFragment.removeAllViews();
        binding.rowsFragment.addView(mGridViewHolder.view);

        updateAdapter();

        // Focus the grid by default
        if (!handheld) mGridView.requestFocus();
    }

    /** The library tabs use the poster page that is shared with Discover and Downloads. */
    private void createPosterGrid() {
        boolean vertical = mGridPresenter instanceof VerticalGridPresenter;
        int lines = vertical ? ((VerticalGridPresenter) mGridPresenter).getNumberOfColumns()
                : ((HorizontalGridPresenter) mGridPresenter).getNumberOfRows();
        if (mFolder.getCollectionType() == CollectionType.MOVIES && mImageType == ImageType.POSTER)
            PosterGridLayout.save(requireContext(), vertical, lines);

        mPosterGrid = new LibraryPosterGrid(requireContext(), mPosterGridState, new PosterGridLayout(vertical, lines), mImageType,
                (float) getCardWidthBy(1.0, mImageType, mFolder),
                item -> {
                    if (binding == null || mAdapter == null) return;
                    mSelectedPosition = mPosterGridState.getSelected();
                    mSelectedListener.onItemSelected(null, item, null, null);
                },
                item -> mClickedListener.onItemClicked(null, item, null, null));
        binding.rowsFragment.removeAllViews();
        binding.rowsFragment.addView(mPosterGrid.getView(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        updateAdapter();
    }

    private void createTouchGrid() {
        boolean horizontal = mGridDirection == GridDirection.HORIZONTAL;
        int spans = horizontal ? ((HorizontalGridPresenter) mGridPresenter).getNumberOfRows()
                : ((VerticalGridPresenter) mGridPresenter).getNumberOfColumns();
        mTouchGrid = new RecyclerView(requireContext());
        GridLayoutManager layout = new GridLayoutManager(requireContext(), Math.max(1, spans),
                horizontal ? RecyclerView.HORIZONTAL : RecyclerView.VERTICAL, false);
        mTouchGrid.setLayoutManager(layout);
        mTouchGrid.setPreserveFocusAfterLayout(false);
        mTouchGrid.setFocusable(false);
        mTouchGrid.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        mTouchGrid.setItemAnimator(null);
        int gap = mGridItemSpacingHorizontal;
        mTouchGrid.setPadding(mGridPaddingLeft - gap / 2, mGridPaddingTop - gap / 2,
                mGridPaddingLeft - gap / 2, mGridPaddingTop - gap / 2);
        mTouchGrid.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
                    @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                outRect.set(gap / 2, gap / 2, gap - gap / 2, gap - gap / 2);
            }
        });
        mTouchAdapter = new ItemBridgeAdapter();
        mTouchAdapter.setAdapterListener(new ItemBridgeAdapter.AdapterListener() {
            @Override public void onBind(ItemBridgeAdapter.ViewHolder holder) {
                View card = holder.getViewHolder().view;
                setTouchHighlight(holder.getViewHolder(), holder.getItem() == mCurrentItem && mCurrentItem != null);
                card.setOnClickListener(v -> {
                    if (holder.getBindingAdapterPosition() != RecyclerView.NO_POSITION)
                        mClickedListener.onItemClicked(holder.getViewHolder(), holder.getItem(), null, null);
                });
                card.setOnLongClickListener(v -> {
                    int position = holder.getBindingAdapterPosition();
                    if (position == RecyclerView.NO_POSITION || mAdapter == null) return false;
                    selectTouchItem(position, holder.getViewHolder(), holder.getItem());
                    return true;
                });
            }
            @Override public void onUnbind(ItemBridgeAdapter.ViewHolder holder) {
                setTouchHighlight(holder.getViewHolder(), false);
                holder.getViewHolder().view.setOnClickListener(null);
                holder.getViewHolder().view.setOnLongClickListener(null);
            }
        });
        mTouchGrid.setAdapter(mTouchAdapter);
        mTouchGrid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                int last = layout.findLastVisibleItemPosition();
                if (mAdapter != null && last != RecyclerView.NO_POSITION)
                    mAdapter.loadMoreItemsIfNeeded(last);
            }
        });
        binding.rowsFragment.removeAllViews();
        binding.rowsFragment.addView(mTouchGrid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        updateAdapter();
    }

    private void setTouchHighlight(Presenter.ViewHolder holder, boolean selected) {
        View card = holder.view;
        if (mCardPresenter != null) mCardPresenter.setTouchSelected(holder, selected);
        if (!selected) { card.setForeground(null); return; }
        android.graphics.drawable.GradientDrawable outline = new android.graphics.drawable.GradientDrawable();
        outline.setColor(android.graphics.Color.TRANSPARENT);
        outline.setStroke(Utils.convertDpToPixel(requireContext(), 3), android.graphics.Color.WHITE);
        outline.setCornerRadius(Utils.convertDpToPixel(requireContext(), 8));
        card.setForeground(outline);
    }

    private void selectTouchItem(int position, Presenter.ViewHolder holder, Object item) {
        if (mTouchGrid != null) {
            RecyclerView.ViewHolder previous = mSelectedPosition >= 0 ? mTouchGrid.findViewHolderForAdapterPosition(mSelectedPosition) : null;
            if (previous instanceof ItemBridgeAdapter.ViewHolder)
                setTouchHighlight(((ItemBridgeAdapter.ViewHolder) previous).getViewHolder(), false);
            RecyclerView.ViewHolder current = mTouchGrid.findViewHolderForAdapterPosition(position);
            if (current instanceof ItemBridgeAdapter.ViewHolder)
                setTouchHighlight(((ItemBridgeAdapter.ViewHolder) current).getViewHolder(), true);
        }
        mSelectedPosition = position;
        updateCounter(position + 1);
        mSelectedListener.onItemSelected(holder, item, null, null);
    }

    private void updateAdapter() {
        if (mPosterGrid != null) {
            mPosterGrid.setAdapter(mAdapter);
            return;
        }
        if (mTouchAdapter != null) {
            mTouchAdapter.setAdapter(mAdapter);
            if (mSelectedPosition >= 0) mTouchGrid.scrollToPosition(mSelectedPosition);
            return;
        }
        if (mGridView != null) {
            mGridPresenter.onBindViewHolder(mGridViewHolder, mAdapter);
            if (mSelectedPosition != -1) {
                mGridView.setSelectedPosition(mSelectedPosition);
            }
        }
    }

    /**
     * Sets the grid presenter.
     */
    public void setGridPresenter(HorizontalGridPresenter gridPresenter) {
        if (gridPresenter == null) {
            throw new IllegalArgumentException("Grid presenter may not be null");
        }
        gridPresenter.setOnItemViewSelectedListener(mRowSelectedListener);
        gridPresenter.setOnItemViewClickedListener(mClickedListener);
        gridPresenter.setShadowEnabled(false); // the focused card draws its own
        mGridPresenter = gridPresenter;
    }

    /**
     * Sets the grid presenter.
     */
    public void setGridPresenter(VerticalGridPresenter gridPresenter) {
        if (gridPresenter == null) {
            throw new IllegalArgumentException("Grid presenter may not be null");
        }
        gridPresenter.setOnItemViewSelectedListener(mRowSelectedListener);
        gridPresenter.setOnItemViewClickedListener(mClickedListener);
        gridPresenter.enableChildRoundedCorners(false); // clips the shadow
        gridPresenter.setShadowEnabled(false); // the focused card draws its own
        mGridPresenter = gridPresenter;
    }


    public void setItem(BaseRowItem item) {
        if (sharedToolbar()) return;
        if (item != null) {
            binding.title.setText(item.getFullName(requireContext()));
            InfoLayoutHelper.addInfoRow(requireContext(), item.getBaseItem(), binding.infoRow, true);
        } else {
            binding.title.setText("");
            binding.infoRow.removeAllViews();
        }
    }

    public class SortOption {
        public String name;
        public ItemSortBy value;
        public SortOrder order;
        public boolean starr;

        public SortOption(String name, ItemSortBy value, SortOrder order) {
            this(name, value, order, false);
        }

        public SortOption(String name, ItemSortBy value, SortOrder order, boolean starr) {
            this.name = name;
            this.value = value;
            this.order = order;
            this.starr = starr;
        }
    }

    private Map<Integer, SortOption> sortOptions;

    private SortOption getSortOption(ItemSortBy value) {
        for (SortOption sortOption : sortOptions.values()) {
            if (!sortOption.starr && sortOption.value.equals(value)) return sortOption;
        }

        return new SortOption(getString(R.string.lbl_bracket_unknown), ItemSortBy.SORT_NAME, SortOrder.ASCENDING);
    }

    private static final int STARR_SORT_ID = 100;

    private boolean supportsStarrSort() {
        if (mRowDef == null || mRowDef.getQueryType() != QueryType.Items || mRowDef.getQuery() == null) return false;
        var types = mRowDef.getQuery().getIncludeItemTypes();
        if (types != null && !types.isEmpty() && !types.contains(BaseItemKind.MOVIE)) return false;
        if (mFolder.getCollectionType() == CollectionType.TVSHOWS || mFolder.getCollectionType() == CollectionType.MUSIC) return false;
        return true;
    }

    private SortOption currentSortOption() {
        return mAdapter.isStarrSort() ? sortOptions.get(STARR_SORT_ID) : getSortOption(mAdapter.getSortBy());
    }

    public void setStatusText(String folderName) {
        String text = getString(R.string.lbl_showing) + " ";
        FilterOptions filters = mAdapter.getFilters();
        if (filters == null || (!filters.isFavoriteOnly() && !filters.isUnwatchedOnly())) {
            text += getString(R.string.lbl_all_items);
        } else {
            text += (filters.isUnwatchedOnly() ? getString(R.string.lbl_unwatched) : "") + " " +
                    (filters.isFavoriteOnly() ? getString(R.string.lbl_favorites) : "");
        }

        if (mAdapter.getStartLetter() != null) {
            text += " " + getString(R.string.lbl_starting_with) + " " + mAdapter.getStartLetter();
        }

        text += " " + getString(R.string.lbl_from) + " '" + folderName + "' " + getString(R.string.lbl_sorted_by) + " " + currentSortOption().name;

        binding.statusText.setText(text);
    }

    final private OnItemViewSelectedListener mRowSelectedListener =
            new OnItemViewSelectedListener() {
                @Override
                public void onItemSelected(Presenter.ViewHolder itemViewHolder, Object item,
                                           RowPresenter.ViewHolder rowViewHolder, Row row) {
                    int position = mGridView.getSelectedPosition();
                    Timber.d("row selected position %s", position);
                    if (position != mSelectedPosition) {
                        mSelectedPosition = position;
                    }
                    // Update the counter
                    updateCounter(position + 1);
                    if (position >= 0) {
                        mSelectedListener.onItemSelected(itemViewHolder, item, rowViewHolder, row);
                    }
                }
            };

    public void updateCounter(int position) {
        if (mAdapter != null) {
            binding.counter.setText(MessageFormat.format("{0} | {1}", position, mAdapter.getTotalItems()));
        }
    }

    private void setRowDef(final BrowseRowDef rowDef) {
        if (mRowDef == null || mRowDef.hashCode() != rowDef.hashCode()) {
            mDirty = true;
        }
        mRowDef = rowDef;
    }

    private double getCardWidthBy(final double cardHeight, ImageType imageType, BaseItemDto folder) {
        switch (imageType) {
            case POSTER:
                // special handling for square posters
                BaseItemKind fType = folder.getType();
                if (fType == BaseItemKind.AUDIO || fType == BaseItemKind.GENRE || fType == BaseItemKind.MUSIC_ALBUM || fType == BaseItemKind.MUSIC_ARTIST || fType == BaseItemKind.MUSIC_GENRE) {
                    return cardHeight;
                } else if (fType == BaseItemKind.COLLECTION_FOLDER && CollectionType.MUSIC.equals(folder.getCollectionType())) {
                    return cardHeight;
                } else {
                    return cardHeight * ImageHelper.ASPECT_RATIO_2_3;
                }
            case THUMB:
                return cardHeight * ImageHelper.ASPECT_RATIO_16_9;
            case BANNER:
                return cardHeight * ImageHelper.ASPECT_RATIO_BANNER;
            default:
                throw new IllegalStateException("Unexpected value: " + imageType);
        }
    }

    private double getCardHeightBy(final double cardWidth, ImageType imageType, BaseItemDto folder) {
        switch (imageType) {
            case POSTER:
                // special handling for square posters
                BaseItemKind fType = folder.getType();
                if (fType == BaseItemKind.AUDIO || fType == BaseItemKind.GENRE || fType == BaseItemKind.MUSIC_ALBUM || fType == BaseItemKind.MUSIC_ARTIST || fType == BaseItemKind.MUSIC_GENRE) {
                    return cardWidth;
                } else if (fType == BaseItemKind.COLLECTION_FOLDER && CollectionType.MUSIC.equals(folder.getCollectionType())) {
                    return cardWidth;
                } else {
                    return cardWidth / ImageHelper.ASPECT_RATIO_2_3;
                }
            case THUMB:
                return cardWidth / ImageHelper.ASPECT_RATIO_16_9;
            case BANNER:
                return cardWidth / ImageHelper.ASPECT_RATIO_BANNER;
            default:
                throw new IllegalArgumentException("Unexpected value: " + imageType);
        }
    }

    private void setDefaultGridRowCols(PosterSize posterSize, ImageType imageType) {
        if (handheld && mGridPresenter instanceof VerticalGridPresenter) {
            int targetHeight;
            switch (posterSize) {
                case SMALLEST: targetHeight = 84; break;
                case SMALL: targetHeight = 115; break;
                case MED: targetHeight = 155; break;
                case LARGE: targetHeight = 210; break;
                default: targetHeight = 280; break;
            }
            int targetWidth = Math.max(56, (int) getCardWidthBy(targetHeight, imageType, mFolder));
            int columns = Math.max(1, (mGridWidth - 8) / (targetWidth + 8));
            ((VerticalGridPresenter) mGridPresenter).setNumberOfColumns(columns);
            return;
        }
        // HINT: use uneven Rows/Cols if possible, so selected middle lines up with TV middle!
        if (mGridPresenter instanceof VerticalGridPresenter) {
            int numCols;
            switch (posterSize) {
                case SMALLEST:
                    numCols = imageType.equals(ImageType.BANNER) ? 6 : imageType.equals(ImageType.THUMB) ? 11 : 15;
                    break;
                case SMALL:
                    numCols = imageType.equals(ImageType.BANNER) ? 5 : imageType.equals(ImageType.THUMB) ? 9 : 13;
                    break;
                case MED:
                    numCols = imageType.equals(ImageType.BANNER) ? 4 : imageType.equals(ImageType.THUMB) ? 7 : 11;
                    break;
                case LARGE:
                    numCols = imageType.equals(ImageType.BANNER) ? 3 : imageType.equals(ImageType.THUMB) ? 5 : 7;
                    break;
                case X_LARGE:
                    numCols = imageType.equals(ImageType.BANNER) ? 2 : imageType.equals(ImageType.THUMB) ? 3 : 5;
                    break;
                default:
                    throw new IllegalStateException("Unexpected value: " + mPosterSizeSetting);
            }
            ((VerticalGridPresenter) mGridPresenter).setNumberOfColumns(numCols);
        } else if (mGridPresenter instanceof HorizontalGridPresenter) {
            int numRows;
            switch (posterSize) {
                case SMALLEST:
                    numRows = imageType.equals(ImageType.BANNER) ? 13 : imageType.equals(ImageType.THUMB) ? 7 : 5;
                    break;
                case SMALL:
                    numRows = imageType.equals(ImageType.BANNER) ? 11 : imageType.equals(ImageType.THUMB) ? 6 : 4;
                    break;
                case MED:
                    numRows = imageType.equals(ImageType.BANNER) ? 9 : imageType.equals(ImageType.THUMB) ? 5 : 3;
                    break;
                case LARGE:
                    numRows = imageType.equals(ImageType.BANNER) ? 7 : imageType.equals(ImageType.THUMB) ? 4 : 2;
                    break;
                case X_LARGE:
                    numRows = imageType.equals(ImageType.BANNER) ? 5 : imageType.equals(ImageType.THUMB) ? 2 : 1;
                    break;
                default:
                    throw new IllegalStateException("Unexpected value: " + mPosterSizeSetting);
            }
            ((HorizontalGridPresenter) mGridPresenter).setNumberOfRows(numRows);
        }
    }

    private void setAutoCardGridValues() {
        if (mGridPresenter == null) {
            Timber.e("Invalid presenter, cant calculate CardGridValues!");
            return;
        }
        if (handheld) {
            int gap = 10;
            int height;
            if (mGridPresenter instanceof HorizontalGridPresenter) {
                int rows = ((HorizontalGridPresenter) mGridPresenter).getNumberOfRows();
                height = Math.max(1, (mGridHeight - gap * (rows + 1)) / rows);
                height = Math.min(height, Math.max(1, (int) getCardHeightBy(Math.max(1, mGridWidth - 2 * gap), mImageType, mFolder)));
            } else {
                int columns = ((VerticalGridPresenter) mGridPresenter).getNumberOfColumns();
                int width = Math.max(1, (mGridWidth - gap * (columns + 1)) / columns);
                height = Math.max(1, (int) getCardHeightBy(width, mImageType, mFolder));
            }
            if (mCardHeight != height) mDirty = true;
            mCardHeight = height;
            mGridItemSpacingHorizontal = Utils.convertDpToPixel(requireContext(), gap);
            mGridItemSpacingVertical = mGridItemSpacingHorizontal;
            mGridPaddingLeft = mGridItemSpacingHorizontal;
            mGridPaddingTop = mGridItemSpacingHorizontal;
            return;
        }
        double cardScaling = Math.max(mCardFocusScale - 1.0, 0.0);
        int cardHeightInt = 100;
        int spacingHorizontalInt = 0;
        int spacingVerticalInt = 0;
        int paddingLeftInt = 0;
        int paddingTopInt = 0;
        int numRows = 0;
        int numCols = 0;
        int numCardsScreen = 0; // number of cards visible, including cutoff's

        if (mGridPresenter instanceof HorizontalGridPresenter) {
            numRows = ((HorizontalGridPresenter) mGridPresenter).getNumberOfRows();
            if (numRows == 1) { // reduce size so minimal cards are shown
                numRows = 0;
                numCols = MIN_NUM_CARDS;
            }
        } else if (mGridPresenter instanceof VerticalGridPresenter) {
            numCols = ((VerticalGridPresenter) mGridPresenter).getNumberOfColumns();
        }

        if (numRows > 0) {
            double paddingPct = cardScaling / numRows;
            double spacingPct = ((paddingPct / 2.0) * CARD_SPACING_PCT) * (numRows - 1);

            double wastedSpacePct = paddingPct + spacingPct;
            double usableCardSpace = mGridHeight / (1.0 + wastedSpacePct); // decrease size
            double cardHeight = usableCardSpace / numRows;

            // fix any rounding errors and make pixel perfect
            cardHeightInt = (int) Math.round(cardHeight);
            double cardPaddingTopBottomAdj = cardHeightInt * cardScaling;
            spacingVerticalInt = Math.max((int) (Math.round((cardPaddingTopBottomAdj / 2.0) * CARD_SPACING_PCT)), 0); // round spacing
            int paddingTopBottomInt = mGridHeight - ((cardHeightInt * numRows) + (spacingVerticalInt * (numRows - 1)));
            paddingTopInt = Math.max(paddingTopBottomInt / 2, 0);

            int sumSize = (cardHeightInt * numRows) + (spacingVerticalInt * (numRows - 1)) + (paddingTopInt * 2);
            if (Math.abs(sumSize - mGridHeight) > 2) {
                Timber.w("setAutoCardGridValues calculation delta > 2, something is off GridHeight <%s> sumSize <%s>!", mGridHeight, sumSize);
            }
            int cardWidthInt = (int) getCardWidthBy(cardHeightInt, mImageType, mFolder);
            paddingLeftInt = (int) Math.round((cardWidthInt * cardScaling) / 2.0);
            spacingHorizontalInt = Math.max((int) (Math.round(paddingLeftInt * CARD_SPACING_PCT)), 0); // round spacing
            if (mImageType == ImageType.BANNER) {
                spacingHorizontalInt = Math.max((int) (Math.round(paddingLeftInt * CARD_SPACING_HORIZONTAL_BANNER_PCT)), 0); // round spacing
            }
            int cardsCol = (int) Math.round(((double) mGridWidth / (cardWidthInt + spacingHorizontalInt)) + 0.5);
            mCardsScreenEst = numRows * cardsCol;
            mCardsScreenStride = numRows;
        } else if (numCols > 0) {
            double paddingPct = cardScaling / numCols;
            double spacingPct = ((paddingPct / 2.0) * CARD_SPACING_PCT) * (numCols - 1);
            if (mImageType == ImageType.BANNER) {
                spacingPct = ((paddingPct / 2.0) * CARD_SPACING_HORIZONTAL_BANNER_PCT) * (numCols - 1);
            }

            double wastedSpacePct = paddingPct + spacingPct;
            double usableCardSpace = mGridWidth / (1.0 + wastedSpacePct); // decrease size
            double cardWidth = usableCardSpace / numCols;

            // fix any rounding errors and make pixel perfect
            cardHeightInt = (int) Math.round(getCardHeightBy(cardWidth, mImageType, mFolder));
            int cardWidthInt = (int) getCardWidthBy(cardHeightInt, mImageType, mFolder);
            double cardPaddingLeftRightAdj = cardWidthInt * cardScaling;
            spacingHorizontalInt = Math.max((int) (Math.round((cardPaddingLeftRightAdj / 2.0) * CARD_SPACING_PCT)), 0); // round spacing
            if (mImageType == ImageType.BANNER) {
                spacingHorizontalInt = Math.max((int) (Math.round((cardPaddingLeftRightAdj / 2.0) * CARD_SPACING_HORIZONTAL_BANNER_PCT)), 0); // round spacing
            }
            int paddingLeftRightInt = mGridWidth - ((cardWidthInt * numCols) + (spacingHorizontalInt * (numCols - 1)));
            paddingLeftInt = Math.max(paddingLeftRightInt / 2, 0);

            int sumSize = (cardWidthInt * numCols) + (spacingHorizontalInt * (numCols - 1)) + (paddingLeftInt * 2);
            if (Math.abs(sumSize - mGridWidth) > 2) {
                Timber.w("setAutoCardGridValues calculation delta > 2, something is off GridWidth <%s> sumSize <%s>!", mGridWidth, sumSize);
            }
            paddingTopInt = (int) Math.round((cardHeightInt * cardScaling) / 2.0);
            spacingVerticalInt = Math.max((int) (Math.round(paddingTopInt * CARD_SPACING_PCT)), 0); // round spacing
            int cardsRow = (int) Math.round(((double) mGridHeight / (cardHeightInt + spacingVerticalInt)) + 0.5);
            mCardsScreenEst = numCols * cardsRow;
            mCardsScreenStride = numCols;
        }

        Timber.d("numCardsScreen <%s>", numCardsScreen);

        if (mCardHeight != cardHeightInt) {
            mDirty = true;
        }
        mCardHeight = cardHeightInt;
        mGridItemSpacingHorizontal = spacingHorizontalInt;
        mGridItemSpacingVertical = spacingVerticalInt;
        mGridPaddingLeft = paddingLeftInt;
        mGridPaddingTop = paddingTopInt;
    }

    private void setupQueries() {
        if (mFolder.getType() == BaseItemKind.USER_VIEW || mFolder.getType() == BaseItemKind.COLLECTION_FOLDER) {
            CollectionType type = mFolder.getCollectionType() != null ? mFolder.getCollectionType() : CollectionType.UNKNOWN;
            if (type == CollectionType.MUSIC) {
                //Special queries needed for album artists
                String includeType = getArguments().getString(Extras.IncludeType, null);
                if ("AlbumArtist".equals(includeType)) {
                    setRowDef(new BrowseRowDef("", BrowsingUtils.createAlbumArtistsRequest(mParentId), CHUNK_SIZE_MINIMUM, new ChangeTriggerType[]{}));
                    return;
                } else if ("Artist".equals(includeType)) {
                    setRowDef(new BrowseRowDef("", BrowsingUtils.createArtistsRequest(mParentId), CHUNK_SIZE_MINIMUM, new ChangeTriggerType[]{}));
                    return;
                }
            }
        }

        setRowDef(new BrowseRowDef("", BrowsingUtils.createBrowseGridItemsRequest(mFolder), CHUNK_SIZE_MINIMUM, false, true));
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshLibrarySettings();
    }

    @Override public void onPause() {
        BrowseGridFragmentHelperKt.clearLibraryToolbar(this);
        super.onPause();
    }

    public void refreshLibrarySettings() {
        if (binding == null) return;
        publishSharedToolbar();

        if (libraryPreferences == null) {
            justLoaded = false;
            return;
        }

        PosterSize posterSizeSetting = libraryPreferences.get(LibraryPreferences.Companion.getPosterSize());
        ImageType imageType = libraryPreferences.get(LibraryPreferences.Companion.getImageType());
        GridDirection gridDirection = libraryPreferences.get(LibraryPreferences.Companion.getGridDirection());

        if (mImageType != imageType || mPosterSizeSetting != posterSizeSetting || mGridDirection != gridDirection || mDirty) {
            determiningPosterSize = true;
            unbindGrid();

            mImageType = imageType;
            mPosterSizeSetting = posterSizeSetting;
            mGridDirection = gridDirection;

            if (mGridDirection.equals(GridDirection.VERTICAL) && (mGridPresenter == null || !(mGridPresenter instanceof VerticalGridPresenter))) {
                setGridPresenter(new VerticalGridPresenter(handheld ? FocusHighlight.ZOOM_FACTOR_NONE : FocusHighlight.ZOOM_FACTOR_LARGE, false));
            } else if (mGridDirection.equals(GridDirection.HORIZONTAL) && (mGridPresenter == null || !(mGridPresenter instanceof HorizontalGridPresenter))) {
                setGridPresenter(new HorizontalGridPresenter(handheld ? FocusHighlight.ZOOM_FACTOR_NONE : FocusHighlight.ZOOM_FACTOR_LARGE));
            }
            setDefaultGridRowCols(mPosterSizeSetting, mImageType);
            setAutoCardGridValues();
            createGrid();
            loadGrid();
            determiningPosterSize = false;
        }

        if (!justLoaded) {
            //Re-retrieve anything that needs it but delay slightly so we don't take away gui landing
            if (mAdapter != null) {
                mHandler.postDelayed(() -> {
                    if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED))
                        return;

                    if (mAdapter != null && mAdapter.size() > 0) {
                        if (!mAdapter.ReRetrieveIfNeeded()) {
                            refreshCurrentItem();
                        }
                    }
                }, 500);
            }
        } else {
            justLoaded = false;
        }
    }

    private void buildAdapter() {
        mCardPresenter = new CardPresenter(false, mImageType, mCardHeight, true, sharedToolbar());

        Timber.d("buildAdapter cardHeight <%s> getCardWidthBy <%s> chunks <%s> type <%s>", mCardHeight, (int) getCardWidthBy(mCardHeight, mImageType, mFolder), mRowDef.getChunkSize(), mRowDef.getQueryType().toString());

        // adapt chunk size if needed
        int chunkSize = mRowDef.getChunkSize();
        if (mCardsScreenEst > 0 && mCardsScreenEst >= chunkSize) {
            chunkSize = Math.min(mCardsScreenEst + mCardsScreenStride, 150); // cap at 150
            Timber.d("buildAdapter adjusting chunkSize to <%s> screenEst <%s>", chunkSize, mCardsScreenEst);
        }
        chunkSize = 100;

        switch (mRowDef.getQueryType()) {
            case NextUp:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getNextUpQuery(), true, mCardPresenter, null);
                break;
            case Views:
                mAdapter = new ItemRowAdapter(requireContext(), GetUserViewsRequest.INSTANCE, mCardPresenter, null);
                break;
            case SimilarSeries:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getSimilarQuery(), QueryType.SimilarSeries, mCardPresenter, null);
                break;
            case SimilarMovies:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getSimilarQuery(), QueryType.SimilarMovies, mCardPresenter, null);
                break;
            case LiveTvChannel:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getTvChannelQuery(), 40, mCardPresenter, null);
                break;
            case LiveTvProgram:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getProgramQuery(), mCardPresenter, null);
                break;
            case LiveTvRecording:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getRecordingQuery(), chunkSize, mCardPresenter, null);
                break;
            case Artists:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getArtistsQuery(), chunkSize, mCardPresenter, null);
                break;
            case AlbumArtists:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getAlbumArtistsQuery(), chunkSize, mCardPresenter, null);
                break;
            default:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getQuery(), chunkSize, mRowDef.getPreferParentThumb(), mRowDef.isStaticHeight(), mCardPresenter, null);
                break;
        }
        mDirty = false;

        FilterOptions filters = new FilterOptions();
        filters.setFavoriteOnly(libraryPreferences.get(LibraryPreferences.Companion.getFilterFavoritesOnly()));
        filters.setUnwatchedOnly(libraryPreferences.get(LibraryPreferences.Companion.getFilterUnwatchedOnly()));

        mAdapter.setRetrieveFinishedListener(new EmptyResponse(getLifecycle()) {
            @Override
            public void onResponse() {
                if (!isActive()) return;
                setStatusText(mFolder.getName());
                publishSharedToolbar();
                if (mFocusFirst && mPosterGrid != null && mAdapter.size() > 0) {
                    mFocusFirst = false;
                    // The grid follows changes of the adapter on the next frame
                    mPosterGrid.getView().post(() -> mPosterGridState.focus(0));
                }
                if (handheld && mAdapter.size() > 0 && (mCurrentItem == null || mAdapter.indexOf(mCurrentItem) < 0)) {
                    selectTouchItem(0, null, mAdapter.get(0));
                } else if (mCurrentItem == null) { // don't mess-up pos via loadMoreItemsIfNeeded
                    setItem(null);
                    updateCounter(mAdapter.getTotalItems() > 0 ? 1 : 0);
                }
                if (mLetterButton != null) mLetterButton.setVisibility(!mAdapter.isStarrSort() && ItemSortBy.SORT_NAME.equals(mAdapter.getSortBy()) ? View.VISIBLE : View.GONE);
                if (mAdapter.getItemsLoaded() == 0) {
                    if (!sharedToolbar()) binding.toolBar.requestFocus();
                    if (mGridView != null) mGridView.setFocusable(false);
                    mHandler.postDelayed(() -> {
                        if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED))
                            return;

                        binding.title.setText(mFolder.getName());
                    }, 500);
                } else if (mGridView != null) {
                    mGridView.setFocusable(true);
                    if (!handheld) mGridView.requestFocus();
                }
            }
        });
        mAdapter.setFilters(filters);

        updateAdapter();
    }

    public void loadGrid() {
        if (mCardPresenter == null || mAdapter == null || mDirty) {
            buildAdapter();
        }

        mAdapter.setSortBy(sortOptions.containsKey(STARR_SORT_ID) && libraryPreferences.get(LibraryPreferences.Companion.getStarrSort())
                ? sortOptions.get(STARR_SORT_ID) : getSortOption(libraryPreferences.get(LibraryPreferences.Companion.getSortBy())));
        mAdapter.Retrieve();
    }

    private ImageButton mSortButton;
    private ImageButton mSettingsButton;
    private ImageButton mUnwatchedButton;
    private ImageButton mFavoriteButton;
    private ImageButton mLetterButton;

    private void updateDisplayPrefs() {
        CoroutineUtils.runOnLifecycle(getLifecycle(), (coroutineScope, continuation) -> {
            libraryPreferences.set(LibraryPreferences.Companion.getFilterFavoritesOnly(), mAdapter.getFilters().isFavoriteOnly());
            libraryPreferences.set(LibraryPreferences.Companion.getFilterUnwatchedOnly(), mAdapter.getFilters().isUnwatchedOnly());
            libraryPreferences.set(LibraryPreferences.Companion.getSortBy(), mAdapter.getSortBy());
            libraryPreferences.set(LibraryPreferences.Companion.getSortOrder(), currentSortOption().order);
            libraryPreferences.set(LibraryPreferences.Companion.getStarrSort(), mAdapter.isStarrSort());
            return libraryPreferences.commit(continuation);
        });
    }

    private void publishSharedToolbar() {
        if (!sharedToolbar() || mAdapter == null || mRowDef == null || mAdapter.getFilters() == null || !isResumed()) return;
        BrowseGridFragmentHelperKt.publishLibraryToolbar(this, mFolder.getId(), mFolder.getName(),
                mFolder.getDisplayPreferencesId(), mRowDef.getQueryType() == QueryType.Items,
                mAdapter.getFilters().isUnwatchedOnly(), mAdapter.getFilters().isFavoriteOnly());
    }

    public void showSharedSort() {
        if (binding == null || mAdapter == null) return;
        java.util.List<SortOption> options = new java.util.ArrayList<>(sortOptions.values());
        String[] labels = new String[options.size()];
        for (int i = 0; i < options.size(); i++) labels[i] = options.get(i).name;
        new android.app.AlertDialog.Builder(requireContext())
                .setTitle(R.string.lbl_sort_by)
                .setSingleChoiceItems(labels, options.indexOf(currentSortOption()), (dialog, which) -> {
                    mAdapter.setSortBy(options.get(which));
                    mCurrentItem = null;
                    mSelectedPosition = -1;
                    if (mTouchGrid != null) mTouchGrid.scrollToPosition(0);
                    if (mGridView != null) mGridView.setSelectedPosition(0);
                    mFocusFirst = true;
                    mAdapter.Retrieve();
                    updateDisplayPrefs();
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    public void toggleSharedUnwatched() {
        if (mAdapter == null || binding == null) return;
        FilterOptions filters = mAdapter.getFilters();
        if (filters == null) filters = new FilterOptions();
        filters.setUnwatchedOnly(!filters.isUnwatchedOnly());
        mAdapter.setFilters(filters);
        publishSharedToolbar();
        mAdapter.Retrieve();
        updateDisplayPrefs();
    }

    public void toggleSharedFavorite() {
        if (mAdapter == null || binding == null) return;
        FilterOptions filters = mAdapter.getFilters();
        if (filters == null) filters = new FilterOptions();
        filters.setFavoriteOnly(!filters.isFavoriteOnly());
        mAdapter.setFilters(filters);
        publishSharedToolbar();
        mAdapter.Retrieve();
        updateDisplayPrefs();
    }

    private void addTools() {
        if (sharedToolbar()) {
            binding.toolBar.setVisibility(View.GONE);
            publishSharedToolbar();
            return;
        }
        //Add tools
        int size = Utils.convertDpToPixel(requireContext(), 26);

        mSortButton = new ImageButton(requireContext(), null, 0, R.style.Button_Icon);
        mSortButton.setImageResource(R.drawable.ic_sort);
        mSortButton.setMaxHeight(size);
        mSortButton.setAdjustViewBounds(true);
        mSortButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                //Create sort menu
                PopupMenu sortMenu = new PopupMenu(getActivity(), binding.toolBar, Gravity.END);
                for (Map.Entry<Integer, SortOption> entry : sortOptions.entrySet()) {
                    MenuItem item = sortMenu.getMenu().add(0, entry.getKey(), entry.getKey(), entry.getValue().name);
                    item.setChecked(entry.getValue() == currentSortOption());
                }
                sortMenu.getMenu().setGroupCheckable(0, true, true);
                sortMenu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
                    @Override
                    public boolean onMenuItemClick(MenuItem item) {
                        mAdapter.setSortBy(Objects.requireNonNull(sortOptions.get(item.getItemId())));
                        mCurrentItem = null;
                        mSelectedPosition = -1;
                        if (mTouchGrid != null) mTouchGrid.scrollToPosition(0);
                        if (mGridView != null) mGridView.setSelectedPosition(0);
                        mAdapter.Retrieve();
                        item.setChecked(true);
                        updateDisplayPrefs();
                        return true;
                    }
                });
                sortMenu.show();
            }
        });
        mSortButton.setContentDescription(getString(R.string.lbl_sort_by));

        binding.toolBar.addView(mSortButton);

        if (mRowDef.getQueryType() == QueryType.Items) {
            mUnwatchedButton = new ImageButton(requireContext(), null, 0, R.style.Button_Icon);
            mUnwatchedButton.setImageResource(R.drawable.ic_unwatch);
            mUnwatchedButton.setActivated(mAdapter.getFilters().isUnwatchedOnly());
            mUnwatchedButton.setMaxHeight(size);
            mUnwatchedButton.setAdjustViewBounds(true);
            mUnwatchedButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    FilterOptions filters = mAdapter.getFilters();
                    if (filters == null) filters = new FilterOptions();

                    filters.setUnwatchedOnly(!filters.isUnwatchedOnly());
                    mUnwatchedButton.setActivated(filters.isUnwatchedOnly());
                    mAdapter.setFilters(filters);
                    mAdapter.Retrieve();
                    updateDisplayPrefs();
                }
            });
            mUnwatchedButton.setContentDescription(getString(R.string.lbl_unwatched));
            binding.toolBar.addView(mUnwatchedButton);
        }

        mFavoriteButton = new ImageButton(requireContext(), null, 0, R.style.Button_Icon);
        mFavoriteButton.setImageResource(R.drawable.ic_heart);
        mFavoriteButton.setActivated(mAdapter.getFilters().isFavoriteOnly());
        mFavoriteButton.setMaxHeight(size);
        mFavoriteButton.setAdjustViewBounds(true);
        mFavoriteButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                FilterOptions filters = mAdapter.getFilters();
                if (filters == null) filters = new FilterOptions();

                filters.setFavoriteOnly(!filters.isFavoriteOnly());
                mFavoriteButton.setActivated(filters.isFavoriteOnly());
                mAdapter.setFilters(filters);
                mAdapter.Retrieve();
                updateDisplayPrefs();
            }
        });
        mFavoriteButton.setContentDescription(getString(R.string.lbl_favorite));
        binding.toolBar.addView(mFavoriteButton);

        JumplistPopup jumplistPopup = new JumplistPopup();
        mLetterButton = new ImageButton(requireContext(), null, 0, R.style.Button_Icon);
        mLetterButton.setImageResource(R.drawable.ic_jump_letter);
        mLetterButton.setMaxHeight(size);
        mLetterButton.setAdjustViewBounds(true);
        mLetterButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                //Open letter jump popup
                jumplistPopup.show();
            }
        });
        mLetterButton.setContentDescription(getString(R.string.lbl_by_letter));
        binding.toolBar.addView(mLetterButton);

        if (mFolder.getDisplayPreferencesId() != null) {
            MutableStateFlow<Boolean> settingsVisible = BrowseGridFragmentHelperKt.createSettingsVisibility(BrowseGridFragment.this);
            mSettingsButton = new ImageButton(requireContext(), null, 0, R.style.Button_Icon);
            mSettingsButton.setImageResource(R.drawable.ic_settings);
            mSettingsButton.setMaxHeight(size);
            mSettingsButton.setAdjustViewBounds(true);
            mSettingsButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    settingsVisible.setValue(true);
                }
            });
            mSettingsButton.setContentDescription(getString(R.string.lbl_settings));
            binding.toolBar.addView(mSettingsButton);
            BrowseGridFragmentHelperKt.addSettings(BrowseGridFragment.this, binding.settings, mFolder.getId(), mFolder.getDisplayPreferencesId(), settingsVisible);
        }
    }

    class JumplistPopup {
        private final int WIDTH = Utils.convertDpToPixel(requireContext(), 900);
        private final int HEIGHT = Utils.convertDpToPixel(requireContext(), 55);

        private final PopupWindow popupWindow;
        private final AlphaPickerView alphaPicker;

        JumplistPopup() {
            PopupEmptyBinding layout = PopupEmptyBinding.inflate(getLayoutInflater(), binding.rowsFragment, false);
            popupWindow = new PopupWindow(layout.emptyPopup, WIDTH, HEIGHT, true);
            popupWindow.setOutsideTouchable(true);
            popupWindow.setAnimationStyle(R.style.WindowAnimation_SlideTop);

            alphaPicker = new AlphaPickerView(requireContext(), null);
            alphaPicker.setOnAlphaSelected(letter -> {
                mAdapter.setStartLetter(letter.toString());
                loadGrid();
                dismiss();
                return null;
            });

            layout.emptyPopup.addView(alphaPicker);
        }

        public void show() {
            popupWindow.showAtLocation(binding.rowsFragment, Gravity.TOP, binding.rowsFragment.getLeft(), binding.rowsFragment.getTop());
            if (mAdapter.getStartLetter() != null && !mAdapter.getStartLetter().isEmpty()) {
                alphaPicker.focus(mAdapter.getStartLetter().charAt(0));
            }
        }

        public void dismiss() {
            if (popupWindow != null && popupWindow.isShowing()) {
                popupWindow.dismiss();
            }
        }
    }

    private void setupEventListeners() {
        mClickedListener.registerListener(new ItemViewClickedListener());
        mSelectedListener.registerListener(new ItemViewSelectedListener());

        CoroutineUtils.readCustomMessagesOnLifecycle(getLifecycle(), customMessageRepository.getValue(), message -> {
            if (message.equals(CustomMessage.RefreshCurrentItem.INSTANCE)) refreshCurrentItem();
            return null;
        });
    }

    private void refreshCurrentItem() {
        if (mCurrentItem == null) return;
        Timber.i("Refresh item \"%s\"", mCurrentItem.getFullName(requireContext()));
        ItemRowAdapterHelperKt.refreshItem(mAdapter, api.getValue(), this, mCurrentItem, () -> {
            //Now - if filtered make sure we still pass
            if (mAdapter.getFilters() == null) return null;
            if ((mAdapter.getFilters().isFavoriteOnly() && !mCurrentItem.isFavorite()) || (mAdapter.getFilters().isUnwatchedOnly() && mCurrentItem.isPlayed())) {
                // if we are about to remove the current item, throw focus to toolbar so framework doesn't crash
                binding.toolBar.requestFocus();
                mAdapter.remove(mCurrentItem);
                mAdapter.setTotalItems(mAdapter.getTotalItems() - 1);
                updateCounter(mAdapter.indexOf(mCurrentItem));
            }
            return null;
        });
    }

    private final class ItemViewClickedListener implements OnItemViewClickedListener {
        @Override
        public void onItemClicked(final Presenter.ViewHolder itemViewHolder, Object item,
                                  RowPresenter.ViewHolder rowViewHolder, Row row) {

            if (!(item instanceof BaseRowItem)) return;
            itemLauncher.getValue().launch((BaseRowItem) item, mAdapter, requireContext());
        }
    }

    private final Runnable mDelayedSetItem = new Runnable() {
        @Override
        public void run() {
            if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED) || binding == null || mCurrentItem == null) return;

            backgroundService.getValue().setBackground(mCurrentItem.getBaseItem());
            setItem(mCurrentItem);
        }
    };

    private final class ItemViewSelectedListener implements OnItemViewSelectedListener {
        @Override
        public void onItemSelected(Presenter.ViewHolder itemViewHolder, Object item,
                                   RowPresenter.ViewHolder rowViewHolder, Row row) {
            mHandler.removeCallbacks(mDelayedSetItem);
            if (!(item instanceof BaseRowItem)) {
                mCurrentItem = null;
                binding.title.setText(mainTitle);
                //fill in default background
                backgroundService.getValue().clearBackgrounds();
            } else {
                mCurrentItem = (BaseRowItem) item;
                if (!sharedToolbar()) {
                    binding.title.setText(mCurrentItem.getName(requireContext()));
                    binding.infoRow.removeAllViews();
                }
                mHandler.postDelayed(mDelayedSetItem, VIEW_SELECT_UPDATE_DELAY);

                if (!determiningPosterSize)
                    mAdapter.loadMoreItemsIfNeeded(mAdapter.indexOf(mCurrentItem));
            }
        }
    }
}
