package finance.infra;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** File-backed credentials; passwords are stored as salted PBKDF2 hashes. */
public final class AuthService {
    private static final int ITERATIONS = 210_000;
    private final Path directory;

    public AuthService(Path dataDir) {
        directory = dataDir.resolve("users");
    }

    static String fileName(String login) {
        if (login == null || login.isBlank() || login.length() > 128) {
            throw new IllegalArgumentException("Логин должен содержать от 1 до 128 символов");
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(login.getBytes(StandardCharsets.UTF_8));
    }

    public boolean exists(String login) {
        return Files.isRegularFile(directory.resolve(fileName(login) + ".auth"));
    }

    public boolean register(String login, String password) throws IOException {
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("Пароль не может быть пустым");
        }
        Files.createDirectories(directory);
        Path path = directory.resolve(fileName(login) + ".auth");
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        byte[] hash = hash(password, salt, ITERATIONS);
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(path,
                java.nio.file.StandardOpenOption.CREATE_NEW))) {
            out.writeInt(ITERATIONS);
            out.writeInt(salt.length);
            out.write(salt);
            out.writeInt(hash.length);
            out.write(hash);
            return true;
        } catch (java.nio.file.FileAlreadyExistsException e) {
            return false;
        }
    }

    public boolean authenticate(String login, String password) throws IOException {
        if (password == null || !exists(login)) {
            return false;
        }
        try (DataInputStream in = new DataInputStream(Files.newInputStream(directory.resolve(fileName(login) + ".auth")))) {
            int iterations = in.readInt();
            int saltLength = in.readInt();
            if (iterations < 1 || iterations > 1_000_000 || saltLength != 16) {
                throw new IOException("Поврежден файл учетной записи");
            }
            byte[] salt = in.readNBytes(saltLength);
            int length = in.readInt();
            if (length != 32) {
                throw new IOException("Поврежден файл учетной записи");
            }
            byte[] expected = in.readNBytes(length);
            if (salt.length != saltLength || expected.length != length) {
                throw new IOException("Поврежден файл учетной записи");
            }
            return MessageDigest.isEqual(expected, hash(password, salt, iterations));
        }
    }

    private static byte[] hash(String password, byte[] salt, int iterations) throws IOException {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IOException("Не удалось обработать пароль", e);
        } finally {
            spec.clearPassword();
        }
    }
}
