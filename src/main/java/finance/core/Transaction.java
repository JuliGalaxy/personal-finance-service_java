package finance.core;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/** A positive monetary operation belonging to one category. */
public record Transaction(Type type, String category, BigDecimal amount, LocalDate date) {
    public Transaction {
        Objects.requireNonNull(type, "Тип операции обязателен");
        if (category == null || category.isBlank()) throw new IllegalArgumentException("Категория не может быть пустой");
        category = category.trim();
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2) throw new IllegalArgumentException("Сумма должна быть положительной и содержать не более двух знаков после запятой");
        Objects.requireNonNull(date, "Дата обязательна");
    }
}
