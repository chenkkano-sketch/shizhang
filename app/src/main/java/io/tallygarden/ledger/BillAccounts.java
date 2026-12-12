package io.tallygarden.ledger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Account assignments for one preview. New accounts stay in memory until import. */
final class BillAccounts {
    private final List<Ledger.Account> choices = new ArrayList<>();
    private final Set<String> names = new HashSet<>();
    private final Map<String, Ledger.Account> assignments = new LinkedHashMap<>();

    BillAccounts(Set<String> methods, List<Ledger.Account> accounts) {
        for (String method : methods) {
            if (method == null) throw new IllegalArgumentException("支付方式无效");
            assignments.put(method, null);
        }
        for (Ledger.Account account : accounts) {
            names.add(nameOf(account));
            if (account.id > 0 && "CNY".equals(account.currency)) choices.add(account);
        }
    }

    List<Ledger.Account> choices() {
        return Collections.unmodifiableList(choices);
    }

    void add(Ledger.Account draft) {
        if (draft == null || draft.id != 0 || !"CNY".equals(draft.currency)) {
            throw new IllegalArgumentException("请创建人民币账户");
        }
        String name = nameOf(draft);
        if (name.isEmpty()) throw new IllegalArgumentException("请输入账户名称");
        if (Ledger.UNASSIGNED_ACCOUNT_NAME.equals(name)) throw new IllegalArgumentException("请换一个账户名称");
        if (!names.add(name)) throw new IllegalArgumentException("账户名称已存在");
        choices.add(draft);
    }

    private static String nameOf(Ledger.Account account) {
        return account.name == null ? "" : account.name.replaceAll("^[\\s\\p{Z}]+|[\\s\\p{Z}]+$", "");
    }

    // null means all methods. An empty string is a real method for rows without payment details.
    void choose(String method, Ledger.Account account) {
        if (!choices.contains(account)) throw new IllegalArgumentException("请选择人民币账户");
        if (method == null) assignments.replaceAll((key, current) -> account);
        else if (assignments.containsKey(method)) assignments.put(method, account);
        else throw new IllegalArgumentException("支付方式无效");
    }

    Ledger.Account selected(String method) {
        if (method != null) return assignments.get(method);
        // Distinct drafts all have ID zero. Use the objects from choices to distinguish them.
        Ledger.Account common = null;
        for (Ledger.Account account : assignments.values()) {
            if (account == null || common != null && common != account) return null;
            common = account;
        }
        return common;
    }

    int remaining() {
        return Collections.frequency(assignments.values(), null);
    }

    Map<String, Ledger.Account> confirmed() {
        if (remaining() != 0) throw new IllegalArgumentException("请为每种支付方式选择账户");
        return new LinkedHashMap<>(assignments);
    }
}
