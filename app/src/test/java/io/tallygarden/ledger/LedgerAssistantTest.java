package io.tallygarden.ledger;

import org.json.JSONObject;
import org.junit.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class LedgerAssistantTest {
    private final LocalDate today = LocalDate.of(2026, 3, 12);
    private final List<Ledger.Entry> entries = Arrays.asList(
            new Ledger.Entry(1, -1250, 1, 0, today, "咖啡饮品", "luckin · 拿铁"),
            new Ledger.Entry(2, -500, 2, 0, today, "交通", "地铁"),
            new Ledger.Entry(3, -5700, 1, 0, today, "餐饮", "外卖", LocalTime.NOON, 1),
            new Ledger.Entry(4, 5700, 2, 0, today, "餐饮", "外卖", LocalTime.NOON, 1),
            new Ledger.Entry(5, -2550, 1, 0, today.minusDays(1), "餐饮", "美团 · 外卖"),
            new Ledger.Entry(6, 100000, 2, 0, today.minusDays(2), "工资", "工资"),
            new Ledger.Entry(7, -3000, 2, 0, today.minusDays(3), "餐饮", "午餐"),
            new Ledger.Entry(8, -8800, 1, 0, today.minusMonths(1), "餐饮", "外卖"),
            new Ledger.Entry(9, -900, 2, 0, today.minusMonths(1), "交通", "地铁"));
    private final List<Ledger.Account> accounts = Arrays.asList(
            new Ledger.Account(1, "支付宝", 50000), new Ledger.Account(2, "微信", 0));
    private final LedgerAssistant assistant = new LedgerAssistant(entries, accounts,
            Collections.singletonList(new Ledger.Rule(1, -2400, 2, today.plusDays(1), "家庭服务", "订阅")),
            12000, null, code -> BigDecimal.ONE, "CNY");

    private String ask(String question) { return assistant.answer(question, today).text; }

    @Test public void findsTheSamePurchaseByPlatformMerchantAndCategory() {
        Ledger.Entry order = new Ledger.Entry(12, -2590, 1, 0, today, "餐饮", "面馆 · 午餐",
                LocalTime.NOON, 0, -2590, "CNY", -2590, "美团", "meituan");
        LedgerAssistant local = new LedgerAssistant(Collections.singletonList(order), accounts, Collections.emptyList(),
                12000, null, code -> BigDecimal.ONE, "CNY");
        for (String subject : Arrays.asList("美团", "面馆", "餐饮")) {
            String result = local.answer("今天" + subject + "花了多少", today).text;
            assertTrue(result, result.contains("¥25.90") && result.contains("1 笔"));
        }
    }

    private void check(String question, String... parts) {
        String answer = ask(question);
        for (String part : parts) assertTrue(question + "\n" + answer + "\n缺少 " + part, answer.contains(part));
    }

    @Test public void resolvesFollowUpsAndResetsFiltersForIndependentQuestions() {
        check("最近 7 天外卖花了多少钱？", "1 笔", "¥25.50");
        check("那上个月呢？", "2月", "外卖", "¥88.00");
        check("交通呢", "2月", "交通", "¥9.00");
        check("明细", "地铁", "9.00");
        check("今天花了多少？", "2 笔", "¥17.50");
        check("收入呢？", "今天", "没有找到收入");
        check("本月工资有多少", "收入", "¥1,000.00");
        check("上月呢？", "没有找到收入");
        check("预算还剩多少？", "3月", "¥47.00");
    }

    @Test public void answersQuickQuestionsAndExcludesBothTransferLegs() {
        check("这个月花了多少？", "4 笔", "¥73.00");
        check("预算还剩多少？", "¥120.00", "¥73.00", "¥47.00");
        check("钱都花哪了？", "1. 餐饮 ¥55.50", "2. 咖啡饮品 ¥12.50", "3. 交通 ¥5.00");
        check("今天花了多少？", "2 笔", "¥17.50");
        check("还有哪些固定支出？", "3月13日", "家庭服务", "¥24.00");
        // Balances include last month's spending, and a single account includes transfers.
        check("账户余额多少？", "2 个账户", "¥1,330.00");
        check("支付宝余额", "¥317.00");
        check("本月收入和支出", "¥1,000.00", "¥73.00", "结余 ¥927.00");
    }

    @Test public void filtersMerchantAccountDateAndUnfamiliarKeywords() {
        check("这个月在瑞幸花了多少", "¥12.50");
        check("本月星巴克花了多少", "星巴克", "没有找到");
        check("今天支付宝消费", "支付宝", "¥12.50");
        check("3月9日到11日微信支出", "¥30.00");
        check("请帮我查一下昨天外卖花了多少钱", "¥25.50");
        check("我这个月吃饭花了多少", "¥55.50");
        check("2月30号的支出", "无效");
        check("上个月房租花了多少", "房租", "没有找到");
    }

    @Test public void comparesPeriodsAndKeepsSubject() {
        check("本月餐饮和上月对比", "¥55.50", "¥88.00", "少 ¥32.50");
        check("这月外卖花了多少", "¥25.50");
        check("比上个月呢？", "¥25.50", "¥88.00", "少 ¥62.50");
        check("3月11号和3月12号支出对比", "¥25.50", "¥17.50", "多 ¥8.00");
        check("本月比上月同期多花了多少", "3月12日", "2月12日", "少 ¥24.00");
    }

    @Test public void categorySharesUseTheRightDenominator() {
        check("本月餐饮占比多少", "¥55.50", "¥73.00", "76%");
        check("分析一下我的本月收支情况", "支出分类", "餐饮 ¥55.50（76%）", "收入分类", "工资 ¥1,000.00（100%）");
        check("这周的交通支出占比", "¥5.00", "7%");
        check("最近花了多少", "最近7天", "¥73.00");
        check("怎么省钱", "餐饮", "76%");
        check("帮我看看这个月钱都花在什么地方", "餐饮", "76%");
        check("哪一笔花得最多", "午餐", "30.00");
        check("帮我总结一下本月收支", "收入分类", "支出分类");
    }

    @Test public void avoidsInventingResultsForUnknownAccountsOrQuestions() {
        check("我的账户余额是多少", "¥1,330.00");
        check("招行账户余额有多少", "账户全名");
        check("请问你能做什么", "按日期");
        check("这个月查一下工资", "收入", "¥1,000.00");
        assertEquals("", assistant.answer("如何使用这个软件做规划", today).aggregate);
        check("上月呢", "工资", "没有找到收入");
    }

    @Test public void distinguishesAveragesAndLocalReceiptDetails() {
        check("本月日均支出", "12 天", "¥6.08");
        check("平均每笔花了多少", "¥18.25");
        LedgerAssistant.Reply reply = assistant.answer("最大的一笔", today);
        assertNull(reply.aggregate);
        assertTrue(reply.text, reply.text.contains("午餐") && reply.text.contains("30.00"));
        assertNull(assistant.answer("明细呢", today).aggregate);
        assertNull(assistant.answer("还有哪些固定支出", today).aggregate);
        assertNull(assistant.answer("帮我记一笔午餐30元", today).aggregate);
    }

    @Test public void respectsOriginalReceiptAndDoesNotLeakNotesToOnlineSummary() throws Exception {
        JSONObject raw = new JSONObject().put("merchant", "starbucks").put("note", "私人备注").put("title", "拿铁");
        JSONObject retained = new JSONObject().put("1", new JSONObject().put("text", entries.get(0).note).put("raw", raw));
        LedgerAssistant session = new LedgerAssistant(entries, accounts, Collections.emptyList(), 0, retained,
                code -> BigDecimal.ONE, "CNY");
        LedgerAssistant.Reply reply = session.answer("这个月星巴克花了多少", today);
        assertTrue(reply.text, reply.text.contains("¥12.50"));
        assertFalse(reply.aggregate.contains("私人备注"));
        assertFalse(reply.aggregate.contains("拿铁"));
        assertTrue(session.answer("今天私人备注的支出", today).text.contains("¥12.50"));
    }

    @Test public void convertsAfterAccumulatingFractionalCentsAndUsesRecordedFallback() {
        List<Ledger.Entry> foreign = Arrays.asList(
                new Ledger.Entry(1, -8, 1, 0, today, "购物", "", LocalTime.NOON, 0, -1, "USD", -8),
                new Ledger.Entry(2, -8, 1, 0, today, "购物", "", LocalTime.NOON, 0, -1, "USD", -8),
                new Ledger.Entry(3, -100, 2, 0, today, "购物", "", LocalTime.NOON, 0, -15, "OTHER", -100));
        LedgerAssistant session = new LedgerAssistant(foreign, accounts, Collections.emptyList(), 0, null,
                code -> code.equals("USD") ? new BigDecimal("6.7") : code.equals("CNY") ? BigDecimal.ONE : null, "CNY");
        assertTrue(session.answer("今日花费", today).text.contains("¥1.13"));
        assertTrue(session.answer("这个月预算", today).text.contains("还没有设置"));
    }
}
