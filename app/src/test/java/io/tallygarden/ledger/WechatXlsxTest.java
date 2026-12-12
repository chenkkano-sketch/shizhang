package io.tallygarden.ledger;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public final class WechatXlsxTest {
    @Test public void resolvesLateSharedStringsAndPreservesRawNumbersAndColumnGaps() throws IOException {
        String rows = "<row r='16'><c r='A16' t='s'><v>1</v></c><c r='C16' t='s'><v>0</v></c></row>"
                + "<row r='19'><c r='A19'><v>46123.67495833333</v></c><c r='B19'/>"
                + "<c r='C19'><v>12.30</v></c><c r='D19' t='s'><v>2</v></c></row>";
        String strings = "<sst><si><r><t>金</t></r><r><t>额(元)</t></r><rPh><t>jin</t></rPh></si>"
                + "<si><t>交易时间</t></si><si><t>012345678901234567890123456789</t></si></sst>";
        List<String[]> result = read(rows, strings, "<workbook><workbookPr date1904='0'/></workbook>");
        assertEquals(2, result.size());
        assertArrayEquals(new String[]{"交易时间", "", "金额(元)"}, result.get(0));
        assertArrayEquals(new String[]{"46123.67495833333", "", "12.30", "012345678901234567890123456789"},
                result.get(1));
    }

    @Test public void readsInlineStringsAndSequentialCellsWithoutReferences() throws IOException {
        String rows = "<row><c t='inlineStr'><is><r><t> A &amp; </t></r><r><t>B</t></r></is></c>"
                + "<c t='str'><v>流水</v></c><c r='AA1'><v>42</v></c></row>";
        String[] row = read(rows, null, null).get(0);
        assertEquals(27, row.length);
        assertEquals(" A & B", row[0]);
        assertEquals("流水", row[1]);
        assertEquals("", row[25]);
        assertEquals("42", row[26]);
    }

    @Test public void rejectsWrongFormatsAndUnusableCellReferences() {
        assertThrows(IOException.class, () -> read(null, null, null));
        assertThrows(IOException.class, () -> read("<row><c t='s'><v>1</v></c></row>", null, null));
        assertThrows(IOException.class, () -> read("<row><c r='ZZ1'/></row>", null, null));
        assertThrows(IOException.class, () -> read("<row><c r='C1'/><c r='B1'/></row>", null, null));
        assertThrows(IOException.class, () -> read("<row/>", null, "<workbook><workbookPr date1904='1'/></workbook>"));
    }

    @Test public void rejectsFormulaResultsAndDocumentTypeDeclarations() {
        assertThrows(IOException.class, () -> read("<row><c><f>1+2</f><v>3</v></c></row>", null, null));
        assertThrows(IOException.class, () -> read("<row/>", "<!DOCTYPE sst [<!ENTITY s 'test'>]>"
                + "<sst><si><t>&s;</t></si></sst>", null));
    }

    private static List<String[]> read(String rows, String strings, String workbook) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer)) {
            if (rows != null) add(zip, "xl/worksheets/sheet1.xml",
                    "<worksheet xmlns='http://schemas.openxmlformats.org/spreadsheetml/2006/main'>"
                    + "<sheetData>" + rows + "</sheetData></worksheet>");
            if (workbook != null) add(zip, "xl/workbook.xml", workbook);
            if (strings != null) add(zip, "xl/sharedStrings.xml", strings);
        }
        List<String[]> result = new ArrayList<>();
        WechatXlsx.read(new ByteArrayInputStream(buffer.toByteArray()), result::add);
        return result;
    }

    private static void add(ZipOutputStream zip, String name, String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(xml.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
