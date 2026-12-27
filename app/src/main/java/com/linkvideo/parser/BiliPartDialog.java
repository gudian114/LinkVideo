package com.linkvideo.parser;

import android.app.Activity;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;

import java.util.function.Consumer;

final class BiliPartDialog {
    private BiliPartDialog() { }

    static Sheet show(Activity activity, BiliParts parts, Consumer<boolean[]> download) {
        boolean[] selected = parts.selection();
        String[] labels = new String[selected.length];
        for (int i = 0; i < labels.length; i++) {
            BiliParts.Part page = parts.pages.get(i);
            String time = page.seconds > 0 ? PreviewTime.formatPart(page.seconds) : "—";
            labels[i] = "P" + page.number + "  ·  " + time + "    " + page.title;
        }
        Sheet dialog = new Sheet(activity, R.string.parts_download);
        ListView list = new ListView(activity);
        list.setVerticalScrollBarEnabled(false);
        list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        list.setAdapter(new ArrayAdapter<>(activity, R.layout.sheet_choice, labels));
        for (int i = 0; i < selected.length; i++) list.setItemChecked(i, selected[i]);
        dialog.scrolling(list);
        LinearLayout actions = new LinearLayout(activity);
        Button all = new Button(activity, null, 0, R.style.ActionText);
        Button save = new Button(activity, null, 0, R.style.Primary);
        save.setText(R.string.parts_download);
        actions.addView(all, new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(save, new LinearLayout.LayoutParams(0, -2, 2));
        LinearLayout panel = (LinearLayout) list.getParent();
        panel.addView(actions, panel.indexOfChild(list) + 1);
        Runnable update = () -> {
            int count = BiliParts.count(selected);
            dialog.heading(activity.getString(R.string.gallery_selected, count, selected.length));
            save.setEnabled(count > 0);
            all.setText(count == selected.length ? R.string.batch_deselect_all : R.string.batch_select_all);
        };
        list.setOnItemClickListener((parent, view, i, id) -> {
            selected[i] = list.isItemChecked(i);
            update.run();
        });
        all.setOnClickListener(v -> {
            boolean select = BiliParts.count(selected) < selected.length;
            for (int i = 0; i < selected.length; i++) {
                selected[i] = select;
                list.setItemChecked(i, select);
            }
            update.run();
        });
        save.setOnClickListener(v -> {
            dialog.dismiss();
            download.accept(selected);
        });
        update.run();
        return dialog.open();
    }
}
