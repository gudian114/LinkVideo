package com.linkvideo.parser;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.widget.CheckBox;

/** Startup notice and the always-available notice in settings share the same saved choice. */
final class AnnouncementDialog {
    private static final String PREFERENCES = "linkvideo_settings";
    private static final String DISMISSED = "announcement_dismissed";
    private static final String SAVED_VISIBLE = "announcement_visible";
    private static final String SAVED_CHECKED = "announcement_checked";
    private static final String DISMISSED_VERSION = "announcement_dismissed_version";
    private static final String VERSION = "announcement_version";
    private final Activity activity;
    private final int version;
    private final android.content.SharedPreferences prefs;
    private Sheet dialog;
    private CheckBox neverShow;

    AnnouncementDialog(Activity activity) {
        this.activity = activity;
        version = activity.getResources().getInteger(R.integer.announcement_version);
        prefs = activity.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        if (!prefs.contains(DISMISSED_VERSION)) {
            prefs.edit().putInt(DISMISSED_VERSION, NoticePolicy.migrate(prefs.getBoolean(DISMISSED, false)))
                    .remove(DISMISSED).apply();
        }
    }

    void restoreOrShow(Bundle state, boolean startup) {
        if (state != null && state.getInt(VERSION) == version) {
            if (state.getBoolean(SAVED_VISIBLE, false)) {
                show();
                if (neverShow != null) neverShow.setChecked(state.getBoolean(SAVED_CHECKED, false));
            }
        } else if (startup && NoticePolicy.show(activity.getResources().getBoolean(R.bool.announcement_enabled),
                version, prefs.getInt(DISMISSED_VERSION, 0))) {
            show();
        }
    }

    void show() {
        if (activity.isFinishing() || activity.isDestroyed() || (dialog != null && dialog.isShowing())) return;
        dialog = new Sheet(activity, R.string.announcement_title)
                .note(activity.getText(R.string.announcement_message)).closeLabel(R.string.announcement_close);
        neverShow = (CheckBox) activity.getLayoutInflater().inflate(R.layout.dialog_announcement,
                dialog.findViewById(R.id.sheet_body), false);
        neverShow.setChecked(dismissed());
        dialog.content(neverShow);
        dialog.setCancelable(false);
        dialog.findViewById(R.id.sheet_close).setOnClickListener(ignored -> {
            prefs.edit().putInt(DISMISSED_VERSION, neverShow.isChecked() ? version : 0).apply();
            dismiss();
        });
        dialog.show();
    }

    void saveState(Bundle state) {
        boolean visible = dialog != null && dialog.isShowing();
        state.putInt(VERSION, version);
        state.putBoolean(SAVED_VISIBLE, visible);
        if (visible) state.putBoolean(SAVED_CHECKED, neverShow.isChecked());
    }

    void dismiss() {
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        neverShow = null;
    }

    private boolean dismissed() {
        return prefs.getInt(DISMISSED_VERSION, 0) >= version;
    }
}
