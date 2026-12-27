package com.linkvideo.parser;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.TextView;

final class Notice {
    private Notice() { }

    static void show(Activity host, int message) { show(host, host.getText(message)); }

    static void show(Activity host, CharSequence message) {
        if (!host.isFinishing() && !host.isDestroyed()) show(host.getWindow(), message);
    }

    static void show(Window window, CharSequence message) {
        FrameLayout parent = window.findViewById(android.R.id.content);
        View previous = parent.findViewWithTag(Notice.class);
        if (previous != null) parent.removeView(previous);
        float dp = parent.getResources().getDisplayMetrics().density;
        TextView label = new TextView(parent.getContext());
        label.setTag(Notice.class);
        label.setTextColor(parent.getContext().getColor(R.color.page_background));
        label.setBackgroundResource(R.drawable.message_background);
        int h = Math.round(16 * dp), v = Math.round(10 * dp);
        label.setPadding(h, v, h, v);
        label.setGravity(Gravity.CENTER);
        label.setTextSize(15);
        label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        label.setText(message);
        label.setElevation(8 * dp);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        View root = parent.getChildAt(0);
        params.setMargins(h, v, h, root.getPaddingBottom() + Math.round(86 * dp));
        parent.addView(label, params);
        label.setAlpha(0);
        label.setTranslationY(v);
        label.animate().alpha(1).translationY(0).setDuration(180).start();
        int delay = message.length() > 24 ? 3500 : 2000;
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            AccessibilityManager a11y = parent.getContext().getSystemService(AccessibilityManager.class);
            delay = a11y.getRecommendedTimeoutMillis(delay, AccessibilityManager.FLAG_CONTENT_TEXT);
        }
        label.postDelayed(() -> label.animate().alpha(0).translationY(v).setDuration(180)
                .withEndAction(() -> parent.removeView(label)).start(), delay);
    }
}
