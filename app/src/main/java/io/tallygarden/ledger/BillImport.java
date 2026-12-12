package io.tallygarden.ledger;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** A preview contains only new, completed receipts. No ledger writes happen while reading. */
final class BillImport {
    enum Source {
        WECHAT("微信", "XLSX"), ALIPAY("支付宝", "CSV");

        final String label, format;

        Source(String label, String format) {
            this.label = label;
            this.format = format;
        }
    }

    /** Only our own validation errors may be displayed. Provider errors can contain private file paths. */
    static final class InvalidFile extends IOException {
        InvalidFile(String message) { super(message); }
        InvalidFile(String message, Throwable cause) { super(message, cause); }
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu-M-d H:mm[:ss]", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern SERIAL = Pattern.compile("[0-9]{5,7}(?:\\.[0-9]{1,18})?");
    private static final Pattern ORDER = Pattern.compile("[a-zA-Z0-9_-]{1,128}");
    private static final Pattern AMOUNT = Pattern.compile(
            "[¥￥]?\\s*(?:[0-9]{1,9}|[0-9]{1,3}(?:,[0-9]{3}){1,2})(?:\\.[0-9]{1,2})?元?");
    private static final Pattern COMPLETED = Pattern.compile(
            "(?:支付|付款|交易|转账|收款|退款)成功|已(?:支付|付款|完成|到账|收款|收钱|转账|存入零钱通?|转入零钱通?)"
            + "|对方已收[钱款]|已(?:全额|部分)?退款(?:[（(]?[¥￥]?[0-9,.]+元?[）)]?)?");
    private static final String[] WECHAT = {"交易时间", "交易类型", "交易对方", "收/支", "金额(元)", "当前状态", "交易单号"};
    private static final String[] CASHBOOK = {"记录时间", "分类", "收支类型", "金额", "备注", "账户", "来源"};
    private static final String[] ALIPAY = {"交易时间", "交易分类", "交易对方", "收/支", "金额", "交易状态", "交易订单号"};

    static final class Row {
        final String key, merchant, remark, method, categoryId;
        final LocalDateTime time;
        final long cents;

        Row(String key, LocalDateTime time, long cents, String merchant, String remark, String method, String categoryId) {
            this.key = key;
            this.time = time;
            this.cents = cents;
            this.merchant = merchant;
            this.remark = remark;
            this.method = method;
            this.categoryId = categoryId;
        }
    }

    final Source source;
    final List<Row> rows = new ArrayList<>();
    final Map<String, Integer> methods = new LinkedHashMap<>();
    LocalDate first, last;
    long incomeCents, expenseCents;
    int incomeCount, expenseCount, duplicates, neutral, unfinished, invalid;

    private BillImport(Source source) {
        this.source = source;
    }

    static BillImport read(Source source, InputStream input, Set<String> existing) throws IOException {
        Parser parser = new Parser(source, existing);
        if (source == Source.WECHAT) WechatXlsx.read(input, parser::accept);
        else AlipayCsv.read(input, parser::accept);
        if (parser.columns == null) throw new InvalidFile("未找到" + source.label + "账单表头，请选择原始 " + source.format + " 文件");
        return parser.bill;
    }

    private static final class Parser {
        final BillImport bill;
        final Set<String> seen;
        final MessageDigest digest;
        final boolean wechat;
        boolean cashbook;
        Map<String, Integer> columns;

        Parser(Source source, Set<String> existing) {
            bill = new BillImport(source);
            wechat = source == Source.WECHAT;
            seen = new HashSet<>(existing);
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException(impossible);
            }
        }

