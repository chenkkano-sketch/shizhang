package io.tallygarden.ledger;

import java.util.Locale;

/** A design is independent of the account's currency, credit terms and balance rules. */
enum CardFace {
    DUNHUANG("cmbc_dunhuang", "民生银行", "民生 · 敦煌", Group.CHINA, true,
            R.raw.face_cmbc_dunhuang, 0xff405d76),
    WORLD("cmbc_world", "民生银行", "民生 · 世界之极", Group.CHINA, true,
            R.raw.face_cmbc_world, 0xff495566),
    TOWER("icbc_tower", "工商银行", "工行 · 塔影", Group.CHINA, true,
            R.raw.face_icbc_tower, 0xff773535, 10, 7, 565, 357),
    SIMPLE("icbc_simple", "工商银行", "工行 · 简爱", Group.CHINA, true,
            R.raw.face_icbc_simple, 0xff756379, 10, 8, 466, 295),
    QILIN("icbc_qilin", "工商银行", "工行 · 金麒麟", Group.CHINA, false,
            R.raw.face_icbc_qilin, 0xff03658f),
    DRAGON("ccb_dragon", "建设银行", "建行 · 龙卡通", Group.CHINA, false,
            R.raw.face_ccb_dragon, 0xff937144, 6, 5, 328, 208),
    TIGER("ccb_tiger", "建设银行", "建行 · 龙腾虎跃", Group.CHINA, false,
            R.raw.face_ccb_tiger, 0xff477198, 11, 6, 356, 221),
    CYPRESS("boc_cypress", "中国银行", "中行 · 麦田与柏树", Group.CHINA, false,
            R.raw.face_boc_cypress, 0xff206e6d),
    VILLAGE("boc_village", "中国银行", "中行 · 村庄", Group.CHINA, false,
            R.raw.face_boc_village, 0xff546539),
    SIGNATURE("boc_signature", "中国银行", "中行 · Visa 御玺", Group.CHINA, false,
            R.raw.face_boc_signature, 0xff27282f),
    PLATINUM("boc_platinum", "中国银行", "中行 · Visa 白金", Group.CHINA, false,
            R.raw.face_boc_platinum, 0xff435368),

    PREFERRED("chase_preferred", "Chase", "Sapphire Preferred", Group.ABROAD, true,
            R.raw.face_chase_preferred, 0xff064675),
    RESERVE("chase_reserve", "Chase", "Sapphire Reserve", Group.ABROAD, true,
            R.raw.face_chase_reserve, 0xff292f39),
    VENTURE("capitalone_venture", "Capital One", "Venture X", Group.ABROAD, true,
            R.raw.face_capitalone_venture, 0xff143959),
    SAVOR("capitalone_savor", "Capital One", "Savor", Group.ABROAD, true,
            R.raw.face_capitalone_savor, 0xff903717),
    SILVER("capitalone_silver", "Capital One", "Quicksilver", Group.ABROAD, true,
            R.raw.face_capitalone_silver, 0xff535e70),
    SEA("usbank_sea", "U.S. Bank", "U.S. Bank · 海龟", Group.ABROAD, false,
            R.raw.face_usbank_sea, 0xff0c549c, 2, 9, 424, 275),
    BEACH("usbank_beach", "U.S. Bank", "U.S. Bank · 海滩", Group.ABROAD, false,
            R.raw.face_usbank_beach, 0xff136b82, 2, 9, 424, 275),
    DBS("dbs_union", "星展银行", "星展 · 银联白金", Group.ABROAD, false,
            R.raw.face_dbs_union, 0xff495879, 81, 192, 700, 581),

    WECHAT("wechat", "微信", "微信支付", Group.PAY, false, 0, 0xff008954),
    ALIPAY("alipay", "支付宝", "支付宝", Group.PAY, false, 0, 0xff055de0);

    enum Group {
        CHINA("国内"), ABROAD("海外"), PAY("支付"), CLASSIC("经典");

        final String title;
        Group(String title) { this.title = title; }
    }

    static final String CLASSIC = "plain";
    private static final CardFace[] ALL = values();
    final String id, issuer, title;
    final Group group;
    final boolean credit;
    final int image, tint;
    // Some banks publish their front artwork on a larger transparent or white canvas.
    final int[] crop;

    CardFace(String id, String issuer, String title, Group group, boolean credit,
             int image, int tint, int... crop) {
        this.id = id;
        this.issuer = issuer;
        this.title = title;
        this.group = group;
        this.credit = credit;
        this.image = image;
        this.tint = tint;
        this.crop = crop;
    }

