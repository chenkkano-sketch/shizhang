package io.tallygarden.ledger;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class Ledger extends SQLiteOpenHelper {
    private static final int SCHEMA_VERSION = 16;
    private static final String DEMO_DATABASE = "ledger-demo.sqlite";
    static final long UNASSIGNED_ACCOUNT = -1L;
    static final String UNASSIGNED_ACCOUNT_NAME = "未指定账户";
    static final Account UNASSIGNED = new Account(UNASSIGNED_ACCOUNT, UNASSIGNED_ACCOUNT_NAME, 0,
            "", "", "CNY", "", 0, false);
    private static final String ARCHIVE_KEY = "archive";
    private static final String ARCHIVE_CHUNK = "archive.part.";
    private static final String ARCHIVE_HEADER = "chunks:";
    private static final int ARCHIVE_CHARS = 32 * 1024;
    private final Context context;
    private final ExchangeRates rates;
    private final boolean demo;
    static final class Account {
        final long id, opening;
        final String name, type, suffix, currency, icon;
        final int color;
        final boolean trackBalance;
        final Integer colorEnd;
        final Boolean darkText;
        final CardTerms cardTerms;

        Account(long id, String name, long opening) {
            this(id, name, opening, "", "", "CNY", "", 0, true);
        }

        Account(long id, String name, long opening, String type, String suffix, String currency, String icon, int color,
                boolean trackBalance) {
            this(id, name, opening, type, suffix, currency, icon, color, trackBalance, null, null);
        }

        Account(long id, String name, long opening, String type, String suffix, String currency, String icon, int color,
                boolean trackBalance, Integer colorEnd, Boolean darkText) {
            this(id, name, opening, type, suffix, currency, icon, color, trackBalance, colorEnd, darkText, CardTerms.EMPTY);
        }

        Account(long id, String name, long opening, String type, String suffix, String currency, String icon, int color,
                boolean trackBalance, Integer colorEnd, Boolean darkText, CardTerms cardTerms) {
            this.id = id;
            this.name = name;
            this.opening = opening;
            this.type = type;
            this.suffix = suffix;
            this.currency = currency;
            this.icon = icon;
            this.color = color;
            this.trackBalance = trackBalance;
            this.colorEnd = colorEnd;
            this.darkText = darkText;
            this.cardTerms = cardTerms;
        }

        boolean isCredit() {
            return isCreditType(type) || type.isEmpty() && name.contains("信用");
        }

        static boolean isCreditType(String type) {
            return type.equals("信用卡") || type.equals("花呗白条");
        }
    }

    static final class CardTerms {
        static final int MAX_TITLE = 40;
        static final List<String> CHIPS = Collections.unmodifiableList(Arrays.asList("gold", "silver", "rose", "black"));
        static final List<String> NETWORKS = Collections.unmodifiableList(Arrays.asList(
                "unionpay", "visa", "mastercard", "jcb", "amex"));
        static final CardTerms EMPTY = new CardTerms(null, null, null, null);
        final String mark, region, face, chip, network, title;
        final Long limit;
        final Integer dueDay;

        CardTerms(String mark, String region, Long limit, Integer dueDay) {
            this(mark, region, limit, dueDay, null);
        }

        CardTerms(String mark, String region, Long limit, Integer dueDay, String face) {
            this(mark, region, limit, dueDay, face, null, null);
        }

        CardTerms(String mark, String region, Long limit, Integer dueDay, String face, String chip, String network) {
            this(mark, region, limit, dueDay, face, chip, network, null);
        }

        CardTerms(String mark, String region, Long limit, Integer dueDay, String face, String chip, String network,
                  String title) {
            this.mark = mark;
            this.region = region;
            this.limit = limit;
            this.dueDay = dueDay;
            this.face = face;
            // A legacy mark can identify a palette. Only explicit selections decorate the card.
            this.chip = CHIPS.contains(chip) ? chip : null;
            this.network = NETWORKS.contains(network) ? network : null;
            this.title = cleanTitle(title);
        }

        static String cleanTitle(String value) {
            if (value == null) return null;
            String title = value.trim();
            if (title.isEmpty() || title.length() > MAX_TITLE) return null;
            for (int i = 0; i < title.length(); i++) {
                char c = title.charAt(i);
                if (Character.isISOControl(c) || c == '\u2028' || c == '\u2029') return null;
            }
            return title;
        }

        String displayTitle(String accountName) {
            return title == null ? accountName : title;
        }

        boolean isEmpty() {
            return mark == null && region == null && limit == null && dueDay == null && face == null
                    && chip == null && network == null && title == null;
        }

        LocalDate nextDueDate(LocalDate today) {
            if (dueDay == null || dueDay == 0) return null;
            java.time.YearMonth month = java.time.YearMonth.from(today);
            LocalDate inMonth = month.atDay(Math.min(dueDay, month.lengthOfMonth()));
            if (!inMonth.isBefore(today)) return inMonth;
            java.time.YearMonth next = month.plusMonths(1);
            return next.atDay(Math.min(dueDay, next.lengthOfMonth()));
        }
    }

    static final class Entry {
        final long id, cents, account, rule, transfer, nativeCents, accountCents, refundOf;
        final LocalDate date;
        final LocalTime time;
        final String category, subcategory, note, currency, appName, appIcon;

        Entry(long id, long cents, long account, long rule, LocalDate date, String category, String note) {
            this(id, cents, account, rule, date, category, note, LocalTime.now(), 0);
        }

        Entry(long id, long cents, long account, long rule, LocalDate date, String category, String note, LocalTime time) {
            this(id, cents, account, rule, date, category, note, time, 0);
        }

        Entry(long id, long cents, long account, long rule, LocalDate date, String category, String note,
                LocalTime time, long transfer) {
            this(id, cents, account, rule, date, category, note, time, transfer, cents, "CNY", cents);
        }

        Entry(long id, long cents, long account, long rule, LocalDate date, String category, String note,
                LocalTime time, long transfer, long nativeCents, String currency, long accountCents) {
            this(id, cents, account, rule, date, category, note, time, transfer, nativeCents, currency, accountCents, "", "");
        }

        Entry(long id, long cents, long account, long rule, LocalDate date, String category, String note,
                LocalTime time, long transfer, long nativeCents, String currency, long accountCents,
                String appName, String appIcon) {
            this(id, cents, account, rule, date, category, note, time, transfer, nativeCents, currency,
                    accountCents, appName, appIcon, "");
        }

        Entry(long id, long cents, long account, long rule, LocalDate date, String category, String note,
                LocalTime time, long transfer, long nativeCents, String currency, long accountCents,
                String appName, String appIcon, String subcategory) {
            this(id, cents, account, rule, date, category, note, time, transfer, nativeCents, currency, accountCents,
                    appName, appIcon, subcategory, 0);
        }

        Entry(long id, long cents, long account, long rule, LocalDate date, String category, String note,
                LocalTime time, long transfer, long nativeCents, String currency, long accountCents,
                String appName, String appIcon, String subcategory, long refundOf) {
            this.refundOf = refundOf;
            this.id = id;
            this.cents = cents;
            this.account = account;
            this.rule = rule;
            this.date = date;
            this.category = category;
            this.subcategory = transfer == 0 && subcategory != null ? subcategory : "";
            this.note = note;
            this.time = time;
            this.transfer = transfer;
            this.nativeCents = nativeCents;
            this.currency = currency;
            this.accountCents = accountCents;
            this.appName = appName;
            this.appIcon = appIcon;
        }

        String displayCategory() {
            return rule != 0 && "数码".equals(category) ? "订阅" : category;
        }

        String categoryPath() {
            return subcategory.isEmpty() ? displayCategory() : displayCategory() + " · " + subcategory;
        }
    }

    static final class Rule {
        enum Status {
            ACTIVE("active"), PAUSED("paused"), CANCELLED("cancelled");

            final String value;

            Status(String value) {
                this.value = value;
            }

            static Status read(String value, boolean enabled) {
                if (CANCELLED.value.equals(value)) return CANCELLED;
                return enabled && !PAUSED.value.equals(value) ? ACTIVE : PAUSED;
            }
        }

        final long id, cents, account, nativeCents;
        final LocalDate start, endDate;
        final String name, category, frequency, note, currency, alias, service;
        final int reminderDays;
        final boolean active;
        final Status status;
        final Set<LocalDate> skipped;

        Rule(long id, long cents, long account, LocalDate start, String name, String category) {
            this(id, cents, account, start, name, category, "MONTHLY", "", "CNY");
        }

        Rule(long id, long cents, long account, LocalDate start, String name, String category, String frequency,
                String note, String currency) {
            this(id, cents, account, start, name, category, frequency, note, currency, 1, "");
        }

        Rule(long id, long cents, long account, LocalDate start, String name, String category, String frequency,
                String note, String currency, int reminderDays, String alias) {
            this(id, cents, account, start, name, category, frequency, note, currency, reminderDays, alias, cents, true);
        }

        Rule(long id, long cents, long account, LocalDate start, String name, String category, String frequency,
                String note, String currency, int reminderDays, String alias, long nativeCents, boolean active) {
            this(id, cents, account, start, name, category, frequency, note, currency, reminderDays, alias,
                    nativeCents, active, Collections.emptySet());
        }

        Rule(long id, long cents, long account, LocalDate start, String name, String category, String frequency,
                String note, String currency, int reminderDays, String alias, long nativeCents, boolean active,
                Set<LocalDate> skipped) {
            this(id, cents, account, start, name, category, frequency, note, currency, reminderDays, alias,
                    nativeCents, active, skipped, "");
        }

        Rule(long id, long cents, long account, LocalDate start, String name, String category, String frequency,
                String note, String currency, int reminderDays, String alias, long nativeCents, boolean active,
                String service) {
            this(id, cents, account, start, name, category, frequency, note, currency, reminderDays, alias,
                    nativeCents, active, Collections.emptySet(), service);
        }

        Rule(long id, long cents, long account, LocalDate start, String name, String category, String frequency,
                String note, String currency, int reminderDays, String alias, long nativeCents, boolean active,
                Set<LocalDate> skipped, String service) {
            this(id, cents, account, start, name, category, frequency, note, currency, reminderDays, alias, nativeCents,
                    skipped, service, active ? Status.ACTIVE : Status.PAUSED, null);
        }

        Rule(long id, long cents, long account, LocalDate start, String name, String category, String frequency,
                String note, String currency, int reminderDays, String alias, long nativeCents,
                Set<LocalDate> skipped, String service, Status status, LocalDate endDate) {
            this.id = id;
            this.cents = cents;
            this.account = account;
            this.start = start;
            this.name = name;
            this.category = category;
            this.frequency = frequency;
            this.note = note;
            this.currency = currency;
            this.reminderDays = reminderDays;
            this.alias = alias;
            this.nativeCents = nativeCents;
            this.active = status == Status.ACTIVE;
            this.status = status;
            this.endDate = endDate;
            this.skipped = skipped;
            this.service = service;
        }

        int paymentsPerYear() {
            switch (frequency) {
                case "WEEKLY": return 52;
                case "QUARTERLY": return 4;
                case "SEMIANNUAL": return 2;
                case "YEARLY": return 1;
                default: return 12;
            }
        }
    }

    static final class Occurrence {
        final Rule rule;
        final LocalDate date;

        Occurrence(Rule rule, LocalDate date) {
            this.rule = rule;
            this.date = date;
        }
    }

    Ledger(Context context) {
        this(context, DemoMode.enabled(context));
    }

    static String databaseName(boolean demo) {
        return demo ? DEMO_DATABASE : "ledger.sqlite";
    }

    // Select both stores from the same snapshot, even if the mode changes while this helper is open.
    Ledger(Context context, boolean demo) {
        super(context, databaseName(demo), null, SCHEMA_VERSION);
        this.context = context.getApplicationContext();
        this.demo = demo;
        rates = new ExchangeRates(context, demo);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE accounts (id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE, opening INTEGER NOT NULL, " +
                "type TEXT NOT NULL DEFAULT '', suffix TEXT NOT NULL DEFAULT '', currency TEXT NOT NULL DEFAULT 'CNY', " +
                "icon TEXT NOT NULL DEFAULT '', color INTEGER NOT NULL DEFAULT 0, track_balance INTEGER NOT NULL DEFAULT 1, " +
                "color_end INTEGER, dark_text INTEGER, card_mark TEXT, card_region TEXT, credit_limit INTEGER, due_day INTEGER, " +
                "sort_order INTEGER, card_face TEXT, card_chip TEXT, card_network TEXT, card_title TEXT)");
        db.execSQL("CREATE TABLE rules (id INTEGER PRIMARY KEY AUTOINCREMENT, cents INTEGER NOT NULL, " +
                "account_id INTEGER NOT NULL REFERENCES accounts(id), start_day TEXT NOT NULL, " +
                "name TEXT NOT NULL, category TEXT NOT NULL, frequency TEXT NOT NULL DEFAULT 'MONTHLY', " +
                "note TEXT NOT NULL DEFAULT '', currency TEXT NOT NULL DEFAULT 'CNY', " +
                "reminder_days INTEGER NOT NULL DEFAULT 1, alias TEXT NOT NULL DEFAULT '', native_cents INTEGER, " +
                "active INTEGER NOT NULL DEFAULT 1, service TEXT NOT NULL DEFAULT '', " +
                "status TEXT NOT NULL DEFAULT 'active', end_day TEXT)");
        db.execSQL("CREATE TABLE transfers (id INTEGER PRIMARY KEY)");
        db.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY, cents INTEGER NOT NULL, " +
                "account_id INTEGER NOT NULL REFERENCES accounts(id), rule_id INTEGER REFERENCES rules(id) ON DELETE SET NULL, " +
                "day TEXT NOT NULL, category TEXT NOT NULL, note TEXT NOT NULL, occur_time TEXT NOT NULL DEFAULT '00:00:00', " +
                "transfer_id INTEGER REFERENCES transfers(id), native_cents INTEGER, " +
                "native_currency TEXT NOT NULL DEFAULT 'CNY', account_cents INTEGER, " +
                "app_name TEXT NOT NULL DEFAULT '', app_icon TEXT NOT NULL DEFAULT '', " +
                "subcategory TEXT NOT NULL DEFAULT '', refund_of INTEGER REFERENCES entries(id) " +
                "ON DELETE CASCADE DEFERRABLE INITIALLY DEFERRED, UNIQUE(rule_id, day))");
        db.execSQL("CREATE INDEX entries_refund ON entries(refund_of) WHERE refund_of IS NOT NULL");
        db.execSQL("CREATE INDEX entries_day ON entries(day DESC, occur_time DESC, id DESC)");
        db.execSQL("CREATE INDEX entries_category ON entries(category, subcategory)");
        db.execSQL("CREATE TABLE app_state (key TEXT PRIMARY KEY, value INTEGER NOT NULL)");
        createExtras(db);
        db.insertOrThrow("accounts", null, accountValues("日常账户", 0));
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("CREATE TABLE transfers (id INTEGER PRIMARY KEY)");
            db.execSQL("ALTER TABLE entries ADD COLUMN occur_time TEXT NOT NULL DEFAULT '00:00:00'");
            db.execSQL("ALTER TABLE entries ADD COLUMN transfer_id INTEGER REFERENCES transfers(id)");
            db.execSQL("DROP INDEX entries_day");
            db.execSQL("CREATE INDEX entries_day ON entries(day DESC, occur_time DESC, id DESC)");
            db.execSQL("CREATE TABLE app_state (key TEXT PRIMARY KEY, value INTEGER NOT NULL)");
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE accounts ADD COLUMN type TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE accounts ADD COLUMN suffix TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE accounts ADD COLUMN currency TEXT NOT NULL DEFAULT 'CNY'");
            db.execSQL("ALTER TABLE accounts ADD COLUMN icon TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE accounts ADD COLUMN color INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE accounts ADD COLUMN track_balance INTEGER NOT NULL DEFAULT 1");
            db.execSQL("ALTER TABLE rules ADD COLUMN frequency TEXT NOT NULL DEFAULT 'MONTHLY'");
            db.execSQL("ALTER TABLE rules ADD COLUMN note TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE rules ADD COLUMN currency TEXT NOT NULL DEFAULT 'CNY'");
            db.execSQL("ALTER TABLE rules ADD COLUMN reminder_days INTEGER NOT NULL DEFAULT 1");
            db.execSQL("ALTER TABLE rules ADD COLUMN alias TEXT NOT NULL DEFAULT ''");
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE entries ADD COLUMN native_cents INTEGER");
            db.execSQL("ALTER TABLE entries ADD COLUMN native_currency TEXT NOT NULL DEFAULT 'CNY'");
            db.execSQL("ALTER TABLE entries ADD COLUMN account_cents INTEGER");
            db.execSQL("ALTER TABLE rules ADD COLUMN native_cents INTEGER");
            db.execSQL("ALTER TABLE rules ADD COLUMN active INTEGER NOT NULL DEFAULT 1");
            createExtras(db);
        }
        if (oldVersion < 5) migrateArchive(db);
        // The pre-v7 upgrade also writes all CardTerms fields when restoring retained account rows.
        if (oldVersion < 13) db.execSQL("ALTER TABLE accounts ADD COLUMN card_face TEXT");
        if (oldVersion < 14) {
            db.execSQL("ALTER TABLE accounts ADD COLUMN card_chip TEXT");
            db.execSQL("ALTER TABLE accounts ADD COLUMN card_network TEXT");
        }
        if (oldVersion < 15) db.execSQL("ALTER TABLE accounts ADD COLUMN card_title TEXT");
        if (oldVersion < 16) {
            db.execSQL("ALTER TABLE entries ADD COLUMN refund_of INTEGER REFERENCES entries(id) " +
                    "ON DELETE CASCADE DEFERRABLE INITIALLY DEFERRED");
            db.execSQL("CREATE INDEX entries_refund ON entries(refund_of) WHERE refund_of IS NOT NULL");
        }
        if (oldVersion < 7) migrateCardFields(db, oldVersion < 6);
        if (oldVersion < 8) migrateRuleService(db);
        if (oldVersion < 9) migrateRuleStatus(db);
        if (oldVersion < 10) db.execSQL("ALTER TABLE accounts ADD COLUMN sort_order INTEGER");
        if (oldVersion < 11) {
            // Older shortcuts only recorded the merchant. Its name is not proof of the app used.
            db.execSQL("ALTER TABLE entries ADD COLUMN app_name TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE entries ADD COLUMN app_icon TEXT NOT NULL DEFAULT ''");
        }
        if (oldVersion < 12) {
            db.execSQL("ALTER TABLE entries ADD COLUMN subcategory TEXT NOT NULL DEFAULT ''");
            db.execSQL("CREATE INDEX entries_category ON entries(category, subcategory)");
        }
        if (newVersion > SCHEMA_VERSION) throw new IllegalStateException("Unsupported ledger schema " + newVersion);
    }

    private static void createExtras(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE rule_skips (rule_id INTEGER NOT NULL REFERENCES rules(id) ON DELETE CASCADE, " +
                "day TEXT NOT NULL, PRIMARY KEY (rule_id, day))");
        db.execSQL("CREATE TABLE ledger_extras (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
    }

    List<Account> accounts() {
        List<Account> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id, name, opening, type, suffix, currency, icon, color, track_balance, color_end, dark_text, " +
                        "card_mark, card_region, credit_limit, due_day, card_face, card_chip, card_network, card_title " +
                        "FROM accounts WHERE id > 0 ORDER BY sort_order IS NULL, sort_order, id", null)) {
            while (cursor.moveToNext()) {
                result.add(new Account(cursor.getLong(0), cursor.getString(1), cursor.getLong(2), cursor.getString(3),
                        cursor.getString(4), cursor.getString(5), cursor.getString(6), cursor.getInt(7), cursor.getInt(8) != 0,
                        cursor.isNull(9) ? null : cursor.getInt(9), cursor.isNull(10) ? null : cursor.getInt(10) != 0,
                        new CardTerms(cursor.getString(11), cursor.getString(12), cursor.isNull(13) ? null : cursor.getLong(13),
                                cursor.isNull(14) ? null : cursor.getInt(14), cursor.getString(15),
                                cursor.getString(16), cursor.getString(17), cursor.getString(18))));
            }
        }
        return result;
    }

    void reorderAccounts(List<Long> orderedIds) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Set<Long> remaining = new HashSet<>();
            try (Cursor rows = db.rawQuery("SELECT id FROM accounts WHERE id > 0", null)) {
                while (rows.moveToNext()) remaining.add(rows.getLong(0));
            }
            if (orderedIds == null || orderedIds.size() != remaining.size()) {
                throw new IllegalArgumentException("账户列表已变化，请重新排序");
            }
            ContentValues values = new ContentValues(1);
            int position = 0;
            for (Long id : orderedIds) {
                if (!remaining.remove(id)) throw new IllegalArgumentException("账户已变更或重复，请重新排序");
                values.put("sort_order", position++);
                db.update("accounts", values, "id = ?", idArgs(id));
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    List<Entry> entries() {
        List<Entry> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id, cents, account_id, rule_id, day, category, note, occur_time, transfer_id, " +
                        "native_cents, native_currency, account_cents, app_name, app_icon, subcategory, refund_of " +
                        "FROM entries ORDER BY day DESC, occur_time DESC, id DESC", null)) {
            while (cursor.moveToNext()) {
                long cents = cursor.getLong(1);
                result.add(new Entry(cursor.getLong(0), cents, cursor.getLong(2), cursor.getLong(3),
                        LocalDate.parse(cursor.getString(4)), cursor.getString(5), cursor.getString(6),
                        LocalTime.parse(cursor.getString(7)), cursor.getLong(8),
                        cursor.isNull(9) ? cents : cursor.getLong(9), cursor.getString(10),
                        cursor.isNull(11) ? cents : cursor.getLong(11), cursor.getString(12), cursor.getString(13),
                        cursor.getString(14), cursor.getLong(15)));
            }
        }
        return result;
    }

    List<Rule> rules() {
        List<Rule> result = new ArrayList<>();
        Map<Long, Set<LocalDate>> skippedByRule = new HashMap<>();
        try (Cursor skip = getReadableDatabase().rawQuery("SELECT rule_id, day FROM rule_skips", null)) {
            while (skip.moveToNext()) skippedByRule.computeIfAbsent(skip.getLong(0), id -> new HashSet<>())
                    .add(LocalDate.parse(skip.getString(1)));
        }
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id, cents, account_id, start_day, name, category, frequency, note, currency, reminder_days, alias, " +
                        "native_cents, active, service, status, end_day " +
                        "FROM rules ORDER BY start_day, id", null)) {
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                long saved = cursor.getLong(1);
                String currency = cursor.getString(8);
                long nativeCents = cursor.isNull(11) ? saved : cursor.getLong(11);
                long base = rates.hasRate(currency) ? rates.convert(nativeCents, currency, "CNY") : saved;
                result.add(new Rule(id, base, cursor.getLong(2),
                        LocalDate.parse(cursor.getString(3)), cursor.getString(4), cursor.getString(5),
                        cursor.getString(6), cursor.getString(7), currency, cursor.getInt(9),
                        cursor.getString(10), nativeCents,
                        skippedByRule.getOrDefault(id, Collections.emptySet()), cursor.getString(13),
                        Rule.Status.read(cursor.getString(14), cursor.getInt(12) != 0),
                        cursor.isNull(15) ? null : LocalDate.parse(cursor.getString(15))));
            }
        }
        return result;
    }

    void saveAccount(long id, String name, long opening) {
        saveAccountValues(id, accountValues(name, opening));
    }

    void saveAccount(long id, String name, long opening, String type, String suffix, String currency, String icon, int color,
            boolean trackBalance) {
        Account previous = id == 0 ? null : account(id);
        Integer colorEnd = previous != null && previous.color == color ? previous.colorEnd : null;
        Boolean darkText = previous != null && previous.color == color ? previous.darkText : null;
        Account updated = new Account(id, name, opening, type, suffix, currency, icon, color, trackBalance, colorEnd, darkText,
                previous == null ? CardTerms.EMPTY : previous.cardTerms);
        saveAccountValues(id, accountValues(updated, opening));
    }

    private long saveAccountValues(long id, ContentValues values) {
        SQLiteDatabase db = getWritableDatabase();
        if (id == 0) {
            boolean ownsTransaction = !db.inTransaction();
            if (ownsTransaction) db.beginTransaction();
            try {
                long nextId = android.database.DatabaseUtils.longForQuery(db,
                        "SELECT COALESCE(MAX(id), 0) + 1 FROM accounts WHERE id > 0", null);
                values.put("id", nextId);
                db.insertOrThrow("accounts", null, values);
                if (ownsTransaction) db.setTransactionSuccessful();
                return nextId;
            } finally {
                if (ownsTransaction) db.endTransaction();
            }
        } else {
            db.update("accounts", values, "id = ?", idArgs(id));
            return id;
        }
    }

    void detachAccount(long id) {
        if (id <= 0) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            String[] selection = idArgs(id);
            try (Cursor account = db.rawQuery("SELECT id FROM accounts WHERE id = ?", selection)) {
                if (!account.moveToFirst()) {
                    db.setTransactionSuccessful();
                    return;
                }
            }
            JSONObject archive = readExtras(db);
            boolean savedDemoTemplates = !archive.has("quick") && hasDemoData();
            if (savedDemoTemplates) {
                BookExtras extras = new BookExtras(this, rates, accounts(), Collections.emptyList());
                archive.put("quick", extras.templateRows(extras.templates()));
            }
            ensureUnassignedAccount(db);
            ContentValues detached = new ContentValues();
            detached.put("account_id", UNASSIGNED_ACCOUNT);
            db.update("entries", detached, "account_id = ?", selection);
            db.update("rules", detached, "account_id = ?", selection);
            db.delete("accounts", "id = ?", selection);
            MerchantCorrections.detachAccount(db, id);
            if (BookExtras.detachAccount(archive, id) || savedDemoTemplates) storeExtras(db, archive);
            db.setTransactionSuccessful();
        } catch (JSONException error) {
            throw new IllegalArgumentException("无法保留账户关联的记录", error);
        } finally {
            db.endTransaction();
        }
    }

    private static void ensureUnassignedAccount(SQLiteDatabase db) {
        if (android.database.DatabaseUtils.longForQuery(db,
                "SELECT COUNT(*) FROM accounts WHERE id = ?", idArgs(UNASSIGNED_ACCOUNT)) != 0) return;
        String name = UNASSIGNED_ACCOUNT_NAME;
        while (android.database.DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM accounts WHERE name = ?",
                new String[]{name}) != 0) name += " ";
        ContentValues values = accountValues(name, 0);
        values.put("id", UNASSIGNED_ACCOUNT);
        values.put("track_balance", 0);
        db.insertOrThrow("accounts", null, values);
    }

    private static ContentValues accountValues(String name, long opening) {
        ContentValues values = new ContentValues();
        values.put("name", name);
        values.put("opening", opening);
        return values;
    }

    private static ContentValues accountValues(Account account, long opening) {
        ContentValues values = accountValues(account.name, opening);
        values.put("type", account.type);
        values.put("suffix", account.suffix);
        values.put("currency", account.currency);
        values.put("icon", account.icon);
        values.put("color", account.color);
        values.put("track_balance", account.trackBalance ? 1 : 0);
        putAccountAppearance(values, account.colorEnd, account.darkText);
        putCardFields(values, account.cardTerms);
        return values;
    }

    private static void putAccountAppearance(ContentValues values, Integer colorEnd, Boolean darkText) {
        values.put("color_end", colorEnd);
        Integer contrast = darkText == null ? null : darkText ? 1 : 0;
        values.put("dark_text", contrast);
    }

    private static void putCardFields(ContentValues values, CardTerms terms) {
        values.put("card_mark", terms.mark);
        values.put("card_region", terms.region);
        values.put("credit_limit", terms.limit);
        values.put("due_day", terms.dueDay);
        values.put("card_face", terms.face);
        values.put("card_chip", terms.chip);
        values.put("card_network", terms.network);
        values.put("card_title", terms.title);
    }

    private static ContentValues entryValues(Entry entry) {
        ContentValues values = new ContentValues();
        values.put("cents", entry.cents);
        values.put("account_id", entry.account);
        if (entry.rule != 0) values.put("rule_id", entry.rule);
        values.put("day", entry.date.toString());
        values.put("category", entry.category);
        values.put("subcategory", entry.subcategory);
        values.put("note", entry.note);
        values.put("occur_time", entry.time.toString());
        if (entry.transfer != 0) values.put("transfer_id", entry.transfer);
        values.put("native_cents", entry.nativeCents);
        values.put("native_currency", entry.currency);
        values.put("account_cents", entry.accountCents);
        if (entry.refundOf != 0) values.put("refund_of", entry.refundOf);
        values.put("app_name", entry.appName);
        values.put("app_icon", entry.appIcon);
        return values;
    }

    long saveEntry(Entry entry) {
        ContentValues values = entryValues(entry);
        if (entry.id == 0) {
            return getWritableDatabase().insertOrThrow("entries", null, values);
        }
        getWritableDatabase().update("entries", values, "id = ?", idArgs(entry.id));
        return entry.id;
    }

    /** Re-read inside the write transaction. Two open receipts cannot refund the same funds twice. */
    void refund(Entry original, long expectedRemaining, long amount, LocalDate date, String note) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            List<Entry> all = entries();
            Entry current = null;
            for (Entry row : all) if (row.id == original.id) { current = row; break; }
            if (!Refunds.eligible(current) || current.account != original.account
                    || current.nativeCents != original.nativeCents || !current.currency.equals(original.currency)
                    || !current.date.equals(original.date) || !current.time.equals(original.time)) {
                throw new IllegalArgumentException("原账单已更改，请重新打开");
            }
            Refunds summary = new Refunds(current, all);
            if (summary.remaining() != expectedRemaining) throw new IllegalArgumentException("可退金额已变化，请重新打开账单");
            if (date.isAfter(LocalDate.now())) throw new IllegalArgumentException("退款时间不能晚于今天");
            saveEntry(summary.create(amount, date, LocalTime.now().withNano(0), note));
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void saveTransaction(Entry draft, String merchant, String remark) {
        saveTransaction(draft, merchant, remark, null, null);
    }

    void saveRecognizedTransaction(Entry draft, String merchant, String remark, MerchantNames.Change reading) {
        saveTransaction(draft, merchant, remark, reading, null);
    }

    boolean trySaveQuickExpense(Entry draft, String merchant, String remark, List<Entry> history, MerchantNames.Change reading) {
        if (history == null || !MerchantCorrections.quickEnabled(context)
                || draft.id != 0 || draft.transfer != 0 || draft.rule != 0 || !draft.subcategory.isEmpty()
                || draft.nativeCents >= 0 || draft.nativeCents < -99_999_999_999L || !"CNY".equals(draft.currency)
                || MerchantCorrections.key(merchant).isEmpty()) return false;
        return saveTransaction(draft, merchant, remark, reading, history);
    }

    private boolean saveTransaction(Entry draft, String merchant, String remark, MerchantNames.Change reading,
                                    List<Entry> quickHistory) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Account account = account(draft.account);
            // Read the metadata once, before inserting. The current purchase cannot count toward its own threshold.
            JSONObject extras = draft.id != 0 || !merchant.isEmpty() ? readExtras(db) : null;
            if (quickHistory != null) {
                MerchantCorrections.Rule memory = MerchantCorrections.lookup(db, merchant);
                if (memory == null || memory.accountId != draft.account || !"CNY".equals(account.currency)) return false;
                CategoryCatalog.Item category = memory.category(new CategoryCatalog(context, demo).visible(false));
                if (category == null || !category.name.equals(draft.category) || !MerchantCorrections.hasHistory(
                        quickHistory, LedgerBackup.retainedTransactions(extras), merchant)) return false;
            }
            Entry old = null;
            if (draft.id != 0) {
                for (Entry entry : entries()) if (entry.id == draft.id) { old = entry; break; }
                if (old == null || old.transfer != 0) throw new IllegalArgumentException("这笔流水已更改，请重新打开");
                if (old.refundOf != 0) throw new IllegalArgumentException("请在原账单撤销退款后重新登记");
                if ((old.nativeCents != draft.nativeCents || old.account != draft.account || !old.date.equals(draft.date))
                        && android.database.DatabaseUtils.longForQuery(db,
                        "SELECT COUNT(*) FROM entries WHERE refund_of = ?", idArgs(old.id)) != 0) {
                    throw new IllegalArgumentException("已有退款，修改金额、账户或日期前请先撤销退款");
                }
            }
            String currency = draft.currency == null || draft.currency.isEmpty() ? account.currency : draft.currency;
            if (old != null && old.account == account.id) currency = old.currency;
            boolean sameAmount = old != null && old.account == account.id && old.nativeCents == draft.nativeCents;
            long base = sameAmount ? old.cents : rates.convert(draft.nativeCents, currency, "CNY");
            long accountAmount = sameAmount ? old.accountCents
                    : rates.convert(draft.nativeCents, currency, account.currency);
            long rule = old == null ? draft.rule : old.rule;
            Entry saved = new Entry(draft.id, base, draft.account, rule, draft.date, draft.category, draft.note,
                    draft.time, 0, draft.nativeCents, currency, accountAmount, draft.appName, draft.appIcon,
                    draft.subcategory);
            boolean unchanged = old != null && old.displayCategory().equals(saved.displayCategory())
                    && old.subcategory.equals(saved.subcategory) && (old.nativeCents > 0) == (saved.nativeCents > 0);
            if (!unchanged && !saved.subcategory.isEmpty()) {
                CategoryCatalog.Item child = new CategoryCatalog(context, demo).forEntry(saved);
                if (child == null || child.parentId.isEmpty()) {
                    throw new IllegalArgumentException("二级分类已更改，请重新选择分类");
                }
            }
            if (account.id == UNASSIGNED_ACCOUNT) ensureUnassignedAccount(db);
            long id = saveEntry(saved);
            ReceiptIcons.remember(db, context, saved.appName, saved.appIcon, demo);
            boolean learn = !demo && saved.nativeCents < 0 && saved.rule == 0 && !merchant.isEmpty()
                    && MerchantCorrections.enabled(context);
            if (learn && old != null) {
                reading = MerchantNames.edited(LedgerBackup.retainedTransactions(extras), old, merchant);
            }
            if (extras != null && LedgerBackup.saveReceiptMetadata(extras, id, old, saved, merchant, remark)) {
                if (learn && reading != null && old == null) {
                    MerchantNames.markReceipt(LedgerBackup.retainedTransactions(extras), id, reading.source);
                }
                storeExtras(db, extras);
            }
            if (learn && reading != null) {
                MerchantNames.remember(db, reading, merchant);
                MerchantCorrections.Rule defaults = MerchantCorrections.expense(saved, merchant,
                        new CategoryCatalog(context, demo).visible(false));
                if (defaults != null) MerchantCorrections.put(db, defaults);
            }
            db.setTransactionSuccessful();
            return true;
        } catch (JSONException error) {
            throw new IllegalArgumentException("无法保留流水备注或商户", error);
        } finally {
            db.endTransaction();
        }
    }

    Set<String> importedBillKeys() {
        return importedBillKeys(LedgerBackup.retainedTransactions(extras()));
    }

    private static Set<String> importedBillKeys(JSONObject transactions) {
        Set<String> keys = new HashSet<>();
        if (transactions == null) return keys;
        java.util.Iterator<String> ids = transactions.keys();
        while (ids.hasNext()) {
            JSONObject saved = transactions.optJSONObject(ids.next());
            JSONObject raw = saved == null ? null : saved.optJSONObject("raw");
            if (raw != null && !raw.isNull("billImportHash")) keys.add(raw.optString("billImportHash"));
        }
        return keys;
    }

    int importBills(BillImport bill, Map<String, Account> mapping) {
        CategoryCatalog catalog = new CategoryCatalog(context, demo);
        Map<String, String> income = new HashMap<>(), expense = new HashMap<>();
        for (CategoryCatalog.Item item : catalog.items(true)) income.put(item.id, item.name);
        for (CategoryCatalog.Item item : catalog.items(false)) expense.put(item.id, item.name);

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            JSONObject archive = readExtras(db);
            JSONObject transactions = objectChild(objectChild(archive, "_shizhangSourceRows"), "txns");
            // Another import may have finished while this preview was open.
            Set<String> seen = importedBillKeys(transactions);
            Map<Long, String> available = new HashMap<>();
            for (Account account : accounts()) if ("CNY".equals(account.currency)) available.put(account.id, account.name);
            Map<String, Long> created = new HashMap<>();
            int added = 0;
            for (BillImport.Row row : bill.rows) {
                if (!seen.add(row.key)) continue;
                Account target = mapping.get(row.method);
                if (target == null || target.id < 0 || !"CNY".equals(target.currency)) {
                    throw new IllegalArgumentException("请为每种支付方式选择人民币账户");
                }
                long account = target.id;
                if (account == 0) {
                    // Create a shared draft only once, and only when a new receipt actually needs it.
                    account = created.computeIfAbsent(target.name,
                            name -> saveAccountValues(0, accountValues(target, target.opening)));
                } else if (!target.name.equals(available.get(account))) {
                    throw new IllegalArgumentException("所选人民币账户已变更，请重新导入");
                }
                String category = (row.cents > 0 ? income : expense).get(row.categoryId);
                String note = ReferenceAssets.merchantNote(row.merchant, row.remark);
                Entry entry = new Entry(0, row.cents, account, 0, row.time.toLocalDate(),
                        category, note, row.time.toLocalTime());
                long id = db.insertOrThrow("entries", null, entryValues(entry));
                // Keep the key with its receipt so it follows backup/restore and deletion.
                JSONObject raw = new JSONObject().put("billImportHash", row.key)
                        .put("merchant", row.merchant).put("note", row.remark);
                transactions.put(Long.toString(id), new JSONObject().put("raw", raw).put("text", note).put("edited", true));
                added++;
            }
            if (added > 0) storeExtras(db, archive);
            db.setTransactionSuccessful();
            return added;
        } catch (JSONException error) {
            throw new IllegalStateException("无法保存导入的账单", error);
        } finally {
            db.endTransaction();
        }
    }

    void bookInCurrency(String currency, long signedAmount, long accountId, LocalDate day, String category,
                        String merchant, String remark, String appName, String appIcon) {
        bookInCurrency(currency, signedAmount, accountId, day, category, merchant, remark, appName, appIcon, "");
    }

    void bookInCurrency(String currency, long signedAmount, long accountId, LocalDate day, String category,
                        String merchant, String remark, String appName, String appIcon, String subcategory) {
        String note = ReferenceAssets.merchantNote(merchant, remark);
        // Use the editor's transaction so currency conversion and merchant metadata commit together.
        saveTransaction(new Entry(0, signedAmount, accountId, 0, day, category, note, LocalTime.now().withNano(0),
                0, signedAmount, currency, signedAmount, appName, appIcon, subcategory), merchant, remark);
    }

    void renameCategory(boolean income, String from, String to) {
        String categoryId = null;
        boolean labelIsAnotherId = false;
        if (!income) {
            for (CategoryCatalog.Item item : new CategoryCatalog(context, demo).items(false)) {
                if (item.name.equals(from)) {
                    categoryId = item.id;
                } else if (item.id.equals(from)) {
                    labelIsAnotherId = true;
                }
            }
        }
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues update = new ContentValues();
            update.put("category", to);
            String sign = income ? "> 0" : "< 0";
            db.update("entries", update, categoryWhere(income, from), new String[]{from});
            db.update("rules", update, "category = ? AND COALESCE(native_cents, cents) " + sign, new String[]{from});
            if (categoryId != null) {
                JSONObject archive = readExtras(db);
                String legacyLabel = labelIsAnotherId ? null : from;
                if (BookExtras.rebindQuickCategory(archive, legacyLabel, to, categoryId)) storeExtras(db, archive);
            }
            db.setTransactionSuccessful();
        } catch (JSONException invalid) {
            throw new IllegalArgumentException("无法更新关联的随手记分类", invalid);
        } finally {
            db.endTransaction();
        }
    }

    private static String categoryWhere(boolean income, String parent) {
        // Keep the legacy subscription alias in sync with Entry.displayCategory().
        String match = "category = ?";
        if ("订阅".equals(parent)) match = "(category = ? OR (category = '数码' AND rule_id IS NOT NULL))";
        else if ("数码".equals(parent)) match += " AND rule_id IS NULL";
        return match + " AND transfer_id IS NULL AND COALESCE(native_cents, cents) " + (income ? "> 0" : "< 0");
    }

    void renameSubcategory(boolean income, String parentName, String from, String to) {
        ContentValues update = new ContentValues();
        update.put("subcategory", to);
        getWritableDatabase().update("entries", update, categoryWhere(income, parentName) + " AND subcategory = ?",
                new String[]{parentName, from});
    }

    int categoryUsage(boolean income, String name) {
        return (int) android.database.DatabaseUtils.queryNumEntries(getReadableDatabase(), "entries",
                categoryWhere(income, name), new String[]{name});
    }

    int subcategoryUsage(boolean income, String parentName, String name) {
        return (int) android.database.DatabaseUtils.queryNumEntries(getReadableDatabase(), "entries",
                categoryWhere(income, parentName) + " AND subcategory = ?", new String[]{parentName, name});
    }

    void setRuleActive(long id, boolean enabled) {
        ContentValues state = new ContentValues();
        state.put("active", enabled ? 1 : 0);
        state.put("status", enabled ? Rule.Status.ACTIVE.value : Rule.Status.PAUSED.value);
        state.putNull("end_day");
        getWritableDatabase().update("rules", state, enabled ? "id = ?" : "id = ? AND status <> 'cancelled'", idArgs(id));
    }

    void cancelRule(long id, LocalDate endDate) {
        ContentValues state = new ContentValues();
        state.put("active", 0);
        state.put("status", Rule.Status.CANCELLED.value);
        state.put("end_day", endDate.toString());
        getWritableDatabase().update("rules", state, "id = ? AND status <> 'cancelled'", idArgs(id));
    }

    void payDebt(String debtId, String title, String debtCurrency, long debtAmount, long accountId,
            LocalDate date, String memo) {
        insertDebtPayment(debtId, title, debtCurrency, debtAmount, 0, accountId, date, LocalTime.now().withNano(0), memo);
    }

    void payDebt(String debtId, String title, long debtAmount, long accountAmount, long accountId,
            LocalDate date, LocalTime time, String memo) {
        insertDebtPayment(debtId, title, null, debtAmount, accountAmount, accountId, date, time, memo);
    }

    private void insertDebtPayment(String debtId, String title, String debtCurrency, long debtAmount,
            long accountAmount, long accountId, LocalDate date, LocalTime time, String memo) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Account from = account(accountId);
            long nativeDebit = debtCurrency == null ? -accountAmount : rates.convert(-debtAmount, debtCurrency, from.currency);
            long baseDebit = debtCurrency == null ? rates.convert(nativeDebit, from.currency, "CNY")
                    : rates.convert(-debtAmount, debtCurrency, "CNY");
            long pair = db.insertOrThrow("transfers", "id", new ContentValues());
            Entry debit = new Entry(0, baseDebit, from.id, 0, date, "还款", "", time, pair,
                    nativeDebit, from.currency, nativeDebit);
            writeDebtPayment(db, readExtras(db), debit, debtId, title, debtAmount, memo);
            db.setTransactionSuccessful();
        } catch (JSONException error) {
            throw new IllegalArgumentException("无法保存这笔还款", error);
        } finally {
            db.endTransaction();
        }
    }

    long reviseDebtPayment(long debtId, Entry previous, long accountAmount, long accountId,
            LocalDate date, LocalTime time, String memo) {
        if (accountAmount <= 0 || accountAmount > 99_999_999_999L) throw new IllegalArgumentException("请填写有效的还款金额");
        if (accountId <= 0) throw new IllegalArgumentException("请选择还款账户");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Account from = account(accountId);
            JSONObject extras = readExtras(db);
            List<Entry> currentEntries = entries();
            Entry current = currentDebtPayment(currentEntries, previous);
            BookExtras book = new BookExtras(this, rates, Collections.emptyList(), currentEntries, extras);
            BookExtras.PaymentTerms terms = book.paymentTerms(debtId, current);
            boolean sameDebit = current != null && current.account == accountId && current.accountCents == -accountAmount;
            long applied = sameDebit ? terms.previouslyApplied : rates.convert(accountAmount, from.currency, terms.currency);
            if (applied <= 0 || applied > terms.capacity) throw new IllegalArgumentException("还款金额需大于零且不能超过欠款");
            long pair = current == null ? db.insertOrThrow("transfers", "id", new ContentValues()) : current.transfer;
            long base = sameDebit ? current.cents : rates.convert(-accountAmount, from.currency, "CNY");
            Entry debit = new Entry(current == null ? 0 : current.id, base, accountId, 0, date,
                    current == null ? "还款" : current.category, "", time, pair,
                    sameDebit ? current.nativeCents : -accountAmount, sameDebit ? current.currency : from.currency, -accountAmount);
            Entry saved = writeDebtPayment(db, extras, debit, terms.debtId, terms.name, applied, memo);
            if (current != null && pair != 0) {
                Entry credit = null;
                for (Entry candidate : currentEntries) {
                    if (candidate.id == current.id || candidate.transfer != pair) continue;
                    if (credit != null || candidate.rule != 0 || candidate.cents < 0 || candidate.nativeCents < 0
                            || candidate.accountCents < 0 || candidate.account == accountId) {
                        throw new IllegalArgumentException("这笔还款的转账账户或分录无效");
                    }
                    credit = candidate;
                }
                if (credit != null) {
                    Account to = account(credit.account);
                    String currency = sameDebit || to.id == UNASSIGNED_ACCOUNT ? credit.currency : to.currency;
                    long amount = sameDebit ? credit.nativeCents : rates.convert(accountAmount, from.currency, currency);
                    long accountCredit = sameDebit ? credit.accountCents : amount;
                    putTransferEntry(db, new Entry(credit.id, sameDebit ? credit.cents : -base, credit.account, 0,
                            date, credit.category, saved.note, time, pair, amount, currency, accountCredit));
                }
            }
            db.setTransactionSuccessful();
            return terms.remainingAfter(applied);
        } catch (JSONException error) {
            throw new IllegalArgumentException("无法保存这笔还款", error);
        } finally {
            db.endTransaction();
        }
    }

    private static Entry currentDebtPayment(List<Entry> entries, Entry previous) {
        if (previous == null) return null;
        for (Entry entry : entries) {
            if (entry.id != previous.id) continue;
            if (entry.rule == 0 && entry.nativeCents <= 0 && entry.accountCents <= 0 && entry.transfer == previous.transfer
                    && entry.account == previous.account && entry.cents == previous.cents && entry.nativeCents == previous.nativeCents
                    && entry.accountCents == previous.accountCents && entry.currency.equals(previous.currency)
                    && entry.date.equals(previous.date) && entry.time.equals(previous.time) && entry.note.equals(previous.note)) return entry;
            break;
        }
        throw new IllegalArgumentException("这笔还款已更改，请重新打开");
    }

    private Entry writeDebtPayment(SQLiteDatabase db, JSONObject extras, Entry debit, String debtId, String title,
            long debtAmount, String memo) throws JSONException {
        JSONObject source = objectChild(extras, "_shizhangSourceRows");
        JSONObject accountContext = objectChild(source, "methods").optJSONObject(Long.toString(debit.account));
        JSONObject accountRaw = accountContext == null ? null : accountContext.optJSONObject("raw");
        String generatedAccount = "shizhang-method-" + debit.account;
        Object externalAccount = debit.account == UNASSIGNED_ACCOUNT ? JSONObject.NULL
                : accountRaw == null ? generatedAccount : accountRaw.optString("id", generatedAccount);
        JSONObject transactions = objectChild(source, "txns");
        JSONObject context = debit.id == 0 ? new JSONObject() : objectChild(transactions, Long.toString(debit.id));
        JSONObject raw = objectChild(context, "raw");
        String retainedTitle = raw.isNull("title") ? "" : raw.optString("title");
        String note = retainedTitle.isEmpty() ? memo.isEmpty() ? title + "还款" : memo : retainedTitle;
        Entry entry = new Entry(debit.id, debit.cents, debit.account, 0, debit.date, debit.category, note, debit.time,
                debit.transfer, debit.nativeCents, debit.currency, debit.accountCents);
        if (entry.account == UNASSIGNED_ACCOUNT) ensureUnassignedAccount(db);
        long row;
        if (entry.id == 0) {
            row = db.insertOrThrow("entries", null, entryValues(entry));
        } else {
            if (db.update("entries", entryValues(entry), "id = ?", idArgs(entry.id)) != 1) {
                throw new IllegalArgumentException("这笔还款已更改，请重新打开");
            }
            row = entry.id;
        }
        String timestamp = debit.date.atTime(debit.time).toString();
        if (!raw.has("createdAt")) raw.put("createdAt", timestamp);
        if (!raw.has("category")) raw.put("category", "repay");
        if (memo.isEmpty()) raw.remove("note");
        else raw.put("note", memo);
        raw.put("accountId", externalAccount).put("time", timestamp).put("debtId", debtId)
                .put("currency", debit.currency).put("amount", BigDecimal.valueOf(-debit.nativeCents, 2))
                .put("replicaDebtAmount", BigDecimal.valueOf(debtAmount, 2));
        context.put("text", note).put("category", debit.category).put("edited", true);
        transactions.put(Long.toString(row), context);
        storeExtras(db, extras);
        return entry;
    }

    private static JSONObject objectChild(JSONObject outer, String key) throws JSONException {
        JSONObject child = outer.optJSONObject(key);
        if (child != null) return child;
        child = new JSONObject();
        outer.put(key, child);
        return child;
    }

    void deleteEntry(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            try (Cursor entry = db.rawQuery("SELECT transfer_id, rule_id, day FROM entries WHERE id = ?", idArgs(id))) {
                if (!entry.moveToFirst()) {
                    db.setTransactionSuccessful();
                    return;
                }
                if (!entry.isNull(0)) {
                    String[] transfer = idArgs(entry.getLong(0));
                    List<Long> removed = new ArrayList<>(2);
                    try (Cursor members = db.rawQuery("SELECT id FROM entries WHERE transfer_id = ?", transfer)) {
                        while (members.moveToNext()) removed.add(members.getLong(0));
                    }
                    pruneEntryMetadata(db, removed);
                    db.delete("entries", "transfer_id = ?", transfer);
                    db.delete("transfers", "id = ?", transfer);
                } else {
                    List<Long> removed = new ArrayList<>();
                    removed.add(id);
                    try (Cursor refunds = db.rawQuery("SELECT id FROM entries WHERE refund_of = ?", idArgs(id))) {
                        while (refunds.moveToNext()) removed.add(refunds.getLong(0));
                    }
                    pruneEntryMetadata(db, removed);
                    if (!entry.isNull(1)) insertSkip(db, entry.getLong(1), entry.getString(2));
                    db.delete("entries", "id = ?", idArgs(id));
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    void saveTransfer(long id, long cents, long fromAccount, long toAccount, LocalDate date, LocalTime time, String note) {
        saveTransfer(id, cents, fromAccount, toAccount, date, time, note, false);
    }

    void saveTransfer(long id, long cents, long fromAccount, long toAccount, LocalDate date, LocalTime time, String note,
                      boolean creditRepayment) {
        if (cents <= 0 || fromAccount == toAccount && fromAccount != UNASSIGNED_ACCOUNT) {
            throw new IllegalArgumentException("选择两个不同的账户，并输入大于零的金额");
        }
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Account from = account(fromAccount);
            Account to = account(toAccount);
            Entry priorFrom = null;
            Entry priorTo = null;
            if (id != 0) {
                List<Entry> previous = new ArrayList<>(2);
                for (Entry entry : entries()) {
                    if (entry.transfer == id) previous.add(entry);
                }
                if (previous.size() != 2) throw new IllegalArgumentException("这笔转账已更改，请重新打开");
                previous.sort(Comparator.comparingLong(entry -> entry.id));
                priorFrom = previous.get(0);
                priorTo = previous.get(1);
                if (priorFrom.nativeCents > 0 || priorTo.nativeCents < 0) {
                    priorFrom = previous.get(1);
                    priorTo = previous.get(0);
                }
            }
            TransferAmounts amounts = transferAmounts(from, to, priorFrom, priorTo, cents, rates::convert);
            long transfer = id;
            if (id == 0) {
                transfer = db.insertOrThrow("transfers", "id", new ContentValues());
            }
            boolean alreadyRepaid = marksRepayment(priorFrom) || marksRepayment(priorTo);
            boolean sameTarget = priorTo != null && priorTo.account == toAccount;
            boolean repayment = (to.isCredit() && creditRepayment) || (alreadyRepaid && (to.isCredit() || sameTarget));
            // Keeping both row IDs preserves the source backup identifiers and prevents a new
            // transfer member from inheriting metadata from a different ledger entry.
            putTransferEntry(db, new Entry(priorFrom == null ? 0 : priorFrom.id, amounts.sourceBase, fromAccount,
                    priorFrom == null ? 0 : priorFrom.rule, date, transferCategory(priorFrom, repayment),
                    note, time, transfer, -cents, amounts.sourceCurrency, amounts.sourceBalance));
            putTransferEntry(db, new Entry(priorTo == null ? 0 : priorTo.id, amounts.targetBase, toAccount, 0, date,
                    transferCategory(priorTo, repayment), note, time, transfer, amounts.targetNative,
                    amounts.targetCurrency, amounts.targetBalance));
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    static boolean marksRepayment(Entry entry) {
        return entry != null && ("还款".equals(entry.category) || "repay".equals(entry.category));
    }

    private static String transferCategory(Entry prior, boolean repayment) {
        if (repayment) return "还款";
        return prior == null || marksRepayment(prior) ? "转账" : prior.category;
    }

    interface CurrencyConversion {
        long convert(long cents, String from, String to);
    }

    static TransferAmounts transferAmounts(Account from, Account to, Entry priorFrom, Entry priorTo,
                                            long cents, CurrencyConversion conversion) {
        String sourceCurrency = transferCurrency(from, priorFrom);
        String targetCurrency = transferCurrency(to, priorTo);
        boolean unchanged = priorFrom != null && priorTo != null && priorFrom.account == from.id && priorTo.account == to.id
                && priorFrom.nativeCents == -cents
                && sourceCurrency.equals(priorFrom.currency) && targetCurrency.equals(priorTo.currency);
        if (unchanged) {
            return new TransferAmounts(sourceCurrency, targetCurrency, priorFrom.cents, priorTo.cents, priorTo.nativeCents,
                    priorFrom.accountCents, priorTo.accountCents);
        }
        long base = conversion.convert(cents, sourceCurrency, "CNY");
        long credit = conversion.convert(cents, sourceCurrency, targetCurrency);
        return new TransferAmounts(sourceCurrency, targetCurrency, -base, base, credit, -cents, credit);
    }

    private static String transferCurrency(Account account, Entry previous) {
        if (account.id != UNASSIGNED_ACCOUNT) return account.currency;
        if (previous != null && previous.account == UNASSIGNED_ACCOUNT) return previous.currency;
        throw new IllegalArgumentException("请选择转账账户");
    }

    static final class TransferAmounts {
        final String sourceCurrency, targetCurrency;
        final long sourceBase, targetBase, targetNative, sourceBalance, targetBalance;

        TransferAmounts(String sourceCurrency, String targetCurrency, long sourceBase, long targetBase, long targetNative,
                        long sourceBalance, long targetBalance) {
            this.sourceCurrency = sourceCurrency;
            this.targetCurrency = targetCurrency;
            this.sourceBase = sourceBase;
            this.targetBase = targetBase;
            this.targetNative = targetNative;
            this.sourceBalance = sourceBalance;
            this.targetBalance = targetBalance;
        }
    }

    private static void putTransferEntry(SQLiteDatabase db, Entry entry) {
        ContentValues values = entryValues(entry);
        if (entry.id == 0) db.insertOrThrow("entries", null, values);
        else db.update("entries", values, "id = ?", idArgs(entry.id));
    }

    Account account(long id) {
        if (id == UNASSIGNED_ACCOUNT) return UNASSIGNED;
        for (Account account : accounts()) if (account.id == id) return account;
        throw new IllegalArgumentException("这个账户已移除，请重新选择");
    }

    static long accountBalance(Account account, List<Entry> entries, LocalDate through) {
        if (account.id == UNASSIGNED_ACCOUNT) return 0;
        long balance = account.opening;
        for (Entry entry : entries) {
            if (entry.account == account.id && !entry.date.isAfter(through)) balance += entry.accountCents;
        }
        return balance;
    }

    long saveAccountInCurrency(Account draft, long currentNativeBalance, LocalDate through) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long opening = currentNativeBalance;
            if (draft.id != 0) {
                Account old = account(draft.id);
                if (!draft.currency.equals(old.currency)) {
                    List<Entry> entries = entries();
                    Map<Long, Long> converted = Refunds.revalue(entries, draft.id,
                            cents -> rates.convert(cents, "CNY", draft.currency));
                    for (Entry entry : entries) {
                        if (entry.account != draft.id) continue;
                        long accountCents = converted.get(entry.id);
                        ContentValues update = new ContentValues();
                        update.put("account_cents", accountCents);
                        db.update("entries", update, "id = ?", idArgs(entry.id));
                        if (!entry.date.isAfter(through)) opening -= accountCents;
                    }
                } else {
                    opening = currentNativeBalance - (accountBalance(old, entries(), through) - old.opening);
                }
            }
            long id = saveAccountValues(draft.id, accountValues(draft, opening));
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    boolean post(Occurrence occurrence) {
        return post(getWritableDatabase(), occurrence, account(occurrence.rule.account), LocalTime.now().withNano(0));
    }

    private boolean post(SQLiteDatabase db, Occurrence item, Account account, LocalTime time) {
        Rule rule = item.rule;
        long base = rates.convert(rule.nativeCents, rule.currency, "CNY");
        long applied = rates.convert(rule.nativeCents, rule.currency, account.currency);
        String note = rule.alias.isEmpty() ? rule.name : rule.name + " · " + rule.alias;
        Entry entry = new Entry(0, base, rule.account, rule.id, item.date, rule.category, note,
                time, 0, rule.nativeCents, rule.currency, applied);
        return db.insertWithOnConflict("entries", null, entryValues(entry), SQLiteDatabase.CONFLICT_IGNORE) != -1;
    }

    int postDue(LocalDate today) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            LocalDate start = today;
            try (Cursor cursor = db.rawQuery("SELECT value FROM app_state WHERE key = 'auto_record_since'", null)) {
                if (cursor.moveToFirst()) start = LocalDate.ofEpochDay(cursor.getLong(0));
            }
            Map<Long, Account> accountById = new HashMap<>();
            for (Account account : accounts()) accountById.put(account.id, account);
            int inserted = 0;
            LocalDate oldestDeferred = today;
            // On resume only the scheduled (rule, day) keys in the due window matter.
            // The existing unique index covers both columns, even for a large imported book.
            Set<String> posted = new HashSet<>();
            try (Cursor rows = db.rawQuery("SELECT rule_id, day FROM entries "
                    + "WHERE rule_id IS NOT NULL AND day BETWEEN ? AND ?",
                    new String[]{start.toString(), today.toString()})) {
                while (rows.moveToNext()) posted.add(rows.getLong(0) + "/" + rows.getString(1));
            }
            for (Occurrence due : upcoming(rules(), posted, start, today)) {
                if (due.rule.account == UNASSIGNED_ACCOUNT) continue;
                Account account = accountById.get(due.rule.account);
                if (account == null || !rates.hasRate(due.rule.currency) || !rates.hasRate(account.currency)) {
                    if (due.date.isBefore(oldestDeferred)) oldestDeferred = due.date;
                    continue;
                }
                if (post(db, due, account, LocalTime.MIDNIGHT)) inserted++;
            }
            putState(db, "auto_record_since", oldestDeferred.toEpochDay());
            db.setTransactionSuccessful();
            return inserted;
        } finally {
            db.endTransaction();
        }
    }

    private static void insertSkip(SQLiteDatabase db, long id, String day) {
        ContentValues values = new ContentValues();
        values.put("rule_id", id);
        values.put("day", day);
        db.insertWithOnConflict("rule_skips", null, values, SQLiteDatabase.CONFLICT_IGNORE);
    }

    boolean hasDemoData() {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT value FROM app_state WHERE key = 'demo'", null)) {
            return cursor.moveToFirst() && cursor.getInt(0) == 1;
        }
    }

    boolean initializeDemo(LocalDate now) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            boolean fresh;
            try (Cursor state = db.rawQuery("SELECT value FROM app_state WHERE key = 'demo'", null)) {
                fresh = !state.moveToFirst();
            }
            boolean inserted = false;
            if (fresh) {
                boolean pristine;
                try (Cursor count = db.rawQuery("SELECT (SELECT COUNT(*) FROM entries), " +
                        "(SELECT COUNT(*) FROM rules), (SELECT COUNT(*) FROM accounts " +
                        "WHERE name <> '日常账户' OR opening <> 0)", null)) {
                    pristine = count.moveToFirst() && count.getInt(0) + count.getInt(1) + count.getInt(2) == 0;
                }
                if (pristine) {
                    try {
                        installDemo(db, now);
                    } catch (IOException invalid) {
                        android.util.Log.w("Ledger", "Unable to load the bundled demo ledger", invalid);
                        return false;
                    }
                    inserted = true;
                } else writeDemoFlag(db, false);
            }
            db.setTransactionSuccessful();
            return inserted;
        } finally {
            db.endTransaction();
        }
    }

    boolean clearDemo(LocalDate today) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (!hasDemoData()) return false;
            eraseWorkbook(db);
            writeDemoFlag(db, false);
            putState(db, "auto_record_since", today.toEpochDay());
            db.setTransactionSuccessful();
            return true;
        } finally {
            db.endTransaction();
        }
    }

    // The ordinary workbook may itself contain examples mixed with real transactions.
    // Never use its "demo" flag to decide which database is safe to reset.
    static void prepareDemo(Context context, LocalDate today) {
        try (Ledger preview = new Ledger(context, true)) {
            if (!DEMO_DATABASE.equals(preview.getDatabaseName())) throw new IllegalStateException("示例账本路径错误");
            SQLiteDatabase db = preview.getWritableDatabase();
            db.beginTransaction();
            try {
                db.delete("app_state", null, null);
                preview.installDemo(db, today);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } catch (IOException invalid) {
            throw new IllegalStateException("无法载入示例账本", invalid);
        }
    }

    private void installDemo(SQLiteDatabase db, LocalDate today) throws IOException {
        LedgerBackup.Snapshot snapshot = DemoData.load(context, rates, today);
        if (!snapshot.demo) throw new IOException("示例账本缺少示例标记");
        replaceWorkbook(db, snapshot, today);
        LocalDate firstUnsampled = DemoData.firstUnsampledDay(today);
        if (!firstUnsampled.isBefore(today)) return;
        Map<Long, Account> byId = new HashMap<>();
        for (Account account : snapshot.accounts) byId.put(account.id, account);
        for (Occurrence due : upcoming(snapshot.rules, snapshot.entries, firstUnsampled, today.minusDays(1))) {
            Account account = byId.get(due.rule.account);
            if (account != null && rates.hasRate(account.currency) && rates.hasRate(due.rule.currency)) {
                post(db, due, account, LocalTime.of(7, 0));
            }
        }
    }

    private static void eraseWorkbook(SQLiteDatabase db) {
        db.delete("entries", null, null);
        db.delete("transfers", null, null);
        db.delete("rules", null, null);
        db.delete("accounts", null, null);
        db.delete("ledger_extras", null, null);
    }

    JSONObject extras() {
        SQLiteDatabase db = getReadableDatabase();
        if (db.inTransaction()) return readExtras(db);
        db.beginTransactionNonExclusive();
        try {
            JSONObject value = readExtras(db);
            db.setTransactionSuccessful();
            return value;
        } finally {
            db.endTransaction();
        }
    }

    private static JSONObject readExtras(SQLiteDatabase db) {
        try (Cursor rows = db.rawQuery("SELECT key, value FROM ledger_extras WHERE key = ? OR key GLOB ? ORDER BY key",
                new String[]{ARCHIVE_KEY, ARCHIVE_CHUNK + "*"})) {
            if (!rows.moveToFirst()) return new JSONObject();
            if (!ARCHIVE_KEY.equals(rows.getString(0))) throw new IllegalStateException("账本附加数据缺少索引");
            String header = rows.getString(1);
            if (!header.startsWith(ARCHIVE_HEADER)) return new JSONObject(header);
            int expected = Integer.parseInt(header.substring(ARCHIVE_HEADER.length()));
            int index = 0;
            StringBuilder content = new StringBuilder();
            while (rows.moveToNext()) {
                if (!archiveChunkKey(index++).equals(rows.getString(0))) {
                    throw new IllegalStateException("账本附加数据分段顺序错误");
                }
                content.append(rows.getString(1));
            }
            if (index != expected) throw new IllegalStateException("账本附加数据分段不完整");
            return new JSONObject(content.toString());
        } catch (JSONException | NumberFormatException malformed) {
            throw new IllegalStateException("账本附加数据无法读取", malformed);
        }
    }

    void setExtra(String key, Object value) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            JSONObject next = extras().put(key, value);
            if ("quick".equals(key)) ReceiptIcons.rememberTemplates(db, context, next.optJSONArray(key), demo);
            storeExtras(db, next);
            db.setTransactionSuccessful();
        } catch (JSONException error) {
            throw new IllegalArgumentException("无法保存账本附加数据", error);
        } finally {
            db.endTransaction();
        }
    }

    private static void storeExtras(SQLiteDatabase db, JSONObject extras) {
        storeArchive(db, extras.toString());
    }

    private static void storeArchive(SQLiteDatabase db, String json) {
        db.delete("ledger_extras", "key = ? OR key GLOB ?", new String[]{ARCHIVE_KEY, ARCHIVE_CHUNK + "*"});
        int parts = 0;
        for (int start = 0; start < json.length();) {
            int end = Math.min(start + ARCHIVE_CHARS, json.length());
            // SQLite stores each TEXT value as UTF-8. Keep surrogate pairs on the same row.
            if (end < json.length() && Character.isHighSurrogate(json.charAt(end - 1))) end--;
            insertArchivePart(db, archiveChunkKey(parts++), json.substring(start, end));
            start = end;
        }
        insertArchivePart(db, ARCHIVE_KEY, ARCHIVE_HEADER + parts);
    }

    private static String archiveChunkKey(int index) {
        return ARCHIVE_CHUNK + String.format(Locale.ROOT, "%08d", index);
    }

    private static void insertArchivePart(SQLiteDatabase db, String key, String value) {
        ContentValues row = new ContentValues();
        row.put("key", key);
        row.put("value", value);
        db.insertOrThrow("ledger_extras", null, row);
    }

    private static void migrateArchive(SQLiteDatabase db) {
        StringBuilder legacy = new StringBuilder();
        // The previous schema used one TEXT row, which can exceed Android's CursorWindow.
        // Only request one bounded slice at a time during the upgrade.
        for (long offset = 1;; offset += ARCHIVE_CHARS) {
            try (Cursor row = db.rawQuery("SELECT substr(value, ?, " + ARCHIVE_CHARS + "), length(value) "
                    + "FROM ledger_extras WHERE key = ?", new String[]{Long.toString(offset), ARCHIVE_KEY})) {
                if (!row.moveToFirst()) return;
                legacy.append(row.getString(0));
                if (offset + ARCHIVE_CHARS > row.getLong(1)) break;
            }
        }
        try {
            JSONObject extras = new JSONObject(legacy.toString());
            JSONObject source = extras.optJSONObject("_shizhangSourceRows");
            JSONObject transactions = source == null ? null : source.optJSONObject("txns");
            if (transactions != null && transactions.length() > 0) {
                Set<String> live = new HashSet<>();
                try (Cursor rows = db.rawQuery("SELECT id FROM entries", null)) {
                    while (rows.moveToNext()) live.add(Long.toString(rows.getLong(0)));
                }
                java.util.Iterator<String> keys = transactions.keys();
                while (keys.hasNext()) {
                    if (!live.contains(keys.next())) keys.remove();
                }
            }
            storeExtras(db, extras);
        } catch (JSONException malformed) {
            throw new IllegalStateException("旧版账本附加数据无法迁移", malformed);
        }
    }

    private static void pruneEntryMetadata(SQLiteDatabase db, List<Long> ids) {
        JSONObject extras = readExtras(db);
        JSONObject source = extras.optJSONObject("_shizhangSourceRows");
        JSONObject transactions = source == null ? null : source.optJSONObject("txns");
        if (transactions == null) return;
        boolean changed = false;
        for (Long id : ids) {
            if (transactions.remove(Long.toString(id)) != null) changed = true;
        }
        if (changed) storeExtras(db, extras);
    }

    private static void migrateCardFields(SQLiteDatabase db, boolean needsAppearance) {
        if (needsAppearance) {
            db.execSQL("ALTER TABLE accounts ADD COLUMN color_end INTEGER");
            db.execSQL("ALTER TABLE accounts ADD COLUMN dark_text INTEGER");
        }
        db.execSQL("ALTER TABLE accounts ADD COLUMN card_mark TEXT");
        db.execSQL("ALTER TABLE accounts ADD COLUMN card_region TEXT");
        db.execSQL("ALTER TABLE accounts ADD COLUMN credit_limit INTEGER");
        db.execSQL("ALTER TABLE accounts ADD COLUMN due_day INTEGER");
        JSONObject source = readExtras(db).optJSONObject("_shizhangSourceRows");
        JSONObject methods = source == null ? null : source.optJSONObject("methods");
        if (methods == null) return;
        try (Cursor rows = db.rawQuery("SELECT id, color FROM accounts", null)) {
            while (rows.moveToNext()) {
                String id = Long.toString(rows.getLong(0));
                JSONObject retained = methods.optJSONObject(id);
                JSONObject original = retained == null ? null : retained.optJSONObject("raw");
                if (original == null) continue;
                ContentValues patch = new ContentValues();
                if (needsAppearance) {
                    LedgerBackup.restoreAccountAppearance(original, rows.getInt(1), (end, dark) ->
                            putAccountAppearance(patch, end, dark));
                }
                CardTerms terms = LedgerBackup.readCardFields(original);
                if (!terms.isEmpty()) putCardFields(patch, terms);
                if (patch.size() != 0) db.update("accounts", patch, "id = ?", new String[]{id});
            }
        }
    }

    private static void migrateRuleService(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE rules ADD COLUMN service TEXT NOT NULL DEFAULT ''");
        JSONObject source = readExtras(db).optJSONObject("_shizhangSourceRows");
        JSONObject subs = source == null ? null : source.optJSONObject("subs");
        if (subs == null) return;
        try (Cursor rules = db.rawQuery("SELECT id FROM rules", null)) {
            while (rules.moveToNext()) {
                long id = rules.getLong(0);
                JSONObject retained = subs.optJSONObject(Long.toString(id));
                JSONObject raw = retained == null ? null : retained.optJSONObject("raw");
                if (raw == null) continue;
                String service = LedgerBackup.ruleService(raw);
                if (service.isEmpty()) continue;
                ContentValues values = new ContentValues();
                values.put("service", service);
                db.update("rules", values, "id = ?", idArgs(id));
            }
        }
    }

    private static void migrateRuleStatus(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE rules ADD COLUMN status TEXT NOT NULL DEFAULT 'active'");
        db.execSQL("ALTER TABLE rules ADD COLUMN end_day TEXT");
        db.execSQL("UPDATE rules SET status = 'paused' WHERE active = 0");
        JSONObject source = readExtras(db).optJSONObject("_shizhangSourceRows");
        JSONObject retained = source == null ? null : source.optJSONObject("subs");
        if (retained == null) return;
        try (Cursor rules = db.rawQuery("SELECT id, active FROM rules", null)) {
            while (rules.moveToNext()) {
                long id = rules.getLong(0);
                JSONObject stored = retained.optJSONObject(Long.toString(id));
                JSONObject raw = stored == null ? null : stored.optJSONObject("raw");
                if (raw == null) continue;
                boolean enabled = rules.getInt(1) != 0;
                boolean recordedCancellation = !enabled && Rule.Status.CANCELLED.value.equals(raw.optString("status"));
                LocalDate endDate = LedgerBackup.ruleEndDate(raw);
                ContentValues state = new ContentValues();
                if (recordedCancellation) state.put("status", Rule.Status.CANCELLED.value);
                if (endDate != null && (recordedCancellation || !Rule.Status.CANCELLED.value.equals(raw.optString("status")))) {
                    state.put("end_day", endDate.toString());
                }
                if (state.size() > 0) db.update("rules", state, "id = ?", idArgs(id));
            }
        }
    }

    void replaceAll(LedgerBackup.Snapshot snapshot, LocalDate today) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            replaceWorkbook(db, snapshot, today);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void replaceWorkbook(SQLiteDatabase db, LedgerBackup.Snapshot snapshot, LocalDate today) {
        eraseWorkbook(db);
        // The methods array in a backup carries the wallet order independently of account IDs.
        int position = 0;
        for (Account account : snapshot.accounts) {
            ContentValues values = accountValues(account, account.opening);
            values.put("id", account.id);
            values.put("sort_order", position++);
            db.insertOrThrow("accounts", null, values);
        }
        if (snapshot.rules.stream().anyMatch(rule -> rule.account == UNASSIGNED_ACCOUNT)
                || snapshot.entries.stream().anyMatch(entry -> entry.account == UNASSIGNED_ACCOUNT)) {
            ensureUnassignedAccount(db);
        }
        for (Rule rule : snapshot.rules) {
            ContentValues values = ruleValues(rule, rule.cents);
            values.put("id", rule.id);
            db.insertOrThrow("rules", null, values);
            for (LocalDate day : rule.skipped) insertSkip(db, rule.id, day.toString());
        }
        Set<Long> transfers = new HashSet<>();
        for (Entry entry : snapshot.entries) {
            if (entry.transfer != 0 && transfers.add(entry.transfer)) {
                ContentValues group = new ContentValues();
                group.put("id", entry.transfer);
                db.insertOrThrow("transfers", null, group);
            }
            ContentValues values = entryValues(entry);
            values.put("id", entry.id);
            db.insertOrThrow("entries", null, values);
        }
        storeExtras(db, snapshot.extras);
        if (snapshot.settings != null) {
            ReceiptIcons.restore(db, snapshot);
            for (MerchantCorrections.Rule rule : MerchantCorrections.restore(
                    snapshot.settings.optJSONArray(MerchantCorrections.BACKUP), snapshot.accounts)) {
                MerchantCorrections.put(db, rule);
            }
            for (MerchantNames.Change change : MerchantNames.restore(snapshot.settings.optJSONArray(MerchantNames.BACKUP))) {
                MerchantNames.put(db, change);
            }
        }
        writeDemoFlag(db, snapshot.demo);
        putState(db, "auto_record_since", today.toEpochDay());
    }

    void automaticFrom(LocalDate day) {
        putState(getWritableDatabase(), "auto_record_since", day.toEpochDay());
    }

    private static void writeDemoFlag(SQLiteDatabase db, boolean demo) {
        putState(db, "demo", demo ? 1 : 0);
    }

    private static void putState(SQLiteDatabase db, String key, long value) {
        ContentValues values = new ContentValues();
        values.put("key", key);
        values.put("value", value);
        db.insertWithOnConflict("app_state", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    void saveRule(Rule rule) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long baseCents = rates.convert(rule.nativeCents, rule.currency, "CNY");
            rates.convert(rule.nativeCents, rule.currency, account(rule.account).currency);
            if (rule.account == UNASSIGNED_ACCOUNT) ensureUnassignedAccount(db);
            ContentValues values = ruleValues(rule, baseCents);
            if (rule.id == 0) db.insertOrThrow("rules", null, values);
            else db.update("rules", values, "id = ?", idArgs(rule.id));
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static ContentValues ruleValues(Rule rule, long baseCents) {
        ContentValues values = new ContentValues();
        values.put("cents", baseCents);
        values.put("account_id", rule.account);
        values.put("start_day", rule.start.toString());
        values.put("name", rule.name);
        values.put("category", rule.category);
        values.put("frequency", rule.frequency);
        values.put("note", rule.note);
        values.put("currency", rule.currency);
        values.put("reminder_days", rule.reminderDays);
        values.put("alias", rule.alias);
        values.put("native_cents", rule.nativeCents);
        values.put("active", rule.active ? 1 : 0);
        values.put("service", rule.service);
        values.put("status", rule.status.value);
        if (rule.endDate == null) values.putNull("end_day");
        else values.put("end_day", rule.endDate.toString());
        return values;
    }

    void deleteRule(long id) {
        getWritableDatabase().delete("rules", "id = ?", idArgs(id));
    }

    private static String[] idArgs(long id) {
        return new String[]{Long.toString(id)};
    }

    static List<Occurrence> upcoming(List<Rule> rules, List<Entry> entries, LocalDate from, LocalDate to) {
        Set<String> posted = new HashSet<>();
        for (Entry entry : entries) {
            if (entry.rule != 0 && !entry.date.isBefore(from) && !entry.date.isAfter(to)) {
                posted.add(entry.rule + "/" + entry.date);
            }
        }
        return upcoming(rules, posted, from, to);
    }

    private static List<Occurrence> upcoming(List<Rule> rules, Set<String> posted, LocalDate from, LocalDate to) {
        List<Occurrence> result = new ArrayList<>();
        for (Rule rule : rules) {
            if (!rule.active || rule.start.isAfter(to)) continue;
            if (rule.frequency.equals("WEEKLY")) {
                long weeks = Math.max(0, ChronoUnit.WEEKS.between(rule.start, from));
                LocalDate day = rule.start.plusWeeks(weeks);
                for (; !day.isAfter(to); day = day.plusWeeks(1)) {
                    addIfDue(result, posted, rule, day, from, to);
                }
            } else {
                int step = intervalMonths(rule.frequency);
                YearMonth origin = YearMonth.from(rule.start);
                YearMonth last = YearMonth.from(to);
                long count = Math.max(0, ChronoUnit.MONTHS.between(origin, YearMonth.from(from)) / step);
                for (YearMonth month = origin.plusMonths(count * step); !month.isAfter(last); month = month.plusMonths(step)) {
                    LocalDate day = month.atDay(Math.min(rule.start.getDayOfMonth(), month.lengthOfMonth()));
                    addIfDue(result, posted, rule, day, from, to);
                }
            }
        }
        result.sort(Comparator.comparing(item -> item.date));
        return result;
    }

    private static void addIfDue(List<Occurrence> result, Set<String> posted, Rule rule,
            LocalDate day, LocalDate from, LocalDate to) {
        if (!day.isBefore(from) && !day.isAfter(to) && !rule.skipped.contains(day) && !posted.contains(rule.id + "/" + day)) {
            result.add(new Occurrence(rule, day));
        }
    }

    private static int intervalMonths(String frequency) {
        switch (frequency) {
            case "QUARTERLY": return 3;
            case "SEMIANNUAL": return 6;
            case "YEARLY": return 12;
            default: return 1;
        }
    }

    static long parseCents(String value) {
        String input = value.trim();
        if (!input.matches("-?[0-9]{1,9}(\\.[0-9]{1,2})?")) {
            throw new IllegalArgumentException("请输入有效金额，最多两位小数");
        }
        return new BigDecimal(input).movePointRight(2).longValueExact();
    }
}
