package io.tallygarden.ledger;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads and edits the original-format quick templates and debts retained by a backup. */
final class BookExtras {
    private static final String QUICK_SUBCATEGORY = "replicaSubcategoryId";
    private final Ledger ledger;
    private final ExchangeRates rates;
    private final List<Ledger.Account> accounts;
    private final List<Ledger.Entry> entries;
    private final JSONObject archive;

    BookExtras(Ledger ledger, ExchangeRates rates, List<Ledger.Account> accounts, List<Ledger.Entry> entries) {
        this(ledger, rates, accounts, entries, ledger.extras());
    }

    BookExtras(Ledger ledger, ExchangeRates rates, List<Ledger.Account> accounts, List<Ledger.Entry> entries,
               JSONObject archive) {
        this.ledger = ledger;
        this.rates = rates;
        this.accounts = accounts;
        this.entries = entries;
        this.archive = archive;
    }

    private JSONObject original(String group, long row) {
        JSONObject sources = archive.optJSONObject("_shizhangSourceRows");
        JSONObject mapping = sources == null ? null : sources.optJSONObject(group);
        JSONObject item = mapping == null ? null : mapping.optJSONObject(Long.toString(row));
        JSONObject raw = item == null ? null : item.optJSONObject("raw");
        return raw == null ? new JSONObject() : raw;
    }

    private String accountId(long id) {
        return original("methods", id).optString("id", "shizhang-method-" + id);
    }

    static boolean detachAccount(JSONObject archive, long id) throws JSONException {
        String key = Long.toString(id);
        JSONObject sources = archive.optJSONObject("_shizhangSourceRows");
        JSONObject methods = sources == null ? null : sources.optJSONObject("methods");
        JSONObject record = methods == null ? null : methods.optJSONObject(key);
        JSONObject raw = record == null ? null : record.optJSONObject("raw");
        String generated = "shizhang-method-" + id;
        String external = raw == null ? generated : raw.optString("id", generated);
        boolean changed = methods != null && methods.remove(key) != null;
        JSONArray templates = archive.optJSONArray("quick");
        if (templates == null) return changed;
        for (int i = 0; i < templates.length(); i++) {
            JSONObject template = templates.optJSONObject(i);
            if (template == null) continue;
            String selected = template.optString("methodId");
            if (external.equals(selected)) {
                template.put("methodId", JSONObject.NULL);
                changed = true;
            }
        }
        return changed;
    }

    private long localAccount(String id) {
        for (Ledger.Account account : accounts) if (accountId(account.id).equals(id)) return account.id;
        if (!accounts.isEmpty()) return accounts.get(0).id;
        return 0;
    }

    List<QuickPages.Template> templates() {
        JSONArray stored = archive.optJSONArray("quick");
        List<QuickPages.Template> result = new ArrayList<>();
        if (stored == null && ledger.hasDemoData()) {
            addDemoQuick(result, "demo-coffee", "咖啡", 1590, "咖啡饮品", "微信", "瑞幸咖啡");
            addDemoQuick(result, "demo-water", "矿泉水", 200, "咖啡饮品", "支付宝", "");
            addDemoQuick(result, "demo-breakfast", "早餐", 800, "餐饮", "微信", "");
            addDemoQuick(result, "demo-snack", "零食", 1200, "日用", "工行信用卡", "");
        }
        if (stored == null) return result;
        for (int i = 0; i < stored.length(); i++) {
            JSONObject row = stored.optJSONObject(i);
            if (row == null) continue;
            String categoryId = quickCategoryId(row.optString("category"));
            String category = row.optString("replicaCategoryName", LedgerBackup.categoryLabel(categoryId));
            result.add(new QuickPages.Template(row.optString("id"), row.optString("name"),
                    cents(row, "amount"), row.optString("currency", "CNY"), category,
                    row.has("methodId") && row.isNull("methodId") ? Ledger.UNASSIGNED_ACCOUNT
                            : localAccount(row.optString("methodId")), merchantLabel(row),
                    categoryId, row.isNull("appName") ? "" : row.optString("appName"),
                    row.isNull("appIcon") ? "" : row.optString("appIcon"), row.toString(),
                    row.isNull(QUICK_SUBCATEGORY) ? "" : row.optString(QUICK_SUBCATEGORY), ""));
        }
        return result;
    }

