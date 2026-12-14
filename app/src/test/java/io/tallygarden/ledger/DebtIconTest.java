package io.tallygarden.ledger;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class DebtIconTest {
    private static DebtIcon icon(String name, String kind, String id) {
        return DebtIcon.resolve(new DebtPages.Debt(1, name, kind, "CNY", id, "",
                100, 0, 0, 0, null, null));
    }

    @Test public void automaticIconsDistinguishBanksAndInstallmentProviders() {
        assertSame(DebtIcon.CARD, icon("民生银行", DebtPages.CREDIT, ""));
        assertSame(DebtIcon.CARD, icon("京东联名信用卡", DebtPages.OTHER, ""));
        assertSame(DebtIcon.HUABEI, icon("支付宝花呗", DebtPages.INSTALLMENT, ""));
        assertSame(DebtIcon.BAITIAO, icon("京东白条分期", DebtPages.INSTALLMENT, ""));
        assertSame(DebtIcon.CAR, icon("车贷", DebtPages.LOAN, ""));
        assertSame(DebtIcon.HOME, icon("住房贷款", DebtPages.LOAN, ""));
        assertSame(DebtIcon.BANK, icon("分期", DebtPages.LOAN, ""));
        assertSame(DebtIcon.PERSON, icon("小林", DebtPages.PERSONAL, ""));
    }

    @Test public void oldJdDebtsGetTheRightImageAndNewExplicitChoicesSurviveRenaming() {
        assertSame(DebtIcon.BAITIAO, icon("京东白条", DebtPages.INSTALLMENT, "jd"));
        assertSame(DebtIcon.JD, icon("京东", DebtPages.INSTALLMENT, "jd"));
        assertSame(DebtIcon.JD, icon("京东白条", DebtPages.INSTALLMENT, DebtIcon.JD.id));
        assertSame(DebtIcon.CARD, icon("购物", DebtPages.OTHER, "payment"));
        assertSame(DebtIcon.ALIPAY, icon("花呗", DebtPages.INSTALLMENT, "alipay"));
        assertSame(DebtIcon.BAITIAO, icon("白条", DebtPages.INSTALLMENT, "unknown"));
    }

    @Test public void iconChoicesHaveUniqueArtworkAndAccessibleLabels() {
        Set<String> ids = new HashSet<>(), images = new HashSet<>(), labels = new HashSet<>();
        for (DebtIcon item : DebtIcon.values()) {
            assertTrue(ids.add(item.id));
            assertTrue(images.add(item.asset));
            assertTrue(!item.label.isEmpty() && labels.add(item.label));
            assertSame(item, DebtIcon.selected(item.id, "白条"));
        }
    }
}
