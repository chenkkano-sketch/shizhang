package io.tallygarden.ledger;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class BillAccountsTest {
    private final Ledger.Account bank = new Ledger.Account(1, "储蓄卡", 0);
    private final Ledger.Account foreign = new Ledger.Account(2, "美元卡", 0, "", "", "USD", "", 0, true);
    private final Set<String> methods = new LinkedHashSet<>(Arrays.asList("", "零钱"));

    @Test public void emptyWalletRequiresCreatingAndSelectingAnAccount() {
        BillAccounts accounts = new BillAccounts(methods, Collections.emptyList());
        assertTrue(accounts.choices().isEmpty());
        assertEquals(2, accounts.remaining());
        assertNull(accounts.selected(null));
        assertThrows(IllegalArgumentException.class, accounts::confirmed);

        Ledger.Account draft = new Ledger.Account(0, "微信", 0);
        assertThrows(IllegalArgumentException.class, () -> accounts.choose(null, draft));
        accounts.add(draft);
        accounts.choose("", draft);
        assertSame(draft, accounts.selected(""));
        assertNull(accounts.selected("零钱"));
        assertNull(accounts.selected(null));
        assertEquals(1, accounts.remaining());
        assertThrows(IllegalArgumentException.class, accounts::confirmed);
        accounts.choose("零钱", draft);
        assertSame(draft, accounts.selected(null));
        assertEquals(0, accounts.remaining());
        assertEquals(2, accounts.confirmed().size());
    }

    @Test public void onlyOffersRealCnyAccountsAndValidatesNamesAcrossCurrencies() {
        BillAccounts accounts = new BillAccounts(methods, Arrays.asList(bank, foreign, Ledger.UNASSIGNED));
        assertEquals(Collections.singletonList(bank), accounts.choices());
        assertThrows(IllegalArgumentException.class, () -> accounts.choose(null, Ledger.UNASSIGNED));
        assertThrows(IllegalArgumentException.class, () -> accounts.choose(null, foreign));
        assertThrows(IllegalArgumentException.class, () -> accounts.choose("未知方式", bank));
        assertThrows(IllegalArgumentException.class, () -> accounts.add(new Ledger.Account(3, "现金", 0)));
        assertThrows(IllegalArgumentException.class, () -> accounts.add(
                new Ledger.Account(0, "外币", 0, "", "", "USD", "", 0, true)));
        accounts.add(new Ledger.Account(0, "微信", 0));
        for (String name : Arrays.asList("", " \t　", " 未指定账户 ", "储蓄卡", " 美元卡 ", "微信　")) {
            assertThrows(IllegalArgumentException.class, () -> accounts.add(new Ledger.Account(0, name, 0)));
        }
        assertEquals(2, accounts.choices().size());
        assertEquals(2, accounts.remaining());
    }

    @Test public void individualOverridesDistinguishUnsavedAccountsAndKeepSnapshotsIndependent() {
        BillAccounts accounts = new BillAccounts(methods, Collections.singletonList(bank));
        Ledger.Account first = new Ledger.Account(0, "微信", 0);
        Ledger.Account second = new Ledger.Account(0, "零钱通", 0);
        accounts.add(first);
        accounts.add(second);
        accounts.choose(null, first);
        assertSame(first, accounts.selected(null));
        accounts.choose("零钱", second);
        assertNull(accounts.selected(null));
        Map<String, Ledger.Account> snapshot = accounts.confirmed();
        accounts.choose(null, bank);
        assertSame(first, snapshot.get(""));
        assertSame(second, snapshot.get("零钱"));
        assertSame(bank, accounts.selected(null));
        assertSame(bank, accounts.selected("零钱"));
    }

    @Test public void assignsEveryMethodEvenOnLargeStatements() {
        for (int i = 0; i < 100; i++) methods.add("方式" + i);
        BillAccounts accounts = new BillAccounts(methods, Collections.singletonList(bank));
        assertEquals(methods.size(), accounts.remaining());
        accounts.choose(null, bank);
        assertEquals(0, accounts.remaining());
        assertEquals(methods, accounts.confirmed().keySet());
        assertSame(bank, accounts.selected("方式99"));
    }
}