        void accept(String[] cells) {
            if (columns == null) {
                Map<String, Integer> names = new HashMap<>();
                for (int i = 0; i < cells.length; i++) {
                    String label = cells[i].replace(" ", "").replace("（", "(").replace("）", ")")
                            .replace("／", "/").replace("\ufeff", "").trim();
                    if (!wechat && label.equals("金额(元)")) label = "金额";
                    names.put(label, i);
                }
                cashbook = !wechat && names.containsKey("记录时间");
                String[] required = wechat ? WECHAT : cashbook ? CASHBOOK : ALIPAY;
                for (String label : required) if (!names.containsKey(label)) return;
                columns = names;
                return;
            }
            if (cells.length == 0 || allBlank(cells)) return;
            String direction = field(cells, cashbook ? "收支类型" : "收/支");
            if (direction.equals("/") || direction.equals("中性") || direction.equals("不计收支") || direction.equals("不计入收支")) {
                bill.neutral++;
                return;
            }
            boolean income = direction.equals("收入");
            if (!income && !direction.equals("支出")) {
                bill.invalid++;
                return;
            }
            String status = field(cells, wechat ? "当前状态" : "交易状态");
            if (!cashbook && !COMPLETED.matcher(status).matches()) {
                bill.unfinished++;
                return;
            }
            String order = field(cells, wechat ? "交易单号" : "交易订单号");
            String amount = field(cells, wechat ? "金额(元)" : "金额");
            if ((!cashbook && !ORDER.matcher(order).matches()) || !AMOUNT.matcher(amount).matches()) {
                bill.invalid++;
                return;
            }
            long cents = new BigDecimal(amount.replaceAll("[¥￥,元\\s]", "")).movePointRight(2).longValueExact();
            LocalDateTime time;
            try {
                time = parseTime(field(cells, cashbook ? "记录时间" : "交易时间"));
            } catch (DateTimeException invalid) {
                bill.invalid++;
                return;
            }
            String type = clean(cells, wechat ? "交易类型" : cashbook ? "分类" : "交易分类");
            String merchant = clean(cells, "交易对方");
            String product = clean(cells, wechat ? "商品" : "商品说明");
            String method = clean(cells, wechat ? "支付方式" : cashbook ? "账户" : "收/付款方式");
            String note = clean(cells, "备注");
            String tags = clean(cells, "标签");
            if (cents == 0 || time.getYear() < 2000 || time.getYear() > 9999
                    || merchant.length() + product.length() + method.length() + type.length() + note.length() + tags.length() > 4000) {
                bill.invalid++;
                return;
            }
            // Alipay's cashbook has no order ID and multiple purchases can share the same second.
            String identity = cashbook ? String.join("\u001f", "cashbook", time.toString(), direction, Long.toString(cents),
                    type, note, method, field(cells, "来源"), tags) : bill.source.name() + ":" + order;
            String key = Base64.getEncoder().encodeToString(digest.digest(identity.getBytes(StandardCharsets.UTF_8)));
            if (!seen.add(key)) {
                bill.duplicates++;
                return;
            }
            Set<String> parts = new LinkedHashSet<>();
            if (wechat && !type.equals("商户消费")) parts.add(type);
            parts.add(product);
            parts.add(note);
            parts.add(tags);
            if (!wechat && !type.equals("其他")) parts.add(type);
            parts.remove("");
            parts.remove(merchant);
            parts.add(wechat ? "微信支付" : "支付宝");
            if (!method.isEmpty()) parts.add(method);
            String category = categoryId(income, type, status, merchant + " " + product);
            bill.add(new Row(key, time, income ? cents : -cents, merchant, String.join(" · ", parts), method, category));
        }

        private String field(String[] cells, String name) {
            Integer column = columns.get(name);
            return column == null || column >= cells.length ? "" : cells[column].trim();
        }

        private String clean(String[] cells, String name) {
            String value = field(cells, name);
            return value.equals("/") ? "" : value;
        }

        private boolean allBlank(String[] cells) {
            for (String value : cells) if (!value.trim().isEmpty()) return false;
            return true;
        }
    }

    private void add(Row row) {
        rows.add(row);
        methods.merge(row.method, 1, Integer::sum);
        LocalDate day = row.time.toLocalDate();
        if (first == null || day.isBefore(first)) first = day;
        if (last == null || day.isAfter(last)) last = day;
        if (row.cents > 0) {
            incomeCount++;
            incomeCents += row.cents;
        } else {
            expenseCount++;
            expenseCents -= row.cents;
        }
    }

    private static LocalDateTime parseTime(String value) {
        if (SERIAL.matcher(value).matches()) {
            // WeChat uses Excel's 1900 epoch. Round serial fractions to the original local second.
            long seconds = new BigDecimal(value).multiply(BigDecimal.valueOf(86400))
                    .setScale(0, RoundingMode.HALF_UP).longValueExact();
            return LocalDate.of(1899, 12, 30).atStartOfDay().plusSeconds(seconds);
        }
        return LocalDateTime.parse(value.replace('/', '-').replace('T', ' '), TIME);
    }

    private static String categoryId(boolean income, String type, String status, String text) {
        if (income && (type.contains("退款") || status.contains("退款"))) return "refund";
        if (type.contains("红包")) return income ? "redpacket" : "gift";
        if (income) {
            switch (type) {
                case "工资": case "工资薪金": return "salary";
                case "奖金": return "bonus";
                case "兼职": return "side";
                case "投资理财": case "理财收益": return "invest";
                default: return "other";
            }
        }
        if (type.equals("转账")) return "other";
        String description = type + " " + text;
        if (contains(description, "交通", "爱车", "地铁", "公交", "停车", "加油站", "充电站", "滴滴出行", "通行费", "铁路")) return "transport";
        if (contains(description, "医疗", "医院", "门诊", "药房", "药店")) return "health";
        if (contains(description, "通讯", "通信", "话费", "中国移动", "中国电信", "中国联通")) return "telecom";
        if (contains(description, "咖啡", "奶茶", "茶饮", "蜜雪冰城")) return "drink";
        if (contains(description, "餐饮", "餐厅", "饭店", "食堂", "外卖", "快餐", "早餐", "面馆", "火锅")) return "food";
        if (contains(description, "购物", "穿搭美容", "服饰", "超市", "便利店", "百货", "商场", "京东商城", "拼多多")) return "shopping";
        if (contains(description, "旅行", "酒店", "民宿", "机票", "住宿")) return "travel";
        if (contains(type, "日用", "生活服务")) return "daily";
        if (contains(type, "住房", "居住", "家居")) return "housing";
        if (contains(type, "娱乐", "休闲")) return "fun";
        if (contains(type, "教育", "学习")) return "learning";
        if (type.contains("宠物")) return "pet";
        return "other";
    }

    private static boolean contains(String text, String... keywords) {
        for (String keyword : keywords) if (text.contains(keyword)) return true;
        return false;
    }
}
