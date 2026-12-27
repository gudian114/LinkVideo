package com.linkvideo.parser;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.linkvideo.parser.DownloadQueue.Item;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class DownloadStore extends SQLiteOpenHelper {
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService disk = Executors.newSingleThreadExecutor();

    DownloadStore(Context app) {
        super(app, "downloads.db", null, 1);
        this.app = app;
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE tasks (id TEXT PRIMARY KEY, payload BLOB NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) { }

    void load(Consumer<List<Item>> callback) {
        disk.execute(() -> {
            List<Item> items = new ArrayList<>();
            boolean failed = false;
            try (Cursor rows = getReadableDatabase().rawQuery("SELECT payload FROM tasks ORDER BY rowid", null)) {
                while (rows.moveToNext()) {
                    try {
                        Item item = Item.restore(rows.getBlob(0));
                        if (item.recoverable()) {
                            ResumeFile.restoreCheckpoint(item, directory(item));
                        }
                        items.add(item);
                    } catch (IOException | ClassNotFoundException | RuntimeException badRow) {
                        failed = true;
                    }
                }
            } catch (RuntimeException unavailable) {
                failed = true;
            }
            if (failed) warn();
            main.post(() -> callback.accept(items));
        });
    }

    File directory(Item item) {
        return new File(new File(app.getFilesDir(), "download-parts"), item.id);
    }

    void clearParts(Item item, Consumer<Boolean> callback) {
        disk.execute(() -> {
            try {
                ResumeFile.clearAll(directory(item));
                if (callback != null) main.post(() -> callback.accept(true));
            } catch (IOException error) {
                warn();
                if (callback != null) main.post(() -> callback.accept(false));
            }
        });
    }

    void save(Item item) { save(item, null); }

    void save(Item item, Consumer<Boolean> callback) {
        try {
            // Capture the exact transition before handing it to the serial writer.
            write(item.id, item.encode(), callback);
        } catch (IOException error) {
            warn();
            if (callback != null) main.post(() -> callback.accept(false));
        }
    }

    void saveBatch(List<Item> tasks, Consumer<Boolean> callback) {
        List<ContentValues> rows = new ArrayList<>();
        try {
            for (Item item : tasks) {
                ContentValues row = new ContentValues();
                row.put("id", item.id);
                row.put("payload", item.encode());
                rows.add(row);
            }
        } catch (IOException error) {
            warn();
            main.post(() -> callback.accept(false));
            return;
        }
        disk.execute(() -> {
            try {
                SQLiteDatabase db = getWritableDatabase();
                db.beginTransaction();
                try {
                    for (ContentValues row : rows) {
                        if (db.update("tasks", row, "id=?", new String[]{row.getAsString("id")}) == 0)
                            db.insertOrThrow("tasks", null, row);
                    }
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
                main.post(() -> callback.accept(true));
            } catch (RuntimeException error) {
                warn();
                main.post(() -> callback.accept(false));
            }
        });
    }

    void checkFiles(List<Item> records, java.util.function.Consumer<List<Item>> callback) {
        disk.execute(() -> {
            List<Item> missing = new ArrayList<>();
            for (Item item : records) {
                try (android.os.ParcelFileDescriptor file =
                             app.getContentResolver().openFileDescriptor(android.net.Uri.parse(item.uri), "r")) {
                    if (file != null && file.getStatSize() == 0) missing.add(item);
                } catch (java.io.FileNotFoundException deleted) {
                    missing.add(item);
                } catch (java.io.IOException | RuntimeException unavailable) {
                    // Keep records when storage access is temporarily unavailable.
                }
            }
            main.post(() -> callback.accept(missing));
        });
    }

    void remove(Item item) { write(item.id, null, null); }

    void afterWrites(Runnable callback) {
        disk.execute(() -> main.post(callback));
    }

    private void write(String id, byte[] data, Consumer<Boolean> callback) {
        disk.execute(() -> {
            try {
                SQLiteDatabase db = getWritableDatabase();
                String[] key = {id};
                if (data == null) {
                    db.delete("tasks", "id=?", key);
                    return;
                }
                ContentValues values = new ContentValues();
                values.put("payload", data);
                if (db.update("tasks", values, "id=?", key) == 0) {
                    values.put("id", id);
                    db.insertOrThrow("tasks", null, values);
                }
                if (callback != null) main.post(() -> callback.accept(true));
            } catch (RuntimeException unavailable) {
                warn();
                if (callback != null) main.post(() -> callback.accept(false));
            }
        });
    }

    private void warn() {
        main.post(() -> Toast.makeText(LocalizedActivity.localized(app), R.string.store_error, Toast.LENGTH_LONG).show());
    }
}
