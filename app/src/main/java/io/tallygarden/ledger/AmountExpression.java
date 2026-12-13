package io.tallygarden.ledger;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** Calculator for the transaction keypad. Keep products at full precision until display/save. */
final class AmountExpression {
    private static final BigDecimal LIMIT = new BigDecimal("999999999.99");
    private final List<String> operands = new ArrayList<>(), operators = new ArrayList<>();

    boolean isEmpty() { return operands.isEmpty(); }

    void clear() {
        operands.clear();
        operators.clear();
    }

    String backspace() {
        operators.remove(operators.size() - 1);
        return operands.remove(operands.size() - 1);
    }

    void operator(String input, String symbol) {
        if (input.isEmpty()) {
            if (!isEmpty()) operators.set(operators.size() - 1, symbol);
            return;
        }
        cents(input); // Do not commit an invalid intermediate expression.
        operands.add(input);
        operators.add(symbol);
    }

    String label(String input) {
        if (isEmpty()) return "";
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < operands.size(); i++) {
            line.append(operands.get(i)).append(' ').append(operators.get(i)).append(' ');
        }
        return line.append(input).toString().trim();
    }

    long cents(String input) {
        String number = input.endsWith(".") ? input.substring(0, input.length() - 1) : input;
        if (isEmpty()) return number.isEmpty() ? 0 : Ledger.parseCents(number);
        BigDecimal sum = BigDecimal.ZERO, product = new BigDecimal(operands.get(0));
        for (int i = 0; i < operators.size(); i++) {
            String next = i + 1 < operands.size() ? operands.get(i + 1) : number;
            if (next.isEmpty()) break;
            BigDecimal value = new BigDecimal(next);
            switch (operators.get(i)) {
                case "+": sum = sum.add(product); product = value; break;
                case "−": sum = sum.add(product); product = value.negate(); break;
                case "×": product = product.multiply(value); break;
                case "÷":
                    if (value.signum() == 0) throw new IllegalArgumentException("除数不能为零");
                    product = product.divide(value, MathContext.DECIMAL128);
                    break;
                default: throw new IllegalArgumentException("无效运算符");
            }
        }
        BigDecimal total = sum.add(product).setScale(2, RoundingMode.HALF_UP);
        if (total.abs().compareTo(LIMIT) > 0) throw new IllegalArgumentException("金额超出范围");
        return total.movePointRight(2).longValueExact();
    }
}
