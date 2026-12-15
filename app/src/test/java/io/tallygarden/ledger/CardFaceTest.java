package io.tallygarden.ledger;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class CardFaceTest {
    @Test public void explicitIdsWinEvenIfTheAccountWasRenamedOrGivenAPhoto() {
        Set<String> keys = new HashSet<>();
        Set<String> products = new HashSet<>();
        for (CardFace face : CardFace.values()) {
            assertTrue(keys.add(face.id));
            assertSame(face, CardFace.resolve(face.id, "content://photo", "支付宝", "其他",
                    0, null, "mastercard"));
            assertFalse(face.title.contains("银行"));
            if (face.group == CardFace.Group.PAY) {
                assertEquals(face == CardFace.WECHAT ? "微信支付" : "支付宝", face.title);
            } else {
                assertFalse(face.title.contains(face.issuer));
                products.add(face.group.name() + face.credit);
            }
        }
        assertEquals(4, products.size());
        assertNull(CardFace.resolve(CardFace.CLASSIC, "微信", "", "钱包", 0, null, null));
        assertNull(CardFace.resolve("future_face", "cmbc", "", "信用卡", 0, null, null));
    }

    @Test public void allPatternsCanBeUsedForUnrelatedAccountTypesAndBrands() {
        Set<String> domestic = new HashSet<>();
        for (CardFace face : CardFace.values()) {
            if (face.group == CardFace.Group.CHINA) domestic.add(face.id);
            for (String type : new String[]{"储蓄卡", "借记卡", "信用卡", "钱包", "花呗白条", "其他"}) {
                assertSame(face, CardFace.resolve(face.id, "abc", "旅行", type, 0xff010203, 0xff040506, "visa"));
            }
        }
        assertEquals(18, domestic.size());
        assertSame(CardFace.LANDSCAPE, CardFace.suggested(CardFace.brand("农行"), "储蓄卡"));
        assertSame(CardFace.COMM_WAVE, CardFace.suggested(CardFace.brand("交行"), "借记卡"));
        assertSame(CardFace.FLOWERS, CardFace.suggested(CardFace.brand("邮储"), "储蓄卡"));
        assertSame(CardFace.CMB_SUN, CardFace.suggested(CardFace.brand("招行"), "储蓄卡"));
    }

    @Test public void previousStockWalletDesignsUpgradeWithoutReplacingCustomGradientsOrPhotos() {
        assertSame(CardFace.WECHAT, CardFace.resolve(null, "wechat", "", "钱包", 0xff2bc36b, 0xff0b8f45, null));
        assertSame(CardFace.ALIPAY, CardFace.resolve(null, "", "支付宝余额", "钱包", 0, null, null));
        assertSame(CardFace.TOWER, CardFace.resolve(null, "icbc", "", "信用卡", 0xff403d46, 0xff15131a, "mastercard"));
        assertNull(CardFace.resolve(null, "icbc", "", "信用卡", 0xff403d46, 0xff15131a, "visa"));
        assertNull(CardFace.resolve(null, "wechat", "", "钱包", 0xff2bc36b, 0xff112233, null));
        assertNull(CardFace.resolve(null, "content://photo", "微信", "钱包", 0, null, null));
        assertNull(CardFace.resolve(null, "alipay", "", "钱包", 0xff010203, null, null));
    }

    @Test public void bankNamesAndPaymentMethodsMapToTheRightProduct() {
        assertEquals("民生银行", CardFace.brand("中国民生银行信用卡(1234)"));
        assertEquals("民生银行", CardFace.brand("CMBC"));
        assertEquals("招商银行", CardFace.brand("CMB"));
        assertEquals("京东白条", CardFace.brand("京东白条分期"));
        assertEquals("花呗", CardFace.brand("支付宝花呗"));
        assertSame(CardFace.DUNHUANG, CardFace.suggested("民生银行", "信用卡"));
        assertSame(CardFace.QILIN, CardFace.suggested("工商银行", "储蓄卡"));
        assertSame(CardFace.QILIN, CardFace.suggested("工商银行", "借记卡"));
        assertSame(CardFace.TOWER, CardFace.suggested("工商银行", "信用卡"));
        assertNull(CardFace.suggested("工商银行", "花呗白条"));
        assertEquals("民生银行", ReferenceAssets.brandTitle("cmbc"));
    }
}
