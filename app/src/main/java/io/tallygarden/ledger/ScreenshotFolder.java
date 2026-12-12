package io.tallygarden.ledger;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.MediaStore.Images.Media;
import android.widget.Toast;

import java.io.FileNotFoundException;

/** The user selects a local screenshot directory once. Never list or sweep the directory. */
final class ScreenshotFolder {
    static final int REQUEST = 416;
    private static final String KEY = "screenshot_folder";
    private static final String STORAGE = "com.android.externalstorage.documents";
    private static final int GRANT = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

    private ScreenshotFolder() {}

    static void choose(Activity host) {
        String initial = StabilitySettings.isXiaomi() ? "primary:DCIM/Screenshots" : "primary:Pictures/Screenshots";
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(GRANT | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
                .putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(STORAGE, initial));
        try {
            host.startActivityForResult(picker, REQUEST);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(host, "无法打开系统文件夹选择器，截图将保留", Toast.LENGTH_LONG).show();
        }
    }

    static void authorize(Activity host, Uri tree) {
        if (tree == null || !STORAGE.equals(tree.getAuthority()) || !DocumentsContract.isTreeUri(tree)
                || !ScreenshotCleanup.validFolder(DocumentsContract.getTreeDocumentId(tree))) {
            Toast.makeText(host, "请选择本机的 Screenshots 或截屏文件夹", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            host.getContentResolver().takePersistableUriPermission(tree, GRANT);
            AutoBooking.preferences(host).edit().putString(KEY, tree.toString()).apply();
        } catch (SecurityException | IllegalArgumentException denied) {
            Toast.makeText(host, "未获得截屏文件夹的读写权限，截图将保留", Toast.LENGTH_LONG).show();
        }
    }

    static Uri selected(Context context) {
        String saved = AutoBooking.preferences(context).getString(KEY, null);
        if (saved == null) return null;
        try {
            for (UriPermission grant : context.getContentResolver().getPersistedUriPermissions()) {
                if (grant.isReadPermission() && grant.isWritePermission() && saved.equals(grant.getUri().toString())) {
                    return grant.getUri();
                }
            }
        } catch (SecurityException unavailable) {
            // Recognition still works when the separate directory permission is unavailable.
        }
        return null;
    }

    static void disable(Activity host) {
        String saved = AutoBooking.preferences(host).getString(KEY, null);
        AutoBooking.preferences(host).edit().remove(KEY).apply();
        if (saved != null) {
            try {
                host.getContentResolver().releasePersistableUriPermission(Uri.parse(saved), GRANT);
            } catch (SecurityException ignored) {
                // The system may already have revoked the permission.
            }
        }
    }

    // Runs on the OCR worker. Convert only the accepted row, never the most recent image.
    static ScreenshotCleanup identify(Context context, Uri image) {
        return identify(context, image, selected(context));
    }

    private static ScreenshotCleanup identify(Context context, Uri image, Uri tree) {
        if (tree == null || image == null) return null;
        try {
            String folder = DocumentsContract.getTreeDocumentId(tree);
            String[] columns = Build.VERSION.SDK_INT >= 29
                    ? new String[]{Media.SIZE, Media.DATE_MODIFIED, Media.VOLUME_NAME, Media.RELATIVE_PATH, Media.DISPLAY_NAME}
                    : new String[]{Media.SIZE, Media.DATE_MODIFIED};
            try (Cursor row = context.getContentResolver().query(image, columns, null, null, null)) {
                if (row == null || !row.moveToFirst()) return null;
                String document;
                if (Build.VERSION.SDK_INT >= 29) {
                    String volume = row.getString(2);
                    if (MediaStore.VOLUME_EXTERNAL_PRIMARY.equals(volume)) volume = "primary";
                    String path = row.getString(3);
                    String name = row.getString(4);
                    if (path == null || name == null || name.contains("/") || !path.endsWith("/")) return null;
                    document = volume + ":" + path + name;
                } else {
                    Uri original = MediaStore.getDocumentUri(context, image);
                    if (original == null || !STORAGE.equals(original.getAuthority())) return null;
                    document = DocumentsContract.getDocumentId(original);
                }
                if (!ScreenshotCleanup.directChild(folder, document)) return null;
                return new ScreenshotCleanup(ContentUris.parseId(image), document, row.getLong(0), row.getLong(1));
            }
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    static void deleteUnchanged(Context context, ScreenshotCleanup original) {
        try {
            Uri tree = selected(context);
            Uri image = ScreenshotObserver.imageUri(original.imageId);
            if (!original.unchanged(identify(context, image, tree))) return;
            Uri target = DocumentsContract.buildDocumentUriUsingTree(tree, original.documentId);
            DocumentsContract.deleteDocument(context.getContentResolver(), target);
        } catch (FileNotFoundException | RuntimeException unavailable) {
            // Deletion is optional. Never repeat it against another row or undo the transaction.
        }
    }
}