    static CardFace of(Ledger.Account account) {
        return resolve(account.cardTerms.face, account.icon, account.name, account.type,
                account.color, account.colorEnd, account.cardTerms.mark);
    }

    boolean pale() {
        return this == WORLD || this == SIMPLE || this == DRAGON || this == TIGER
                || this == PLATINUM || this == DBS;
    }

    boolean rightMark() {
        return image != 0 && this != WORLD && !issuer.equals("Chase") && !issuer.equals("Capital One");
    }

    static CardFace resolve(String id, String icon, String name, String type, int color,
                            Integer colorEnd, String mark) {
        if (id != null) {
            for (CardFace face : ALL) if (face.id.equals(id)) return face;
            return null; // Explicit classic selection, or a newer design unknown to this version.
        }
        String brand = brand(icon.isEmpty() ? name : icon);
        // Only upgrade old stock designs. Preserve a user's custom photo, colours and network.
        if ("微信".equals(brand) && stock(color, colorEnd, 0xff2bc36b, 0xff0b8f45) && mark == null) return WECHAT;
        if ("支付宝".equals(brand) && stock(color, colorEnd, 0xff3a8dff, 0xff1556d4) && mark == null) return ALIPAY;
        if ("工商银行".equals(brand) && stock(color, colorEnd, 0xff403d46, 0xff15131a)
                && "mastercard".equals(mark) && "信用卡".equals(type)) return TOWER;
        if (mark != null || color != 0 || colorEnd != null) return null;
        return suggested(brand, type);
    }

    private static boolean stock(int first, Integer last, int start, int end) {
        return first == 0 && last == null || first == start && (last == null || last == end);
    }

    static CardFace suggested(String brand, String type) {
        for (CardFace face : ALL) {
            if (!face.issuer.equals(brand)) continue;
            if (face.group == Group.PAY || type.isEmpty() || (face.credit ? "信用卡".equals(type)
                    : "储蓄卡".equals(type) || "借记卡".equals(type))) return face;
        }
        return null;
    }

    static String brand(String value) {
        if (value.startsWith("content:")) return value;
        String key = value.toLowerCase(Locale.ROOT).replace(" ", "");
        switch (key) {
            case "cmb": return "招商银行";
            case "icbc": case "工行信用卡": return "工商银行";
            case "cmbc": case "民生": return "民生银行";
            case "boc": return "中国银行";
            case "ccb": return "建设银行";
            case "abc": return "农业银行";
            case "psbc": return "邮储银行";
            case "alipay": return "支付宝";
            case "wechat": case "wechatpay": return "微信";
            case "chase": return "Chase";
            case "capitalone": return "Capital One";
            case "usbank": case "u.s.bank": return "U.S. Bank";
            case "dbs": return "星展银行";
            case "mastercard": return "Mastercard";
            case "googlepay": case "gpay": return "G Pay";
            case "visa": return "VISA";
            case "huabei": return "花呗";
            case "baitiao": return "京东白条";
            case "creditcard": return "信用卡";
            case "jdfinance": return "京东金融";
            case "okx": return "OKX";
            case "plasma": return "Plasma";
            case "appstore": return "App Store";
        }
        if (value.contains("民生银行") || value.contains("民生信用") || value.contains("民生借记")
                || value.contains("民生储蓄")) return "民生银行";
        if (value.contains("招商银行") || value.contains("招行")) return "招商银行";
        if (value.contains("工商银行") || value.contains("工行")) return "工商银行";
        if (value.contains("建设银行") || value.contains("建行")) return "建设银行";
        if (value.contains("农业银行") || value.contains("农行")) return "农业银行";
        if (value.contains("邮储") || value.contains("邮政储蓄")) return "邮储银行";
        if (value.contains("中国银行") || value.startsWith("中行")) return "中国银行";
        if (key.startsWith("chase") || value.contains("大通银行")) return "Chase";
        if (key.startsWith("capitalone")) return "Capital One";
        if (key.startsWith("usbank") || key.startsWith("u.s.bank") || value.contains("美国合众银行")) return "U.S. Bank";
        if (key.startsWith("dbs") || value.contains("星展")) return "星展银行";
        if (value.contains("花呗")) return "花呗";
        if (value.contains("白条")) return "京东白条";
        if (value.contains("微信")) return "微信";
        if (value.contains("支付宝")) return "支付宝";
        return value;
    }
}
