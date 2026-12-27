package com.linkvideo.parser;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.CancellationException;

final class BatchPage {
    private final MainActivity host;
    private final View root;
    private static final String SAVED_BATCH = "batch_state";
    private static final String SAVED_DOWNLOADS = "pending_batch_downloads";
    private static final String SAVED_COVER_DOWNLOAD = "pending_batch_cover";
    private static final int REQUEST_STORAGE = 301;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(BatchRunner.LIMIT);
    private final BatchRunner runner = new BatchRunner(executor, this::post);
    private final List<Row> activeRows = new ArrayList<>();
    private final ExecutorService coverExecutor = Executors.newFixedThreadPool(2);
    private final List<Row> rows = new ArrayList<>();
    private BatchState batch;
    private LinearLayout entries;
    private Button parseAll;
    private Button downloadAll;
    private Button clearAll;
    private TextView status;
    private View selectionHeader;
    private Button counter;
    private Button deleteSelected;
    private Button selectAll;
    private Button cancelSelection;
    private ScrollView scroll;
    private boolean pendingCoverDownload;
    private ArrayList<Integer> pendingDownloads;
    private boolean busy;
    private boolean parsing;
    private boolean stopped;
    private volatile boolean destroyed;
    private Sheet videoOnlyDialog;
    private Sheet emptyContentDialog;
    private Sheet similarLinksDialog;
    private Sheet errorDetailsDialog;
    private Sheet selectionTypeDialog;

    private static final class Row {
        int index;
        final View card;
        final BatchLinkInput input;
        final LinearLayout actions;
        final TextView status;
        final View progressPanel;
        final ProgressBar progress;
        final TextView percent;
        final ParseProgressView parseProgress;
        final TextView result;
        final TextView path;
        final Button errorDetails;
        final CheckBox inputSelection;
        final CheckBox videoSelection;
        final LinearLayout videoSlot;
        BatchVideoCard preview;
        boolean editing;
        final Button action;
        final TextView state;
        final android.widget.ImageView thumb;

        Row(int index, View card) {
            this.index = index;
            this.card = card;
            input = card.findViewById(R.id.batch_input);
            actions = card.findViewById(R.id.batch_entry_actions);
            action = card.findViewById(R.id.batch_action);
            state = card.findViewById(R.id.batch_state_label);
            thumb = card.findViewById(R.id.batch_thumb);
            thumb.setClipToOutline(true);
            status = card.findViewById(R.id.batch_entry_status);
            progressPanel = card.findViewById(R.id.batch_entry_progress_panel);
            progress = card.findViewById(R.id.batch_entry_progress);
            percent = card.findViewById(R.id.batch_entry_percent);
            parseProgress = new ParseProgressView(progress, percent, status);
            result = card.findViewById(R.id.batch_entry_result);
            path = card.findViewById(R.id.batch_entry_path);
            errorDetails = card.findViewById(R.id.batch_error_details);
            inputSelection = card.findViewById(R.id.batch_select_input);
            videoSelection = card.findViewById(R.id.batch_select_video);
            videoSlot = card.findViewById(R.id.batch_video_slot);
        }
    }


