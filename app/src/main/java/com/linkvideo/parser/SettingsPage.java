package com.linkvideo.parser;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Switch;

final class SettingsPage {
    private final MainActivity host;
    private final View root;
    private android.app.Dialog contact;
    private static final String PREFERENCES = "linkvideo_settings";
    private static final String KEEP_VIDEO = "keep_video_for_image_post";
    private static final String SHOW_DOUYIN_PAGE = "show_douyin_parse_page";
    private static final String BATCH_SELECTION_OPTION = "batch_selection_option";
    private static final String BATCH_PREVIEW = "batch_video_preview";
    private static final String CLEAR_BATCH_ON_RETURN = "clear_batch_on_return";
    static final String BATCH_PARSE = "batch_parse_button";
    static final String BATCH_REPARSE = "batch_reparse_button";
    static final String BATCH_CLEAR = "batch_clear_button";
    private Sheet batchOptions;
    private Sheet batchOptionHelp;

    static boolean resumeFiles(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean("resume_files", true);
    }

    static boolean autoNetwork(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean("auto_network", true);
    }

    static boolean smartLinks(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean("smart_links", true);
    }

    static boolean refreshUrl(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean("refresh_url", true);
    }

    static boolean mobileResume(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean("mobile_resume", false);
    }

    static boolean shouldKeepVideo(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getBoolean(KEEP_VIDEO, false);
    }

