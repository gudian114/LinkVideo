package com.linkvideo.parser;

import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.linkvideo.parser.DownloadQueue.Item;
import com.linkvideo.parser.DownloadQueue.Kind;
import com.linkvideo.parser.DownloadQueue.State;
import com.linkvideo.parser.Downloads.Action;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class DownloadsPage {
    private final MainActivity host;
    private final View root;
    private static final int ACTIVE = 0, DONE = 1, FAILED = 2;
    private final Runnable observer = this::render;
    private final List<Item> visible = new ArrayList<>();
    private final List<Item> displayed = new ArrayList<>();
    private final Map<Integer, Gallery> headers = new java.util.HashMap<>();
    private final Set<String> expanded = new HashSet<>();
    private final Set<Item> selected = new HashSet<>();
    private final Rows rows = new Rows();
    private Downloads downloads;
    private ListView list;
    private Button[] tabs;
    private Button select, all, first, second, cancel;
    private TextView hint, empty;
    private int tab;
    private boolean selecting;


    DownloadsPage(MainActivity host, Bundle state) {
        this.host = host;
        root = host.findViewById(R.id.downloads_root);
        downloads = Downloads.get(host);
        if (state != null) tab = state.getInt("tab", ACTIVE);
        tabs = new Button[]{root.findViewById(R.id.queue_active), root.findViewById(R.id.queue_done),
                root.findViewById(R.id.queue_failed)};
        for (int i = 0; i < tabs.length; i++) {
            int index = i;
            tabs[i].setOnClickListener(v -> {
                tab = index;
                selectionMode(false);
            });
        }
        select = root.findViewById(R.id.queue_select);
        all = root.findViewById(R.id.queue_all);
        first = root.findViewById(R.id.queue_first);
        second = root.findViewById(R.id.queue_second);
        cancel = root.findViewById(R.id.queue_cancel);
        hint = root.findViewById(R.id.queue_hint);
        empty = root.findViewById(R.id.queue_empty);
        list = root.findViewById(R.id.queue_list);
        list.setEmptyView(empty);
        list.setAdapter(rows);
        select.setOnClickListener(v -> selectionMode(!selecting));
        root.findViewById(R.id.queue_exit_selection).setOnClickListener(v -> selectionMode(false));
        all.setOnClickListener(v -> {
            if (selected.size() == visible.size()) selected.clear();
            else selected.addAll(visible);
            render();
        });
        first.setOnClickListener(v -> batch(tab == ACTIVE ? Action.PAUSE : tab == FAILED ? Action.RESUME : Action.REMOVE));
        second.setOnClickListener(v -> batch(tab == ACTIVE ? Action.RESUME : tab == FAILED ? Action.REMOVE : Action.DELETE_FILE));
        cancel.setOnClickListener(v -> batch(Action.CANCEL));
        root.findViewById(R.id.queue_menu).setOnClickListener(v ->
                new Sheet(host, R.string.actions_title)
                        .action(R.string.pause_all, () -> batch(Action.PAUSE))
                        .action(R.string.resume_all, () -> batch(Action.RESUME)).open());
        render();
    }

    void save(Bundle state) { state.putInt("tab", tab); }

    void start() { downloads.observe(observer, this::refreshProgress); }

    void stop() { downloads.unobserve(observer); }

    boolean selecting() { return selecting; }

    void reset() {
        tab = ACTIVE;
        selectionMode(false);
    }

    void selectionMode(boolean enabled) {
        selecting = enabled;
        selected.clear();
        render();
    }

    // A progress tick changes neither tab membership nor album order.
    private void refreshProgress() {
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            Object bound = row.getTag();
            if (bound instanceof Item && ((Item) bound).state == State.RUNNING) {
                showProgress(row, (Item) bound);
            } else if (bound instanceof Gallery && ((Gallery) bound).running > 0) {
                ((TextView) row.findViewById(R.id.item_detail)).setText(DownloadText.group(host, (Gallery) bound));
            }
        }
    }

    private void showProgress(View view, Item item) {
        ((TextView) view.findViewById(R.id.item_detail)).setText(DownloadText.status(host, item));
        ProgressBar progress = view.findViewById(R.id.item_progress);
        progress.setVisibility(View.VISIBLE);
        int percent = item.progress == null ? -1 : item.progress.percent();
        progress.setIndeterminate(percent < 0 && item.state == State.RUNNING);
        int saved = item.expectedBytes > 0 ? (int) (100.0 * item.savedBytes / item.expectedBytes) : 0;
        progress.setProgress(item.state == State.DONE ? 100 : percent < 0 ? saved : percent);
    }

    private static int tabOf(Item item) {
        return item.state == State.DONE ? DONE : item.state == State.FAILED ? FAILED : ACTIVE;
    }

    private void render() {
        visible.clear();
        int[] counts = new int[3];
        for (Item item : downloads.items()) {
            if (item.state == State.CANCELLED) continue;
            int group = tabOf(item);
            counts[group]++;
            if (tab == group) visible.add(item);
        }
        if (tab != ACTIVE) Collections.reverse(visible);
        if (!selected.isEmpty()) selected.retainAll(new HashSet<>(visible));
        if (visible.isEmpty()) selecting = false;
        int[] labels = {R.string.queue_active, R.string.queue_done, R.string.queue_failed};
        for (int i = 0; i < tabs.length; i++) {
            String text = host.getString(labels[i]) + " (" + counts[i] + ")";
            tabs[i].setText(text);
            tabs[i].setBackgroundResource(tab == i ? R.drawable.secondary_fill : 0);
            tabs[i].setSelected(tab == i);
            tabs[i].setTextColor(host.getColor(tab == i ? R.color.accent : R.color.text_secondary));
            tabs[i].setTypeface(Typeface.DEFAULT, tab == i ? Typeface.BOLD : Typeface.NORMAL);
        }
        empty.setText(tab == ACTIVE ? host.getString(R.string.empty_active) : tab == DONE ? host.getString(R.string.empty_done) : host.getString(R.string.empty_failed));
        select.setEnabled(!visible.isEmpty());
        select.setText(selecting ? R.string.batch_cancel_selection : R.string.queue_select);
        root.<TextView>findViewById(R.id.downloads_heading).setText(selecting
                ? host.getString(R.string.selected_count, selected.size()) : host.getString(R.string.downloads_title));
        String summary = selecting ? host.getString(R.string.queue_selected, selected.size()) :
                tab == ACTIVE ? host.getString(R.string.queue_limit, downloads.limit(), host.getString(SettingsPage.resumeFiles(host)
                        ? R.string.queue_restart_hint : R.string.resume_disabled))
                        : host.getString(R.string.queue_hint_text);
        hint.setText(summary);
        hint.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.queue_tools).setVisibility(selecting ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.queue_menu).setVisibility(!selecting && tab == ACTIVE && !visible.isEmpty()
                ? View.VISIBLE : View.GONE);
        host.updateDock();
        all.setVisibility(selecting ? View.VISIBLE : View.GONE);
        all.setText(selected.size() == visible.size() ? host.getString(R.string.batch_deselect_all) : host.getString(R.string.batch_select_all));
        first.setText(tab == ACTIVE ? (selecting ? host.getString(R.string.pause) : host.getString(R.string.pause_all)) : tab == DONE ? host.getString(R.string.remove_record) : host.getString(R.string.update_retry));
        second.setText(tab == ACTIVE ? (selecting ? host.getString(R.string.resume) : host.getString(R.string.resume_all)) : tab == DONE ? host.getString(R.string.delete_file) : host.getString(R.string.remove_record));
        second.setTextColor(host.getColor(tab == ACTIVE ? R.color.accent : R.color.error));
        cancel.setText(R.string.update_cancel);
        cancel.setVisibility(selecting && tab == ACTIVE ? View.VISIBLE : View.GONE);
        displayed.clear();
        headers.clear();
        Map<String, List<Item>> albums = selecting ? Collections.emptyMap() : Gallery.byAlbum(downloads.items());
        for (Item item : visible) {
            if (selecting || item.albumKey == null) {
                displayed.add(item);
                continue;
            }
            List<Item> album = albums.remove(item.albumKey);
            if (album == null) continue;
            if (album.size() == 1) {
                displayed.add(item);
                continue;
            }
            headers.put(displayed.size(), new Gallery(album));
            displayed.add(item);
            if (expanded.contains(item.albumKey)) {
                album.sort(java.util.Comparator.comparingInt(child -> child.imageIndex));
                for (Item child : album) if (tabOf(child) == tab) displayed.add(child);
            }
        }
        rows.notifyDataSetChanged();
    }

    private void batch(Action action) {
        List<Item> tasks = new ArrayList<>(selecting ? selected : visible);
        if (tasks.isEmpty()) {
            Notice.show(host, host.getString(R.string.select_first));
            return;
        }
        if (action == Action.REMOVE || action == Action.DELETE_FILE) {
            confirmDelete(tasks, action);
        } else {
            if (action == Action.RESUME) resumeBatch(tasks);
            else downloads.apply(tasks, action);
            selectionMode(false);
        }
    }

    private void resumeBatch(List<Item> tasks) {
        int blocked = 0;
        int busy = 0;
        for (Item item : tasks) {
            if (item.refreshing || item.saving || item.inFlight && !item.active()) busy++;
            else if (item.needsDecision()) blocked++;
        }
        int submitted = downloads.resumeTasks(tasks);
        String text = host.getString(R.string.resume_batch_count, submitted);
        if (blocked > 0) text += host.getString(R.string.resume_batch_blocked, blocked);
        if (busy > 0) text += host.getString(R.string.resume_batch_busy, busy);
        if (submitted + blocked + busy == 0) text = host.getString(R.string.resume_batch_none);
        Notice.show(host, text);
    }

    private void confirmDelete(List<Item> tasks, Action action) {
        boolean files = action == Action.DELETE_FILE;
        String text = files ? host.getString(R.string.delete_files_message, tasks.size())
                : host.getString(R.string.remove_records_message, tasks.size());
        new Sheet(host, files ? R.string.delete_files_title : R.string.remove_records_title).note(text)
                .destructive(files ? R.string.delete_file : R.string.remove_record, () -> {
                    downloads.apply(tasks, action);
                    selectionMode(false);
                }).open();
    }

    private void confirmReset(Item item, boolean restart) {
        new Sheet(host, restart ? R.string.restart_title : R.string.clean_title)
                .note(host.getText(R.string.reset_message))
                .destructive(restart ? R.string.redownload : R.string.clean, () -> downloads.reset(item, restart)).open();
    }

    private void options(Item item, int primary, Runnable run) {
        List<Item> task = Collections.singletonList(item);
        Sheet sheet = new Sheet(host, item.title).note(DownloadText.kind(host, item) + DownloadText.saved(host, item));
        if (!item.refreshing && (item.active() || !item.inFlight)) sheet.action(primary, run);
        sheet.action(R.string.queue_select, () -> toggle(item));
        if (item.recoverable() && !item.inFlight && !item.refreshing) {
            sheet.action(R.string.refresh_resume, () -> downloads.refresh(host, item))
                    .action(R.string.restart_download, () -> confirmReset(item, true))
                    .destructive(R.string.clean_temp, () -> confirmReset(item, false));
        }
        if (!item.refreshing) {
            if (item.state == State.DONE) {
                sheet.destructive(R.string.delete_more, () -> new Sheet(host, R.string.choose_delete)
                        .action(R.string.keep_file, () -> confirmDelete(task, Action.REMOVE))
                        .destructive(R.string.also_delete, () -> confirmDelete(task, Action.DELETE_FILE)).open());
            } else if (item.state == State.FAILED) {
                sheet.destructive(R.string.remove_record, () -> confirmDelete(task, Action.REMOVE));
            } else sheet.destructive(R.string.update_cancel, () -> downloads.apply(task, Action.CANCEL));
        }
        sheet.open();
    }

    private void openFile(Item item) {
        Uri uri = Uri.parse(item.uri);
        try {
            String type = host.getContentResolver().getType(uri);
            if (type == null) type = item.kind == Kind.VIDEO ? "video/mp4" : "image/*";
            host.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException error) {
            Notice.show(host, host.getString(R.string.file_unavailable));
        }
    }

    private void toggle(Item item) {
        selecting = true;
        if (!selected.add(item)) selected.remove(item);
        render();
    }

    private void bindAlbum(View view, Item item, Gallery group) {
        view.setBackgroundResource(R.drawable.card_background);
        String key = item.albumKey;
        List<Item> members = new ArrayList<>();
        for (Item child : group.items) if (tabOf(child) == tab) members.add(child);
        view.findViewById(R.id.item_check).setVisibility(View.GONE);
        view.findViewById(R.id.item_more).setVisibility(View.VISIBLE);
        String label = DownloadText.platform(host, item.platform) + " · " + host.getString(R.string.gallery_label, group.items.size());
        ((TextView) view.findViewById(R.id.item_type)).setText(label);
        ((TextView) view.findViewById(R.id.item_title)).setText(item.title);
        TextView detail = view.findViewById(R.id.item_detail);
        detail.setText(DownloadText.group(host, group));
        detail.setTextColor(host.getColor(group.failed > 0 ? R.color.error : R.color.text_secondary));
        ProgressBar progress = view.findViewById(R.id.item_progress);
        progress.setVisibility(View.VISIBLE);
        progress.setIndeterminate(false);
        progress.setProgress(group.percent());
        Button expand = view.findViewById(R.id.item_first);
        expand.setVisibility(View.VISIBLE);
        expand.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0);
        expand.setEnabled(true);
        expand.setText(expanded.contains(key) ? R.string.collapse : R.string.expand);
        View.OnClickListener toggleGroup = v -> {
            if (!expanded.add(key)) expanded.remove(key);
            render();
        };
        expand.setOnClickListener(toggleGroup);
        view.setOnClickListener(toggleGroup);
        view.setOnLongClickListener(v -> { selecting = true; selected.addAll(members); render(); return true; });
        view.findViewById(R.id.item_more).setOnClickListener(v -> {
            boolean pause = group.running + group.queued > 0;
            Sheet sheet = new Sheet(host, item.title).note(DownloadText.group(host, group));
            if (tab != DONE) {
                sheet.action(tab == FAILED ? R.string.update_retry : pause ? R.string.pause : R.string.resume, () -> {
                    if (tab == ACTIVE && pause) downloads.apply(members, Action.PAUSE);
                    else resumeBatch(tab == FAILED ? group.failures() : members);
                });
            }
            sheet.action(R.string.queue_select, () -> { selecting = true; selected.addAll(members); render(); })
                    .destructive(tab == ACTIVE ? R.string.update_cancel : R.string.remove_record, () -> {
                        if (tab == ACTIVE) downloads.apply(members, Action.CANCEL);
                        else confirmDelete(members, Action.REMOVE);
                    }).open();
        });
    }

    private final class Rows extends BaseAdapter {
        @Override public int getCount() { return displayed.size(); }
        @Override public Item getItem(int position) { return displayed.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View view, ViewGroup parent) {
            if (view == null) {
                view = host.getLayoutInflater().inflate(R.layout.view_download, parent, false);
                view.findViewById(R.id.item_thumb).setClipToOutline(true);
            }
            Item item = getItem(position);
            Gallery group = headers.get(position);
            Thumbnails.bind(view.findViewById(R.id.item_thumb), item.source, item.kind == Kind.VIDEO);
            view.setTag(group == null ? item : group);
            if (group != null) {
                bindAlbum(view, item, group);
                return view;
            }
            CheckBox check = view.findViewById(R.id.item_check);
            check.setVisibility(selecting ? View.VISIBLE : View.GONE);
            check.setChecked(selected.contains(item));
            view.setBackgroundResource(selected.contains(item) ? R.drawable.chosen_card : R.drawable.card_background);
            view.setOnLongClickListener(v -> { toggle(item); return true; });
            view.setOnClickListener(v -> {
                if (selecting) toggle(item);
                else if (item.state == State.DONE) openFile(item);
            });
            String label = DownloadText.platform(host, item.platform) + " · " + DownloadText.kind(host, item);
            ((TextView) view.findViewById(R.id.item_type)).setText(label);
            ((TextView) view.findViewById(R.id.item_title)).setText(item.title);
            TextView detail = view.findViewById(R.id.item_detail);
            detail.setTextColor(host.getColor(tab == FAILED ? R.color.error : R.color.text_secondary));
            showProgress(view, item);
            Button primary = view.findViewById(R.id.item_first);
            View more = view.findViewById(R.id.item_more);
            primary.setVisibility(selecting ? View.GONE : View.VISIBLE);
            more.setVisibility(selecting ? View.GONE : View.VISIBLE);
            int action = tab == DONE ? R.string.open_file : tab == FAILED ? R.string.update_retry :
                    item.state == State.VERIFY ? R.string.verify_now : item.state == State.RESTART ? R.string.restart_now
                    : item.active() ? R.string.pause : R.string.resume;
            primary.setText(action);
            primary.setCompoundDrawablesRelativeWithIntrinsicBounds(tab == DONE ? R.drawable.ic_lv_arrow_up_right
                    : tab == FAILED ? R.drawable.ic_lv_rotate_cw : item.active() ? R.drawable.ic_pause : R.drawable.ic_lv_play, 0, 0, 0);
            primary.setEnabled(!item.refreshing && (item.active() || !item.inFlight));
            Runnable run = () -> {
                if (item.state == State.DONE) openFile(item);
                else if (item.state == State.RESTART) confirmReset(item, true);
                else if (item.state == State.VERIFY) downloads.refresh(host, item);
                else downloads.apply(Collections.singletonList(item), item.active() ? Action.PAUSE : Action.RESUME);
            };
            primary.setOnClickListener(v -> run.run());
            more.setOnClickListener(v -> options(item, action, run));
            return view;
        }
    }
}
