package finance.cli;

import finance.core.Transaction;
import finance.core.Type;
import finance.core.Wallet;
import finance.infra.AuthService;
import finance.infra.WalletFileRepository;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;

/** Interactive terminal application. */
public final class Main {
    private final AuthService auth;
    private final WalletFileRepository repository;
    private String login;
    private Wallet wallet;

    public Main(Path dataDirectory) {
        auth = new AuthService(dataDirectory);
        repository = new WalletFileRepository(dataDirectory);
    }

    public static void main(String[] args) {
        System.setOut(new PrintStream(System.out, true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(System.err, true, StandardCharsets.UTF_8));
        Path directory = args.length > 0 ? Path.of(args[0]) : Path.of("data");
        new Main(directory).run();
    }

    public void run() {
        System.out.println("Личные финансы. Введите help для справки.");
        try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
            while (true) {
                System.out.print(login == null ? "> " : login + "> ");
                if (!scanner.hasNextLine()) break;
                try {
                    List<String> args = tokenize(scanner.nextLine());
                    if (args.isEmpty()) continue;
                    if (execute(args)) break;
                } catch (IllegalArgumentException | IOException e) {
                    System.out.println("Ошибка: " + e.getMessage());
                }
            }
        } finally {
            if (wallet != null) {
                try { repository.save(login, wallet); }
                catch (IOException e) { System.err.println("Не удалось сохранить кошелёк: " + e.getMessage()); }
            }
        }
    }

    private boolean execute(List<String> args) throws IOException {
        String command = args.get(0).toLowerCase(java.util.Locale.ROOT);
        switch (command) {
            case "help" -> help();
            case "exit" -> { count(args, 1, 1); return true; }
            case "register" -> {
                count(args, 3, 3);
                System.out.println(auth.register(args.get(1), args.get(2)) ? "Пользователь зарегистрирован. Войдите командой login." : "Логин уже занят.");
            }
            case "login" -> {
                count(args, 3, 3);
                if (wallet != null) throw new IllegalArgumentException("Сначала выполните logout");
                if (!auth.authenticate(args.get(1), args.get(2))) throw new IllegalArgumentException("Неверный логин или пароль");
                Wallet loaded = repository.load(args.get(1));
                login = args.get(1);
                wallet = loaded;
                System.out.println("Вход выполнен.");
            }
            case "logout" -> {
                count(args, 1, 1); requireLogin();
                repository.save(login, wallet);
                login = null; wallet = null;
                System.out.println("Кошелёк сохранён. Вы вышли.");
            }
            case "category" -> {
                count(args, 2, 2); requireLogin(); wallet.addCategory(args.get(1));
                System.out.println("Категория добавлена.");
            }
            case "rename" -> {
                count(args, 3, 3); requireLogin(); wallet.renameCategory(args.get(1), args.get(2));
                System.out.println("Категория переименована.");
            }
            case "budget" -> {
                count(args, 3, 3); requireLogin(); wallet.setBudget(args.get(1), money(args.get(2)));
                System.out.println("Бюджет установлен."); warnings();
            }
            case "income", "expense" -> {
                count(args, 3, 4); requireLogin();
                Type type = command.equals("income") ? Type.INCOME : Type.EXPENSE;
                LocalDate date = args.size() == 4 ? date(args.get(3)) : LocalDate.now();
                wallet.addTransaction(new Transaction(type, args.get(1), money(args.get(2)), date));
                System.out.println("Операция добавлена."); warnings();
            }
            case "report" -> {
                requireLogin(); System.out.print(report(args.subList(1, args.size())));
            }
            case "export" -> {
                count(args, 2, 2); requireLogin();
                Files.writeString(Path.of(args.get(1)), report(List.of()), StandardCharsets.UTF_8);
                System.out.println("Отчёт сохранён.");
            }
            case "export-csv" -> {
                count(args, 2, 2); requireLogin();
                repository.exportCsv(Path.of(args.get(1)), wallet);
                System.out.println("Данные экспортированы.");
            }
            case "import-csv" -> {
                count(args, 2, 2); requireLogin();
                Wallet imported = repository.importCsv(Path.of(args.get(1)));
                repository.save(login, imported);
                wallet = imported;
                System.out.println("Кошелёк заменён импортированными данными."); warnings();
            }
            case "transfer" -> {
                count(args, 3, 4); requireLogin();
                String recipient = args.get(1);
                if (recipient.equals(login)) throw new IllegalArgumentException("Нельзя переводить самому себе");
                if (!auth.exists(recipient)) throw new IllegalArgumentException("Получатель не найден");
                Wallet target = repository.load(recipient);
                Wallet.transfer(wallet, target, money(args.get(2)), args.size() == 4 ? date(args.get(3)) : LocalDate.now());
                repository.save(recipient, target);
                repository.save(login, wallet);
                System.out.println("Перевод выполнен."); warnings();
            }
            default -> throw new IllegalArgumentException("Неизвестная команда. Введите help");
        }
        return false;
    }

