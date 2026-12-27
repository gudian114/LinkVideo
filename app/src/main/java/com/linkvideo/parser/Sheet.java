package com.linkvideo.parser;

import android.app.Activity;
import android.app.Dialog;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Sheet extends Dialog {
    private final Activity host;
    private final LinearLayout body;
    private final Button close;

    Sheet(Activity activity, int title) {
        this(activity, activity.getString(title));
    }

    Sheet(Activity activity, CharSequence title) {
        super(activity, R.style.PanelTheme);
        host = activity;
        setOwnerActivity(activity);
        setContentView(R.layout.sheet);
        position(getWindow());
        setCanceledOnTouchOutside(true);
        body = findViewById(R.id.sheet_body);
        close = findViewById(R.id.sheet_close);
        close.setOnClickListener(v -> cancel());
        heading(title);
    }

    static void position(Window window) {
        window.setGravity(Gravity.BOTTOM);
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        window.setWindowAnimations(R.style.PanelAnimation);
    }

    void heading(CharSequence text) {
        TextView title = findViewById(R.id.sheet_title);
        title.setText(text);
        title.setVisibility(View.VISIBLE);
        getWindow().setTitle(text);
    }

    Sheet note(CharSequence text) {
        TextView note = findViewById(R.id.sheet_note);
        note.setText(text);
        note.setVisibility(View.VISIBLE);
        return this;
    }

    void content(View view) {
        body.addView(view);
    }

    // A list or WebView needs its own scrolling area, independent of the footer.
    void scrolling(View view) {
        View scroll = findViewById(R.id.sheet_scroll);
        LinearLayout panel = (LinearLayout) scroll.getParent();
        int index = panel.indexOfChild(scroll);
        panel.removeView(scroll);
        panel.addView(view, index, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    }

    Sheet closeLabel(int label) {
        close.setText(label);
        return this;
    }

    Button row(CharSequence label) {
        Button button = new Button(host, null, 0, R.style.PanelRow);
        button.setText(label);
        body.addView(button, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        return button;
    }

    Sheet action(int label, Runnable action) {
        return action(host.getText(label), action);
    }

    Sheet action(CharSequence label, Runnable action) {
        bind(row(label), action);
        return this;
    }

    private void bind(Button button, Runnable action) {
        button.setOnClickListener(v -> {
            if (!isShowing()) return;
            dismiss();
            action.run();
        });
    }

    Sheet destructive(int label, Runnable action) {
        Button button = row(host.getText(label));
        button.setTextColor(host.getColor(R.color.error));
        bind(button, action);
        return this;
    }

    Sheet open() {
        if (!host.isFinishing() && !host.isDestroyed()) show();
        return this;
    }
}
