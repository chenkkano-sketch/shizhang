package io.tallygarden.ledger;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Exchanges original version 3 backup files without mutating the live ledger. */
final class LedgerBackup {
    private static final String EXTENSION = "_shizhang";
    private static final String RETAINED = "_shizhangSourceRows";

    static JSONObject retainedTransactions(JSONObject archive) {
        JSONObject source = archive == null ? null : archive.optJSONObject(RETAINED);
        return source == null ? null : source.optJSONObject("txns");
    }

    static boolean saveReceiptMetadata(JSONObject extras, long id, Ledger.Entry before, Ledger.Entry after,
                                       String merchant, String remark) throws JSONException {
        JSONObject transactions = retainedTransactions(extras);
        String key = Long.toString(id);
        JSONObject saved = transactions == null ? null : transactions.optJSONObject(key);
        JSONObject raw = before == null || !receiptTextMatches(saved, before) ? null : saved.optJSONObject("raw");
        // A literal remark can look like a legacy merchant. Keep it explicit when clearing the platform.
        boolean clearedPlatform = before != null && !before.appName.isEmpty() && after.appName.isEmpty();
        if (raw == null && merchant.isEmpty() && remark.equals(after.note) && !clearedPlatform) return false;
        if (raw == null) {
            raw = new JSONObject();
            saved = new JSONObject().put("raw", raw);
        } else if (before.account == after.account && before.date.equals(after.date) && before.time.equals(after.time)
                && before.note.equals(after.note) && merchant.equals(receiptField(raw, "merchant"))
                && remark.equals(receiptField(raw, "note"))) {
            return false;
        }
        if (transactions == null) {
            JSONObject source = extras.optJSONObject(RETAINED);
            if (source == null) {
                source = new JSONObject();
                extras.put(RETAINED, source);
            }
            transactions = new JSONObject();
            source.put("txns", transactions);
        }
        if (!merchant.equals(receiptField(raw, "merchant"))) replaceOptional(raw, "merchant", merchant);
        if (!remark.equals(receiptField(raw, "note"))) replaceOptional(raw, "note", remark);
        saved.put("text", after.note).put("edited", true);
        transactions.put(key, saved);
        return true;
    }

    private static boolean receiptTextMatches(JSONObject saved, Ledger.Entry entry) {
        return saved != null && supplied(saved, "text") && entry.note.equals(saved.optString("text", ""));
    }

    private static String receiptField(JSONObject raw, String key) {
        return supplied(raw, key) ? raw.optString(key, "") : "";
    }
    private static final int MAX_BYTES = 32 * 1024 * 1024;
    private static final int MAX_ICON_CHARS = 512 * 1024;
    private static final int MAX_ACCOUNT_ROW_BYTES = 768 * 1024;
    private static final int MAX_ROW_BYTES = 128 * 1024;
    private static final int MAX_TRANSACTIONS = 100_000;
    private static final int MAX_ACCOUNTS = 3_000;
    private static final int MAX_RULES = 8_000;
    private static final long MAX_CENTS = 99_999_999_999L;
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS");
    private static final Set<String> CORE = new HashSet<>(Arrays.asList(
            "version", "isDemo", "methods", "subs", "txns", "settings", "fx", EXTENSION, RETAINED));
    private static final Map<String, String> ACCOUNT_TYPES = labels(
            "savings", "储蓄卡", "credit", "信用卡", "consumer", "花呗白条", "debit", "借记卡",
            "virtualCard", "虚拟卡", "appStore", "Apple Store", "wallet", "钱包", "other", "其他");
    private static final Map<String, String> RULE_CATEGORIES = labels(
            "ai", "AI 工具", "dev", "开发", "video", "视频", "music", "音乐", "game", "游戏",
            "cloud", "云与存储", "server", "服务器与代理", "telecom", "通讯", "social", "社交",
            "tools", "效率", "learning", "学习", "other", "其他");
    private static final Map<String, String> ENTRY_CATEGORIES = labels(
            "food", "餐饮", "drink", "咖啡饮品", "transport", "交通", "shopping", "购物", "daily", "日用",
            "housing", "居住", "fun", "娱乐", "pet", "宠物", "telecom", "通讯", "health", "医疗",
            "learning", "学习", "travel", "旅行", "subscription", "订阅", "gift", "人情", "other", "其他",
            "digital", "数码", "sport", "运动", "social", "社交", "salary", "工资", "bonus", "奖金",
            "side", "兼职", "invest", "理财", "redpacket", "红包", "refund", "退款", "transfer", "转账",
            "repay", "还款");

    static final class Snapshot {
        final List<Ledger.Account> accounts;
        final List<Ledger.Entry> entries;
        final List<Ledger.Rule> rules;
        final JSONObject extras, settings, fx;
        final boolean demo;

        Snapshot(List<Ledger.Account> accounts, List<Ledger.Entry> entries, List<Ledger.Rule> rules,
                 JSONObject extras, JSONObject settings, JSONObject fx, boolean demo) {
            this.accounts = accounts;
            this.entries = entries;
            this.rules = rules;
            this.extras = extras;
            this.settings = settings;
            this.fx = fx;
            this.demo = demo;
        }
    }

    private LedgerBackup() {}

    static Snapshot read(InputStream input, ExchangeRates rates) throws IOException {
        return readWithRates(input, rates == null ? code -> null : rates::rate);
    }

    static Snapshot readWithRates(InputStream input, Function<String, BigDecimal> fallback) throws IOException {
        String text = readText(input);
        checkDepth(text);
        try {
            JSONTokener tokener = new JSONTokener(text);
            Object value = tokener.nextValue();
            if (!(value instanceof JSONObject) || tokener.nextClean() != 0) throw invalid("备份应为一个 JSON 对象");
            JSONObject root = (JSONObject) value;
            long version = integer(root, "version", 0);
            if (version < 1 || version > 3) throw invalid("不支持这个账本备份版本");
            JSONArray methods = array(root, "methods", MAX_ACCOUNTS, true);
            JSONArray subs = array(root, "subs", MAX_RULES, true);
            JSONArray txns = array(root, "txns", MAX_TRANSACTIONS, true);
            JSONObject settings = object(root, "settings", false);
            JSONObject fx = object(root, "fx", false);
            JSONObject extension = object(root, EXTENSION, false);
            if (extension.length() > 0 && integer(extension, "version", 0) != 1) {
                throw invalid("不支持这个备份中的扩展版本");
            }
            JsonRows original = new JsonRows();
            SourceRates conversion = new SourceRates(fx, fallback);
            Map<String, Ledger.Account> accounts = readAccounts(methods, object(extension, "methods", false), original);
            JSONObject extras = extras(root);
            Set<String> debtIds = externalIds(array(root, "debts", MAX_RULES, false), "负债");
            JSONArray quick = array(root, "quick", MAX_RULES, false);
            for (int index = 0; index < quick.length(); index++) {
                JSONObject template = quick.getJSONObject(index);
                boundRow(template, MAX_ROW_BYTES, "随手记");
                validateApp(template);
            }
            Map<String, Set<LocalDate>> skipped = originalSkips(
                    array(root, "autoSkip", MAX_TRANSACTIONS, false), array(root, "manualPaid", MAX_TRANSACTIONS, false));
            Map<String, Ledger.Rule> rules = readRules(subs, object(extension, "subs", false), accounts, conversion, original, skipped);
            List<Ledger.Entry> entries = readEntries(txns, object(extension, "txns", false),
                    accounts, rules, debtIds, conversion, original);
            extras.put(RETAINED, original.toJson());
            return new Snapshot(new ArrayList<>(accounts.values()), entries, new ArrayList<>(rules.values()),
                    extras, settings, fx, flag(root, "isDemo", false));
        } catch (JSONException | DateTimeParseException | ArithmeticException error) {
            throw invalid("备份格式或数值无效");
        }
    }

