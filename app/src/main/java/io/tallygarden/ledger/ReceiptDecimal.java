package io.tallygarden.ledger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Check the ink of a right-aligned paid total when OCR returned only digits. */
final class ReceiptDecimal {
    private ReceiptDecimal() {}

    private static final Pattern PAID = Pattern.compile(
            "(?:实\\s*付(?:\\s*款|\\s*金\\s*额)?|实际支付(?:金额)?|实际付款|支付金额|付款金额|交易金额)"
            + "[\\s:：]*[¥￥Yy]?\\s*([0-9０-９](?:[ \\u00a0]*[0-9０-９]){1,8}) *$");

    static String digits(String previous, String row) {
        if (row.length() > 512) return "";
        // Only the label (not an earlier price) may be on the preceding line.
        String tail = previous.substring(Math.max(0, previous.length() - 16));
        Matcher m = PAID.matcher(tail + "\n" + row);
        if (!m.find() || m.start(1) <= tail.length()) return "";
        return m.group(1).replace(" ", "").replace("\u00a0", "");
    }

    static String insert(String row, String digits, int places) {
        if (places <= 0 || places > 2 || places >= digits.length()) return row;
        int start = row.length() - 1;
        while (start >= 0 && (Character.isDigit(row.charAt(start)) || Character.isSpaceChar(row.charAt(start)))) start--;
        int point = digits.length() - places;
        return row.substring(0, start + 1) + digits.substring(0, point) + "." + digits.substring(point);
    }

    // Takes ownership of this small scratch buffer. A zero result leaves the price
    // untouched. Never divide by ten based on the amount or the type of merchant.
    static int places(int[] pixels, int width, int height, int digits) {
        if (digits < 2 || digits > 9 || width < 8 || height < 10 || pixels.length != width * height) return 0;
        for (int i = 0; i < pixels.length; i++) {
            int c = pixels[i];
            int light = 3 * ((c >> 16) & 255) + 6 * ((c >> 8) & 255) + (c & 255);
            pixels[i] = light < 1440 ? 1 : 0;
        }
        // A 7 can overhang the decimal. Connected components separate the two
        // even when there is no blank column between them.
        int[] queue = new int[pixels.length];
        List<Ink> parts = new ArrayList<>();
        for (int i = 0; i < pixels.length; i++) {
            if (pixels[i] == 0) continue;
            Ink ink = new Ink();
            int size = 1;
            pixels[i] = 0;
            queue[0] = i;
            for (int head = 0; head < size; head++) {
                int x = queue[head] % width, y = queue[head] / width;
                ink.add(x, y);
                for (int r = Math.max(0, y - 1); r <= Math.min(height - 1, y + 1); r++) {
                    for (int col = Math.max(0, x - 1); col <= Math.min(width - 1, x + 1); col++) {
                        int next = r * width + col;
                        if (pixels[next] != 0) {
                            pixels[next] = 0;
                            queue[size++] = next;
                        }
                    }
                }
            }
            if (size >= 3) parts.add(ink);
            if (parts.size() > 96) return 0;
        }
        parts.sort(Comparator.comparingInt(Ink::center));
        Ink[] numbers = new Ink[digits];
        int count = 0;
        for (int i = parts.size() - 1; i >= 0 && count < digits; i--) {
            Ink p = parts.get(i);
            if (p.height() < Math.max(10, height / 3)) continue;
            if (p.width() > p.height() || p.width() * 7 < p.height()) return 0;
            numbers[count++] = p;
        }
        if (count != digits || width - numbers[0].right > numbers[0].height()) return 0;
        int h = numbers[0].height();
        int found = 0;
        for (int i = 1; i < digits; i++) {
            Ink left = numbers[i], right = numbers[i - 1];
            int gap = right.center() - left.center();
            if (Math.abs(left.height() - h) * 4 > h || Math.abs(left.bottom - numbers[0].bottom) * 5 > h
                    || gap * 4 < h || gap > h * 1.45f) return 0;
            for (Ink dot : parts) {
                if (dot.center() <= left.center() || dot.center() >= right.center()) continue;
                if (dot.isPoint(h, (left.bottom + right.bottom) / 2)) {
                    if (i > 2 || found != 0) return 0;
                    found = i;
                }
            }
        }
        return found;
    }

    private static final class Ink {
        int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE, right, bottom, area;

        void add(int x, int y) {
            left = Math.min(x, left);
            top = Math.min(y, top);
            right = Math.max(x, right);
            bottom = Math.max(y, bottom);
            area++;
        }

        int center() { return (left + right) / 2; }
        int width() { return right - left + 1; }
        int height() { return bottom - top + 1; }

        boolean isPoint(int digitHeight, int baseline) {
            int w = width(), h = height();
            return Math.min(w, h) >= Math.max(2, digitHeight * .08f) && Math.max(w, h) <= digitHeight * .29f
                    && Math.min(w, h) * 1.5f >= Math.max(w, h) && area * 2 >= w * h
                    && Math.abs(bottom - baseline) <= digitHeight * .11f && top >= baseline - digitHeight * .32f;
        }
    }
}
