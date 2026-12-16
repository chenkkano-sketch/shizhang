package io.tallygarden.ledger;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Worker-thread OCR shared by opt-in screenshot recognition and window captures. */
final class AutoBillOcr {
    private AutoBillOcr() {}

    static final class Reading {
        final String text;
        final boolean restoredDecimal;

        Reading(String text, boolean restoredDecimal) {
            this.text = text;
            this.restoredDecimal = restoredDecimal;
        }
    }

    static Reading recognize(Context context, Uri screenshot) throws IOException {
        if (screenshot == null || !ContentResolver.SCHEME_CONTENT.equals(screenshot.getScheme())
                || !MediaStore.AUTHORITY.equals(screenshot.getAuthority())) throw new IOException("无效的截图");
        return recognize(decode(context.getContentResolver(), screenshot));
    }

    // Takes ownership of a mutable, upright bitmap. Window captures are already in
    // window coordinates, so applying the device's display rotation would rotate them twice.
    static Reading recognize(Bitmap bitmap) throws IOException {
        Task<Text> task = null;
        try (TextRecognizer recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build())) {
            normalizeBackground(bitmap);
            task = recognizer.process(InputImage.fromBitmap(bitmap, 0));
            return readingOrder(Tasks.await(task, 20, TimeUnit.SECONDS), bitmap, recognizer);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("识别已取消", error);
        } catch (ExecutionException | TimeoutException | RuntimeException error) {
            throw new IOException("无法识别截图", error);
        } finally {
            // Keep pixels for the price check. An interrupted wait does not stop
            // ML Kit from reading the bitmap, so defer recycling only in that case.
            if (task == null || task.isComplete()) bitmap.recycle();
            else task.addOnCompleteListener(Runnable::run, ignored -> bitmap.recycle());
        }
    }

    private static Bitmap decode(ContentResolver resolver, Uri screenshot) throws IOException {
        try (ParcelFileDescriptor file = resolver.openFileDescriptor(screenshot, "r")) {
            if (file == null) throw new IOException("无法打开截图");
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFileDescriptor(file.getFileDescriptor(), null, options);
            long width = options.outWidth, height = options.outHeight;
            options.inSampleSize = 1;
            while (width * height > 5_000_000 || Math.max(width, height) > 8192) {
                options.inSampleSize *= 2;
                width = (width + 1) / 2;
                height = (height + 1) / 2;
            }
            if (Math.min(width, height) < 32) throw new IOException("截图尺寸不适合识别");
            options.inJustDecodeBounds = false;
            options.inMutable = true;
            Bitmap bitmap = BitmapFactory.decodeFileDescriptor(file.getFileDescriptor(), null, options);
            if (bitmap == null) throw new IOException("无法读取截图");
            return bitmap;
        }
    }

    // Invert dark pages a row at a time to avoid a second full-size bitmap.
    private static void normalizeBackground(Bitmap bitmap) {
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        int dark = 0;
        for (int y = 1; y <= 10; y++) {
            for (int x = 1; x <= 10; x++) {
                if (Color.luminance(bitmap.getPixel(width * x / 11, height * y / 11)) < .14f) dark++;
            }
        }
        if (dark < 60) return;
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1);
            for (int x = 0; x < width; x++) row[x] ^= 0x00ffffff;
            bitmap.setPixels(row, 0, width, 0, y, width, 1);
        }
    }

    // Receipts often put labels and values in separate text blocks (columns).
    private static Reading readingOrder(Text text, Bitmap bitmap, TextRecognizer recognizer) {
        List<Text.Line> lines = new ArrayList<>();
        for (Text.TextBlock block : text.getTextBlocks()) {
            for (Text.Line line : block.getLines()) {
                if (line.getBoundingBox() == null) return new Reading(text.getText(), false);
                lines.add(line);
            }
        }
        lines.sort(Comparator.comparingInt(line -> line.getBoundingBox().centerY()));
        StringBuilder result = new StringBuilder();
        String previous = "";
        boolean restored = false, checkedTotal = false;
        int start = 0;
        while (start < lines.size()) {
            Rect first = lines.get(start).getBoundingBox();
            int end = start + 1;
            while (end < lines.size()) {
                Rect next = lines.get(end).getBoundingBox();
                int overlap = Math.min(first.bottom, next.bottom) - Math.max(first.top, next.top);
                if (overlap * 2 < Math.min(first.height(), next.height())) break;
                end++;
            }
            List<Text.Line> row = lines.subList(start, end);
            row.sort(Comparator.comparingInt(line -> line.getBoundingBox().left));
            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < row.size(); i++) {
                if (i > 0) joined.append(' ');
                joined.append(row.get(i).getText());
            }
            String raw = joined.toString();
            int last = row.size() - 1;
            // The disclosure arrow following a JD total can form a separate text block.
            if (last > 0 && row.get(last).getText().trim().matches("[>›»〉》]")) last--;
            Rect anchor = row.get(last).getBoundingBox();
            String checked = checkPrice(bitmap, anchor, previous, raw);
            if (!checkedTotal && (raw.contains("计") || previous.contains("计"))) {
                String label = previous.matches(".*合\\s*计[：: ¥￥]*") ? "合计" : "";
                String price = JdOrder.amount(label + checked);
                if (price.matches("\\d{1,6}\\.\\d{2}")) {
                    checkedTotal = true;
                    checked = checkTotal(bitmap, anchor, result, label + checked, price.indexOf('.'), recognizer);
                    if (checked.isEmpty()) return new Reading("", true);
                    checked = checked.substring(label.length());
                }
            }
            restored |= !raw.equals(checked);
            if (result.length() > 0) result.append('\n');
            result.append(checked);
            previous = checked;
            start = end;
        }
        return new Reading(result.toString(), restored);
    }

    // The first large digit sometimes gets merged with the small ¥. Include ink
    // outside the reported bounding box, and retry just the number, once.
    private static String checkTotal(Bitmap bitmap, Rect last, StringBuilder history, String row,
                                     int digits, TextRecognizer recognizer) {
        int h = last.height();
        if (h < 12 || h > 160) return row;
        int left = Math.max(0, last.right - h * (digits + 8));
        int top = Math.max(0, last.top - h * 2 / 3);
        int width = Math.min(bitmap.getWidth(), last.right + h / 2) - left;
        int height = Math.min(bitmap.getHeight(), last.bottom + h / 3) - top;
        if (width <= 0 || height <= 0 || width * height > 260_000) return row;
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, left, top, width, height);
        ReceiptDecimal.Ink box = ReceiptDecimal.totalBox(pixels, width, height);
        if (box == null || box.wholeDigits != digits + 1) return row;
        Rect src = new Rect(left + box.left, top + box.top, left + box.right + 1, top + box.bottom + 1);
        int w = Math.max(1, src.width() * 80 / src.height());
        Bitmap number = Bitmap.createBitmap(w + 48, 128, Bitmap.Config.ARGB_8888);
        Task<Text> task = null;
        String isolated = "";
        try {
            Canvas canvas = new Canvas(number);
            canvas.drawColor(Color.WHITE);
            canvas.drawBitmap(bitmap, src, new Rect(24, 24, 24 + w, 104), new Paint(Paint.FILTER_BITMAP_FLAG));
            task = recognizer.process(InputImage.fromBitmap(number, 0));
            isolated = Tasks.await(task, 3, TimeUnit.SECONDS).getText();
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            return "";
        } catch (ExecutionException | TimeoutException | RuntimeException unavailable) {
            // Independent item evidence may still confirm the digit count.
        } finally {
            if (task == null || task.isComplete()) number.recycle();
            else task.addOnCompleteListener(Runnable::run, ignored -> number.recycle());
        }
        return JdOrder.verify(history.toString(), row, box.wholeDigits, isolated);
    }

    // A line may contain the discount as well. Anchor at the right of the last
    // block and inspect only enough pixels for the final price, never the whole row.
    static String checkPrice(Bitmap bitmap, Rect last, String previous, String row) {
        String digits = ReceiptDecimal.digits(previous, row);
        int height = last.height();
        if (digits.isEmpty() || height < 10 || height > 150) return row;
        int x = Math.max(0, last.right - height * (digits.length() + 1));
        int y = Math.max(0, last.top - height / 5);
        int w = Math.min(bitmap.getWidth(), last.right + Math.max(2, height / 10)) - x;
        int h = Math.min(bitmap.getHeight(), last.bottom + height / 5) - y;
        if (w <= 0 || h <= 0 || w * h > 180_000) return row;
        int[] pixels = new int[w * h];
        bitmap.getPixels(pixels, 0, w, x, y, w, h);
        return ReceiptDecimal.insert(row, digits, ReceiptDecimal.places(pixels, w, h, digits.length()));
    }
}
