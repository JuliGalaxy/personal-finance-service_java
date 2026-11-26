package finance.infra;

import finance.core.Transaction;
import finance.core.Type;
import finance.core.Wallet;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import static org.junit.Assert.*;

public class PersistenceTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    @Test public void credentialsSurviveNewServiceInstances() throws Exception {
        Path root = folder.getRoot().toPath();
        assertTrue(new AuthService(root).register("alice", "secret"));
        AuthService restarted = new AuthService(root);
        assertTrue(restarted.authenticate("alice", "secret"));
        assertFalse(restarted.authenticate("alice", "wrong"));
        assertFalse(restarted.register("alice", "other"));
    }
    @Test public void walletRoundTripPreservesState() throws Exception {
        WalletFileRepository repository = new WalletFileRepository(folder.getRoot().toPath());
        Wallet wallet = new Wallet();
        wallet.addCategory("Еда"); wallet.setBudget("Еда", new BigDecimal("100"));
        wallet.addTransaction(new Transaction(Type.EXPENSE, "Еда", new BigDecimal("25.50"), LocalDate.of(2025, 1, 1)));
        repository.save("alice", wallet);
        Wallet restored = repository.load("alice");
        assertEquals(0, new BigDecimal("74.50").compareTo(restored.budgetRemaining("Еда")));
        assertEquals(wallet.getTransactions(), restored.getTransactions());
        assertTrue(repository.load("bob").getTransactions().isEmpty());
    }
    @Test public void csvSnapshotRoundTrip() throws Exception {
        WalletFileRepository repository = new WalletFileRepository(folder.getRoot().toPath());
        Wallet wallet = new Wallet(); wallet.addCategory("Еда, кафе"); wallet.setBudget("Еда, кафе", new BigDecimal("12"));
        wallet.addTransaction(new Transaction(Type.EXPENSE, "Еда, кафе", new BigDecimal("3"), LocalDate.of(2025, 1, 1)));
        Path path = folder.getRoot().toPath().resolve("snapshot.csv");
        repository.exportCsv(path, wallet);
        Wallet restored = repository.importCsv(path);
        assertEquals(wallet.getTransactions(), restored.getTransactions());
        assertEquals(wallet.getBudgets(), restored.getBudgets());
    }
}