    static boolean batchButtonEnabled(Context context, String key) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(key, true);
    }

    static boolean shouldShowDouyinPage(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(SHOW_DOUYIN_PAGE, false);
    }

    static boolean shouldAskBatchSelection(Context context) {
        return batchSelectionOption(context) == 1;
    }

    static boolean shouldPreviewBatch(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(BATCH_PREVIEW, false);
    }

    static boolean shouldClearBatchOnReturn(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(CLEAR_BATCH_ON_RETURN, false);
    }

    static boolean shouldDeleteVideoInputs(Context context) {
        return batchSelectionOption(context) == 2;
    }

    private static int batchSelectionOption(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getInt(BATCH_SELECTION_OPTION, 0);
    }


    SettingsPage(MainActivity host, Runnable announce) {
        this.host = host;
        root = host.findViewById(R.id.settings_root);
        String[] modes = {host.getString(R.string.language_system), host.getString(R.string.theme_light),
                host.getString(R.string.theme_dark)};
        value(R.id.theme_choice_value, modes[LocalizedActivity.themeMode(host)]);
        root.findViewById(R.id.theme_choice).setOnClickListener(v ->
                select(R.string.theme_label, modes, LocalizedActivity.themeMode(host), host::changeTheme));
        String[] languages = {host.getString(R.string.language_system), "English", "简体中文", "繁體中文"};
        value(R.id.language_choice_value, languages[host.languageIndex()]);
        root.findViewById(R.id.language_choice).setOnClickListener(v ->
                select(R.string.language_title, languages, host.languageIndex(), index -> {
                    value(R.id.language_choice_value, languages[index]);
                    host.changeLanguage(index);
                }));
        root.findViewById(R.id.current_changes).setOnClickListener(v ->
                new Sheet(host, host.currentChangesTitle()).note(host.getText(R.string.current_notes))
                        .closeLabel(R.string.sheet_ok).open());
        root.findViewById(R.id.settings_announcement).setOnClickListener(v -> announce.run());
        root.findViewById(R.id.github_button).setOnClickListener(v -> {
            try {
                host.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(host.getString(R.string.github_url))));
            } catch (android.content.ActivityNotFoundException | SecurityException e) {
                Notice.show(host, R.string.no_browser);
            }
        });
        root.findViewById(R.id.contact_button).setOnClickListener(v -> showContact());
        ((TextView) root.findViewById(R.id.build_label)).setText(
                host.getString(R.string.build_version, BuildConfig.VERSION_NAME));
        bindSwitch(R.id.video_retention_choice, KEEP_VIDEO, false);
        Downloads downloads = Downloads.get(host);
        String[] limits = new String[4];
        for (int i = 0; i < limits.length; i++) limits[i] = host.getString(R.string.limit_count, i + 1);
        value(R.id.download_limit_value, limits[downloads.limit() - 1]);
        root.findViewById(R.id.download_limit).setOnClickListener(v ->
                select(R.string.download_limit_title, limits, downloads.limit() - 1, index -> {
                    downloads.setLimit(index + 1);
                    value(R.id.download_limit_value, limits[downloads.limit() - 1]);
                }));
        root.findViewById(R.id.check_update).setOnClickListener(ignored ->
                host.startActivity(new Intent(host, UpdateActivity.class)));
        bindSwitch(R.id.resume_files, "resume_files", true);
        bindSwitch(R.id.auto_network, "auto_network", true);
        bindSwitch(R.id.smart_links, "smart_links", true);
        bindSwitch(R.id.refresh_url, "refresh_url", true);
        bindSwitch(R.id.mobile_resume, "mobile_resume", false);
        bindSwitch(R.id.batch_parse_toggle, BATCH_PARSE);
        bindSwitch(R.id.batch_reparse_toggle, BATCH_REPARSE);
        bindSwitch(R.id.batch_clear_toggle, BATCH_CLEAR);
        bindSwitch(R.id.batch_preview_toggle, BATCH_PREVIEW, false);
        bindSwitch(R.id.batch_clear_on_return_toggle, CLEAR_BATCH_ON_RETURN, false);
        Switch browserToggle = root.findViewById(R.id.douyin_browser_toggle);
        browserToggle.setChecked(shouldShowDouyinPage(host));
        browserToggle.setOnCheckedChangeListener((button, checked) ->
                host.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(SHOW_DOUYIN_PAGE, checked).apply());
        renderBatchChoice();
        root.findViewById(R.id.batch_selection_choice).setOnClickListener(ignored -> showBatchOptions());
    }

    private void showContact() {
        if (contact != null && contact.isShowing()) return;
        android.app.Dialog dialog = new android.app.Dialog(host);
        contact = dialog;
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_contact);
        dialog.getWindow().setWindowAnimations(R.style.ContactAnimation);
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        dialog.setCanceledOnTouchOutside(true);
        dialog.findViewById(R.id.contact_close).setOnClickListener(v -> dialog.dismiss());
        Button copy = dialog.findViewById(R.id.contact_copy);
        copy.setOnClickListener(v -> {
            String address = host.getString(R.string.author_email);
            android.content.ClipboardManager clipboard = host.getSystemService(android.content.ClipboardManager.class);
            if (clipboard != null) {
                try {
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(host.getString(R.string.contact_author), address));
                    copy.setText(R.string.email_copied);
                    copy.postDelayed(() -> copy.setText(R.string.copy_email), 1600);
                    return;
                } catch (SecurityException denied) {
                    // The visible address is selectable even if clipboard access is restricted.
                }
            }
            Notice.show(dialog.getWindow(), host.getText(R.string.manual_copy));
        });
        dialog.show();
        dialog.getWindow().setLayout(Math.min(dp(380), host.getWindow().getDecorView().getWidth() - dp(42)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    void destroy() {
        if (contact != null) contact.dismiss();
        if (batchOptions != null) batchOptions.dismiss();
        if (batchOptionHelp != null) batchOptionHelp.dismiss();
    }

    private void value(int id, String text) {
        root.<TextView>findViewById(id).setText(text);
    }

    private void renderBatchChoice() {
        value(R.id.batch_selection_choice_value,
                host.getResources().getStringArray(R.array.batch_selection_options)[batchSelectionOption(host)]);
    }

    private Sheet select(int title, String[] labels, int current, java.util.function.IntConsumer apply) {
        Sheet sheet = new Sheet(host, title);
        for (int i = 0; i < labels.length; i++) {
            int choice = i;
            Button button = new Button(host, null, 0, R.style.PanelRow);
            button.setText(labels[i]);
            button.setOnClickListener(v -> {
                sheet.dismiss();
                apply.accept(choice);
            });
            if (i == current) {
                button.setSelected(true);
                button.setTextColor(host.getColor(R.color.accent));
                button.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_lv_check, 0);
            }
            LinearLayout row = new LinearLayout(host);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.addView(button, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (title == R.string.batch_selection_setting) {
                Button help = new Button(host, null, 0, R.style.ActionText);
                help.setText(R.string.batch_help_symbol);
                help.setContentDescription(host.getString(R.string.batch_help_description, labels[i]));
                help.setOnClickListener(v -> {
                    if (batchOptionHelp != null && batchOptionHelp.isShowing()) return;
                    String[] helpText = host.getResources().getStringArray(R.array.batch_selection_help);
                    batchOptionHelp = new Sheet(host, labels[choice]).note(helpText[choice]).closeLabel(R.string.sheet_ok).open();
                });
                help.setOnLongClickListener(v -> v.performClick());
                row.addView(help, new LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            sheet.content(row);
        }
        return sheet.open();
    }

    private void showBatchOptions() {
        if (batchOptions != null && batchOptions.isShowing()) return;
        batchOptions = select(R.string.batch_selection_setting,
                host.getResources().getStringArray(R.array.batch_selection_options), batchSelectionOption(host), option -> {
                    host.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putInt(BATCH_SELECTION_OPTION, option).apply();
                    renderBatchChoice();
                });
    }

    private int dp(int value) { return Math.round(value * host.getResources().getDisplayMetrics().density); }

    private void bindSwitch(int id, String key) {
        bindSwitch(id, key, true);
    }

    private void bindSwitch(int id, String key, boolean defaultValue) {
        Switch toggle = root.findViewById(id);
        toggle.setChecked(host.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(key, defaultValue));
        toggle.setOnCheckedChangeListener((button, checked) ->
                host.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(key, checked).apply());
    }
}