    private void addDemoQuick(List<QuickPages.Template> result, String id, String title, long cents, String category,
            String accountName, String merchant) {
        long account = localAccount("");
        for (Ledger.Account item : accounts) if (item.name.equals(accountName)) { account = item.id; break; }
        result.add(new QuickPages.Template(id, title, cents, "CNY", category, account, merchant));
    }

    void saveTemplate(QuickPages.Template template) {
        List<QuickPages.Template> items = templates();
        boolean replaced = false;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id.equals(template.id)) {
                items.set(i, template);
                replaced = true;
                break;
            }
        }
        if (!replaced) items.add(template);
        writeTemplates(items);
    }

    void removeTemplate(QuickPages.Template template) {
        List<QuickPages.Template> items = templates();
        items.removeIf(item -> item.id.equals(template.id));
        writeTemplates(items);
    }

    void writeTemplates(List<QuickPages.Template> items) {
        try {
            ledger.setExtra("quick", templateRows(items));
        } catch (JSONException error) {
            throw new IllegalArgumentException("无法保存随手记", error);
        }
    }

    JSONObject exportExtras() throws JSONException {
        if (!archive.has("debts")) archive.put("debts", debtRows());
        if (!archive.has("quick")) archive.put("quick", templateRows(templates()));
        return archive;
    }

    JSONArray templateRows(List<QuickPages.Template> items) throws JSONException {
        JSONArray stored = archive.optJSONArray("quick");
        Map<String, JSONObject> existing = new HashMap<>();
        for (int index = 0; stored != null && index < stored.length(); index++) {
            JSONObject row = stored.optJSONObject(index);
            if (row != null && row.has("id")) existing.put(row.optString("id"), row);
        }
        JSONArray values = new JSONArray();
        for (QuickPages.Template item : items) {
            JSONObject original = existing.get(item.id);
            String source = original == null ? item.originalRow : original.toString();
            JSONObject row = source == null ? new JSONObject() : new JSONObject(source);
            row.put("id", item.id).put("name", item.name)
                    .put("amount", BigDecimal.valueOf(item.cents, 2)).put("currency", item.currency)
                    .put("category", item.categoryId).put("methodId",
                            item.accountId == Ledger.UNASSIGNED_ACCOUNT ? JSONObject.NULL : accountId(item.accountId))
                    .put("merchant", item.merchant.equals("瑞幸咖啡") ? "luckin" : item.merchant);
            if (item.appName.isEmpty()) {
                row.remove("appName");
                row.remove("appIcon");
            } else {
                row.put("appName", item.appName).put("appIcon", item.appIcon);
            }
            // Older backups use "luckin" as the identifier for 瑞幸咖啡. A literal user name
            // needs an explicit label so editing or reordering the template won't change it.
            if ("luckin".equals(item.merchant)) row.put("replicaMerchantName", item.merchant);
            else row.remove("replicaMerchantName");
            if (item.category.equals(LedgerBackup.categoryLabel(item.categoryId))) row.remove("replicaCategoryName");
            else row.put("replicaCategoryName", item.category);
            if (item.subcategoryId.isEmpty()) row.remove(QUICK_SUBCATEGORY);
            else row.put(QUICK_SUBCATEGORY, item.subcategoryId);
            values.put(row);
        }
        return values;
    }

    static boolean usesCategory(JSONObject archive, CategoryCatalog.Item item) {
        JSONArray quick = archive.optJSONArray("quick");
        for (int i = 0; quick != null && i < quick.length(); i++) {
            JSONObject row = quick.optJSONObject(i);
            if (row == null) continue;
            String parent = quickCategoryId(row.optString("category"));
            if (item.parentId.isEmpty() ? item.id.equals(parent) || item.name.equals(parent)
                    : item.id.equals(row.optString(QUICK_SUBCATEGORY))) return true;
        }
        return false;
    }

    static boolean rebindQuickCategory(JSONObject archive, String legacyLabel, String name, String categoryId) throws JSONException {
        JSONArray stored = archive.optJSONArray("quick");
        if (stored == null) return false;
        boolean changed = false;
        for (int index = 0; index < stored.length(); index++) {
            JSONObject row = stored.optJSONObject(index);
            if (row == null) continue;
            String old = quickCategoryId(row.optString("category"));
            if (!old.equals(categoryId) && !old.equals(legacyLabel)) continue;
            row.put("category", categoryId);
            if (name.equals(LedgerBackup.categoryLabel(categoryId))) row.remove("replicaCategoryName");
            else row.put("replicaCategoryName", name);
            changed = true;
        }
        return changed;
    }

    List<DebtPages.Debt> debts() {
        List<DebtPages.Debt> result = new ArrayList<>();
        JSONArray rows = debtRows();
        Set<Long> identifiers = new HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject raw = rows.optJSONObject(i);
            if (raw == null || raw.optBoolean("replicaArchived", false)) continue;
            long id = reserveDebtId(raw, identifiers);
            String external = raw.optString("id");
            String currency = raw.optString("currency", "CNY");
            long principal = cents(raw, "amount");
            long paid = paymentTotal(external, currency) + cents(raw, "replicaAdjust");
            String name = raw.optString("name", "欠款");
            String icon = raw.optString("icon");
            // Older sample debts used the Alipay mark before Huabei had its own icon.
            if (("demo-debt-huabei".equals(external) || "demo-credit".equals(external))
                    && "花呗".equals(name) && "alipay".equals(icon) && !raw.has("replicaId")) icon = "huabei";
            result.add(new DebtPages.Debt(id, name, kind(raw.optString("kind")),
                    currency, icon, raw.optString("note"), principal,
                    Math.max(0, Math.min(principal, paid)), cents(raw, "monthly"), raw.optInt("dueDay", 0),
                    parseDay(raw.optString("dueDate")), parseDay(raw.optString("createdAt"))));
        }
        return result;
    }

    List<Ledger.Entry> payments(long debtId) {
        String external = externalDebtId(debtId);
        JSONObject rows = transactionRows();
        List<Ledger.Entry> result = new ArrayList<>();
        for (Ledger.Entry entry : entries) if (external.equals(debtIn(rows, entry.id))) result.add(entry);
        return result;
    }

    static final class DebtPayment {
        final Ledger.Entry entry;
        final LocalDate date;
        final LocalTime time;
        final long amount;
        final String note;
        private final long order;

        DebtPayment(Ledger.Entry entry, LocalDate date, LocalTime time, long amount, String note, long order) {
            this.entry = entry;
            this.date = date;
            this.time = time;
            this.amount = amount;
            this.note = note;
            this.order = order;
        }
    }

    List<DebtPayment> debtHistory(DebtPages.Debt debt) {
        List<DebtPayment> result = new ArrayList<>();
        JSONArray debts = debtRows();
        JSONObject row = activeDebtRow(debts, debt.id);
        if (row == null) return result;
        String external = row.optString("id");
        JSONArray unlinked = row.optJSONArray("replicaPayments");
        if (unlinked != null) {
            for (int i = 0; i < unlinked.length(); i++) {
                JSONObject payment = unlinked.optJSONObject(i);
                if (payment == null) continue;
                long value = cents(payment, "amount");
                if (value <= 0) continue;
                String dated = payment.optString("date");
                String timed = payment.optString("time", dated);
                LocalDate date = parseDay(dated);
                if (date == null) date = parseDay(timed);
                result.add(new DebtPayment(null, date, paymentTime(timed), value, payment.optString("note"), i));
            }
        }
        if (!external.isEmpty()) {
            JSONObject rows = transactionRows();
            for (Ledger.Entry entry : entries) {
                JSONObject payment = transaction(rows, entry.id);
                if (!external.equals(payment.optString("debtId"))) continue;
                String fallback = entry.note.equals(payment.optString("title")) ? "" : entry.note;
                result.add(new DebtPayment(entry, entry.date, entry.time, Math.max(0, paymentAmount(entry, payment, debt.currency)),
                        payment.optString("note", fallback), entry.id));
            }
        }
        result.sort(Comparator.comparing((DebtPayment payment) -> payment.date, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(payment -> payment.time, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparingLong(payment -> payment.order).reversed());
        return result;
    }

    long internalIdForPayment(Ledger.Entry payment) {
        String external = debtIn(transactionRows(), payment.id);
        JSONArray rows = debtRows();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject raw = rows.optJSONObject(i);
            if (raw != null && !external.isEmpty() && external.equals(raw.optString("id"))) return internalDebtId(raw);
        }
        return 0;
    }

    void saveDebt(DebtPages.Debt debt) {
        JSONArray rows = debtRows();
        JSONObject raw = debtRow(rows, debt.id);
        try {
            if (raw == null) {
                long id = debt.id == 0 ? System.currentTimeMillis() : debt.id;
                raw = new JSONObject().put("id", "shizhang-debt-" + id).put("replicaId", id);
                rows.put(raw);
            }
            raw.put("replicaId", internalDebtId(raw)).put("name", debt.name).put("kind", externalKind(debt.kind))
                    .put("currency", debt.currency).put("icon", debt.icon).put("note", debt.note)
                    .put("amount", BigDecimal.valueOf(debt.amount, 2))
                    .put("createdAt", (debt.recorded == null ? LocalDate.now() : debt.recorded).atStartOfDay().toString());
            if (debt.monthly > 0) raw.put("monthly", BigDecimal.valueOf(debt.monthly, 2));
            else raw.remove("monthly");
            if (debt.dueDay > 0) raw.put("dueDay", debt.dueDay);
            else raw.remove("dueDay");
            if (debt.dueDate != null) raw.put("dueDate", debt.dueDate.atStartOfDay().toString());
            else raw.remove("dueDate");
            long adjustment = debt.amount - debt.remaining() - paymentTotal(raw.optString("id"), debt.currency);
            raw.put("replicaAdjust", BigDecimal.valueOf(adjustment, 2));
            ledger.setExtra("debts", rows);
        } catch (JSONException error) {
            throw new IllegalArgumentException("无法保存欠款", error);
        }
    }

    void removeDebt(DebtPages.Debt debt) {
        JSONArray rows = debtRows();
        JSONObject raw = debtRow(rows, debt.id);
        if (raw == null) return;
        try {
            if (payments(debt.id).isEmpty()) {
                for (int i = 0; i < rows.length(); i++) if (rows.optJSONObject(i) == raw) { rows.remove(i); break; }
            } else raw.put("replicaArchived", true);
            ledger.setExtra("debts", rows);
        } catch (JSONException error) {
            throw new IllegalArgumentException("无法移除欠款", error);
        }
    }

    void adjustDebt(DebtPages.Debt debt, long remaining) {
        if (remaining < 0 || remaining > debt.amount) throw new IllegalArgumentException("剩余欠款需介于零与欠款总额之间");
        JSONArray rows = debtRows();
        JSONObject raw = debtRow(rows, debt.id);
        if (raw == null) throw new IllegalArgumentException("欠款已移除");
        long adjustment = debt.amount - remaining - paymentTotal(raw.optString("id"), debt.currency);
        try {
            raw.put("replicaAdjust", BigDecimal.valueOf(adjustment, 2));
            ledger.setExtra("debts", rows);
        } catch (JSONException error) {
            throw new IllegalArgumentException("无法调整欠款", error);
        }
    }

    void pay(DebtPages.Debt debt, long amount, long accountId, LocalDate date, String memo) {
        if (amount <= 0 || amount > debt.remaining()) throw new IllegalArgumentException("还款金额需大于零且不能超过欠款");
        if (accountId == 0) {
            recordUnlinkedPayment(debt.id, amount, date, memo);
            return;
        }
        String external = externalDebtId(debt.id);
        if (external.isEmpty()) throw new IllegalArgumentException("欠款已移除");
        if (!archive.has("debts")) ledger.setExtra("debts", debtRows());
        ledger.payDebt(external, debt.name, debt.currency, amount, accountId, date, memo);
    }

    long payFromAccount(DebtPages.Debt debt, long accountAmount, long accountId, LocalDate day, LocalTime time, String memo) {
        return payFromAccount(debt, null, accountAmount, accountId, day, time, memo);
    }

    long payFromAccount(DebtPages.Debt debt, Ledger.Entry previous, long accountAmount, long accountId,
                        LocalDate day, LocalTime time, String memo) {
        return ledger.reviseDebtPayment(debt.id, previous, accountAmount, accountId, day, time, memo);
    }

    long appliedPaymentAmount(DebtPages.Debt debt, Ledger.Entry payment) {
        if (payment == null) return 0;
        JSONObject row = activeDebtRow(debtRows(), debt.id);
        JSONObject raw = transaction(transactionRows(), payment.id);
        return row == null || !row.optString("id").equals(raw.optString("debtId")) ? 0
                : paymentAmount(payment, raw, row.optString("currency", debt.currency));
    }

    static final class PaymentTerms {
        final String debtId, name, currency;
        final long capacity, previouslyApplied;
        private final long principal, paidWithoutPayment;

        PaymentTerms(String debtId, String name, String currency, long principal, long paidWithoutPayment, long previouslyApplied) {
            this.debtId = debtId;
            this.name = name;
            this.currency = currency;
            this.principal = principal;
            this.paidWithoutPayment = paidWithoutPayment;
            this.previouslyApplied = previouslyApplied;
            capacity = remainingAfter(0);
        }

        long remainingAfter(long amount) {
            return principal - Math.max(0, Math.min(principal, paidWithoutPayment + amount));
        }
    }

    PaymentTerms paymentTerms(long debtId, Ledger.Entry previous) throws JSONException {
        JSONArray rows = debtRows();
        JSONObject row = activeDebtRow(rows, debtId);
        if (row == null || row.optString("id").isEmpty()) throw new IllegalArgumentException("欠款已移除");
        if (!archive.has("debts")) archive.put("debts", rows);
        String external = row.optString("id");
        String currency = row.optString("currency", "CNY");
        JSONObject prior = previous == null ? null : transaction(transactionRows(), previous.id);
        if (prior != null && !external.equals(prior.optString("debtId"))) {
            throw new IllegalArgumentException("这笔流水不属于该欠款");
        }
        long principal = cents(row, "amount");
        long paid = paymentTotal(external, currency, previous == null ? 0 : previous.id) + cents(row, "replicaAdjust");
        return new PaymentTerms(external, row.optString("name", "欠款"), currency, principal, paid,
                previous == null ? 0 : paymentAmount(previous, prior, currency));
    }

    private void recordUnlinkedPayment(long debtId, long amount, LocalDate date, String memo) {
        JSONArray debts = debtRows();
        JSONObject raw = debtRow(debts, debtId);
        if (raw == null) throw new IllegalArgumentException("欠款已移除");
        JSONArray payments = raw.optJSONArray("replicaPayments");
        if (payments == null) payments = new JSONArray();
        try {
            payments.put(new JSONObject().put("amount", BigDecimal.valueOf(amount, 2))
                    .put("date", date.toString()).put("note", memo));
            raw.put("replicaPayments", payments);
            ledger.setExtra("debts", debts);
        } catch (JSONException error) {
            throw new IllegalArgumentException("无法保存这笔还款", error);
        }
    }

    private JSONArray debtRows() {
        JSONArray stored = archive.optJSONArray("debts");
        if (stored != null) return stored;
        JSONArray sample = new JSONArray();
        if (!ledger.hasDemoData()) return sample;
        LocalDate today = LocalDate.now();
        try {
            sample.put(new JSONObject().put("id", "demo-car").put("name", "车贷").put("kind", "loan")
                    .put("currency", "CNY").put("icon", "bank").put("amount", 18000).put("replicaAdjust", 7500)
                    .put("dueDay", 20).put("monthly", 1500).put("createdAt", today.minusMonths(5).toString()));
            sample.put(new JSONObject().put("id", "demo-credit").put("name", "花呗").put("kind", "consumer")
                    .put("currency", "CNY").put("icon", "huabei").put("amount", 2460).put("replicaAdjust", 820)
                    .put("dueDay", 10).put("monthly", 820).put("createdAt", today.minusMonths(1).toString()));
            sample.put(new JSONObject().put("id", "demo-friend").put("name", "小林").put("kind", "person")
                    .put("currency", "CNY").put("icon", "person").put("amount", 3000).put("replicaAdjust", 1000)
                    .put("dueDate", today.plusMonths(3).withDayOfMonth(1).toString()).put("createdAt", today.minusMonths(1).toString()));
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        return sample;
    }

    private static JSONObject debtRow(JSONArray rows, long id) {
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && internalDebtId(row) == id) return row;
        }
        return null;
    }

    private static JSONObject activeDebtRow(JSONArray rows, long id) {
        Set<Long> identifiers = new HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && !row.optBoolean("replicaArchived", false) && reserveDebtId(row, identifiers) == id) return row;
        }
        return null;
    }

    private static long reserveDebtId(JSONObject row, Set<Long> identifiers) {
        long id = internalDebtId(row);
        while (!identifiers.add(id)) id++;
        return id;
    }

    private String externalDebtId(long id) {
        JSONObject row = debtRow(debtRows(), id);
        return row == null ? "" : row.optString("id");
    }

    private static long internalDebtId(JSONObject row) {
        return row.optLong("replicaId", 1L + Integer.toUnsignedLong(row.optString("id").hashCode()));
    }

    private JSONObject transactionRows() {
        JSONObject source = archive.optJSONObject("_shizhangSourceRows");
        JSONObject rows = source == null ? null : source.optJSONObject("txns");
        return rows == null ? new JSONObject() : rows;
    }

    private static JSONObject transaction(JSONObject rows, long id) {
        JSONObject context = rows.optJSONObject(Long.toString(id));
        JSONObject raw = context == null ? null : context.optJSONObject("raw");
        return raw == null ? new JSONObject() : raw;
    }

    private static String debtIn(JSONObject rows, long id) {
        return transaction(rows, id).optString("debtId", "");
    }

    private long paymentTotal(String related, String currency) {
        return paymentTotal(related, currency, 0);
    }

    private long paymentTotal(String related, String currency, long excludedEntry) {
        if (related.isEmpty()) return 0;
        JSONObject raw = transactionRows();
        long paid = 0;
        JSONArray debts = debtRows();
        for (int i = 0; i < debts.length(); i++) {
            JSONObject debt = debts.optJSONObject(i);
            if (debt == null || !related.equals(debt.optString("id"))) continue;
            JSONArray payments = debt.optJSONArray("replicaPayments");
            if (payments != null) {
                for (int j = 0; j < payments.length(); j++) {
                    JSONObject payment = payments.optJSONObject(j);
                    if (payment != null) paid += cents(payment, "amount");
                }
            }
            break;
        }
        for (Ledger.Entry entry : entries) {
            if (entry.id == excludedEntry || !related.equals(debtIn(raw, entry.id))) continue;
            paid += paymentAmount(entry, transaction(raw, entry.id), currency);
        }
        return paid;
    }

    private long paymentAmount(Ledger.Entry entry, JSONObject metadata, String currency) {
        if (metadata.has("replicaDebtAmount")) return cents(metadata, "replicaDebtAmount");
        if (entry.currency.equals(currency)) return Math.max(0, Math.abs(entry.nativeCents));
        if (rates == null) return 0;
        try {
            return Math.max(0, Math.abs(rates.convert(entry.cents, "CNY", currency)));
        } catch (IllegalArgumentException | ArithmeticException ignored) {
            return 0;
        }
    }

    private static LocalTime paymentTime(String value) {
        try {
            return value.indexOf('T') >= 0 ? LocalDateTime.parse(value).toLocalTime() : LocalTime.parse(value);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static LocalDate parseDay(String value) {
        try { return value.length() < 10 ? null : LocalDate.parse(value.substring(0, 10)); }
        catch (java.time.format.DateTimeParseException ignored) { return null; }
    }

    private static long cents(JSONObject row, String key) {
        try {
            return new BigDecimal(row.optString(key, "0")).movePointRight(2)
                    .setScale(0, RoundingMode.HALF_EVEN).longValueExact();
        } catch (NumberFormatException | ArithmeticException ignored) {
            return 0;
        }
    }

    private static String kind(String raw) {
        switch (raw) {
            case "credit": return "CREDIT";
            case "consumer": case "installment": return "INSTALLMENT";
            case "loan": return "LOAN";
            case "person": return "PERSONAL";
            default: return "OTHER";
        }
    }

    private static String externalKind(String kind) {
        switch (kind) {
            case "CREDIT": return "credit";
            case "INSTALLMENT": return "consumer";
            case "LOAN": return "loan";
            case "PERSONAL": return "person";
            default: return "other";
        }
    }

    private static String quickCategoryId(String raw) {
        if (raw.equals("coffee")) return "drink";
        return raw.isEmpty() ? "other" : raw;
    }

    private static String merchantLabel(JSONObject row) {
        String merchant = row.isNull("merchant") ? "" : row.optString("merchant", "");
        return merchant.equals("luckin") ? row.optString("replicaMerchantName", "瑞幸咖啡") : merchant;
    }
}
