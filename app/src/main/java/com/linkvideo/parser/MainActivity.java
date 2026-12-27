package com.linkvideo.parser;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Browser;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;

import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class MainActivity extends LocalizedActivity {
    private static final String SAVED_INPUT = "input_text";
    private static final int REQUEST_STORAGE = 1001;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final ExecutorService coverExecutor = Executors.newSingleThreadExecutor();
    private Future<?> parseTask;
    private Future<?> coverTask;
    private final Runnable downloadObserver = this::renderDownloads;
    private DownloadQueue.Item videoTask, coverDownloadTask;
    private long generation;
    private volatile boolean destroyed;
    private EditText input;
    private Button pasteButton;
    private Button parseButton;
    private Button reparseButton;
    private Button clearButton;
    private Button downloadButton;
    private Button coverDownloadButton;
    private ProgressBar progress;
    private View parseProgressPanel;
    private ParseProgressView parseProgress;
    private ProgressBar downloadProgress;
    private TextView status;
    private Button errorDetailsButton;
    private Sheet errorDetailsDialog;
    private AnnouncementDialog announcement;
    private TextView downloadDetail;
    private View resultCard;
    private ImageView cover;
    private TextView coverStatus;
    private View previewFrame;
    private VideoView previewVideo;
    private ImageButton previewCenterControl;
    private ImageButton previewBottomControl;
    private View previewBottomControls;
    private ProgressBar previewLoading;
    private SeekBar previewSeek;
    private TextView previewTime;
    private final PreviewState previewState = new PreviewState();
    private final ParseDisplayState<VideoResult> resultState = new ParseDisplayState<>();
    private boolean previewPrepared;
    private boolean previewSeeking;
    private long previewAspectRequest;
    private boolean pendingCoverDownload, checkingParts;
    private boolean[] pendingParts;
    private Sheet partsDialog;
    private final Runnable hidePreviewControls = () -> {
        previewState.hideControls();
        if (!previewState.controlsVisible()) {
            fadeOutPreviewControl(previewCenterControl);
            fadeOutPreviewControl(previewBottomControls);
        }
    };
    private final Runnable updatePreviewProgress = new Runnable() {
        @Override public void run() {
            if (!previewPrepared || destroyed) return;
            try {
                int duration = previewVideo.getDuration();
                if (duration > 0 && duration != previewSeek.getMax()) setPreviewDuration(duration);
                int position = previewVideo.getCurrentPosition();
                if (!previewSeeking) previewSeek.setProgress(position);
                previewTime.setText(PreviewTime.format(position, previewSeek.getMax()));
                if (previewVideo.isPlaying()) handler.postDelayed(this, 500);
            } catch (RuntimeException ignored) { }
        }
    };

    private PageDeck pages;
    private GlassDock dock;
    private DownloadsPage downloadsPage;
    private BatchPage batchPage;
    private SettingsPage settingsPage;
    private int tab;
    private boolean started, keyboard;
    private static final String OPEN_TASKS = "com.linkvideo.parser.DOWNLOADS";

    static Intent downloadsIntent(android.content.Context context) {
        return new Intent(context, MainActivity.class).setAction(OPEN_TASKS)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    static void openDownloads(android.content.Context context) {
        context.startActivity(downloadsIntent(context));
    }

    boolean selecting() {
        return tab == PageDeck.DOWNLOADS && downloadsPage != null && downloadsPage.selecting()
                || tab == PageDeck.BATCH && batchPage != null && batchPage.selecting();
    }

    void updateDock() {
        if (dock != null) dock.setVisibility(keyboard || selecting() ? View.INVISIBLE : View.VISIBLE);
    }

    void updateBatchScroll() {
        if (batchPage != null) batchPage.updateJumpButtons();
    }

    void onKeyboard(boolean visible) {
        keyboard = visible;
        updateDock();
    }

    void navigate(int next) {
        if (tab == next) { pages.go(tab); return; }
        if (tab == PageDeck.BATCH && next == PageDeck.HOME && batchPage.confirmReturn(() -> switchTab(next))) {
            pages.go(tab);
            return;
        }
        switchTab(next);
    }

    private void switchTab(int next) {
        View focus = getCurrentFocus();
        if (focus != null) {
            WindowCompat.getInsetsController(getWindow(), focus).hide(WindowInsetsCompat.Type.ime());
            focus.clearFocus();
        }
        if (started) stopTab();
        if (tab == PageDeck.HOME && previewState.mode() != PreviewState.Mode.COVER) {
            resetPreview();
            renderPreviewControls();
        }
        tab = next;
        pages.go(next);
        if (started) startTab();
        updateDock();
    }

    private void startTab() {
        if (tab == PageDeck.DOWNLOADS) downloadsPage.start();
        if (tab == PageDeck.BATCH) {
            batchPage.start();
            batchPage.resume();
        }
    }

    private void stopTab() {
        if (tab == PageDeck.DOWNLOADS) downloadsPage.stop();
        if (tab == PageDeck.BATCH) batchPage.stop();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (tab == PageDeck.HOME) super.onBackPressed();
        else if (!selecting()) navigate(PageDeck.HOME);
        else if (tab == PageDeck.BATCH) batchPage.cancelSelection();
        else downloadsPage.selectionMode(false);
    }

    private void inputState() {
        boolean idle = !resultState.isParsing();
        clearButton.setEnabled(idle && input.length() > 0);
        parseButton.setEnabled(!idle || !input.getText().toString().trim().isEmpty());
    }

    private void showEditor(boolean editing) {
        input.setVisibility(editing ? View.VISIBLE : View.GONE);
        findViewById(R.id.input_actions).setVisibility(editing ? View.VISIBLE : View.GONE);
        findViewById(R.id.home_hint).setVisibility(editing ? View.VISIBLE : View.GONE);
        findViewById(R.id.change_link).setVisibility(editing ? View.GONE : View.VISIBLE);
        reparseButton.setVisibility(editing ? View.GONE : View.VISIBLE);
        TextView summary = findViewById(R.id.source_summary);
        String link = input.getText().toString().trim();
        if (!editing) {
            try { link = LinkInput.parse(link).url; }
            catch (Exception ignored) { link = resultState.current().sourceUrl; }
        }
        summary.setText(editing ? "" : link);
        textView(R.id.source_name).setText(editing ? R.string.input_label : R.string.link_summary);
        findViewById(R.id.summary_line).setVisibility(editing ? View.GONE : View.VISIBLE);
        status.setCompoundDrawablesRelativeWithIntrinsicBounds(editing ? 0 : R.drawable.ic_success, 0, 0, 0);
        if (editing && resultCard.getVisibility() == View.VISIBLE) {
            resetPreview();
            renderPreviewControls();
            resultCard.setVisibility(View.GONE);
        }
        summary.setVisibility(editing ? View.GONE : View.VISIBLE);
        inputState();
    }

    private void editLink(boolean clear) {
        if (resultState.isParsing()) return;
        if (clear) {
            resultState.finished(false);
            clearVideoDisplay();
            input.setText("");
        }
        status.setVisibility(View.GONE);
        errorDetailsButton.setVisibility(View.GONE);
        showEditor(true);
        input.requestFocus();
        if (!clear) input.selectAll();
        WindowCompat.getInsetsController(getWindow(), input).show(WindowInsetsCompat.Type.ime());
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        AndroidCompat.applyWindowInsets(this, R.id.root);
        input = findViewById(R.id.input);
        pasteButton = findViewById(R.id.paste_button);
        parseButton = findViewById(R.id.parse_button);
        reparseButton = findViewById(R.id.reparse_button);
        clearButton = findViewById(R.id.clear_button);
        downloadButton = findViewById(R.id.download_button);
        coverDownloadButton = findViewById(R.id.cover_download_button);
        progress = findViewById(R.id.progress);
        parseProgressPanel = findViewById(R.id.parse_progress_panel);
        downloadProgress = findViewById(R.id.download_progress);
        status = findViewById(R.id.status);
        parseProgress = new ParseProgressView(progress, findViewById(R.id.parse_percent), status);
        errorDetailsButton = findViewById(R.id.parse_error_details);
        downloadDetail = findViewById(R.id.download_detail);
        resultCard = findViewById(R.id.result_card);
        cover = findViewById(R.id.cover);
        coverStatus = findViewById(R.id.cover_status);
        previewFrame = findViewById(R.id.preview_frame);
        previewFrame.setClipToOutline(true);
        previewVideo = findViewById(R.id.preview_video);
        previewCenterControl = findViewById(R.id.preview_center_control);
        previewBottomControl = findViewById(R.id.preview_bottom_control);
        previewBottomControls = findViewById(R.id.preview_bottom_controls);
        previewLoading = findViewById(R.id.preview_loading);
        previewSeek = findViewById(R.id.preview_seek);
        previewTime = findViewById(R.id.preview_time);
        previewCenterControl.setOnClickListener(view -> togglePreview());
        previewBottomControl.setOnClickListener(view -> togglePreview());
        GestureDetector previewGestures = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDown(MotionEvent event) { return true; }

                    @Override public boolean onSingleTapConfirmed(MotionEvent event) {
                        if (previewState.mode() == PreviewState.Mode.COVER
                                || previewState.mode() == PreviewState.Mode.ERROR) {
                            togglePreview();
                        } else {
                            revealPreviewControls();
                        }
                        return true;
                    }

                    @Override public boolean onDoubleTap(MotionEvent event) {
                        togglePreview();
                        return true;
                    }
                });
        View.OnTouchListener previewTouch = (view, event) -> previewGestures.onTouchEvent(event);
        cover.setOnTouchListener(previewTouch);
        previewVideo.setOnTouchListener(previewTouch);
        previewFrame.setOnTouchListener(previewTouch);
        previewSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) previewTime.setText(PreviewTime.format(progress, seekBar.getMax()));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {
                previewSeeking = true;
                handler.removeCallbacks(hidePreviewControls);
                revealPreviewControls();
            }
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                if (previewPrepared) previewVideo.seekTo(seekBar.getProgress());
                previewSeeking = false;
                schedulePreviewControlHide();
            }
        });
        previewVideo.setOnPreparedListener(player -> {
            previewPrepared = true;
            updatePreviewAspect(player.getVideoWidth(), player.getVideoHeight());
            setPreviewDuration(player.getDuration());
            cover.setVisibility(View.GONE);
            previewVideo.setVisibility(View.VISIBLE);
            previewVideo.start();
            previewState.prepared();
            renderPreviewControls();
            handler.removeCallbacks(updatePreviewProgress);
            handler.post(updatePreviewProgress);
            schedulePreviewControlHide();
        });
        previewVideo.setOnCompletionListener(player -> {
            previewState.completed();
            previewSeek.setProgress(previewSeek.getMax());
            previewTime.setText(PreviewTime.format(previewSeek.getMax(), previewSeek.getMax()));
            renderPreviewControls();
        });
        previewVideo.setOnErrorListener((player, what, extra) -> {
            previewPrepared = false;
            previewState.failed();
            previewVideo.setVisibility(View.GONE);
            if (cover.getDrawable() != null) cover.setVisibility(View.VISIBLE);
            renderPreviewControls();
            toast(R.string.preview_failed);
            return true;
        });
        coverStatus.setOnClickListener(view -> {
            VideoResult result = resultState.current();
            if (result != null && !result.coverUrls.isEmpty()) {
                loadCover(result);
            }
        });
        pasteButton.setOnClickListener(view -> pasteFromClipboard());
        parseButton.setOnClickListener(view -> {
            if (resultState.isParsing()) {
                cancelParseRequest();
                finishLoading();
                status.setText(R.string.parse_cancelled);
            } else requestParse();
        });
        reparseButton.setOnClickListener(view -> requestParse());
        clearButton.setOnClickListener(view -> editLink(true));
        findViewById(R.id.change_link).setOnClickListener(view -> editLink(false));
        CaptionEditor.bindMore(this, resultCard, this::openOriginal, this::copyVideoUrl);
        downloadButton.setOnClickListener(view -> startDownload(null));
        findViewById(R.id.select_parts).setOnClickListener(view -> {
            VideoResult result = resultState.current();
            if (result == null || result.parts == null || parseTask != null || checkingParts) return;
            partsDialog = BiliPartDialog.show(this, result.parts, selected -> {
                if (result == resultState.current()) startDownload(selected);
            });
        });
        coverDownloadButton.setOnClickListener(view -> startCoverDownload());
        pages = findViewById(R.id.pages);
        dock = findViewById(R.id.dock);
        announcement = new AnnouncementDialog(this);
        downloadsPage = new DownloadsPage(this, savedInstanceState);
        batchPage = new BatchPage(this, savedInstanceState);
        settingsPage = new SettingsPage(this, announcement::show);
        tab = savedInstanceState != null ? savedInstanceState.getInt("active_page", PageDeck.HOME)
                : OPEN_TASKS.equals(getIntent().getAction()) ? PageDeck.DOWNLOADS : PageDeck.HOME;
        pages.attach(this, dock, tab);
        updateDock();
        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { inputState(); }
            @Override public void afterTextChanged(android.text.Editable text) { }
        });
        inputState();
        if (savedInstanceState != null) {
            input.setText(savedInstanceState.getString(SAVED_INPUT, ""));
            Object previous = getLastNonConfigurationInstance();
            if (previous instanceof Display) {
                Display display = (Display) previous;
                showResult(display.result);
                videoTask = display.video;
                coverDownloadTask = display.cover;
                pendingParts = savedInstanceState.getBooleanArray("pending_parts");
                pendingCoverDownload = savedInstanceState.getBoolean("pending_cover");
                if (savedInstanceState.getBoolean("editing_link")) showEditor(true);
            }
        } else {
            receiveShare(getIntent());
        }
        announcement.restoreOrShow(savedInstanceState, true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (OPEN_TASKS.equals(intent.getAction())) {
            downloadsPage.reset();
            navigate(PageDeck.DOWNLOADS);
            return;
        }
        receiveShare(intent);
    }

    private void receiveShare(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())
                || !"text/plain".equals(intent.getType())) return;
        CharSequence sharedText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (sharedText != null) {
            if (tab != PageDeck.HOME) switchTab(PageDeck.HOME);
            cancelParseRequest();
            finishLoading();
            status.setVisibility(View.GONE);
            errorDetailsButton.setVisibility(View.GONE);
            input.setText(sharedText);
            showEditor(true);
        }
    }

    private void pasteFromClipboard() {
        CharSequence text = readClipboard();
        if (text == null) return;
        input.setText(text);
        input.setSelection(input.length());
        requestParse();
    }

    CharSequence readClipboard() {
        try {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
            CharSequence text = clip == null || clip.getItemCount() == 0
                    ? null : clip.getItemAt(0).getText();
            if (text == null || text.toString().trim().isEmpty()) {
                toast(R.string.clipboard_empty);
                return null;
            }
            try {
                LinkInput.parse(text.toString());
            } catch (Exception invalid) {
                toast(R.string.clipboard_bad);
                return null;
            }
            return text;
        } catch (RuntimeException exception) {
            toast(R.string.clipboard_unavailable);
            return null;
        }
    }

    private void cancelWork() {
        generation++;
        if (parseTask != null) parseTask.cancel(true);
        if (coverTask != null) coverTask.cancel(true);
        parseTask = null;
        coverTask = null;
        resultState.failed();
        resetPreview();
    }

    private void cancelParseRequest() {
        generation++;
        if (parseTask != null) parseTask.cancel(true);
        parseTask = null;
        resultState.failed();
    }

    private void requestParse() {
        errorDetailsButton.setVisibility(View.GONE);
        status.setTextColor(getColor(R.color.text_secondary));
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            status.setText(R.string.input_empty);
            return;
        }
        cancelParseRequest();
        resultState.started();
        showEditor(true);
        input.setEnabled(false);
        status.setVisibility(View.VISIBLE);
        WindowCompat.getInsetsController(getWindow(), input).hide(WindowInsetsCompat.Type.ime());
        long token = generation;
        beginParse(text, token);
    }

    private void beginParse(String text, long token) {
        if (!isCurrent(token)) return;
        parseProgress.show(0);
        parseProgressPanel.setVisibility(View.VISIBLE);
        setParsingButtonsEnabled(false);
        downloadButton.setEnabled(false);
        coverDownloadButton.setEnabled(false);
        parseButton.setText(R.string.parse_cancel);
        parseButton.setEnabled(true);
        parseTask = executor.submit(() -> {
            try {
                ParsedResult result = new VideoParser(new AndroidHttpClient(this)).parse(text, percent -> handler.post(() -> {
                    if (!isCurrent(token)) return;
                    parseProgress.show(percent);
                }));
                handler.post(() -> {
                    if (!isCurrent(token)) return;
                    finishLoading();
                    if (result instanceof ImagePostResult) {
                        boolean keepVideo = SettingsPage.shouldKeepVideo(this);
                        resultState.finished(keepVideo);
                        if (!keepVideo) clearVideoDisplay();
                        else if (resultState.current() != null) resultCard.setVisibility(View.VISIBLE);
                        status.setText(R.string.result_ready);
                        status.setTextColor(getColor(R.color.accent));
                        ImageGalleryActivity.open(this, (ImagePostResult) result);
                    } else {
                        showResult((VideoResult) result);
                        revealResult(token, text);
                    }
                });
            } catch (Exception exception) {
                handler.post(() -> {
                    if (!isCurrent(token)) return;
                    resultState.failed();
                    finishLoading();
                    status.setTextColor(getColor(R.color.error));
                    status.setText(DownloadText.message(this, exception, R.string.parse_failed));
                    if (exception instanceof ParseFailure) {
                        String details = ((ParseFailure) exception).details;
                        errorDetailsButton.setVisibility(View.VISIBLE);
                        errorDetailsButton.setOnClickListener(ignored -> {
                            if (errorDetailsDialog != null) errorDetailsDialog.dismiss();
                            errorDetailsDialog = ParseErrorDialog.show(this, details);
                        });
                    }
                });
            }
        });
    }

    private void revealResult(long token, String parsedText) {
        ScrollView scroll = findViewById(R.id.home_scroll);
        OneShotPreDrawListener.add(scroll, () -> {
            if (!isCurrent(token) || !hasWindowFocus() || !resultCard.isShown()
                    || !parsedText.equals(input.getText().toString().trim())) return;
            int target = resultState.takeScrollTarget(scroll.getScrollY(), Math.max(1, dock.getTop() - pages.getTop()),
                    resultCard.getTop(), resultCard.getBottom());
            if (target == scroll.getScrollY()) return;
            if (input.hasFocus()) {
                WindowCompat.getInsetsController(getWindow(), input).hide(WindowInsetsCompat.Type.ime());
                input.clearFocus();
            }
            scroll.smoothScrollTo(0, target);
        });
    }

    private boolean isCurrent(long token) {
        return !destroyed && !isFinishing() && token == generation;
    }

    private void finishLoading() {
        parseTask = null;
        parseProgress.stop();
        input.setEnabled(true);
        parseButton.setText(R.string.start_parse);
        parseProgressPanel.setVisibility(View.GONE);
        setParsingButtonsEnabled(true);
        inputState();
        if (resultState.current() != null) {
            if (!resultState.isParsing()) resultCard.setVisibility(View.VISIBLE);
            enableDownloads();
            renderDownloads();
        }
    }

    private void setParsingButtonsEnabled(boolean enabled) {
        pasteButton.setEnabled(enabled);
        parseButton.setEnabled(enabled);
        reparseButton.setEnabled(enabled);
    }

    private void clearVideoDisplay() {
        if (coverTask != null) coverTask.cancel(true);
        coverTask = null;
        resetPreview();
        previewAspectRequest++;
        cover.setImageDrawable(null);
        cover.setVisibility(View.GONE);
        coverStatus.setText("");
        coverStatus.setVisibility(View.GONE);
        textView(R.id.platform).setText("");
        textView(R.id.caption_input).setText("");
        textView(R.id.author).setText("");
        textView(R.id.duration).setText("");
        videoTask = coverDownloadTask = null;
        downloadProgress.setVisibility(View.GONE);
        downloadDetail.setText("");
        downloadDetail.setVisibility(View.GONE);
        downloadButton.setEnabled(false);
        coverDownloadButton.setEnabled(false);
        resultCard.setVisibility(View.GONE);
    }

    private void showResult(VideoResult result) {
        if (coverTask != null) coverTask.cancel(true);
        coverTask = null;
        resetPreview();
        cover.setImageDrawable(null);
        cover.setVisibility(View.GONE);
        resultState.succeeded(result);
        showEditor(false);
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.summary_done);
        status.setTextColor(getColor(R.color.accent));
        textView(R.id.platform).setText(DownloadText.platform(this, valueOr(result.platform, R.string.unknown)));
        CaptionEditor.bind(this, result.title);
        textView(R.id.author).setText(getString(R.string.author_value,
                valueOr(result.author, R.string.unknown)));
        setPreviewDuration(0);
        TextView picker = textView(R.id.select_parts);
        BiliParts parts = result.parts;
        boolean multiple = parts != null && parts.pages.size() > 1;
        picker.setVisibility(multiple ? View.VISIBLE : View.GONE);
        if (multiple) picker.setText(getString(R.string.parts_open,
                parts.pages.get(parts.current).number, parts.total));
        videoTask = coverDownloadTask = null;
        downloadProgress.setVisibility(View.GONE);
        downloadDetail.setVisibility(View.GONE);
        enableDownloads();
        resultCard.setVisibility(View.VISIBLE);
        updatePreviewAspect(16, 9);
        renderPreviewControls();
        coverStatus.setVisibility(View.VISIBLE);
        coverStatus.setEnabled(false);
        if (TextUtils.isEmpty(result.coverUrl)) {
            coverStatus.setText(R.string.cover_missing);
        } else {
            loadCover(result);
        }
    }

    private void setPreviewDuration(int mediaMs) {
        VideoResult result = resultState.current();
        int duration = PreviewTime.durationMs(result == null ? 0 : result.durationSeconds, mediaMs);
        previewSeek.setMax(Math.max(1, duration));
        previewTime.setText(PreviewTime.format(0, duration));
        String total = duration > 0 ? PreviewTime.formatPart(duration / 1000) : getString(R.string.unknown);
        TextView badge = textView(R.id.duration);
        badge.setContentDescription(getString(R.string.duration_value, total));
        badge.setText(total);
    }

    private void startDownload(boolean[] selected) {
        if (resultState.current() == null) return;
        if (Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingCoverDownload = false;
            pendingParts = selected;
            toast(R.string.storage_permission_needed);
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            return;
        }
        beginDownload(selected);
    }

    private void beginDownload(boolean[] selected) {
        VideoResult result = resultState.current();
        if (result == null) return;
        if (result.parts != null) {
            requestParts(result, selected == null ? result.parts.selection() : selected);
            return;
        }
        videoTask = DownloadQueue.Item.video(result, false);
        Downloads.get(this).enqueue(this, Collections.singletonList(videoTask));
    }

    private void requestParts(VideoResult result, boolean[] selected) {
        if (checkingParts) return;
        Downloads downloads = Downloads.get(this);
        if (!downloads.loaded()) {
            toast(R.string.parts_loading);
            return;
        }
        BiliParts parts = result.parts;
        if (!SettingsPage.smartLinks(this)) {
            enqueueParts(parts, selected, Collections.emptyMap(), false);
            return;
        }
        Map<String, DownloadQueue.Item> existing = BiliParts.index(downloads.items());
        List<DownloadQueue.Item> saved = new ArrayList<>();
        for (int i = 0; i < selected.length; i++) {
            DownloadQueue.Item item = existing.get(parts.key(i));
            if (selected[i] && item != null && item.state == DownloadQueue.State.DONE) saved.add(item);
        }
        checkingParts = true;
        downloads.checkFiles(saved, missing -> {
            checkingParts = false;
            if (destroyed || isFinishing() || result != resultState.current() || parseTask != null) return;
            Map<String, DownloadQueue.Item> current = saved.isEmpty() ? existing : BiliParts.index(downloads.items());
            for (DownloadQueue.Item item : missing) current.remove(item.partKey, item);
            int found = saved.size() - missing.size();
            if (found == 0) {
                enqueueParts(parts, selected, current, false);
                return;
            }
            partsDialog = new Sheet(this, getString(R.string.parts_saved, found))
                    .action(R.string.parts_skip, () -> enqueueParts(parts, selected, current, false))
                    .action(R.string.parts_copy, () -> enqueueParts(parts, selected, current, true)).open();
        });
    }

    private void enqueueParts(BiliParts parts, boolean[] selected, Map<String, DownloadQueue.Item> existing,
                              boolean copy) {
        if (resultState.current() == null || resultState.current().parts != parts || parseTask != null) return;
        List<DownloadQueue.Item> tasks = parts.selected(selected, existing, copy);
        String key = parts.key(parts.current);
        if (selected[parts.current]) {
            videoTask = existing.get(key);
            for (DownloadQueue.Item item : tasks) if (key.equals(item.partKey)) videoTask = item;
        }
        if (!tasks.isEmpty()) Downloads.get(this).enqueue(this, tasks);
        renderDownloads();
        int count = BiliParts.count(selected);
        Notice.show(this, getString(R.string.parts_queued, tasks.size(), count - tasks.size()));
    }

    private void renderDownloads() {
        if (resultState.current() == null || parseTask != null || (videoTask == null && coverDownloadTask == null)) return;
        boolean videoActive = videoTask != null && videoTask.active();
        boolean coverActive = coverDownloadTask != null && coverDownloadTask.active();
        enableDownloads();
        if (videoActive) downloadButton.setEnabled(false);
        if (coverActive) coverDownloadButton.setEnabled(false);
        int percent = videoActive && videoTask.progress != null ? videoTask.progress.percent() : -1;
        downloadProgress.setVisibility(videoActive || coverActive ? View.VISIBLE : View.GONE);
        downloadProgress.setIndeterminate(percent < 0);
        if (percent >= 0) downloadProgress.setProgress(percent);
        String info = videoTask == null ? "" : getString(R.string.kind_video) + " · " + DownloadText.status(this, videoTask);
        if (coverDownloadTask != null) info += (info.isEmpty() ? "" : "\n") + getString(R.string.kind_cover) + " · " + DownloadText.status(this, coverDownloadTask);
        downloadDetail.setText(info);
        downloadDetail.setVisibility(View.VISIBLE);
    }

    private void enableDownloads() {
        try {
            DownloadPlan.create(resultState.current());
            downloadButton.setText(R.string.download_later);
            downloadButton.setEnabled(true);
        } catch (Exception ignored) {
            downloadButton.setText(R.string.download_unavailable);
            downloadButton.setEnabled(false);
        }
        VideoResult result = resultState.current();
        coverDownloadButton.setEnabled(result != null && !TextUtils.isEmpty(result.coverUrl));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        batchPage.onRequestPermissionsResult(requestCode, grantResults);
        if (requestCode != REQUEST_STORAGE) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (pendingCoverDownload) beginCoverDownload();
            else beginDownload(pendingParts);
        } else toast(R.string.storage_permission_denied);
        pendingCoverDownload = false;
        pendingParts = null;
    }

    private void openOriginal() {
        MediaStream stream;
        try {
            stream = MediaSelection.playable(resultState.current());
        } catch (Exception exception) {
            return;
        }
        Uri uri = Uri.parse(stream.url);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || TextUtils.isEmpty(uri.getHost())) return;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            Bundle headers = new Bundle();
            for (java.util.Map.Entry<String, String> entry : stream.headers.entrySet()) {
                headers.putString(entry.getKey(), entry.getValue());
            }
            if (!headers.isEmpty()) intent.putExtra(Browser.EXTRA_HEADERS, headers);
            startActivity(intent);
        } catch (ActivityNotFoundException exception) {
            toast(R.string.browser_missing);
        }
    }

    private void copyVideoUrl() {
        try {
            MediaStream stream = MediaSelection.playable(resultState.current());
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.copy_video_url), stream.url));
                if (Build.VERSION.SDK_INT < 33) toast(R.string.copied);
            }
        } catch (Exception ignored) { }
    }

    private void togglePreview() {
        if (resultState.current() == null) return;
        switch (previewState.mode()) {
            case PLAYING:
                previewVideo.pause();
                previewState.pause();
                renderPreviewControls();
                return;
            case PAUSED:
                previewVideo.start();
                previewState.resume();
                renderPreviewControls();
                handler.post(updatePreviewProgress);
                schedulePreviewControlHide();
                return;
            case ENDED:
                previewVideo.seekTo(0);
                previewVideo.start();
                previewState.resume();
                previewSeek.setProgress(0);
                renderPreviewControls();
                handler.post(updatePreviewProgress);
                schedulePreviewControlHide();
                return;
            case PREPARING:
                return;
            default:
                startPreview();
        }
    }

    private void startPreview() {
        MediaStream stream;
        try {
            stream = MediaSelection.preview(resultState.current());
        } catch (Exception exception) {
            toast(R.string.preview_failed);
            return;
        }
        handler.removeCallbacks(hidePreviewControls);
        handler.removeCallbacks(updatePreviewProgress);
        previewPrepared = false;
        previewSeek.setProgress(0);
        previewState.requestPlay();
        renderPreviewControls();
        previewVideo.setVisibility(View.VISIBLE);
        previewVideo.setVideoURI(Uri.parse(stream.url), stream.headers);
        previewVideo.requestFocus();
    }

    private void revealPreviewControls() {
        previewState.singleTap();
        renderPreviewControls();
        schedulePreviewControlHide();
    }

    private void schedulePreviewControlHide() {
        handler.removeCallbacks(hidePreviewControls);
        if (!previewSeeking && previewState.mode() == PreviewState.Mode.PLAYING) {
            handler.postDelayed(hidePreviewControls, 1000);
        }
    }

    private void fadeOutPreviewControl(View control) {
        control.animate().cancel();
        control.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            if (!previewState.controlsVisible()) control.setVisibility(View.GONE);
        }).start();
    }

    private void renderPreviewControls() {
        boolean pause = previewState.showsPauseIcon();
        int icon = pause ? R.drawable.ic_preview_pause : R.drawable.ic_preview_play;
        int description = pause ? R.string.preview_pause : R.string.preview_play;
        previewCenterControl.animate().cancel();
        previewBottomControls.animate().cancel();
        previewCenterControl.setAlpha(1f);
        previewBottomControls.setAlpha(1f);
        previewCenterControl.setImageResource(icon);
        previewCenterControl.setContentDescription(getString(description));
        int controlVisibility = previewState.controlsVisible() ? View.VISIBLE : View.GONE;
        previewCenterControl.setVisibility(controlVisibility);
        boolean coverMode = previewState.mode() == PreviewState.Mode.COVER;
        previewBottomControls.setVisibility(coverMode ? View.GONE : controlVisibility);
        findViewById(R.id.duration).setVisibility(coverMode ? View.VISIBLE : View.GONE);
        previewBottomControl.setImageResource(icon);
        previewBottomControl.setContentDescription(getString(description));
        previewLoading.setVisibility(previewState.mode() == PreviewState.Mode.PREPARING
                ? View.VISIBLE : View.GONE);
    }

    private void resetPreview() {
        handler.removeCallbacks(hidePreviewControls);
        handler.removeCallbacks(updatePreviewProgress);
        previewPrepared = false;
        previewSeeking = false;
        if (previewVideo != null) {
            try { previewVideo.stopPlayback(); } catch (RuntimeException ignored) { }
            previewVideo.setVisibility(View.GONE);
        }
        if (cover != null && cover.getDrawable() != null) cover.setVisibility(View.VISIBLE);
        if (previewSeek != null) {
            previewSeek.setMax(1);
            previewSeek.setProgress(0);
        }
        if (previewTime != null) previewTime.setText(PreviewTime.format(0, 0));
        previewState.reset();
    }

    private void startCoverDownload() {
        VideoResult current = resultState.current();
        if (current == null || TextUtils.isEmpty(current.coverUrl)) return;
        if (Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingCoverDownload = true;
            toast(R.string.storage_permission_needed);
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            return;
        }
        beginCoverDownload();
    }

    private void beginCoverDownload() {
        VideoResult result = resultState.current();
        if (result == null || TextUtils.isEmpty(result.coverUrl)) return;
        coverDownloadTask = DownloadQueue.Item.video(result, true);
        Downloads.get(this).enqueue(this, Collections.singletonList(coverDownloadTask));
    }

    private void loadCover(VideoResult result) {
        coverStatus.setText(R.string.cover_loading);
        coverStatus.setEnabled(false);
        coverTask = coverExecutor.submit(() -> {
            try {
                Bitmap bitmap = new CoverLoader(DouyinRuntimeHeaders::forRequest)
                        .load(result, bytes -> CoverBitmap.decode(bytes, 1600));
                handler.post(() -> {
                    if (destroyed || resultState.current() != result) {
                        bitmap.recycle();
                        return;
                    }
                    Thumbnails.remember(result, bitmap);
                    cover.setImageBitmap(bitmap);
                    updatePreviewAspect(bitmap.getWidth(), bitmap.getHeight());
                    if (previewState.mode() == PreviewState.Mode.COVER
                            || previewState.mode() == PreviewState.Mode.ERROR) {
                        cover.setVisibility(View.VISIBLE);
                    }
                    coverStatus.setVisibility(View.GONE);
                });
            } catch (Exception exception) {
                handler.post(() -> {
                    if (!destroyed && resultState.current() == result) {
                        coverStatus.setText(R.string.cover_failed);
                        coverStatus.setEnabled(true);
                    }
                });
            }
        });
    }

    private void updatePreviewAspect(int mediaWidth, int mediaHeight) {
        long request = ++previewAspectRequest;
        previewFrame.post(() -> {
            if (destroyed || request != previewAspectRequest) return;
            int height = PreviewAspect.heightForWidth(previewFrame.getWidth(), mediaWidth, mediaHeight);
            if (height <= 0 || previewFrame.getLayoutParams().height == height) return;
            ViewGroup.LayoutParams layout = previewFrame.getLayoutParams();
            layout.height = height;
            previewFrame.setLayoutParams(layout);
        });
    }

    private TextView textView(int id) { return findViewById(id); }

    private String valueOr(String value, int fallback) {
        return TextUtils.isEmpty(value) ? getString(fallback) : value;
    }

    private void toast(int message) { Notice.show(this, message); }

    // Keep the result in memory across a language change without putting media URLs into saved state.
    private static final class Display {
        final VideoResult result;
        final DownloadQueue.Item video, cover;
        Display(VideoResult result, DownloadQueue.Item video, DownloadQueue.Item cover) {
            this.result = result;
            this.video = video;
            this.cover = cover;
        }
    }

    @Override public Object onRetainNonConfigurationInstance() {
        VideoResult current = resultState.current();
        return current == null ? null : new Display(current, videoTask, coverDownloadTask);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putInt("active_page", tab);
        outState.putBoolean("editing_link", input.getVisibility() == View.VISIBLE);
        downloadsPage.save(outState);
        batchPage.save(outState);
        outState.putString(SAVED_INPUT, input.getText().toString());
        outState.putBooleanArray("pending_parts", pendingParts);
        outState.putBoolean("pending_cover", pendingCoverDownload);
        if (announcement != null) announcement.saveState(outState);
        super.onSaveInstanceState(outState);
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        startTab();
        Downloads.get(this).observe(downloadObserver);
    }

    @Override protected void onStop() {
        started = false;
        stopTab();
        Downloads.get(this).unobserve(downloadObserver);
        if (previewPrepared && previewState.mode() == PreviewState.Mode.PLAYING) {
            previewVideo.pause();
            previewState.pause();
            renderPreviewControls();
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        batchPage.destroy();
        settingsPage.destroy();
        if (errorDetailsDialog != null) errorDetailsDialog.dismiss();
        if (partsDialog != null) partsDialog.dismiss();
        if (announcement != null) announcement.dismiss();
        destroyed = true;
        parseProgress.stop();
        cancelWork();
        resetPreview();
        handler.removeCallbacksAndMessages(null);
        executor.shutdownNow();
        coverExecutor.shutdownNow();
        super.onDestroy();
    }
}
