package finance.core;

import org.junit.Before;
import org.junit.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import static org.junit.Assert.*;

public class WalletTest {
    private Wallet wallet;
    private static final LocalDate DAY = LocalDate.of(2025, 1, 10);
    private static BigDecimal money(String value) { return new BigDecimal(value); }
    private static void equalMoney(String expected, BigDecimal actual) { assertEquals(0, money(expected).compareTo(actual)); }
    private void add(Type type, String category, String amount, LocalDate date) { wallet.addTransaction(new Transaction(type, category, money(amount), date)); }
    @Before public void setUp() { wallet = new Wallet(); wallet.addCategory("Еда"); wallet.addCategory("Зарплата"); }
    @Test public void emptyWalletHasZeroBalance() { equalMoney("0", wallet.balance()); }
    @Test public void incomeAndExpenseAffectBalance() { add(Type.INCOME,"Зарплата","100",DAY); add(Type.EXPENSE,"Еда","25.50",DAY); equalMoney("74.50",wallet.balance()); }
    @Test public void sumsSelectedCategories() { add(Type.EXPENSE,"Еда","10",DAY); wallet.addCategory("Такси"); add(Type.EXPENSE,"Такси","20",DAY); equalMoney("30",wallet.total(Type.EXPENSE,Set.of("Еда","Такси"),null,null)); }
    @Test public void filtersByInclusiveDates() { add(Type.EXPENSE,"Еда","10",DAY.minusDays(1)); add(Type.EXPENSE,"Еда","20",DAY); add(Type.EXPENSE,"Еда","30",DAY.plusDays(1)); equalMoney("20",wallet.total(Type.EXPENSE,null,DAY,DAY)); }
    @Test public void groupsByCategory() { add(Type.EXPENSE,"Еда","10",DAY); add(Type.EXPENSE,"Еда","20",DAY); equalMoney("30",wallet.byCategory(Type.EXPENSE,null,null,null).get("Еда")); }
    @Test public void budgetRemainderCanBeNegative() { wallet.setBudget("Еда",money("100")); add(Type.EXPENSE,"Еда","120",DAY); equalMoney("-20",wallet.budgetRemaining("Еда")); }
    @Test public void budgetCanBeChanged() { wallet.setBudget("Еда",money("100")); wallet.setBudget("Еда",money("150")); equalMoney("150",wallet.budgetRemaining("Еда")); }
    @Test public void renameMovesTransactionsAndBudget() { wallet.setBudget("Еда",money("100")); add(Type.EXPENSE,"Еда","30",DAY); wallet.renameCategory("Еда","Продукты"); equalMoney("70",wallet.budgetRemaining("Продукты")); equalMoney("30",wallet.total(Type.EXPENSE,Set.of("Продукты"),null,null)); }
    @Test public void transferCreatesCorrespondingOperations() { Wallet recipient = new Wallet(); add(Type.INCOME,"Зарплата","100",DAY); Wallet.transfer(wallet,recipient,money("30"),DAY); equalMoney("70",wallet.balance()); equalMoney("30",recipient.balance()); }
    @Test public void warnsOnEightyPercent() { wallet.setBudget("Еда",money("100")); add(Type.EXPENSE,"Еда","80",DAY); assertTrue(wallet.warnings().stream().anyMatch(s -> s.contains("80%"))); }
    @Test public void warnsOnBudgetOverrun() { wallet.setBudget("Еда",money("100")); add(Type.EXPENSE,"Еда","101",DAY); assertTrue(wallet.warnings().stream().anyMatch(s -> s.contains("Превышен бюджет"))); }
    @Test public void warnsWhenExpensesExceedIncome() { add(Type.EXPENSE,"Еда","1",DAY); assertTrue(wallet.warnings().stream().anyMatch(s -> s.contains("Расходы превысили доходы"))); }
    @Test(expected=IllegalArgumentException.class) public void rejectsUnknownCategory() { add(Type.EXPENSE,"Нет", "1",DAY); }
    @Test(expected=IllegalArgumentException.class) public void rejectsUnknownFilter() { wallet.total(Type.EXPENSE,Set.of("Нет"),null,null); }
    @Test(expected=IllegalArgumentException.class) public void rejectsNegativeBudget() { wallet.setBudget("Еда",money("-1")); }
    @Test(expected=IllegalArgumentException.class) public void rejectsZeroTransaction() { add(Type.EXPENSE,"Еда","0",DAY); }
    @Test(expected=IllegalArgumentException.class) public void rejectsTooManyDecimalPlaces() { add(Type.EXPENSE,"Еда","1.001",DAY); }
    @Test(expected=IllegalArgumentException.class) public void rejectsInvertedDateRange() { wallet.total(Type.INCOME,null,DAY,DAY.minusDays(1)); }
    @Test(expected=IllegalArgumentException.class) public void rejectsSelfTransfer() { Wallet.transfer(wallet,wallet,money("1"),DAY); }
}
