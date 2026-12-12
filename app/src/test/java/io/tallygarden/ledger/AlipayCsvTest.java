package io.tallygarden.ledger;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public final class AlipayCsvTest {
    @Test public void readsGbkPreambleWithoutDroppingWhitespaceOrTrailingFields() throws IOException {
        String csv = "支付宝交易明细\r\n\r\n交易时间,交易订单号,商品说明,备注,\r\n"
                + "2026-12-12 11:32:01,0012345678901234567890\t,午餐, ,";
        List<String[]> rows = read(csv.getBytes("GBK"));
        assertEquals(4, rows.size());
        assertArrayEquals(new String[]{"支付宝交易明细"}, rows.get(0));
        assertArrayEquals(new String[]{""}, rows.get(1));
        assertArrayEquals(new String[]{"交易时间", "交易订单号", "商品说明", "备注", ""}, rows.get(2));
        assertArrayEquals(new String[]{"2026-12-12 11:32:01", "0012345678901234567890\t", "午餐", " ", ""}, rows.get(3));
    }

    @Test public void readsQuotedFieldsAndEmbeddedLineBreaks() throws IOException {
        String csv = "\ufeff\"商品说明\",备注\n\"双人餐,含\"\"茶饮\"\"\",\"一\r\n二\n三\"\r\n,\"\"\n";
        List<String[]> rows = read(csv.getBytes(StandardCharsets.UTF_8));
        assertEquals(3, rows.size());
        assertArrayEquals(new String[]{"商品说明", "备注"}, rows.get(0));
        assertArrayEquals(new String[]{"双人餐,含\"茶饮\"", "一\r\n二\n三"}, rows.get(1));
        assertArrayEquals(new String[]{"", ""}, rows.get(2));
    }

    @Test public void supportsUtf8AndGb18030WithoutBom() throws IOException {
        String csv = "交易对方,小店🍵\n\"\"";
        for (String charset : new String[]{"UTF-8", "GB18030"}) {
            List<String[]> rows = read(csv.getBytes(charset));
            assertArrayEquals(new String[]{"交易对方", "小店🍵"}, rows.get(0));
            assertArrayEquals(new String[]{""}, rows.get(1));
        }
        assertEquals(0, read(new byte[0]).size());
    }

    @Test public void rejectsTruncatedOrConflictingEncodings() {
        assertThrows(IOException.class, () -> read(new byte[]{(byte) 0x81}));
        assertThrows(IOException.class, () -> read(new byte[]{(byte) 0xef, (byte) 0xbb, (byte) 0xbf,
                (byte) 0xb0, (byte) 0xa1}));
    }

    @Test public void rejectsMalformedOrExcessivelyLargeFields() {
        for (String csv : new String[]{"a,\"b", "a\"b,c", "\"a\"b,c", "a,\0", String.join("", Collections.nCopies(65, ",")),
                String.join("", Collections.nCopies(4097, "x"))}) {
            assertThrows(IOException.class, () -> read(csv.getBytes(StandardCharsets.UTF_8)));
        }
    }

    private static List<String[]> read(byte[] bytes) throws IOException {
        List<String[]> rows = new ArrayList<>();
        AlipayCsv.read(new ByteArrayInputStream(bytes), rows::add);
        return rows;
    }
}