    BatchPage(MainActivity host, Bundle state) {
        this.host = host;
        root = host.findViewById(R.id.batch_root);
        if (state != null) {
            batch = AndroidCompat.serializable(state, SAVED_BATCH, BatchState.class);
            pendingDownloads = state.getIntegerArrayList(SAVED_DOWNLOADS);
            pendingCoverDownload = state.getBoolean(SAVED_COVER_DOWNLOAD, false);
        }
        if (batch == null) batch = BatchDraftStore.load(draftFile());
        entries = root.findViewById(R.id.batch_entries);
        parseAll = root.findViewById(R.id.batch_parse_all_button);
        downloadAll = root.findViewById(R.id.batch_download_all_button);
        clearAll = root.findViewById(R.id.batch_clear_all_button);
        status = root.findViewById(R.id.batch_status);
        selectionHeader = root.findViewById(R.id.batch_selection_header);
        counter = root.findViewById(R.id.batch_count);
        deleteSelected = root.findViewById(R.id.batch_delete_selected);
        selectAll = root.findViewById(R.id.batch_select_all);
        cancelSelection = root.findViewById(R.id.batch_cancel_selection);
        scroll = root.findViewById(R.id.batch_scroll);
        root.findViewById(R.id.batch_to_top).setOnClickListener(ignored -> scroll.smoothScrollTo(0, 0));
        root.findViewById(R.id.batch_to_bottom).setOnClickListener(ignored ->
                scroll.smoothScrollTo(0, scroll.getChildAt(0).getHeight()));
        entries.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                scroll.post(this::updateJumpButtons));
        counter.setOnClickListener(ignored -> {
            if (batch.isSelecting()) cancelSelection.performClick();
            else beginSelection();
        });
        deleteSelected.setOnClickListener(ignored -> {
            int count = batch.selectedTargets().size();
            boolean results = batch.selectingVideos() && !SettingsPage.shouldDeleteVideoInputs(host);
            new Sheet(host, host.getString(results ? R.string.delete_results : R.string.delete_links, count))
                    .note(host.getText(results ? R.string.keep_links : R.string.clear_draft_hint))
                    .destructive(R.string.batch_delete_selected, this::deleteSelection).open();
        });
        selectAll.setOnClickListener(ignored -> {
            if (controlsLocked()) return;
            batch.toggleSelectAll();
            renderControls();
        });
        cancelSelection.setOnClickListener(ignored -> {
            if (controlsLocked()) return;
            batch.cancelSelection();
            renderControls();
        });
        parseAll.setOnClickListener(ignored -> {
            if (parsing) cancelParsing();
            else parse(batch.parseTargets());
        });
        downloadAll.setOnClickListener(ignored -> startDownloads());
        root.findViewById(R.id.batch_download_selected).setOnClickListener(v -> startDownloads());
        root.findViewById(R.id.batch_add).setOnClickListener(v -> {
            if (controlsLocked() || !batch.append()) return;
            addRow(rows.size());
            renderControls();
            focusInput(rows.get(rows.size() - 1));
        });
        clearAll.setOnClickListener(v -> new Sheet(host, R.string.clear_confirm)
                .note(host.getText(R.string.clear_draft_hint))
                .destructive(R.string.batch_clear_all, this::clearDraft).open());
        for (int i = 0; i < batch.size(); i++) addRow(i);
        renderControls();
    }

    boolean selecting() { return batch.isSelecting(); }

    void cancelSelection() {
        if (controlsLocked()) return;
        batch.cancelSelection();
        renderControls();
    }

    boolean confirmReturn(Runnable goHome) {
        if (!SettingsPage.shouldClearBatchOnReturn(host) || batch.parseTargets().isEmpty()) return false;
        new Sheet(host, R.string.leave_confirm).note(host.getText(R.string.draft_only))
                .destructive(R.string.leave_clear, () -> { clearDraft(); goHome.run(); })
                .action(R.string.leave_keep, goHome).open();
        return true;
    }

    private void clearDraft() {
        if (parsing) cancelParsing();
        if (controlsLocked()) return;
        for (Row row : rows) disposePreview(row);
        batch.clearInputs();
        rows.clear();
        entries.removeAllViews();
        addRow(0);
        status.setText("");
        scroll.scrollTo(0, 0);
        renderControls();
        saveDraft();
    }

    void resume() {
        stopped = false;
        renderControls();
    }

    private void addRow(int index) {
        View card = LayoutInflater.from(host).inflate(R.layout.view_batch_entry, entries, false);
        card.setSaveFromParentEnabled(false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(16);
        entries.addView(card, params);
        Row row = new Row(index, card);
        rows.add(row);
        row.inputSelection.setOnClickListener(ignored -> toggleSelection(row));
        row.videoSelection.setOnClickListener(ignored -> toggleSelection(row));
        row.input.setText(batch.entry(index).input);
        row.action.setOnClickListener(v -> parse(Collections.singletonList(row.index)));
        card.findViewById(R.id.batch_menu).setOnClickListener(v -> showMenu(row));
        card.findViewById(R.id.batch_paste).setOnClickListener(v -> {
            CharSequence link = host.readClipboard();
            if (link != null) row.input.setText(link);
        });
        row.input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }

            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                if (!isCurrentRow(row)) return;
                BatchState.Entry entry = batch.entry(row.index);
                boolean current = entry.currentVideo();
                boolean wasEmpty = entry.input.trim().isEmpty();
                entry.input = text.toString();
                if (wasEmpty != entry.input.trim().isEmpty()) {
                    renderActions(row);
                    clearAll.setEnabled(!controlsLocked() && !batch.isSelecting() && !batch.parseTargets().isEmpty());
                } else updateLabel(row);
                if (current != entry.currentVideo()) {
                    bindResult(row);
                    renderControls();
                    if (!entry.currentVideo()) {
                        row.progressPanel.setVisibility(View.GONE);
                        row.status.setVisibility(View.GONE);
                    } else renderDownloads();
                }
            }

            @Override public void afterTextChanged(Editable text) { }
        });
        row.input.setOnNextInput(() -> advance(row));
        row.input.setOnEmptyBackspace(() -> removeEmptyRow(row));
        row.input.setOnKeyListener((view, key, event) -> {
            if (key != KeyEvent.KEYCODE_ENTER && key != KeyEvent.KEYCODE_NUMPAD_ENTER) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) advance(row);
            return true;
        });
        bindResult(row);
    }

    private void advance(Row row) {
        if (controlsLocked() || batch.isSelecting() || destroyed || host.isFinishing() || !isCurrentRow(row)) return;
        int next = batch.next(row.index, true);
        if (next == BatchState.EMPTY_INPUT) {
            if (emptyContentDialog == null || !emptyContentDialog.isShowing()) {
                emptyContentDialog = new Sheet(host, R.string.batch_empty_content).closeLabel(R.string.sheet_ok).open();
            }
            return;
        }
        if (next < 0) {
            toast(R.string.batch_limit);
            return;
        }
        while (rows.size() < batch.size()) addRow(rows.size());
        renderControls();
        EditText input = rows.get(next).input;
        input.requestFocus();
        input.setSelection(input.length());
        input.post(() -> input.requestRectangleOnScreen(new Rect(0, 0, input.getWidth(), input.getHeight()), false));
    }

    private boolean isCurrentRow(Row row) {
        return row.index >= 0 && row.index < rows.size() && rows.get(row.index) == row;
    }

    private void removeEmptyRow(Row row) {
        if (controlsLocked() || batch.isSelecting() || destroyed || host.isFinishing() || !isCurrentRow(row) || !batch.removeEmpty(row.index)) return;
        int removed = row.index;
        rows.remove(removed);
        disposePreview(row);
        row.index = -1;
        entries.removeView(row.card);
        for (int i = removed; i < rows.size(); i++) {
            Row remaining = rows.get(i);
            remaining.index = i;
        }
        renderControls();
        // A successful preview has no visible input. Prefer an editable row before it, then after it.
        for (int i = Math.min(removed - 1, rows.size() - 1); i >= 0; i--) {
            if (focusInput(rows.get(i))) return;
        }
        for (int i = removed; i < rows.size(); i++) if (focusInput(rows.get(i))) return;
        InputMethodManager keyboard = (InputMethodManager) host.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        keyboard.hideSoftInputFromWindow(entries.getWindowToken(), 0);
    }

    private boolean focusInput(Row row) {
        if (row.card.findViewById(R.id.entry_editor).getVisibility() != View.VISIBLE) return false;
        row.input.requestFocus();
        row.input.setSelection(row.input.length());
        return true;
    }

    private void beginSelection() {
        if (controlsLocked()) return;
        if (SettingsPage.shouldAskBatchSelection(host)) {
            if (selectionTypeDialog != null && selectionTypeDialog.isShowing()) return;
            String[] types = host.getResources().getStringArray(R.array.batch_selection_types);
            selectionTypeDialog = new Sheet(host, R.string.batch_selection_type)
                    .action(types[0], () -> enterSelection(false)).action(types[1], () -> enterSelection(true)).open();
        } else enterSelection(!batch.videoTargets().isEmpty());
    }

    private void enterSelection(boolean videos) {
        if (controlsLocked() || destroyed || host.isFinishing()) return;
        if (videos && batch.videoTargets().isEmpty()) {
            toast(R.string.batch_no_videos);
            return;
        }
        batch.beginSelection(videos);
        View focus = host.getCurrentFocus();
        if (focus != null) {
            InputMethodManager keyboard = (InputMethodManager) host.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            keyboard.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
        renderControls();
    }

    private void toggleSelection(Row row) {
        if (controlsLocked() || !isCurrentRow(row) || !batch.canSelect(row.index)) return;
        batch.setSelected(row.index, !batch.entry(row.index).selected);
        renderControls();
    }

    private void deleteSelection() {
        if (controlsLocked() || batch.selectedTargets().isEmpty()) return;
        boolean resultsOnly = batch.selectingVideos() && !SettingsPage.shouldDeleteVideoInputs(host);
        List<Integer> removed = batch.deleteSelected(!resultsOnly);
        if (resultsOnly) {
            for (int index : removed) {
                Row row = rows.get(index);
                bindResult(row);
                row.status.setVisibility(View.GONE);
                row.errorDetails.setVisibility(View.GONE);
                row.progressPanel.setVisibility(View.GONE);
            }
        } else {
            for (int i = removed.size() - 1; i >= 0; i--) {
                Row row = rows.remove((int) removed.get(i));
                disposePreview(row);
                row.index = -1;
                entries.removeView(row.card);
            }
            if (rows.isEmpty()) addRow(0);
            for (int i = 0; i < rows.size(); i++) {
                rows.get(i).index = i;
            }
        }
        status.setText(R.string.ready);
        renderControls();
    }

    private boolean controlsLocked() { return busy || pendingDownloads != null; }

    private void renderControls() {
        boolean selecting = batch.isSelecting();
        boolean videos = batch.selectingVideos();
        boolean locked = controlsLocked();
        host.updateDock();
        root.findViewById(R.id.batch_actions).setVisibility(selecting ? View.GONE : View.VISIBLE);
        root.findViewById(R.id.batch_download_selected).setVisibility(videos ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.batch_download_selected).setEnabled(!locked);
        root.findViewById(R.id.batch_add).setEnabled(!locked && batch.canAppend());
        root.<TextView>findViewById(R.id.batch_title).setText(selecting
                ? host.getString(R.string.selected_count, batch.selectedTargets().size()) : host.getString(R.string.batch_parse));
        selectionHeader.setVisibility(selecting ? View.VISIBLE : View.GONE);
        counter.setText(selecting ? host.getString(R.string.batch_cancel_selection) : host.getString(R.string.batch_count, batch.size()));
        counter.setContentDescription(selecting ? null : host.getString(R.string.batch_count_description, batch.size()));
        counter.setEnabled(!locked);
        deleteSelected.setEnabled(!locked && !batch.selectedTargets().isEmpty());
        selectAll.setText(batch.allSelected() ? R.string.batch_deselect_all : R.string.batch_select_all);
        selectAll.setEnabled(!locked && (!videos || !batch.videoTargets().isEmpty()));
        cancelSelection.setEnabled(!locked);
        parseAll.setEnabled(parsing || (!locked && !selecting));
        parseAll.setText(parsing ? R.string.batch_cancel_parse : R.string.batch_parse_all);
        clearAll.setEnabled(!locked && !selecting && !batch.parseTargets().isEmpty());
        downloadAll.setEnabled(!locked && !batch.videoTargets().isEmpty());
        for (Row row : rows) {
            renderActions(row);
            renderVideo(row);
            boolean eligible = batch.canSelect(row.index);
            row.card.<TextView>findViewById(R.id.batch_number).setText(host.getString(R.string.batch_number, row.index + 1));
            row.inputSelection.setContentDescription(host.getString(R.string.batch_entry_label, row.index + 1));
            row.videoSelection.setContentDescription(host.getString(R.string.batch_select_video, row.index + 1));
            row.inputSelection.setVisibility(eligible && !videos ? View.VISIBLE : View.GONE);
            row.videoSelection.setVisibility(eligible && videos ? View.VISIBLE : View.GONE);
            row.card.setBackgroundResource(eligible && batch.entry(row.index).selected ? R.drawable.chosen_card : R.drawable.card_background);
            row.inputSelection.setChecked(eligible && batch.entry(row.index).selected);
            row.videoSelection.setChecked(eligible && batch.entry(row.index).selected);
            row.inputSelection.setEnabled(!locked);
            row.videoSelection.setEnabled(!locked);
            row.input.setEnabled(!locked && !selecting);
            row.result.setEnabled(!locked);
            row.result.setTextIsSelectable(!selecting);
            row.result.setOnClickListener(eligible && videos ? ignored -> toggleSelection(row) : null);
            row.result.setClickable(eligible && videos);
            if (row.preview != null) row.preview.setInteractive(!locked && !selecting);
        }
    }

    private void renderVideo(Row row) {
        BatchState.Entry entry = batch.entry(row.index);
        boolean show = !row.editing && SettingsPage.shouldPreviewBatch(host) && entry.currentVideo();
        if (!show || (row.preview != null && row.preview.result != entry.result)) disposePreview(row);
        if (show && row.preview == null) {
            View content = LayoutInflater.from(host).inflate(R.layout.view_video_result, row.videoSlot, false);
            row.videoSlot.addView(content);
            row.preview = new BatchVideoCard(host, content, entry, coverExecutor, () -> {
                for (Row other : rows) if (other != row && other.preview != null) other.preview.pauseAndRelease();
            }, () -> downloadOne(row, false), () -> downloadOne(row, true));
        }
        row.videoSlot.setVisibility(show ? View.VISIBLE : View.GONE);
        row.card.findViewById(R.id.entry_editor).setVisibility(!row.editing && entry.currentVideo() && (!batch.isSelecting() || batch.selectingVideos()) ? View.GONE : View.VISIBLE);
        row.card.findViewById(R.id.batch_summary).setVisibility(!show && !row.editing && entry.result != null ? View.VISIBLE : View.GONE);
    }

    private void disposePreview(Row row) {
        if (row.preview == null) return;
        row.preview.dispose(); row.preview = null;
        row.videoSlot.removeAllViews();
    }

    void updateJumpButtons() {
        if (destroyed) return;
        root.findViewById(R.id.batch_to_top).setVisibility(scroll.canScrollVertically(-1) ? View.VISIBLE : View.INVISIBLE);
        root.findViewById(R.id.batch_to_bottom).setVisibility(scroll.canScrollVertically(1) ? View.VISIBLE : View.INVISIBLE);
    }


    private void showMenu(Row row) {
        BatchState.Entry entry = batch.entry(row.index);
        Sheet sheet = new Sheet(host, host.getString(R.string.batch_entry_label, row.index + 1));
        sheet.action(R.string.batch_edit, () -> {
            row.editing = true;
            renderControls();
            focusInput(row);
            row.input.selectAll();
        });
        if (entry.currentVideo()) sheet.action(R.string.download_later, () -> downloadOne(row, false));
        if (SettingsPage.batchButtonEnabled(host, SettingsPage.BATCH_CLEAR) && !entry.input.isEmpty()) {
            sheet.action(R.string.clear_link, () -> {
                row.editing = false;
                entry.clearResult();
                row.input.clearLink();
                row.status.setVisibility(View.GONE);
                row.errorDetails.setVisibility(View.GONE);
                row.progressPanel.setVisibility(View.GONE);
                bindResult(row);
                renderControls();
            });
        }
        sheet.destructive(R.string.batch_remove, () -> {
            batch.beginSelection(false);
            batch.setSelected(row.index, true);
            deleteSelection();
        }).open();
    }

    private void updateLabel(Row row) {
        BatchState.Entry entry = batch.entry(row.index);
        String label = host.getString(R.string.input_label);
        if (entry.currentVideo()) {
            VideoResult video = (VideoResult) entry.result;
            label = DownloadText.platform(host, video.platform);
            if (video.parts != null) label += " · P" + video.parts.pages.get(video.parts.current).number;
        } else if (entry.input.contains("https://") || entry.input.contains("BV")) {
            try { label = DownloadText.platform(host, LinkInput.parse(entry.input).platform); }
            catch (Exception ignored) { /* Keep the field label until a complete link is available. */ }
        }
        row.card.<TextView>findViewById(R.id.batch_entry_label).setText(label);
    }

    private void renderActions(Row row) {
        updateLabel(row);
        BatchState.Entry entry = batch.entry(row.index);
        boolean empty = entry.input.trim().isEmpty();
        boolean ready = entry.currentVideo();
        boolean locked = controlsLocked() || batch.isSelecting();
        View menu = row.card.findViewById(R.id.batch_menu);
        View paste = row.card.findViewById(R.id.batch_paste);
        menu.setEnabled(!locked);
        menu.setVisibility(batch.isSelecting() ? View.GONE : View.VISIBLE);
        paste.setVisibility(empty && !batch.isSelecting() ? View.VISIBLE : View.GONE);
        paste.setEnabled(!locked);
        boolean enabled = SettingsPage.batchButtonEnabled(host, ready ? SettingsPage.BATCH_REPARSE : SettingsPage.BATCH_PARSE);
        row.actions.setVisibility(empty || activeRows.contains(row) ? View.GONE : View.VISIBLE);
        row.card.findViewById(R.id.batch_divider).setVisibility(row.actions.getVisibility());
        row.action.setVisibility(enabled && !batch.isSelecting() ? View.VISIBLE : View.GONE);
        row.action.setText(ready ? R.string.reparse : R.string.parse);
        row.action.setEnabled(!locked);
        row.action.setTextColor(host.getColor(ready ? R.color.text_secondary : R.color.accent));
        row.action.setCompoundDrawablesRelativeWithIntrinsicBounds(ready ? R.drawable.ic_lv_rotate_cw : 0, 0, 0, 0);
        row.state.setVisibility(entry.parseFailed ? View.GONE : View.VISIBLE);
        row.state.setText(ready ? R.string.batch_done : R.string.wait_parse);
        row.state.setTextColor(host.getColor(ready ? R.color.accent : R.color.text_secondary));
        row.state.setCompoundDrawablesRelativeWithIntrinsicBounds(ready ? R.drawable.ic_success : 0, 0, 0, 0);
    }

    private void parse(List<Integer> targets) {
        if (controlsLocked() || batch.isSelecting()) return;
        List<Integer> nonEmpty = new ArrayList<>();
        for (int index : targets) if (!BatchState.emptyInput(batch.entry(index).input)) nonEmpty.add(index);
        if (nonEmpty.isEmpty()) {
            toast(R.string.input_empty);
            return;
        }
        boolean smart = SettingsPage.smartLinks(host);
        List<List<Integer>> known = smart ? batch.similarLinks(nonEmpty) : Collections.emptyList();
        if (known.isEmpty()) parseConfirmed(nonEmpty, smart, null);
        else askDuplicates(known, skip -> parseConfirmed(nonEmpty, true, skip));
    }

    private void askDuplicates(List<List<Integer>> groups, java.util.function.Consumer<Boolean> choice) {
        if (similarLinksDialog != null && similarLinksDialog.isShowing()) return;
        StringBuilder message = new StringBuilder();
        int duplicates = 0;
        for (List<Integer> group : groups) {
            StringBuilder numbers = new StringBuilder();
            for (int index : group) {
                if (numbers.length() > 0) numbers.append("、");
                numbers.append(index + 1);
            }
            duplicates += group.size() - 1;
            message.append(host.getString(R.string.batch_similar_links_group, numbers)).append('\n');
        }
        int total = batch.parseTargets().size();
        message.append(host.getString(R.string.batch_duplicate_count, total, total - duplicates));
        similarLinksDialog = new Sheet(host, R.string.batch_similar_links_confirm).note(message)
                .action(R.string.batch_skip_repeats, () -> choice.accept(true))
                .action(R.string.batch_keep_repeats, () -> choice.accept(false))
                .closeLabel(R.string.batch_edit_repeats).open();
    }

    private void markDuplicates(List<List<Integer>> groups, boolean skip) {
        for (List<Integer> group : groups) {
            for (int i = 0; i < group.size(); i++) {
                int index = group.get(i);
                BatchState.Entry entry = batch.entry(index);
                entry.skipDuplicate = skip && i > 0;
                Row row = rows.get(index);
                row.status.setText(entry.skipDuplicate ? host.getString(R.string.batch_duplicate_skipped, group.get(0) + 1)
                        : host.getString(R.string.result_ready));
                row.status.setVisibility(View.VISIBLE);
            }
        }
        saveDraftIfStopped();
    }

    private void parseConfirmed(List<Integer> nonEmpty, boolean smart, Boolean skip) {
        if (controlsLocked() || batch.isSelecting() || destroyed || host.isFinishing()) return;
        for (int index : nonEmpty) rows.get(index).editing = false;
        List<Row> snapshot = new ArrayList<>(rows);
        List<String> inputs = new ArrayList<>();
        for (Row row : snapshot) inputs.add(batch.entry(row.index).input);
        parsing = true;
        setBusy(true);
        status.setText(host.getString(R.string.batch_parsing_item, 0, nonEmpty.size(), 0, nonEmpty.size()));
        BatchCache cache = smart ? new BatchCache() : null;
        runner.start(nonEmpty, inputs, smart, (index, progress) ->
                new VideoParser(new AndroidHttpClient(host), cache).parse(inputs.get(index), progress),
                new BatchRunner.Events() {
            int succeeded, failed;
            boolean hasImages;

            private boolean current(int index) {
                Row row = snapshot.get(index);
                return isCurrentRow(row) && row.index == index && inputs.get(index).equals(batch.entry(index).input);
            }

            private void summary() {
                int done = succeeded + failed;
                status.setText(host.getString(R.string.batch_parsing_item, done, nonEmpty.size(),
                        activeRows.size(), nonEmpty.size() - done - activeRows.size()));
            }

            @Override public void progress(int index, int percent) {
                if (!current(index)) return;
                Row row = snapshot.get(index);
                if (percent == 0) {
                    activeRows.add(row);
                    row.errorDetails.setVisibility(View.GONE);
                    row.status.setTextColor(host.getColor(R.color.text_secondary));
                    row.status.setVisibility(View.VISIBLE);
                    row.progressPanel.setVisibility(View.VISIBLE);
                    summary();
                }
                row.parseProgress.show(percent);
            }

            @Override public void finished(int index, ParsedResult result, Exception error) {
                Row row = snapshot.get(index);
                endRow(row);
                if (!current(index)) {
                    failed++;
                } else if (error != null) {
                    failed++;
                    if (error instanceof CancellationException) markParseFailed(row, host.getString(R.string.parse_cancelled));
                    else showFailure(row, error);
                } else if (result instanceof ImagePostResult) {
                    failed++;
                    hasImages = true;
                    markParseFailed(row, host.getString(R.string.batch_video_only));
                } else {
                    succeeded++;
                    batch.entry(index).acceptVideo((VideoResult) result);
                    row.status.setVisibility(View.GONE);
                    bindResult(row);
                    renderControls();
                    saveDraftIfStopped();
                }
                summary();
            }

            @Override public void complete() {
                finishOperation(succeeded, failed);
                List<List<Integer>> groups = smart ? batch.resolvedDuplicates(nonEmpty) : Collections.emptyList();
                if (!groups.isEmpty() && skip != null) markDuplicates(groups, skip);
                Runnable prompt = () -> {
                    if (!groups.isEmpty() && skip == null && !destroyed && !host.isFinishing()) {
                        askDuplicates(groups, value -> markDuplicates(groups, value));
                    }
                };
                if (hasImages) {
                    videoOnlyDialog = new Sheet(host, R.string.batch_video_only).closeLabel(R.string.sheet_ok);
                videoOnlyDialog.setOnDismissListener(dialog -> prompt.run());
                videoOnlyDialog.show();
                } else prompt.run();
            }
        });
    }

    private void endRow(Row row) {
        row.parseProgress.stop();
        row.progressPanel.setVisibility(View.GONE);
        activeRows.remove(row);
    }

    private void cancelParsing() {
        runner.cancel();
        for (Row row : new ArrayList<>(activeRows)) {
            endRow(row);
            batch.entry(row.index).parseFailed = true;
            bindResult(row);
            row.status.setText(R.string.parse_cancelled);
        }
        parsing = false;
        setBusy(false);
        saveDraftIfStopped();
        status.setText(R.string.parse_cancelled);
    }

    private void bindResult(Row row) {
        BatchState.Entry entry = batch.entry(row.index);
        if (entry.result instanceof VideoResult) {
            VideoResult video = (VideoResult) entry.result;
            String label = host.getString(R.string.batch_video_result, DownloadText.platform(host, video.platform), video.title);
            boolean current = entry.currentVideo();
            row.result.setText(current && !android.text.TextUtils.isEmpty(video.title) ? video.title : current ? label : host.getString(R.string.batch_old_result, label));
            row.result.setTextColor(host.getColor(current ? R.color.text_primary : R.color.error));
            row.result.setContentDescription(null);
            row.result.setOnClickListener(null);
            row.result.setClickable(false);
        }
        row.card.findViewById(R.id.batch_summary).setVisibility(entry.result == null || row.preview != null ? View.GONE : View.VISIBLE);
        Thumbnails.bind(row.thumb, entry.result, true);
        bindPaths(row, entry);
    }

    private void bindPaths(Row row, BatchState.Entry entry) {
        String paths = entry.downloadPath;
        if (entry.coverDownloadPath != null && !entry.coverDownloadPath.isEmpty()) {
            paths += (paths.isEmpty() ? "" : "\n") + entry.coverDownloadPath;
        }
        row.path.setText(paths.isEmpty() ? "" : host.getString(R.string.download_saved_path, paths));
        row.path.setVisibility(paths.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void startDownloads() {
        if (controlsLocked()) return;
        ArrayList<Integer> targets = new ArrayList<>(batch.downloadTargets(SettingsPage.smartLinks(host)));
        if (targets.isEmpty()) {
            toast(batch.selectingVideos() && batch.selectedTargets().isEmpty()
                    ? R.string.batch_choose_video : R.string.batch_no_videos);
            return;
        }
        requestDownload(targets, false);
    }

    private void downloadOne(Row row, boolean cover) {
        if (controlsLocked() || batch.isSelecting() || !isCurrentRow(row)) return;
        requestDownload(new ArrayList<>(Collections.singletonList(row.index)), cover);
    }

    private void requestDownload(ArrayList<Integer> targets, boolean cover) {
        if (Build.VERSION.SDK_INT <= 28 && host.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingDownloads = targets;
            pendingCoverDownload = cover;
            renderControls();
            host.requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            return;
        }
        download(targets, cover);
    }

    private void download(List<Integer> targets, boolean cover) {
        targets.removeIf(index -> !batch.entry(index).currentVideo());
        renderControls();
        if (targets.isEmpty()) {
            toast(R.string.batch_no_videos);
            return;
        }
        Downloads downloads = Downloads.get(host);
        boolean hasParts = !cover && targets.stream().anyMatch(i -> ((VideoResult) batch.entry(i).result).parts != null);
        if (hasParts && !downloads.loaded()) {
            toast(R.string.parts_loading);
            return;
        }
        java.util.Map<String, DownloadQueue.Item> existing = hasParts && SettingsPage.smartLinks(host)
                ? BiliParts.index(downloads.items()) : new java.util.HashMap<>();
        List<DownloadQueue.Item> tasks = new ArrayList<>();
        for (int index : targets) {
            BatchState.Entry entry = batch.entry(index);
            DownloadQueue.Item old = downloads.find(cover ? entry.coverTaskId : entry.videoTaskId);
            if (old != null && old.active()) continue;
            VideoResult video = (VideoResult) entry.result;
            DownloadQueue.Item item;
            if (!cover && video.parts != null) {
                BiliParts parts = video.parts;
                // BatchState already applied the user's choice to keep or skip repeated links.
                DownloadQueue.Item match = existing.remove(parts.key(parts.current));
                item = parts.prepare(parts.current, match, false);
                if (item == null) {
                    entry.videoTaskId = match.id;
                    continue;
                }
            } else item = DownloadQueue.Item.video(video, cover);
            if (cover) entry.coverTaskId = item.id;
            else entry.videoTaskId = item.id;
            tasks.add(item);
        }
        if (!tasks.isEmpty()) downloads.enqueue(host, tasks);
        else renderDownloads();
        status.setText(host.getString(R.string.batch_queued, tasks.size()));
    }

    private final Runnable downloadObserver = this::renderDownloads;

    void start() {
        Downloads.get(host).observe(downloadObserver);
    }

    private void renderDownloads() {
        Downloads downloads = Downloads.get(host);
        for (Row row : rows) {
            BatchState.Entry entry = batch.entry(row.index);
            if (!entry.currentVideo() || activeRows.contains(row) || entry.videoTaskId == null && entry.coverTaskId == null) continue;
            DownloadQueue.Item video = downloads.find(entry.videoTaskId);
            DownloadQueue.Item cover = downloads.find(entry.coverTaskId);
            if (video != null && video.state == DownloadQueue.State.DONE) entry.downloadPath = video.path;
            if (cover != null && cover.state == DownloadQueue.State.DONE) entry.coverDownloadPath = cover.path;
            bindPaths(row, entry);
            boolean active = video != null && video.active() || cover != null && cover.active();
            row.progressPanel.setVisibility(active ? View.VISIBLE : View.GONE);
            if (active) {
                DownloadQueue.Item item = video != null && video.active() ? video : cover;
                int percent = item.progress == null ? -1 : item.progress.percent();
                row.progress.setIndeterminate(percent < 0);
                if (percent >= 0) row.progress.setProgress(percent);
                row.percent.setText(DownloadText.status(host, item));
            }
            String info = downloadLabel(host.getString(R.string.kind_video), video);
            if (cover != null) info += (info.isEmpty() ? "" : "\n") + downloadLabel(host.getString(R.string.kind_cover), cover);
            row.status.setText(info);
            row.status.setVisibility(info.isEmpty() ? View.GONE : View.VISIBLE);
            row.status.setTextColor(host.getColor(R.color.text_secondary));
        }
    }

    private String downloadLabel(String type, DownloadQueue.Item task) {
        if (task == null) return "";
        return type + " · " + (task.state == DownloadQueue.State.DONE || task.state == DownloadQueue.State.RUNNING
                ? DownloadText.shortStatus(host, task) : DownloadText.status(host, task));
    }

    private void markParseFailed(Row row, String message) {
        batch.entry(row.index).parseFailed = true;
        bindResult(row);
        saveDraftIfStopped();
        renderControls();
        row.progressPanel.setVisibility(View.GONE);
        row.status.setText(message);
        row.status.setTextColor(host.getColor(R.color.error));
        row.status.setVisibility(View.VISIBLE);
    }

    private void showFailure(Row row, Exception error) {
        markParseFailed(row, DownloadText.message(host, error, R.string.parse_failed));
        if (error instanceof ParseFailure) {
            String details = ((ParseFailure) error).details;
            row.errorDetails.setVisibility(View.VISIBLE);
            row.errorDetails.setOnClickListener(ignored -> {
                if (errorDetailsDialog != null) errorDetailsDialog.dismiss();
                errorDetailsDialog = ParseErrorDialog.show(host, details);
            });
        } else row.errorDetails.setVisibility(View.GONE);
    }

    private void finishOperation(int succeeded, int failed) {
        parsing = false;
        setBusy(false);
        status.setText(host.getString(R.string.batch_operation_complete, succeeded, failed));
    }

    private void setBusy(boolean value) {
        busy = value;
        renderControls();
    }

    private void post(Runnable update) {
        handler.post(() -> { if (!destroyed && !host.isFinishing()) update.run(); });
    }

    void onRequestPermissionsResult(int requestCode, int[] results) {
        if (requestCode != REQUEST_STORAGE) return;
        ArrayList<Integer> targets = pendingDownloads;
        boolean cover = pendingCoverDownload;
        pendingDownloads = null;
        pendingCoverDownload = false;
        if (destroyed || host.isFinishing()) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED && targets != null) download(targets, cover);
        else {
            renderControls();
            toast(R.string.storage_permission_denied);
        }
    }

    void save(Bundle state) {
        state.putSerializable(SAVED_BATCH, batch);
        state.putIntegerArrayList(SAVED_DOWNLOADS, pendingDownloads);
        state.putBoolean(SAVED_COVER_DOWNLOAD, pendingCoverDownload);
    }

    private int dp(int value) { return Math.round(value * host.getResources().getDisplayMetrics().density); }
    private void toast(int text) { Notice.show(host, text); }

    private File draftFile() { return new File(host.getFilesDir(), "batch-draft.bin"); }

    private void saveDraft() {
        try { BatchDraftStore.save(draftFile(), batch); }
        catch (IOException failure) { toast(R.string.batch_draft_save_failed); }
    }

    private void saveDraftIfStopped() {
        if (stopped && !destroyed && !host.isFinishing()) saveDraft();
    }

    void stop() {
        Downloads.get(host).unobserve(downloadObserver);
        stopped = true;
        for (Row row : rows) if (row.preview != null) row.preview.pauseAndRelease();
        saveDraft();
    }

    void destroy() {
        destroyed = true;
        runner.cancel();
        for (Row row : activeRows) row.parseProgress.stop();
        executor.shutdownNow();
        for (Row row : rows) disposePreview(row);
        coverExecutor.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        if (videoOnlyDialog != null) videoOnlyDialog.dismiss();
        if (emptyContentDialog != null) emptyContentDialog.dismiss();
        if (similarLinksDialog != null) similarLinksDialog.dismiss();
        if (errorDetailsDialog != null) errorDetailsDialog.dismiss();
        if (selectionTypeDialog != null) selectionTypeDialog.dismiss();
    }
}