    static void write(OutputStream output, Snapshot snapshot) throws IOException {
        if (snapshot.accounts.size() > MAX_ACCOUNTS
                || snapshot.rules.size() > MAX_RULES || snapshot.entries.size() > MAX_TRANSACTIONS * 2) {
            throw invalid("账本的数据量超过此备份格式的范围");
        }
        try {
            JSONObject extras = snapshot.extras == null ? new JSONObject() : snapshot.extras;
            JSONObject root = extras(extras);
            root.put("version", 3).put("isDemo", snapshot.demo);
            if (!supplied(root, "since")) {
                LocalDate earliest = LocalDate.now();
                for (Ledger.Entry entry : snapshot.entries) if (entry.date.isBefore(earliest)) earliest = entry.date;
                root.put("since", timestamp(earliest.atStartOfDay()));
            }
            for (String key : Arrays.asList("debts", "manualPaid", "autoSkip", "quick")) {
                if (!supplied(root, key)) root.put(key, new JSONArray());
            }
            JsonRows source = new JsonRows(object(extras, RETAINED, false));
            JsonRows extension = new JsonRows();
            Map<Long, String> accountIds = new LinkedHashMap<>();
            Map<Long, String> ruleIds = new LinkedHashMap<>();
            JSONArray methods = writeAccounts(snapshot.accounts, source.methods, extension.methods, accountIds);
            JSONArray subs = writeRules(snapshot.rules, source.subs, extension.subs, accountIds, ruleIds);
            JSONArray txns = writeEntries(snapshot.entries, source.txns, extension.txns, accountIds, ruleIds);
            root.put("methods", methods).put("subs", subs).put("txns", txns)
                    .put("settings", snapshot.settings == null ? new JSONObject() : snapshot.settings)
                    .put("fx", snapshot.fx == null ? new JSONObject() : snapshot.fx)
                    .put(EXTENSION, extension.toJson().put("version", 1));
            byte[] data = root.toString(0).getBytes(StandardCharsets.UTF_8);
            if (data.length > MAX_BYTES) throw invalid("备份文件超过 32 MB");
            output.write(data);
            output.flush();
        } catch (JSONException | DateTimeParseException | ArithmeticException error) {
            throw new IOException("账本中存在无法导出的格式或金额", error);
        }
    }

    private static JSONArray writeAccounts(List<Ledger.Account> accounts, JSONObject original, JSONObject extension,
            Map<Long, String> ids) throws JSONException, IOException {
        JSONArray rows = new JSONArray();
        Set<String> externalIds = new HashSet<>();
        for (Ledger.Account account : accounts) {
            JSONObject context = object(original, Long.toString(account.id), false);
            JSONObject row = copy(object(context, "raw", false));
            String external = buildId(row, "method", account.id, externalIds);
            if (ids.put(account.id, external) != null) throw invalid("账本中有重复的账户 ID");
            if (!account.name.equals(optional(context, "text", 300))) row.put("name", account.name);
            row.put("id", external);
            if (!account.type.equals(optional(context, "category", 120))) {
                row.put("kind", unmapLabel(ACCOUNT_TYPES, account.type, "other"));
            }
            row.put("currency", account.currency);
            if (supplied(row, "icon") || !account.icon.isEmpty()) row.put("icon", account.icon);
            replaceOptional(row, "tail", account.suffix);
            boolean newPrimary = color(row, "color1", 0) != account.color || !supplied(row, "color1");
            if (newPrimary) {
                row.put("color1", Integer.toUnsignedLong(account.color));
            }
            if (account.colorEnd != null || newPrimary) row.put("color2",
                    Integer.toUnsignedLong(account.colorEnd == null ? darker(account.color) : account.colorEnd));
            if (account.darkText != null || newPrimary) row.put("darkText",
                    account.darkText == null ? lightColor(account.color) : account.darkText);
            writeCardFields(row, account.cardTerms);
            if (account.trackBalance) row.put("balance", retainAmount(row, "balance", account.opening));
            else row.remove("balance");
            extension.put(external, new JSONObject().put("opening", account.opening).put("type", account.type));
            rows.put(row);
        }
        return rows;
    }

    private static void writeCardFields(JSONObject row, Ledger.CardTerms terms) throws JSONException, IOException {
        Ledger.CardTerms previous = readCardFields(row);
        if (terms.mark != null || previous.mark != null) row.put("mark", terms.mark);
        if (terms.region != null || previous.region != null) row.put("region", terms.region);
        if (terms.limit != null || previous.limit != null) row.put("limit",
                terms.limit == null ? null : retainAmount(row, "limit", terms.limit));
        if (terms.dueDay != null || previous.dueDay != null) row.put("dueDay", terms.dueDay);
        if (terms.face != null || previous.face != null) row.put("face", terms.face);
        // Remove cleared selections, but retain unknown codes from a newer backup.
        if (terms.chip != null || previous.chip != null) row.put("chip", terms.chip);
        if (terms.network != null || previous.network != null) row.put("network", terms.network);
        if (terms.title != null || previous.title != null) row.put("cardTitle", terms.title);
    }

