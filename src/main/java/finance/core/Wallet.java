package finance.core;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** In-memory wallet. Persistence and presentation are handled by other layers. */
public class Wallet {
    private final Set<String> categories = new LinkedHashSet<>();
    private final Map<String, BigDecimal> budgets = new LinkedHashMap<>();
    private final List<Transaction> transactions = new ArrayList<>();

    public Set<String> getCategories() { return Collections.unmodifiableSet(categories); }
    public Map<String, BigDecimal> getBudgets() { return Collections.unmodifiableMap(budgets); }
    public List<Transaction> getTransactions() { return Collections.unmodifiableList(transactions); }

    private static String validName(String name) {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("Название категории не может быть пустым");
        return name.trim();
    }
    private String existing(String name) {
        String normalized = validName(name);
        if (!categories.contains(normalized)) throw new IllegalArgumentException("Категория не найдена: " + normalized);
        return normalized;
    }
    public void addCategory(String name) {
        String normalized = validName(name);
        if (!categories.add(normalized)) throw new IllegalArgumentException("Категория уже существует: " + normalized);
    }
    public void renameCategory(String oldName, String newName) {
        String oldKey = existing(oldName);
        String newKey = validName(newName);
        if (oldKey.equals(newKey)) return;
        if (categories.contains(newKey)) throw new IllegalArgumentException("Категория уже существует: " + newKey);
        categories.remove(oldKey);
        categories.add(newKey);
        if (budgets.containsKey(oldKey)) budgets.put(newKey, budgets.remove(oldKey));
        for (int i = 0; i < transactions.size(); i++) {
            Transaction t = transactions.get(i);
            if (t.category().equals(oldKey)) transactions.set(i, new Transaction(t.type(), newKey, t.amount(), t.date()));
        }
    }
    public void setBudget(String category, BigDecimal amount) {
        String key = existing(category);
        if (amount == null || amount.signum() < 0 || amount.scale() > 2) throw new IllegalArgumentException("Бюджет должен быть неотрицательным и содержать не более двух знаков после запятой");
        budgets.put(key, amount);
    }
    public void addTransaction(Transaction transaction) {
        if (transaction == null) throw new IllegalArgumentException("Операция обязательна");
        existing(transaction.category());
        transactions.add(transaction);
    }
    private void validateFilter(Set<String> selected, LocalDate from, LocalDate to) {
        if (selected != null) selected.forEach(this::existing);
        if (from != null && to != null && from.isAfter(to)) throw new IllegalArgumentException("Начало периода позже конца");
    }
    public Map<String, BigDecimal> byCategory(Type type, Set<String> selected, LocalDate from, LocalDate to) {
        if (type == null) throw new IllegalArgumentException("Тип операции обязателен");
        validateFilter(selected, from, to);
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        for (Transaction t : transactions) {
            if (t.type() == type && (selected == null || selected.isEmpty() || selected.contains(t.category()))
                    && (from == null || !t.date().isBefore(from)) && (to == null || !t.date().isAfter(to))) {
                result.merge(t.category(), t.amount(), BigDecimal::add);
            }
        }
        return result;
    }
    public BigDecimal total(Type type, Set<String> selected, LocalDate from, LocalDate to) {
        return byCategory(type, selected, from, to).values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }
    public BigDecimal balance() {
        return total(Type.INCOME, null, null, null).subtract(total(Type.EXPENSE, null, null, null));
    }
    public BigDecimal budgetRemaining(String category) {
        String key = existing(category);
        if (!budgets.containsKey(key)) throw new IllegalArgumentException("Бюджет для категории не установлен: " + key);
        return budgets.get(key).subtract(total(Type.EXPENSE, Set.of(key), null, null));
    }
    public List<String> warnings() {
        List<String> result = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> entry : budgets.entrySet()) {
            BigDecimal spent = total(Type.EXPENSE, Set.of(entry.getKey()), null, null);
            BigDecimal limit = entry.getValue();
            if (spent.compareTo(limit) > 0) result.add("Превышен бюджет категории «" + entry.getKey() + "» на " + spent.subtract(limit));
            else if (limit.signum() > 0 && spent.multiply(BigDecimal.valueOf(100)).compareTo(limit.multiply(BigDecimal.valueOf(80))) >= 0)
                result.add("Использовано не менее 80% бюджета категории «" + entry.getKey() + "»");
        }
        if (balance().signum() < 0) result.add("Расходы превысили доходы на " + balance().negate());
        else if (balance().signum() == 0 && !transactions.isEmpty()) result.add("Баланс равен нулю");
        return result;
    }
    public static void transfer(Wallet sender, Wallet recipient, BigDecimal amount, LocalDate date) {
        if (sender == null || recipient == null || sender == recipient) throw new IllegalArgumentException("Укажите разные кошельки отправителя и получателя");
        Transaction expense = new Transaction(Type.EXPENSE, "Переводы", amount, date);
        Transaction income = new Transaction(Type.INCOME, "Переводы", amount, date);
        if (!sender.categories.contains("Переводы")) sender.addCategory("Переводы");
        if (!recipient.categories.contains("Переводы")) recipient.addCategory("Переводы");
        sender.addTransaction(expense);
        recipient.addTransaction(income);
    }
}
