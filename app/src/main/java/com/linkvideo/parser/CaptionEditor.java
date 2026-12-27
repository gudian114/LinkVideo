package com.linkvideo.parser;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Build;
import android.view.View;
import android.widget.EditText;

final class CaptionEditor {
    private CaptionEditor() { }

    static void bindMore(Activity activity, View card, Runnable original, Runnable copy) {
        card.findViewById(R.id.video_more).setOnClickListener(v -> new Sheet(activity, R.string.actions_title)
                .action(R.string.copy_video_url, copy).action(R.string.open_original, original).open());
    }

    static void bind(Activity activity, String caption) {
        bind(activity, activity.findViewById(android.R.id.content), caption);
    }

    static void bind(Activity activity, View root, String caption) {
        EditText editor = root.findViewById(R.id.caption_input);
        editor.setText(caption == null ? "" : caption);
        root.findViewById(R.id.caption_copy_button).setOnClickListener(ignored -> {
            ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
            if (clipboard == null) return;
            clipboard.setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.caption_hint),
                    editor.getText().toString()));
            if (Build.VERSION.SDK_INT < 33) {
                Notice.show(activity, R.string.caption_copied);
            }
        });
    }
}