    private static JSONArray writeRules(List<Ledger.Rule> rules, JSONObject original, JSONObject extension,
            Map<Long, String> accounts, Map<Long, String> ids) throws JSONException, IOException {
        JSONArray rows = new JSONArray();
        Set<String> externalIds = new HashSet<>();
        for (Ledger.Rule rule : rules) {
            JSONObject context = object(original, Long.toString(rule.id), false);
            JSONObject row = copy(object(context, "raw", false));
            String external = buildId(row, "sub", rule.id, externalIds);
            if (ids.put(rule.id, external) != null) throw invalid("账本中有重复的周期账单 ID");
            row.put("id", external).put("name", rule.name)
                    .put("methodId", accountLink(accounts, rule.account, "周期账单引用了缺失账户"))
                    .put("currency", rule.currency).put("remindDays", rule.reminderDays)
                    .put("amount", retainAbsoluteAmount(row, "amount", rule.nativeCents));
            String oldCategory = optional(context, "category", 120);
            if (!rule.category.equals(oldCategory)) row.put("category", unmapLabel(RULE_CATEGORIES, rule.category, "other"));
            replaceOptional(row, "service", rule.service);
            replaceOptional(row, "note", rule.note);
            replaceOptional(row, "account", rule.alias);
            JSONObject originalCycle = object(row, "cycle", false);
            String prev = originalCycle.length() == 0 ? null : frequency(originalCycle);
            boolean keptCustom = prev == null && originalCycle.length() > 0 && "MONTHLY".equals(rule.frequency) && !rule.active;
            if (!rule.frequency.equals(prev) && !keptCustom) row.put("cycle", cycle(rule.frequency));
            String originalStatus = optional(row, "status", 48);
            boolean isIncome = rule.nativeCents > 0 || rule.cents > 0;
            if (isIncome) {
                if (!recurringIncome(row, BigDecimal.ONE)) {
                    row.put("direction", "income").put("isIncome", true);
                }
            } else {
                if (recurringIncome(row, BigDecimal.ONE)) {
                    row.remove("direction");
                    row.remove("isIncome");
                    if ("income".equals(row.optString("type"))) row.remove("type");
                    if ("income".equals(row.optString("kind"))) row.remove("kind");
                }
            }
            boolean keepUnsupportedActive = keptCustom && "active".equals(originalStatus)
                    && rule.status == Ledger.Rule.Status.PAUSED;
            boolean keepUnknownStatus = rule.status == Ledger.Rule.Status.PAUSED && !originalStatus.isEmpty()
                    && !"active".equals(originalStatus) && !"paused".equals(originalStatus) && !"cancelled".equals(originalStatus);
            if (!keepUnsupportedActive && !keepUnknownStatus) row.put("status", rule.status.value);
            if (rule.endDate == null) row.remove("endDate");
            else if (!rule.endDate.equals(ruleEndDate(row))) row.put("endDate", timestamp(rule.endDate.atStartOfDay()));
            if (!supplied(row, "anchor") || !parseDate(required(row, "anchor", 80)).equals(rule.start)) {
                row.put("anchor", timestamp(rule.start.atStartOfDay()));
            }
            if (!supplied(row, "createdAt")) row.put("createdAt", row.getString("anchor"));
            JSONArray skipped = new JSONArray();
            List<LocalDate> days = new ArrayList<>(rule.skipped);
            Collections.sort(days);
            for (LocalDate day : days) skipped.put(day.toString());
            extension.put(external, new JSONObject().put("base", rule.cents).put("native", rule.nativeCents)
                    .put("category", rule.category).put("active", rule.active).put("skipped", skipped));
            rows.put(row);
        }
        return rows;
    }

    private static JSONArray writeEntries(List<Ledger.Entry> entries, JSONObject original, JSONObject extension,
            Map<Long, String> accounts, Map<Long, String> rules) throws JSONException, IOException {
        Refunds.validateLinks(entries);
        Map<Long, String> refundSources = new HashMap<>();
        JSONArray rows = new JSONArray();
        Map<Long, List<Ledger.Entry>> transferGroups = new LinkedHashMap<>();
        Set<Long> localIds = new HashSet<>();
        for (Ledger.Entry entry : entries) {
            if (!localIds.add(entry.id)) throw invalid("账本中有重复的流水 ID");
            if (entry.refundOf != 0) refundSources.put(entry.refundOf, null);
            if (entry.transfer != 0) transferGroups.computeIfAbsent(entry.transfer, id -> new ArrayList<>(2)).add(entry);
        }
        Set<Long> emitted = new HashSet<>();
        Set<String> externalIds = new HashSet<>();
        for (Ledger.Entry entry : entries) {
            Ledger.Entry source = entry, destination = null;
            if (entry.transfer != 0) {
                if (!emitted.add(entry.transfer)) continue;
                List<Ledger.Entry> group = transferGroups.get(entry.transfer);
                if (group.size() > 2) throw invalid("转账分录结构不完整");
                source = group.get(0);
                if (group.size() == 2) {
                    destination = group.get(1);
                    if (!outflow(source) && outflow(destination)) {
                        Ledger.Entry other = source;
                        source = destination;
                        destination = other;
                    }
                }
            }
            Object account = accountLink(accounts, source.account, "流水引用了缺失账户");
            String sub = source.rule == 0 ? "" : reference(rules, source.rule, "流水引用了缺失的周期账单");
            JSONObject savedContext = object(original, Long.toString(source.id), false);
            JSONObject row = copy(object(savedContext, "raw", false));
            boolean edited = savedContext.optBoolean("edited", false) && receiptTextMatches(savedContext, source);
            if (!edited && !sameSourceEntry(row, savedContext, source, account, sub)) row = new JSONObject();
            String external = buildId(row, "txn", source.id, externalIds);
            if (refundSources.containsKey(source.id)) refundSources.put(source.id, external);
            row.put("id", external).put("accountId", account).put("currency", source.currency)
                    .put("type", source.transfer != 0 ? "transfer" : outflow(source) ? "expense" : "income")
                    .put("amount", retainAbsoluteAmount(row, "amount", source.nativeCents));
            if (!source.category.equals(optional(savedContext, "category", 120)) || !supplied(row, "category")) {
                row.put("category", unmapLabel(ENTRY_CATEGORIES, source.category, "other"));
            }
            if (!edited && (!source.note.equals(optional(savedContext, "text", 4096)) || !supplied(row, "time"))) {
                replaceOptional(row, "note", source.note);
                row.remove("title");
            }
            String rawTime = optional(row, "time", 80);
            if (rawTime.isEmpty() || !rawWhen(row).equals(source.date) || !parseTime(rawTime).toLocalTime().equals(source.time)) {
                row.put("time", timestamp(source.date.atTime(source.time)));
            }
            if (!supplied(row, "createdAt")) row.put("createdAt", row.getString("time"));
            replaceOptional(row, "subId", sub);
            if (!sub.isEmpty()) {
                String originalCharge = optional(row, "chargeDate", 80);
                if (originalCharge.isEmpty() || !parseDate(originalCharge).equals(source.date)) {
                    row.put("chargeDate", timestamp(source.date.atStartOfDay()));
                }
            } else {
                row.remove("chargeDate");
            }
            JSONObject metadata = new JSONObject().put("base", source.cents).put("native", source.nativeCents)
                    .put("account", source.accountCents).put("note", source.note)
                    .put("category", source.category).put("date", source.date.toString());
            if (source.refundOf != 0) metadata.put("refundOf", source.refundOf);
            if (!source.subcategory.isEmpty()) metadata.put("subcategory", source.subcategory);
            if (!source.appName.isEmpty()) {
                metadata.put("appName", source.appName).put("appIcon", source.appIcon);
            }
            if (destination != null) {
                if (source.account == destination.account && source.account != Ledger.UNASSIGNED_ACCOUNT) {
                    throw invalid("转账的两个账户不能相同");
                }
                Object target = accountLink(accounts, destination.account, "转账引用了缺失的转入账户");
                row.put("toAccountId", target).put("toAmount", retainAbsoluteAmount(row, "toAmount", destination.accountCents));
                metadata.put("toBase", destination.cents).put("toNative", destination.nativeCents)
                        .put("toAccount", destination.accountCents);
                if (destination.account == Ledger.UNASSIGNED_ACCOUNT) metadata.put("toCurrency", destination.currency);
            } else if (source.transfer != 0 && !supplied(row, "debtId")) {
                throw invalid("转账缺少转入账户或负债关联");
            } else {
                row.remove("toAccountId");
                row.remove("toAmount");
            }
            rows.put(row);
            extension.put(external, metadata);
        }
        if (!refundSources.isEmpty()) {
            // The source may come after its refunds, and local SQLite IDs change during restore.
            for (int index = 0; index < rows.length(); index++) {
                String id = rows.getJSONObject(index).getString("id");
                JSONObject data = extension.getJSONObject(id);
                if (data.has("refundOf")) data.put("refundOf",
                        reference(refundSources, data.getLong("refundOf"), "退款引用了缺失账单"));
            }
        }
        if (rows.length() > MAX_TRANSACTIONS) throw invalid("流水条数超过此备份格式的范围");
        return rows;
    }

