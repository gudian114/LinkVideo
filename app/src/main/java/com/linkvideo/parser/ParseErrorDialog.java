package com.linkvideo.parser;

import android.app.Activity;
import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Build;
import android.widget.TextView;

final class ParseErrorDialog {
    static Sheet show(Activity activity, String details) {
        String version = "?";
        try { version = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName; }
        catch (Exception ignored) { }
        String report = "拾链 " + version + " / Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n" + details;
        TextView text = new TextView(activity);
        text.setText(report);
        text.setTextSize(14);
        text.setTextIsSelectable(true);
        text.setTextColor(activity.getColor(R.color.text_primary));
        text.setLineSpacing(4 * activity.getResources().getDisplayMetrics().density, 1f);
        Sheet dialog = new Sheet(activity, R.string.error_details_title);
        dialog.content(text);
        if (details.contains("网页显示=关闭")) dialog.action(R.string.douyin_browser_settings_open,
                () -> ((MainActivity) activity).navigate(PageDeck.SETTINGS));
        dialog.row(activity.getText(R.string.copy_error_details)).setOnClickListener(view -> {
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.error_details_title), report));
                Notice.show(dialog.getWindow(), activity.getText(R.string.error_details_copied));
            }
        });
        dialog.show();
        return dialog;
    }
}
