package io.tallygarden.ledger;

/** The saved id stays independent of the image key and of the picker order. */
enum DebtIcon {
    AUTO("", "自动匹配", "debt_auto", 0xff576b8d),
    CARD("payment", "信用卡", "creditcard", 0xff3a61dc),
    HUABEI("huabei", "花呗", "huabei", 0xff1677ff),
    BAITIAO("baitiao", "京东白条", "baitiao", 0xffec1536),
    JD("jdshop", "京东", "jd", 0xffe72345),
    BANK("bank", "银行贷款", "debt_bank", 0xff109996),
    HOME("home", "房贷", "debt_home", 0xff248bd3),
    CAR("car", "车贷", "debt_car", 0xff225ec8),
    STUDY("study", "助学贷款", "debt_study", 0xff7050d9),
    MEDICAL("medical", "医疗费用", "debt_medical", 0xffea4762),
    PERSON("person", "个人借款", "debt_person", 0xffe36d1a),
    SHOPPING("bag", "购物分期", "debt_bag", 0xffd93d84),
    MONEY("money", "其他欠款", "debt_money", 0xff159863),
    WECHAT("wechat", "微信", "wechat", 0xff07ad65),
    ALIPAY("alipay", "支付宝", "alipay", 0xff1677ff);

    final String id, label, asset;
    final int color;

    DebtIcon(String id, String label, String asset, int color) {
        this.id = id;
        this.label = label;
        this.asset = asset;
        this.color = color;
    }

    private static final DebtIcon[] OPTIONS = values();

    static DebtIcon selected(String id, String name) {
        // Before 1.4 the sample ledger and the picker shared one JD shopping icon.
        // A new explicit choice of the shopping icon should survive future renames.
        if ("jd".equals(id)) return name.contains("白条") ? BAITIAO : JD;
        for (DebtIcon option : OPTIONS) if (option.id.equals(id)) return option;
        return AUTO;
    }

    static DebtIcon resolve(DebtPages.Debt debt) {
        String name = debt.name;
        DebtIcon picked = selected(debt.icon, name);
        if (picked != AUTO) return picked;
        if (name.contains("花呗")) return HUABEI;
        if (name.contains("白条")) return BAITIAO;
        if (name.contains("信用卡") || DebtPages.CREDIT.equals(debt.kind)) return CARD;
        if (name.contains("房贷") || name.contains("住房贷款")) return HOME;
        if (name.contains("车贷") || name.contains("购车贷款")) return CAR;
        if (name.contains("助学贷") || name.contains("学费")) return STUDY;
        if (name.contains("医疗费") || name.contains("住院费")) return MEDICAL;
        if (name.contains("京东")) return JD;
        if (name.contains("支付宝") || name.contains("借呗")) return ALIPAY;
        if (name.contains("微信") || name.contains("分付")) return WECHAT;
        switch (debt.kind) {
            case DebtPages.INSTALLMENT: return SHOPPING;
            case DebtPages.LOAN: return BANK;
            case DebtPages.PERSONAL: return PERSON;
            default: return MONEY;
        }
    }
}