    private static boolean sameSourceEntry(JSONObject row, JSONObject context, Ledger.Entry entry, Object account, String sub)
            throws JSONException, IOException {
        if (!supplied(row, "time")) return false;
        String linked = optional(row, "subId", 160);
        if (!sub.isEmpty() && sub.equals(linked)) return true;
        if (account != JSONObject.NULL && !account.equals(optional(row, "accountId", 160))) return false;
        LocalDateTime originalTime = parseTime(required(row, "time", 80));
        return rawWhen(row).equals(entry.date) && originalTime.toLocalTime().equals(entry.time)
                || originalTime.toLocalTime().equals(entry.time) && entry.note.equals(optional(context, "text", 4096));
    }

    private static LocalDate rawWhen(JSONObject row) throws JSONException, IOException {
        String charge = optional(row, "chargeDate", 80);
        return parseDate(charge.isEmpty() ? required(row, "time", 80) : charge);
    }

    private static boolean outflow(Ledger.Entry entry) {
        return entry.cents < 0 || entry.nativeCents < 0 || entry.accountCents < 0;
    }

    private static Object accountLink(Map<Long, String> accounts, long id, String error) throws IOException {
        return id == Ledger.UNASSIGNED_ACCOUNT ? JSONObject.NULL : reference(accounts, id, error);
    }

    private static Ledger.Account backupAccount(Map<String, Ledger.Account> accounts, String id, String error) throws IOException {
        return id.isEmpty() ? Ledger.UNASSIGNED : reference(accounts, id, error);
    }

    private static JSONObject cycle(String frequency) throws JSONException {
        JSONObject result = new JSONObject();
        switch (frequency) {
            case "WEEKLY": return result.put("unit", "week").put("every", 1);
            case "QUARTERLY": return result.put("unit", "month").put("every", 3);
            case "SEMIANNUAL": return result.put("unit", "month").put("every", 6);
            case "YEARLY": return result.put("unit", "year").put("every", 1);
            default: return result.put("unit", "month").put("every", 1);
        }
    }

    private static Object retainAmount(JSONObject row, String key, long cents) throws JSONException, IOException {
        if (supplied(row, key) && cents(decimal(row, key, true), key) == cents) return row.get(key);
        return BigDecimal.valueOf(cents, 2);
    }

    private static Object retainAbsoluteAmount(JSONObject row, String key, long cents) throws JSONException, IOException {
        long unsigned = Math.abs(cents);
        if (supplied(row, key)) {
            BigDecimal amount = decimal(row, key, true);
            if (amount.signum() > 0 && cents(amount, key) == unsigned) return row.get(key);
        }
        return BigDecimal.valueOf(unsigned, 2);
    }

    private static String buildId(JSONObject row, String prefix, long current, Set<String> used) throws JSONException, IOException {
        if (current <= 0) throw invalid("账本包含尚未保存的记录");
        String original = optional(row, "id", 160);
        if (!original.isEmpty() && used.add(original)) return original;
        String id = "shizhang-" + prefix + "-" + current;
        while (!used.add(id)) id += "-local";
        return id;
    }

    private static int darker(int color) {
        return color & 0xff000000 | ((color >>> 16 & 255) * 3 / 4 << 16)
                | ((color >>> 8 & 255) * 3 / 4 << 8) | (color & 255) * 3 / 4;
    }

    private static boolean lightColor(int color) {
        return (color >>> 16 & 255) + (color >>> 8 & 255) + (color & 255) > 600;
    }

    private static Map<String, Ledger.Account> readAccounts(JSONArray methods, JSONObject nativeRows, JsonRows source)
            throws JSONException, IOException {
        Map<String, Ledger.Account> accounts = new LinkedHashMap<>();
        Set<String> localNames = new HashSet<>();
        for (int index = 0; index < methods.length(); index++) {
            JSONObject row = methods.getJSONObject(index);
            boundRow(row, MAX_ACCOUNT_ROW_BYTES, "账户");
            String external = required(row, "id", 160);
            ensureUnique(accounts, external, "账户");
            JSONObject nativeRow = object(nativeRows, external, false);
            boundRow(nativeRow, MAX_ROW_BYTES, "账户附加数据");
            long id = index + 1L;
            String name = required(row, "name", 240);
            String suffix = optional(row, "tail", 32);
            String localName = name;
            int sequence = 2;
            while (!localNames.add(localName)) {
                localName = name + (sequence == 2 && !suffix.isEmpty() ? " · " + suffix : " (" + sequence + ")");
                sequence++;
            }
            String currency = currency(row, "currency", "CNY");
            boolean track = supplied(row, "balance");
            long opening = track ? cents(decimal(row, "balance", true), "账户余额") : 0;
            opening = nativeCents(nativeRow, "opening", opening);
            int color = color(row, "color1", 0);
            String kind = optional(row, "kind", 64);
            String type = optional(nativeRow, "type", 80);
            if (type.isEmpty()) type = mapLabel(ACCOUNT_TYPES, kind.isEmpty() ? "other" : kind);
            // The native picker samples its preview at 256 px; this also accommodates embedded 256 px icons.
            String icon = optional(row, "icon", MAX_ICON_CHARS);
            Ledger.Account account = new Ledger.Account(id, localName, opening, type, suffix, currency, icon, color, track,
                    colorEnd(row), darkText(row), readCardFields(row));
            accounts.put(external, account);
            source.methods.put(Long.toString(id), retainedRow(row, localName, type));
        }
        return accounts;
    }

