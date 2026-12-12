package io.tallygarden.ledger;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.database.sqlite.SQLiteException;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.MediaStore.Images.Media;

import java.util.function.Consumer;

/** Watches new image metadata while unlocked. Never opens an image stream. */
final class ScreenshotObserver extends ContentObserver {
    private static final Uri IMAGES = Media.EXTERNAL_CONTENT_URI;
    private static final String[] COLUMNS = { Media._ID, Media.DISPLAY_NAME, Media.BUCKET_DISPLAY_NAME,
            Media.DATE_ADDED, Media.DATE_TAKEN };
    private static final String[] PATH_COLUMNS = { Media._ID, Media.DISPLAY_NAME, Media.BUCKET_DISPLAY_NAME,
            Media.DATE_ADDED, Media.DATE_TAKEN, Media.RELATIVE_PATH };
    private static final int[] RETRY_MS = {400, 1000, 2000};
    private final Context context;
    private final ContentResolver resolver;
    private final Handler worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Consumer<Uri> onScreenshot;
    private final long entered = System.currentTimeMillis();
    private final Runnable scan = this::checkLatest;
    private volatile boolean closed;
    private long lastAdded, lastId = -1, generation = -1;
    private int retry;

    ScreenshotObserver(Context context, Handler worker, Consumer<Uri> onScreenshot) {
        super(worker);
        this.context = context;
        this.resolver = context.getContentResolver();
        this.worker = worker;
        this.onScreenshot = onScreenshot;
        resolver.registerContentObserver(IMAGES, true, this);
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                resolver.registerContentObserver(Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), true, this);
            } catch (SecurityException | IllegalArgumentException unsupported) {
                // The merged external collection is still registered.
            }
        }
        if (Build.VERSION.SDK_INT >= 30) worker.post(this::checkGeneration);
    }

    // Some providers skip the image notification. Check only a change counter while
    // the screen is unlocked, querying recent rows only when the media library changes.
    private void checkGeneration() {
        if (closed || Build.VERSION.SDK_INT < 30) return;
        try {
            long current = MediaStore.getGeneration(context, MediaStore.VOLUME_EXTERNAL_PRIMARY);
            if (generation >= 0 && generation != current) onChange(false);
            generation = current;
        } catch (SecurityException | IllegalArgumentException | IllegalStateException | UnsupportedOperationException ignored) {
            return; // Image callbacks still work if this provider lacks a generation counter.
        }
        if (!closed) worker.postDelayed(this::checkGeneration, 3500);
    }

    @Override public void onChange(boolean selfChange) {
        if (closed) return;
        retry = 0;
        worker.removeCallbacks(scan);
        worker.postDelayed(scan, 130);
    }

    private void checkLatest() {
        if (closed) return;
        long now = System.currentTimeMillis();
        long since = Math.max(entered, now - ScreenshotRules.MAX_AGE_MS);
        String selection = Media.DATE_ADDED + " >= ? AND " + Media.SIZE + " > 0";
        boolean scoped = Build.VERSION.SDK_INT >= 29;
        if (scoped) selection += " AND " + Media.IS_PENDING + " = 0";
        try (Cursor cursor = resolver.query(IMAGES, scoped ? PATH_COLUMNS : COLUMNS, selection,
                new String[]{String.valueOf(since / 1000)}, Media.DATE_ADDED + " DESC, " + Media._ID + " DESC")) {
            while (!closed && cursor != null && cursor.moveToNext()) {
                long id = cursor.getLong(0);
                long added = cursor.getLong(3);
                // Deleting the latest screenshot must not offer a previous one again.
                if (added < lastAdded || (added == lastAdded && id <= lastId)) break;
                if (!ScreenshotRules.matches(cursor.getString(1), cursor.getString(2),
                        scoped ? cursor.getString(5) : null, added, cursor.getLong(4), entered, now)) continue;
                lastAdded = added;
                lastId = id;
                main.post(() -> {
                    if (!closed) onScreenshot.accept(ContentUris.withAppendedId(IMAGES, id));
                });
                return;
            }
        } catch (SecurityException | IllegalArgumentException | SQLiteException | IllegalStateException ignored) {
            return;
        }
        // The first notification may precede both the write and IS_PENDING being cleared.
        if (!closed && retry < RETRY_MS.length) worker.postDelayed(scan, RETRY_MS[retry++]);
    }

    void close() {
        closed = true;
        worker.removeCallbacksAndMessages(null);
        resolver.unregisterContentObserver(this);
    }
}
