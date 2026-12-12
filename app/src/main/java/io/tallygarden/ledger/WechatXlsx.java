package io.tallygarden.ledger;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.DefaultHandler2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;

/** Reads raw cells from WeChat's single-sheet export. Numeric dates stay in Excel serial form. */
final class WechatXlsx extends DefaultHandler2 {
    private static final String SHEET = "xl/worksheets/sheet1.xml";
    private static final String STRINGS = "xl/sharedStrings.xml";
    private static final String WORKBOOK = "xl/workbook.xml";
    private static final int MB = 1024 * 1024;
    private static final int MAX_COLUMNS = 64;

    private final Consumer<String[]> consumer;
    private final List<String> strings = new ArrayList<>();
    private final StringBuilder text = new StringBuilder();
    private String[] row;
    private String root, cellType;
    private boolean collecting, phonetic;
    private int width, rows, depth, characters;

    private WechatXlsx(Consumer<String[]> consumer) {
        this.consumer = consumer;
    }

    static void read(InputStream input, Consumer<String[]> consumer) throws IOException {
        WechatXlsx handler = new WechatXlsx(consumer);
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes(input, 8 * MB)))) {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            XMLReader xml = factory.newSAXParser().getXMLReader();
            xml.setContentHandler(handler);
            xml.setErrorHandler(handler);
            xml.setProperty("http://xml.org/sax/properties/lexical-handler", handler);

            // WeChat often puts the shared strings and workbook settings after the worksheet.
            byte[] sheet = null;
            int remaining = 16 * MB;
            int entries = 0;
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > 128) throw new BillImport.InvalidFile("账单文件内容过多");
                byte[] part = bytes(zip, remaining);
                remaining -= part.length;
                switch (entry.getName()) {
                    case SHEET:
                        if (sheet != null) throw new BillImport.InvalidFile("账单工作表重复");
                        sheet = part;
                        break;
                    case WORKBOOK:
                    case STRINGS:
                        handler.root = STRINGS.equals(entry.getName()) ? "sst" : "workbook";
                        xml.parse(new InputSource(new ByteArrayInputStream(part)));
                        break;
                }
            }
            if (sheet == null) throw new BillImport.InvalidFile("请选择微信支付导出的 XLSX 账单");
            handler.root = "worksheet";
            xml.parse(new InputSource(new ByteArrayInputStream(sheet)));
        } catch (SAXException | ParserConfigurationException e) {
            throw new BillImport.InvalidFile("微信账单格式无效，请使用微信导出的原始 XLSX 文件", e);
        }
    }

    private static byte[] bytes(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (count > limit - output.size()) throw new BillImport.InvalidFile("账单文件太大，请分段导出后再导入");
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    @Override public void startDTD(String name, String publicId, String systemId) throws SAXException {
        throw new SAXException("不支持 DTD");
    }

    @Override public void startElement(String uri, String name, String qName, Attributes attrs) throws SAXException {
        if (++depth > 64) throw new SAXException("表格嵌套过深");
        if (depth == 1 && !root.equals(name)) throw new SAXException("表格内容无效");
        switch (name) {
            case "workbookPr":
                String epoch = attrs.getValue("date1904");
                if ("1".equals(epoch) || "true".equalsIgnoreCase(epoch)) throw new SAXException("不支持 1904 日期系统");
                break;
            case "row":
                if (!"worksheet".equals(root) || depth != 3 || ++rows > 30_000) throw new SAXException("账单行无效");
                row = new String[MAX_COLUMNS];
                width = 0;
                break;
            case "c":
                if (row == null || depth != 4) throw new SAXException("单元格位置无效");
                String ref = attrs.getValue("r");
                int column = ref == null ? width : columnIndex(ref);
                if (column < width || column >= MAX_COLUMNS) throw new SAXException("账单列号无效");
                Arrays.fill(row, width, column, "");
                width = column + 1;
                cellType = attrs.getValue("t");
                text.setLength(0);
                break;
            case "si":
                if (!"sst".equals(root) || depth != 2) throw new SAXException("共享文本无效");
                text.setLength(0);
                break;
            case "rPh":
                phonetic = true;
                break;
            case "t":
            case "v":
                collecting = !phonetic;
                break;
            case "f":
                throw new SAXException("不支持含公式的账单");
        }
    }

    private static int columnIndex(String ref) throws SAXException {
        int index = 0;
        for (int i = 0; i < ref.length(); i++) {
            char c = ref.charAt(i);
            if (c < 'A' || c > 'Z') break;
            index = index * 26 + c - 'A' + 1;
            if (index > MAX_COLUMNS) throw new SAXException("账单列号过大");
        }
        return index - 1;
    }

    @Override public void characters(char[] chars, int start, int length) throws SAXException {
        if (!collecting) return;
        if (length > 4096 - text.length()) throw new SAXException("单元格内容过长");
        text.append(chars, start, length);
    }

    @Override public void endElement(String uri, String name, String qName) throws SAXException {
        depth--;
        switch (name) {
            case "rPh":
                phonetic = false;
                break;
            case "t":
            case "v":
                collecting = false;
                break;
            case "si":
                if (strings.size() >= 200_000) throw new SAXException("账单文本过多");
                strings.add(text.toString());
                break;
            case "c":
                String value = text.toString();
                if ("s".equals(cellType)) {
                    try {
                        value = strings.get(Integer.parseInt(value.trim()));
                    } catch (NumberFormatException | IndexOutOfBoundsException e) {
                        throw new SAXException("共享文本索引无效", e);
                    }
                }
                characters += value.length();
                if (characters > 8 * MB) throw new SAXException("账单文本过长");
                row[width - 1] = value;
                break;
            case "row":
                consumer.accept(Arrays.copyOf(row, width));
                row = null;
                break;
        }
    }
}