    static void restoreAccountAppearance(JSONObject original, int primary,
                                         java.util.function.BiConsumer<Integer, Boolean> recovered) {
        try {
            if (color(original, "color1", 0) != primary) return;
        } catch (IOException | JSONException | ArithmeticException invalid) {
            return;
        }
        Integer end = colorEnd(original);
        Boolean dark = darkText(original);
        if (end != null || dark != null) recovered.accept(end, dark);
    }

    private static Integer colorEnd(JSONObject row) {
        if (!supplied(row, "color2")) return null;
        try {
            return color(row, "color2", 0);
        } catch (IOException | JSONException | ArithmeticException invalid) {
            return null;
        }
    }

    private static Boolean darkText(JSONObject row) {
        Object value = row.opt("darkText");
        return value instanceof Boolean ? (Boolean) value : null;
    }

    static Ledger.CardTerms readCardFields(JSONObject row) {
        return new Ledger.CardTerms(cardCode(row, "mark"), cardCode(row, "region"), creditLimit(row), dueDay(row),
                cardCode(row, "face"), cardCode(row, "chip"), cardCode(row, "network"), cardCode(row, "cardTitle"));
    }

    private static String cardCode(JSONObject row, String key) {
        Object value = row.opt(key);
        if (!(value instanceof String)) return null;
        String code = (String) value;
        return code.isEmpty() || code.length() > 100 || code.indexOf('\0') >= 0 ? null : code;
    }

    private static Long creditLimit(JSONObject row) {
        if (!supplied(row, "limit")) return null;
        try {
            long limit = cents(decimal(row, "limit", true), "信用额度");
            return limit < 0 ? null : limit;
        } catch (IOException | JSONException | ArithmeticException invalid) {
            return null;
        }
    }

    private static Integer dueDay(JSONObject row) {
        if (!supplied(row, "dueDay")) return null;
        try {
            long day = integer(row, "dueDay", 0);
            return day < 0 || day > 31 ? null : (int) day;
        } catch (IOException | JSONException | ArithmeticException invalid) {
            return null;
        }
    }

    private static Map<String, Ledger.Rule> readRules(JSONArray subs, JSONObject nativeRows,
            Map<String, Ledger.Account> accounts, SourceRates conversion, JsonRows source, Map<String, Set<LocalDate>> skipped)
            throws JSONException, IOException {
        Map<String, Ledger.Rule> rules = new LinkedHashMap<>();
        for (int index = 0; index < subs.length(); index++) {
            JSONObject row = subs.getJSONObject(index);
            boundRow(row, MAX_ROW_BYTES, "周期账单");
            String external = required(row, "id", 160);
            ensureUnique(rules, external, "周期账单");
            JSONObject nativeRow = object(nativeRows, external, false);
            boundRow(nativeRow, MAX_ROW_BYTES, "周期账单附加数据");
            Ledger.Account account = backupAccount(accounts, optional(row, "methodId", 160), "周期账单引用了缺失账户");
            long id = index + 1L;
            String name = required(row, "name", 240);
            String nativeCurrency = currency(row, "currency", account.currency);
            BigDecimal amount = decimal(row, "amount", true);
            if (amount.signum() == 0) throw invalid("周期账单金额不能为零");
            boolean income = recurringIncome(row, amount);
            BigDecimal signed = income ? amount.abs() : amount.abs().negate();
            long nativeAmount = nativeCents(nativeRow, "native", cents(signed, "周期账单金额"));
            long baseAmount = readConverted(nativeRow, "base", () -> conversion.convert(signed, nativeCurrency, "CNY"));
            if (Long.signum(nativeAmount) != 0 && Long.signum(baseAmount) != 0
                    && Long.signum(nativeAmount) != Long.signum(baseAmount)) throw invalid("周期账单金额方向不一致");
            LocalDate start = parseDate(required(row, "anchor", 80));
            JSONObject cycle = object(row, "cycle", true);
            String format = frequency(cycle);
            boolean supportedCycle = format != null;
            if (!supportedCycle) format = "MONTHLY";
            String rawStatus = optional(row, "status", 48);
            boolean active = supportedCycle && (rawStatus.isEmpty() || "active".equals(rawStatus));
            active = supportedCycle && flag(nativeRow, "active", active);
            String rawCategory = optional(row, "category", 120);
            String category = optional(nativeRow, "category", 120);
            if (category.isEmpty()) category = mapLabel(RULE_CATEGORIES, rawCategory.isEmpty() ? "other" : rawCategory);
            String note = optional(row, "note", 4096);
            String alias = optional(row, "account", 240);
            int reminder = (int) bounded(integer(row, "remindDays", 1), -1, 366, "提醒提前天数");
            Set<LocalDate> days = new HashSet<>(skipped.getOrDefault(external, Collections.emptySet()));
            JSONArray privateDays = array(nativeRow, "skipped", MAX_TRANSACTIONS, false);
            for (int day = 0; day < privateDays.length(); day++) {
                days.add(parseDate(string(privateDays.get(day), "跳过日期", 80, true)));
            }
            Ledger.Rule rule = new Ledger.Rule(id, baseAmount, account.id, start, name, category, format, note,
                    nativeCurrency, reminder, alias, nativeAmount, days, ruleService(row),
                    Ledger.Rule.Status.read(rawStatus, active), ruleEndDate(row));
            rules.put(external, rule);
            source.subs.put(Long.toString(id), retainedRow(row, null, category));
        }
        return rules;
    }

    static String ruleService(JSONObject row) {
        Object service = row.opt("service");
        return service instanceof String ? (String) service : "";
    }

