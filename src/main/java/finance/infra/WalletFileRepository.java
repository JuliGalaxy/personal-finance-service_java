package finance.infra;

import finance.core.Transaction;
import finance.core.Type;
import finance.core.Wallet;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Persists complete wallets using a versioned binary snapshot. */
public final class WalletFileRepository {
    private static final int VERSION = 1;
    private static final int MAX_ITEMS = 1_000_000;
    private final Path directory;

    public WalletFileRepository(Path dataDir) {
        directory = dataDir.resolve("wallets");
    }

    private Path path(String login) {
        return directory.resolve(AuthService.fileName(login) + ".wallet");
    }

    public Wallet load(String login) throws IOException {
        Path file = path(login);
        Wallet wallet = new Wallet();
        if (!Files.exists(file)) return wallet;
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
            if (in.readInt() != VERSION) throw new IOException("Неподдерживаемая версия файла кошелька");
            int categories = count(in);
            for (int i = 0; i < categories; i++) wallet.addCategory(in.readUTF());
            int budgets = count(in);
            for (int i = 0; i < budgets; i++) wallet.setBudget(in.readUTF(), new BigDecimal(in.readUTF()));
            int transactions = count(in);
            for (int i = 0; i < transactions; i++) {
                wallet.addTransaction(new Transaction(Type.valueOf(in.readUTF()), in.readUTF(),
                        new BigDecimal(in.readUTF()), LocalDate.parse(in.readUTF())));
            }
            if (in.read() != -1) throw new IOException("Лишние данные в файле кошелька");
            return wallet;
        } catch (IllegalArgumentException e) {
            throw new IOException("Поврежден файл кошелька", e);
        }
    }

    private static int count(DataInputStream in) throws IOException {
        int result = in.readInt();
        if (result < 0 || result > MAX_ITEMS) throw new IOException("Поврежден файл кошелька");
        return result;
    }

    public void save(String login, Wallet wallet) throws IOException {
        Path target = path(login);
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, "wallet-", ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(temp))) {
                out.writeInt(VERSION);
                out.writeInt(wallet.getCategories().size());
                for (String category : wallet.getCategories()) out.writeUTF(category);
                out.writeInt(wallet.getBudgets().size());
                for (Map.Entry<String, BigDecimal> budget : wallet.getBudgets().entrySet()) {
                    out.writeUTF(budget.getKey());
                    out.writeUTF(budget.getValue().toPlainString());
                }
                out.writeInt(wallet.getTransactions().size());
                for (Transaction transaction : wallet.getTransactions()) {
                    out.writeUTF(transaction.type().name());
                    out.writeUTF(transaction.category());
                    out.writeUTF(transaction.amount().toPlainString());
                    out.writeUTF(transaction.date().toString());
                }
            }
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Exports a human-readable CSV snapshot. */
    public void exportCsv(Path target, Wallet wallet) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("kind,category,value,date,type");
        for (String c : wallet.getCategories()) lines.add(csv("category", c, "", "", ""));
        for (Map.Entry<String, BigDecimal> b : wallet.getBudgets().entrySet())
            lines.add(csv("budget", b.getKey(), b.getValue().toPlainString(), "", ""));
        for (Transaction t : wallet.getTransactions())
            lines.add(csv("transaction", t.category(), t.amount().toPlainString(), t.date().toString(), t.type().name()));
        Path absolute = target.toAbsolutePath();
        Path temp = Files.createTempFile(absolute.getParent(), "finance-export-", ".tmp");
        try {
            Files.write(temp, lines, StandardCharsets.UTF_8);
            Files.move(temp, absolute, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Parses and validates a snapshot without modifying the current wallet. */
    public Wallet importCsv(Path source) throws IOException {
        List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !lines.get(0).equals("kind,category,value,date,type"))
            throw new IOException("Неверный заголовок CSV");
        Wallet wallet = new Wallet();
        try {
            for (int i = 1; i < lines.size(); i++) {
                List<String> row = parseCsv(lines.get(i));
                if (row.size() != 5) throw new IllegalArgumentException("Неверное число столбцов");
                switch (row.get(0)) {
                    case "category" -> wallet.addCategory(row.get(1));
                    case "budget" -> wallet.setBudget(row.get(1), new BigDecimal(row.get(2)));
                    case "transaction" -> wallet.addTransaction(new Transaction(Type.valueOf(row.get(4)),
                            row.get(1), new BigDecimal(row.get(2)), LocalDate.parse(row.get(3))));
                    default -> throw new IllegalArgumentException("Неизвестный тип записи");
                }
            }
            return wallet;
        } catch (RuntimeException e) {
            throw new IOException("Неверный файл CSV: " + e.getMessage(), e);
        }
    }

    private static String csv(String... fields) {
        List<String> escaped = new ArrayList<>();
        for (String field : fields) {
            if (field.indexOf('\n') >= 0 || field.indexOf('\r') >= 0)
                throw new IllegalArgumentException("Название не может содержать перенос строки");
            escaped.add('"' + field.replace("\"", "\"\"") + '"');
        }
        return String.join(",", escaped);
    }

    private static List<String> parseCsv(String line) {
        List<String> result = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        boolean quoted = false;
        boolean closed = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { value.append('"'); i++; }
                else if (c == '"') { quoted = false; closed = true; }
                else value.append(c);
            } else if (c == ',') { result.add(value.toString()); value.setLength(0); closed = false; }
            else if (c == '"' && value.length() == 0 && !closed) quoted = true;
            else if (closed || c == '"') throw new IllegalArgumentException("Неверные кавычки CSV");
            else value.append(c);
        }
        if (quoted) throw new IllegalArgumentException("Незакрытые кавычки CSV");
        result.add(value.toString());
        return result;
    }
}
