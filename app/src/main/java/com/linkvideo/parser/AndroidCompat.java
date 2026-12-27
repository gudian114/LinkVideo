package com.linkvideo.parser;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;

import androidx.core.content.IntentCompat;
import androidx.core.graphics.Insets;
import androidx.core.os.BundleCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import java.io.Serializable;

final class AndroidCompat {
    private AndroidCompat() { }

    static void applyWindowInsets(Activity activity, int rootId) {
        boolean home = rootId == R.id.root;
        boolean includeKeyboard = home;
        Window window = activity.getWindow();
        View root = activity.findViewById(rootId);
        // Android 8–10 previously used edge-to-edge only on the home screen.
        if (Build.VERSION.SDK_INT < 35 && (home || Build.VERSION.SDK_INT >= 30)) {
            WindowCompat.setDecorFitsSystemWindows(window, false);
        }
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, root);
        boolean light = root.getResources().getBoolean(R.bool.light_bars);
        controller.setAppearanceLightStatusBars(light);
        controller.setAppearanceLightNavigationBars(light);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            int types = WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout();
            if (includeKeyboard) types |= WindowInsetsCompat.Type.ime();
            Insets safe = insets.getInsets(types);
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            if (home) ((MainActivity) activity).onKeyboard(insets.isVisible(WindowInsetsCompat.Type.ime()));
            return insets;
        });
        root.requestApplyInsets();
    }

    static <T extends Serializable> T serializableExtra(Intent intent, String key, Class<T> type) {
        return intent == null ? null : IntentCompat.getSerializableExtra(intent, key, type);
    }

    static <T extends Serializable> T serializable(Bundle bundle, String key, Class<T> type) {
        return bundle == null ? null : BundleCompat.getSerializable(bundle, key, type);
    }

    static Intent confirmationIntent(Intent source) {
        return IntentCompat.getParcelableExtra(source, Intent.EXTRA_INTENT, Intent.class);
    }
}