    static LocalDate ruleEndDate(JSONObject row) {
        Object raw = row.opt("endDate");
        if (!(raw instanceof String)) return null;
        try {
            return parseDate((String) raw);
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    private static void validateApp(JSONObject row) throws JSONException, IOException {
        String name = optional(row, "appName", 48);
        String icon = optional(row, "appIcon", 80);
        if (name.isEmpty() && icon.isEmpty()) return;
        if (!FrequentApps.validName(name) || !FrequentApps.validIconKey(icon)) {
            throw invalid("消费平台的名称或图标无效");
        }
    }

    private static List<Ledger.Entry> readEntries(JSONArray txns, JSONObject nativeRows,
            Map<String, Ledger.Account> accounts, Map<String, Ledger.Rule> rules, Set<String> debts,
            SourceRates conversion, JsonRows source) throws JSONException, IOException {
        List<Ledger.Entry> entries = new ArrayList<>();
        Map<String, Long> ids = new HashMap<>();
        for (int index = 0; index < txns.length(); index++) {
            String key = required(txns.getJSONObject(index), "id", 160);
            if (ids.put(key, index * 2L + 1L) != null) throw invalid("备份中有重复的流水 ID");
        }
        Set<String> ruleDays = new HashSet<>();
        for (int index = 0; index < txns.length(); index++) {
            JSONObject row = txns.getJSONObject(index);
            boundRow(row, MAX_ROW_BYTES, "流水");
            String external = required(row, "id", 160);
            JSONObject nativeRow = object(nativeRows, external, false);
            boundRow(nativeRow, MAX_ROW_BYTES, "流水附加数据");
            Ledger.Account account = backupAccount(accounts, optional(row, "accountId", 160), "流水引用了缺失账户");
            String kind = required(row, "type", 32);
            boolean transfer = "transfer".equals(kind);
            boolean income = "income".equals(kind);
            if (!transfer && !income && !"expense".equals(kind)) throw invalid("备份中有未知流水类型");
            String nativeCurrency = currency(row, "currency", account.currency);
            BigDecimal amount = decimal(row, "amount", true);
            if (amount.signum() <= 0) throw invalid("流水金额应大于零");
            BigDecimal signed = income ? amount : amount.negate();
            long nativeAmount = nativeCents(nativeRow, "native", cents(signed, "流水金额"));
            long baseAmount = readConverted(nativeRow, "base", () -> conversion.convert(signed, nativeCurrency, "CNY"));
            long effectiveAmount = readConverted(nativeRow, "account", () -> account.id == Ledger.UNASSIGNED_ACCOUNT
                    ? baseAmount : conversion.convert(signed, nativeCurrency, account.currency));
            validateSign(baseAmount, income);
            validateSign(nativeAmount, income);
            validateSign(effectiveAmount, income);
            LocalDateTime time = parseTime(required(row, "time", 80));
            String linkedRule = optional(row, "subId", 160);
            Ledger.Rule rule = linkedRule.isEmpty() ? null : reference(rules, linkedRule, "流水引用了缺失的周期账单");
            LocalDate entryDate = time.toLocalDate();
            String charge = optional(row, "chargeDate", 80);
            if (rule != null && !charge.isEmpty()) entryDate = parseDate(charge);
            String privateDate = optional(nativeRow, "date", 80);
            if (!privateDate.isEmpty()) entryDate = parseDate(privateDate);
            if (rule != null && !ruleDays.add(rule.id + "/" + entryDate)) throw invalid("同一周期账单在同一天重复入账");
            String memo = nativeRow.has("note") ? optional(nativeRow, "note", 4096) : presentation(row);
            String rawCategory = optional(row, "category", 120);
            String category = optional(nativeRow, "category", 120);
            if (category.isEmpty()) category = mapLabel(ENTRY_CATEGORIES, rawCategory.isEmpty() ? "other" : rawCategory);
            String subcategory = transfer ? "" : optional(nativeRow, "subcategory", 120);
            if (!subcategory.isEmpty()) {
                try {
                    subcategory = CategoryCatalog.cleanName(subcategory);
                } catch (IllegalArgumentException invalidName) {
                    throw invalid("流水中的二级分类名称无效");
                }
            }
            String debt = optional(row, "debtId", 160);
            if (!debt.isEmpty() && !debts.contains(debt)) throw invalid("还款流水引用了缺失负债");
            long id = ids.get(external);
            String refund = optional(nativeRow, "refundOf", 160);
            long refundOf = refund.isEmpty() ? 0 : reference(ids, refund, "退款引用了缺失账单");
            long group = transfer ? index + 1L : 0;
            validateApp(nativeRow);
            entries.add(new Ledger.Entry(id, baseAmount, account.id, rule == null ? 0 : rule.id, entryDate,
                    category, memo, time.toLocalTime(), group, nativeAmount, nativeCurrency, effectiveAmount,
                    transfer ? "" : receiptField(nativeRow, "appName"), transfer ? "" : receiptField(nativeRow, "appIcon"),
                    subcategory, refundOf));
            source.txns.put(Long.toString(id), retainedRow(row, memo, category));

            String target = optional(row, "toAccountId", 160);
            if (!transfer && !target.isEmpty()) throw invalid("普通流水不应包含转入账户");
            if (!transfer) continue;
            // A debt payment may be a single debit. A detached transfer can still have a credit leg.
            if (target.isEmpty() && !debt.isEmpty() && !supplied(row, "toAmount")
                    && !supplied(nativeRow, "toAccount")) continue;
            Ledger.Account destination = backupAccount(accounts, target, "转账引用了缺失的转入账户");
            if (destination.id == account.id && account.id != Ledger.UNASSIGNED_ACCOUNT) {
                throw invalid("转账的两个账户不能相同");
            }
            String destinationCurrency = destination.id == Ledger.UNASSIGNED_ACCOUNT
                    ? currency(nativeRow, "toCurrency", nativeCurrency) : destination.currency;
            BigDecimal explicit = supplied(row, "toAmount") ? decimal(row, "toAmount", true) : null;
            if (explicit != null && explicit.signum() < 0) throw invalid("转入金额不能为负数");
            long destinationBalance = readConverted(nativeRow, "toAccount", () -> explicit != null
                    ? cents(explicit, "转入金额") : conversion.convert(amount, nativeCurrency, destinationCurrency));
            long destinationNative = nativeCents(nativeRow, "toNative", destinationBalance);
            long destinationBase = nativeCents(nativeRow, "toBase", -baseAmount);
            validateSign(destinationBalance, true);
            validateSign(destinationNative, true);
            validateSign(destinationBase, true);
            entries.add(new Ledger.Entry(id + 1, destinationBase, destination.id, 0, entryDate, category, memo,
                    time.toLocalTime(), group, destinationNative, destinationCurrency, destinationBalance));
        }
        Refunds.validateLinks(entries);
        return entries;
    }

    private static final class JsonRows {
        final JSONObject methods, subs, txns;

        JsonRows() {
            methods = new JSONObject();
            subs = new JSONObject();
            txns = new JSONObject();
        }

        JsonRows(JSONObject retained) throws JSONException, IOException {
            methods = object(retained, "methods", false);
            subs = object(retained, "subs", false);
            txns = object(retained, "txns", false);
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("methods", methods).put("subs", subs).put("txns", txns);
        }
    }

    private static JSONObject retainedRow(JSONObject source, String displayedText, String displayedCategory) throws JSONException {
        return new JSONObject().put("raw", source).put("text", displayedText == null ? JSONObject.NULL : displayedText)
                .put("category", displayedCategory);
    }

    private static JSONObject extras(JSONObject root) throws JSONException {
        JSONObject result = new JSONObject();
        for (Iterator<String> keys = root.keys(); keys.hasNext();) {
            String key = keys.next();
            if (!CORE.contains(key)) result.put(key, root.get(key));
        }
        return result;
    }

    private static Map<String, Set<LocalDate>> originalSkips(JSONArray... groups) throws JSONException {
        Map<String, Set<LocalDate>> skipped = new HashMap<>();
        for (JSONArray group : groups) {
            for (int index = 0; index < group.length(); index++) {
                Object item = group.get(index);
                String rule = "", date = "";
                if (item instanceof JSONObject) {
                    JSONObject row = (JSONObject) item;
                    rule = row.optString("subId", row.optString("id", ""));
                    date = row.optString("chargeDate", row.optString("date", row.optString("day", "")));
                } else if (item instanceof String) {
                    String key = (String) item;
                    if (key.length() > 11) {
                        int separator = key.length() - 11;
                        if ("/@:_|".indexOf(key.charAt(separator)) >= 0) {
                            rule = key.substring(0, separator);
                            date = key.substring(separator + 1);
                        }
                    }
                }
                if (rule.isEmpty() || date.isEmpty()) continue;
                try {
                    skipped.computeIfAbsent(rule, ignored -> new HashSet<>()).add(parseDate(date));
                } catch (DateTimeParseException ignored) {
                    // Unknown legacy identifiers are retained in the original top-level arrays.
                }
            }
        }
        return skipped;
    }

    private static String frequency(JSONObject cycle) throws JSONException, IOException {
        String unit = required(cycle, "unit", 30);
        long every = bounded(integer(cycle, "every", 1), 1, 1200, "账单周期");
        if ("week".equals(unit) && every == 1) return "WEEKLY";
        if ("year".equals(unit) && every == 1 || "month".equals(unit) && every == 12) return "YEARLY";
        if ("month".equals(unit) && every == 1) return "MONTHLY";
        if ("month".equals(unit) && every == 3) return "QUARTERLY";
        if ("month".equals(unit) && every == 6) return "SEMIANNUAL";
        return null;
    }

    private static boolean recurringIncome(JSONObject row, BigDecimal amount) throws JSONException, IOException {
        return amount.signum() < 0 || flag(row, "isIncome", false)
                || "income".equals(optional(row, "direction", 32)) || "income".equals(optional(row, "type", 32))
                || "income".equals(optional(row, "kind", 32));
    }

    private static String presentation(JSONObject row) throws JSONException, IOException {
        String title = optional(row, "title", 4096);
        if (!title.isEmpty()) return title;
        String note = optional(row, "note", 4096);
        return !note.isEmpty() ? note : optional(row, "merchant", 4096);
    }

    private static void validateSign(long amount, boolean income) throws IOException {
        if (income && amount < 0 || !income && amount > 0) throw invalid("流水金额方向不一致");
    }

    private interface Conversion {
        long get() throws IOException;
    }

    private static long readConverted(JSONObject obj, String key, Conversion fallback) throws JSONException, IOException {
        return supplied(obj, key) ? nativeCents(obj, key, 0) : fallback.get();
    }

    private static long nativeCents(JSONObject obj, String key, long fallback) throws JSONException, IOException {
        return bounded(integer(obj, key, fallback), -MAX_CENTS, MAX_CENTS, "金额");
    }

    private static long cents(BigDecimal amount, String label) throws IOException {
        BigDecimal rounded = amount.movePointRight(2).setScale(0, RoundingMode.HALF_EVEN);
        if (rounded.abs().compareTo(BigDecimal.valueOf(MAX_CENTS)) > 0) throw invalid(label + "超出范围");
        return rounded.longValueExact();
    }

    private static int color(JSONObject obj, String key, int fallback) throws JSONException, IOException {
        return (int) bounded(integer(obj, key, fallback), Integer.MIN_VALUE, 0xffffffffL, "卡面颜色");
    }

    private static long bounded(long input, long earliest, long latest, String label) throws IOException {
        if (input < earliest || input > latest) throw invalid(label + "超出范围");
        return input;
    }

    private static long integer(JSONObject obj, String key, long fallback) throws JSONException, IOException {
        return supplied(obj, key) ? decimal(obj, key, true).longValueExact() : fallback;
    }

    private static BigDecimal decimal(JSONObject obj, String key, boolean required) throws JSONException, IOException {
        if (!supplied(obj, key) && !required) return BigDecimal.ZERO;
        Object item = obj.opt(key);
        if (!(item instanceof Number)) throw invalid("字段 " + key + " 应为数值");
        String raw = item.toString();
        if (raw.length() > 128) throw invalid("备份中的数值过长");
        try {
            BigDecimal number = new BigDecimal(raw);
            if (number.precision() > 80 || number.scale() < -32 || number.scale() > 90) throw invalid("备份中的数值超出范围");
            return number;
        } catch (NumberFormatException error) {
            throw invalid("备份中的数值无效");
        }
    }

    private static String currency(JSONObject obj, String key, String fallback) throws JSONException, IOException {
        String value = optional(obj, key, 12);
        if (value.isEmpty()) value = fallback;
        validateCurrency(value);
        return value;
    }

    private static void validateCurrency(String value) throws IOException {
        if (!value.matches("[A-Z][A-Z0-9]{2,11}")) throw invalid("备份中的币种代码无效");
    }

    private static boolean flag(JSONObject obj, String key, boolean fallback) throws JSONException, IOException {
        if (!supplied(obj, key)) return fallback;
        Object value = obj.get(key);
        if (!(value instanceof Boolean)) throw invalid("字段 " + key + " 应为布尔值");
        return (boolean) value;
    }

    private static String required(JSONObject obj, String key, int limit) throws JSONException, IOException {
        return string(obj.opt(key), key, limit, true);
    }

    private static String optional(JSONObject obj, String key, int limit) throws JSONException, IOException {
        return supplied(obj, key) ? string(obj.get(key), key, limit, false) : "";
    }

    private static String string(Object value, String label, int limit, boolean nonempty) throws IOException {
        if (!(value instanceof String)) throw invalid("字段 " + label + " 应为文本");
        String text = (String) value;
        if (text.length() > limit || text.indexOf('\0') >= 0 || nonempty && text.trim().isEmpty()) {
            throw invalid("字段 " + label + " 的文本长度无效");
        }
        return text;
    }

    private static boolean supplied(JSONObject obj, String key) {
        return obj.has(key) && !obj.isNull(key);
    }

    private static JSONObject object(JSONObject obj, String key, boolean required) throws JSONException, IOException {
        if (!supplied(obj, key) && !required) return new JSONObject();
        Object value = obj.opt(key);
        if (value instanceof JSONObject) return (JSONObject) value;
        throw invalid("字段 " + key + " 应为对象");
    }

    private static JSONArray array(JSONObject obj, String key, int limit, boolean required) throws JSONException, IOException {
        if (!supplied(obj, key) && !required) return new JSONArray();
        Object value = obj.opt(key);
        if (!(value instanceof JSONArray)) throw invalid("字段 " + key + " 应为列表");
        JSONArray result = (JSONArray) value;
        if (result.length() > limit) throw invalid("字段 " + key + " 的记录数量超出范围");
        return result;
    }

    private static void replaceOptional(JSONObject obj, String key, String value) throws JSONException {
        if (value.isEmpty()) {
            if (supplied(obj, key)) obj.remove(key);
        } else {
            obj.put(key, value);
        }
    }

    private static JSONObject copy(JSONObject value) throws JSONException {
        JSONObject result = new JSONObject();
        for (Iterator<String> keys = value.keys(); keys.hasNext();) {
            String key = keys.next();
            result.put(key, value.get(key));
        }
        return result;
    }

    private static Set<String> externalIds(JSONArray rows, String label) throws JSONException, IOException {
        Set<String> result = new HashSet<>();
        for (int index = 0; index < rows.length(); index++) {
            JSONObject row = rows.getJSONObject(index);
            boundRow(row, MAX_ACCOUNT_ROW_BYTES, label);
            String id = required(row, "id", 160);
            if (!result.add(id)) throw invalid("备份中有重复的" + label + " ID");
        }
        return result;
    }

    private static void boundRow(JSONObject row, int limit, String label) throws JSONException, IOException {
        String encoded = row.toString(0);
        if (encoded.length() > limit || encoded.getBytes(StandardCharsets.UTF_8).length > limit) {
            throw invalid(label + "单条记录超出备份大小限制");
        }
    }

    private static <K, V> V reference(Map<K, V> values, K key, String failure) throws IOException {
        V value = values.get(key);
        if (value == null) throw invalid(failure);
        return value;
    }

    private static void ensureUnique(Map<String, ?> values, String id, String label) throws IOException {
        if (values.containsKey(id)) throw invalid("备份中有重复的" + label + " ID");
    }

    private static String mapLabel(Map<String, String> labels, String value) {
        return labels.getOrDefault(value, value);
    }

    static String categoryLabel(String value) {
        return mapLabel(ENTRY_CATEGORIES, value.isEmpty() ? "other" : value);
    }

    static String categoryId(String label) {
        return unmapLabel(ENTRY_CATEGORIES, label, "other");
    }

    private static String unmapLabel(Map<String, String> labels, String value, String fallback) {
        for (Map.Entry<String, String> label : labels.entrySet()) if (label.getValue().equals(value)) return label.getKey();
        return value.isEmpty() ? fallback : value;
    }

    private static Map<String, String> labels(String... entries) {
        Map<String, String> labels = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) labels.put(entries[index], entries[index + 1]);
        return labels;
    }

    private static LocalDate parseDate(String text) {
        return parseTime(text).toLocalDate();
    }

    private static LocalDateTime parseTime(String text) {
        LocalDateTime result;
        if (text.length() == 10) {
            result = LocalDate.parse(text).atStartOfDay();
        } else {
            try {
                result = LocalDateTime.parse(text);
            } catch (DateTimeParseException local) {
                result = OffsetDateTime.parse(text).toLocalDateTime();
            }
        }
        if (result.getYear() < 1 || result.getYear() > 9999) throw new DateTimeParseException("Year outside range", "", 0);
        return result;
    }

    private static String timestamp(LocalDateTime time) {
        return time.getNano() % 1_000_000 == 0 ? time.format(TIMESTAMP) : time.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }

    private static String readText(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (read > MAX_BYTES - output.size()) throw invalid("备份文件超过 32 MB");
            output.write(buffer, 0, read);
        }
        byte[] bytes = output.toByteArray();
        int bom = bytes.length >= 3 && bytes[0] == (byte) 0xef && bytes[1] == (byte) 0xbb && bytes[2] == (byte) 0xbf ? 3 : 0;
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, bom, bytes.length - bom)).toString();
    }

    private static void checkDepth(String text) throws IOException {
        boolean quoted = false, escaped = false;
        int depth = 0;
        for (int index = 0; index < text.length(); index++) {
            char value = text.charAt(index);
            if (quoted) {
                if (escaped) escaped = false;
                else if (value == '\\') escaped = true;
                else if (value == '"') quoted = false;
            } else if (value == '"') quoted = true;
            else if (value == '{' || value == '[') {
                if (++depth > 64) throw invalid("备份 JSON 的嵌套层数超出范围");
            } else if (value == '}' || value == ']') {
                if (--depth < 0) throw invalid("备份 JSON 的结构无效");
            }
        }
        if (quoted || depth != 0) throw invalid("备份 JSON 不完整");
    }

    private static IOException invalid(String message) {
        return new IOException(message);
    }

    private static class SourceRates {
        private final Map<String, BigDecimal> quotes = new HashMap<>();
        private final String base;
        private final Function<String, BigDecimal> fallback;

        SourceRates(JSONObject fx, Function<String, BigDecimal> fallback) throws JSONException, IOException {
            this.fallback = fallback;
            base = currency(fx, "base", "CNY");
            JSONObject toBase = object(fx, "toBase", false);
            if (toBase.length() > 128) throw invalid("备份中币种过多");
            for (Iterator<String> keys = toBase.keys(); keys.hasNext();) {
                String key = keys.next();
                validateCurrency(key);
                BigDecimal value = decimal(toBase, key, true);
                if (value.compareTo(new BigDecimal("0.000000000000000001")) < 0
                        || value.compareTo(new BigDecimal("1000000000000")) > 0) {
                    throw invalid("备份含无效汇率");
                }
                quotes.put(key, value);
            }
            quotes.putIfAbsent(base, BigDecimal.ONE);
        }

        long convert(BigDecimal amount, String from, String to) throws IOException {
            if (from.equals(to)) return cents(amount, "金额");
            BigDecimal source = rate(from);
            BigDecimal target = rate(to);
            return cents(amount.multiply(source, MathContext.DECIMAL128).divide(target, MathContext.DECIMAL128), "换算后的金额");
        }

        private BigDecimal rate(String code) throws IOException {
            if ("CNY".equals(code)) return BigDecimal.ONE;
            BigDecimal nativeQuote = quotes.get(code);
            BigDecimal cny = quotes.get("CNY");
            if (nativeQuote != null && cny != null) return nativeQuote.divide(cny, MathContext.DECIMAL128);
            BigDecimal known = fallback.apply(code);
            if (known == null || known.signum() <= 0) throw invalid("备份缺少 " + code + " 汇率");
            return known;
        }
    }
}