    private String report(List<String> categories) {
        Set<String> filter = new LinkedHashSet<>(categories);
        StringBuilder out = new StringBuilder();
        for (Type type : Type.values()) {
            out.append(type == Type.INCOME ? "Доходы" : "Расходы").append(": ")
                    .append(wallet.total(type, filter, null, null).toPlainString()).append('\n');
            for (Map.Entry<String, BigDecimal> item : wallet.byCategory(type, filter, null, null).entrySet())
                out.append("  ").append(item.getKey()).append(": ").append(item.getValue().toPlainString()).append('\n');
        }
        out.append("Баланс: ").append(wallet.balance().toPlainString()).append('\n');
        out.append("Бюджеты:\n");
        for (Map.Entry<String, BigDecimal> item : wallet.getBudgets().entrySet()) {
            if (filter.isEmpty() || filter.contains(item.getKey()))
                out.append("  ").append(item.getKey()).append(": ").append(item.getValue().toPlainString())
                        .append(", остаток: ").append(wallet.budgetRemaining(item.getKey()).toPlainString()).append('\n');
        }
        return out.toString();
    }
    private void warnings() { for (String warning : wallet.warnings()) System.out.println("Внимание: " + warning); }
    private void requireLogin() { if (wallet == null) throw new IllegalArgumentException("Сначала войдите командой login"); }
    private static void count(List<String> args, int min, int max) {
        if (args.size() < min || args.size() > max) throw new IllegalArgumentException("Неверное число аргументов. Введите help");
    }
    private static BigDecimal money(String text) {
        try { return new BigDecimal(text.replace(',', '.')); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Некорректная сумма: " + text); }
    }
    private static LocalDate date(String text) {
        try { return LocalDate.parse(text); }
        catch (DateTimeParseException e) { throw new IllegalArgumentException("Дата должна быть в формате ГГГГ-ММ-ДД"); }
    }
    /** Split command line into whitespace-delimited arguments with double-quoted names. */
    static List<String> tokenize(String input) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false, started = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '"') { quoted = !quoted; started = true; }
            else if (Character.isWhitespace(c) && !quoted) {
                if (started) { result.add(current.toString()); current.setLength(0); started = false; }
            } else { current.append(c); started = true; }
        }
        if (quoted) throw new IllegalArgumentException("Незакрытая кавычка");
        if (started) result.add(current.toString());
        return result;
    }
    private static void help() {
        System.out.println("""
                register <логин> <пароль>     регистрация
                login <логин> <пароль>        вход
                logout                        сохранить кошелёк и выйти из аккаунта
                category <название>           создать категорию
                rename <старое> <новое>       переименовать категорию
                budget <категория> <сумма>    установить или изменить бюджет
                income <категория> <сумма> [ГГГГ-ММ-ДД]  добавить доход
                expense <категория> <сумма> [ГГГГ-ММ-ДД] добавить расход
                report [категория ...]        отчёт по всем или выбранным категориям
                transfer <логин> <сумма> [ГГГГ-ММ-ДД]    перевод пользователю
                export <путь>                 сохранить текстовый отчёт
                export-csv <путь>             экспортировать кошелёк в CSV
                import-csv <путь>             заменить кошелёк данными CSV
                help                          справка
                exit                          сохранить кошелёк и выйти из приложения
                Аргументы с пробелами заключайте в двойные кавычки, например: category "Коммунальные услуги"
                """);
    }
}
