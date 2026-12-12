package io.tallygarden.ledger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Reads Alipay CSV records, including the summary lines preceding the header. */
final class AlipayCsv {
    private static final int MAX_BYTES = 8 * 1024 * 1024;

    private AlipayCsv() {}

    static void read(InputStream input, Consumer<String[]> consumer) throws IOException {
        CharBuffer text = decode(input);
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false, closed = false;
        int rows = 0;
        for (int i = 0; i <= text.length(); i++) {
            // A file may end without a line break, including directly after a comma.
            boolean end = i == text.length();
            if (end && !quoted && !closed && field.length() == 0 && row.isEmpty()) break;
            char c = end ? '\n' : text.charAt(i);
            if (c == '\0') throw new BillImport.InvalidFile("请选择支付宝导出的 CSV 账单");
            if (quoted) {
                if (end) throw new BillImport.InvalidFile("支付宝账单的引号未闭合");
                if (c != '"') {
                    field.append(c);
                } else if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else {
                    quoted = false;
                    closed = true;
                }
            } else if (c == ',' || c == '\r' || c == '\n') {
                if (row.size() >= 64) throw new BillImport.InvalidFile("支付宝账单列数过多");
                row.add(field.toString());
                field.setLength(0);
                closed = false;
                if (c != ',') {
                    if (++rows > 30_000) throw new BillImport.InvalidFile("账单行数过多，请分段导出");
                    consumer.accept(row.toArray(new String[0]));
                    row.clear();
                    if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                }
            } else if (closed || c == '"' && field.length() != 0) {
                throw new BillImport.InvalidFile("支付宝账单的引号格式有误");
            } else if (c == '"') {
                quoted = true;
            } else {
                field.append(c);
            }
            if (field.length() > 4096) throw new BillImport.InvalidFile("支付宝账单的单元格内容过长");
        }
    }

    private static CharBuffer decode(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (count > MAX_BYTES - output.size()) throw new BillImport.InvalidFile("账单超过 8 MB，请分段导出");
            output.write(buffer, 0, count);
        }
        byte[] bytes = output.toByteArray();
        boolean bom = bytes.length >= 3 && bytes[0] == (byte) 0xef && bytes[1] == (byte) 0xbb
                && bytes[2] == (byte) 0xbf;
        // Decode strictly before delivering any rows. A UTF-8 BOM rules out the GBK fallback.
        try {
            try {
                int start = bom ? 3 : 0;
                return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, start, bytes.length - start));
            } catch (CharacterCodingException e) {
                if (bom) throw e;
                return Charset.forName("GB18030").newDecoder().decode(ByteBuffer.wrap(bytes));
            }
        } catch (CharacterCodingException e) {
            throw new BillImport.InvalidFile("无法识别支付宝账单编码，请使用原始 CSV 文件", e);
        }
    }
}
