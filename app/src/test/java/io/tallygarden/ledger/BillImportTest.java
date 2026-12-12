package io.tallygarden.ledger;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static io.tallygarden.ledger.BillImport.Source.ALIPAY;
import static io.tallygarden.ledger.BillImport.Source.WECHAT;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class BillImportTest {
    private static final String WX_HEADER = "交易单号|收/支|金额（元）|交易时间|交易类型|当前状态|交易对方|支付方式|商品|商户单号|备注";
    private static final String PAYMENT = "000001|支出|12.30|46023.50001157407|商户消费|已全额退款|春风面馆|零钱|早餐|M01|堂食";
    private static final String BOOK_HEADER = "记录时间,分类,收支类型,金额,备注,账户,来源,标签,\r\n";
    private static final String ALIPAY_HEADER = "交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注\n";

    @Test public void wechatFindsReorderedColumnsAndKeepsBothSidesOfRefund() throws IOException {
        BillImport bill = BillImport.read(WECHAT, xlsx("微信支付账单明细", "共2笔记录", WX_HEADER,
                "000002|收入|￥12.30|2026-01-02 09:10:11|商户消费-退款|退款成功|春风面馆|零钱|早餐|M01|/",
                PAYMENT), Collections.emptySet());
        assertEquals(2, bill.rows.size());
        assertEquals(LocalDate.of(2026, 1, 1), bill.first);
        assertEquals(LocalDate.of(2026, 1, 2), bill.last);
        assertEquals(1, bill.expenseCount);
        assertEquals(1, bill.incomeCount);
        assertEquals(1230L, bill.expenseCents);
        assertEquals(1230L, bill.incomeCents);
        assertEquals(Integer.valueOf(2), bill.methods.get("零钱"));
        BillImport.Row refund = bill.rows.get(0), purchase = bill.rows.get(1);
        assertEquals("refund", refund.categoryId);
        assertEquals(1230L, refund.cents);
        assertEquals(-1230L, purchase.cents);
        assertEquals(LocalDateTime.of(2026, 1, 1, 12, 0, 1), purchase.time);
        assertEquals("春风面馆", purchase.merchant);
        assertTrue(purchase.remark.contains("堂食"));
    }

    @Test public void wechatExcludesExistingAndRepeatedOrdersFromTotals() throws IOException {
        BillImport first = BillImport.read(WECHAT, xlsx(WX_HEADER, PAYMENT), Collections.emptySet());
        String another = PAYMENT.replace("000001", "000003");
        BillImport next = BillImport.read(WECHAT, xlsx(WX_HEADER, PAYMENT.replace("已全额退款", "支付成功"),
                another, another), Collections.singleton(first.rows.get(0).key));
        assertEquals(2, next.duplicates);
        assertEquals(1, next.rows.size());
        assertEquals(1230L, next.expenseCents);
        assertEquals(Integer.valueOf(1), next.methods.get("零钱"));
    }

    @Test public void wechatCountsSkippedRowsWithoutLosingValidOnes() throws IOException {
        BillImport bill = BillImport.read(WECHAT, xlsx(WX_HEADER, PAYMENT,
                "001|中性|100|46023|零钱提现|提现成功|银行",
                "002|支出|100|46023|商户消费|支付失败|商店",
                "003|支出|1.234|46023|商户消费|支付成功|商店",
                "004|收入|1|2026-02-30 11:00:00|转账|已收款|小林"), Collections.emptySet());
        assertEquals(1, bill.neutral);
        assertEquals(1, bill.unfinished);
        assertEquals(2, bill.invalid);
        assertEquals(1, bill.rows.size());
        assertEquals(1230L, bill.expenseCents);
        assertEquals(0L, bill.incomeCents);
    }

    @Test public void alipayGbkBookDistinguishesDifferentRemarksWithoutOrderNumbers() throws IOException {
        String row = "2026-01-01 10:00:00,餐饮,支出,5.01,早餐,余额,支付宝,,\r\n";
        byte[] csv = (BOOK_HEADER + row + row.replace("早餐", "豆浆") + row
                + "2026-01-01 12:00:00,转账,不计收支,100,提现,余额,支付宝,,").getBytes("GBK");
        BillImport bill = BillImport.read(ALIPAY, new ByteArrayInputStream(csv), Collections.emptySet());
        assertEquals(2, bill.rows.size());
        assertEquals("food", bill.rows.get(0).categoryId);
        assertTrue(bill.rows.get(1).remark.contains("豆浆"));
        assertEquals(1002L, bill.expenseCents);
        assertEquals(1, bill.duplicates);
        assertEquals(1, bill.neutral);
        BillImport repeat = BillImport.read(ALIPAY, new ByteArrayInputStream(csv),
                Collections.singleton(bill.rows.get(0).key));
        assertEquals(1, repeat.rows.size());
        assertEquals(2, repeat.duplicates);
    }

    @Test public void alipayUtf8StatementUsesOrderNumbersAndParsesQuotedFields() throws IOException {
        BillImport wechat = BillImport.read(WECHAT, xlsx(WX_HEADER, PAYMENT), Collections.emptySet());
        String row = "2026-01-02 09:08:07,日用百货,\"商店,A\",/,纸巾,支出,9.99,花呗,交易成功,000001\t,B01,\n";
        String csv = "\ufeff支付宝交易明细\n" + ALIPAY_HEADER + row + row.replace("纸巾", "纸巾一包")
                + "2026-01-02 10:00:00,转账,小林,/,转账,收入,42,余额,交易成功,1234567891,B02,";
        BillImport bill = BillImport.read(ALIPAY, new ByteArrayInputStream(csv.getBytes(UTF_8)),
                Collections.singleton(wechat.rows.get(0).key));
        assertEquals(1, bill.duplicates);
        assertEquals(999L, bill.expenseCents);
        assertEquals(4200L, bill.incomeCents);
        assertEquals("商店,A", bill.rows.get(0).merchant);
        assertEquals("花呗", bill.rows.get(0).method);
    }

    @Test public void rejectsUnrelatedTables() {
        assertThrows(IOException.class, () -> BillImport.read(WECHAT, xlsx("商品|金额"), Collections.emptySet()));
        assertThrows(IOException.class, () -> BillImport.read(ALIPAY,
                new ByteArrayInputStream("商品,金额\n早餐,2".getBytes(UTF_8)), Collections.emptySet()));
    }

    private static ByteArrayInputStream xlsx(String... rows) throws IOException {
        StringBuilder xml = new StringBuilder("<worksheet><sheetData>");
        for (String row : rows) {
            xml.append("<row>");
            for (String cell : row.split("\\|", -1)) {
                xml.append(cell.matches("[0-9]+\\.[0-9]+") ? "<c>" : "<c t='str'>");
                xml.append("<v>").append(cell).append("</v></c>");
            }
            xml.append("</row>");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("xl/worksheets/sheet1.xml"));
            zip.write(xml.append("</sheetData></worksheet>").toString().getBytes(UTF_8));
        }
        return new ByteArrayInputStream(bytes.toByteArray());
    }
}
