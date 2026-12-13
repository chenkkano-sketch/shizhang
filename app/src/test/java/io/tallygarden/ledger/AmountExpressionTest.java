package io.tallygarden.ledger;

import org.junit.Test;
import static org.junit.Assert.*;

public class AmountExpressionTest {
    private final AmountExpression expression = new AmountExpression();

    @Test public void precedenceAndRounding() {
        expression.operator("10.", "−");
        expression.operator("2", "×");
        assertEquals(400, expression.cents("3"));
        expression.operator("3", "÷");
        assertEquals(850, expression.cents("4"));
        expression.clear();
        expression.operator("1", "÷");
        assertEquals(13, expression.cents("8"));
        expression.operator("8", "×");
        assertEquals(100, expression.cents("8"));
    }

    @Test public void replacingAndUndoingPendingOperator() {
        expression.operator("25.8", "÷");
        assertEquals(2580, expression.cents(""));
        assertThrows(IllegalArgumentException.class, () -> expression.cents("0."));
        assertEquals(5160, expression.cents("0.5"));
        expression.operator("", "+");
        assertEquals("25.8 + 5", expression.label("5"));
        assertEquals(3080, expression.cents("5"));
        assertEquals("25.8", expression.backspace());
        assertTrue(expression.isEmpty());
    }

    @Test public void rejectsOverflowWithoutLosingEarlierOperands() {
        expression.operator("999999999.99", "×");
        assertThrows(IllegalArgumentException.class, () -> expression.operator("2", "+"));
        assertEquals(99999999999L, expression.cents("1"));
    }
}
