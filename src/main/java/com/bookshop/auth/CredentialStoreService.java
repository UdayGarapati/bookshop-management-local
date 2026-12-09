package com.bookshop.auth;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Reads and appends user and customer credentials in a separate CSV file.
 */
@Service
public class CredentialStoreService {

    private static final String CSV_HEADER = "username,passwordHash,role,fullName,email,phone,address,city,postalCode";
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{3,40}$");
    private static final SecureRandom RANDOM = new SecureRandom();

    @Value("${bookshop.credentials.file:}")
    private String configuredFile;

    private Path csvPath;

    @PostConstruct
    public synchronized void init() throws IOException {
        this.csvPath = resolveCsvPath();
        if (!Files.exists(csvPath)) {
            Path parent = csvPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            List<String> lines = new ArrayList<>();
            lines.add(CSV_HEADER);
            lines.add(formatRow(new UserAccount("user", hashWithSalt("bookshop_u1", "user123"), "USER", "Store Manager")));
            lines.add(formatRow(new UserAccount("customer", hashWithSalt("bookshop_c1", "customer123"), "CUSTOMER", "Alice Reader")));
            Files.write(csvPath, lines, StandardCharsets.UTF_8);
        }
    }

    public synchronized Optional<UserAccount> authenticate(String username, String password) throws IOException {
        if (username == null || password == null) {
            return Optional.empty();
        }
        String normalized = username.trim().toLowerCase(Locale.ROOT);
        for (UserAccount account : readAllAccounts()) {
            if (account.username().toLowerCase(Locale.ROOT).equals(normalized)
                && verifyPassword(password, account.passwordHash())) {
                return Optional.of(account);
            }
        }
        return Optional.empty();
    }

    public synchronized UserAccount register(String username, String password, String fullName, String role)
        throws IOException {
        String cleanUser = username == null ? "" : username.trim();
        if (!USERNAME_PATTERN.matcher(cleanUser).matches()) {
            throw new IllegalArgumentException(
                "Username must be 3-40 characters (letters, digits, '.', '_', '-')"
            );
        }
        if (password == null || password.length() < 4) {
            throw new IllegalArgumentException("Password must be at least 4 characters");
        }
        String cleanRole = role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
        if (!"USER".equals(cleanRole) && !"CUSTOMER".equals(cleanRole)) {
            throw new IllegalArgumentException("Role must be USER or CUSTOMER");
        }
        String cleanName = (fullName == null || fullName.isBlank()) ? cleanUser : fullName.trim();

        for (UserAccount existing : readAllAccounts()) {
            if (existing.username().equalsIgnoreCase(cleanUser)) {
                throw new DuplicateUserException("Username already exists: " + cleanUser);
            }
        }

        String salt = randomSalt();
        UserAccount created = new UserAccount(cleanUser, hashWithSalt(salt, password), cleanRole, cleanName);
        List<UserAccount> accounts = readAllAccounts();
        accounts.add(created);
        writeAllAccounts(accounts);
        return created;
    }

    public synchronized Optional<UserAccount> findByUsername(String username) throws IOException {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        String target = username.trim().toLowerCase(Locale.ROOT);
        for (UserAccount account : readAllAccounts()) {
            if (account.username().toLowerCase(Locale.ROOT).equals(target)) {
                return Optional.of(account);
            }
        }
        return Optional.empty();
    }

    public synchronized UserAccount updateProfile(
        String username,
        String fullName,
        String email,
        String phone,
        String address,
        String city,
        String postalCode
    ) throws IOException {
        List<UserAccount> accounts = readAllAccounts();
        String target = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        UserAccount updated = null;
        for (int i = 0; i < accounts.size(); i++) {
            UserAccount current = accounts.get(i);
            if (current.username().toLowerCase(Locale.ROOT).equals(target)) {
                String cleanFullName = (fullName == null || fullName.isBlank()) ? current.fullName() : fullName.trim();
                updated = new UserAccount(
                    current.username(),
                    current.passwordHash(),
                    current.role(),
                    cleanFullName,
                    trimOrEmpty(email),
                    trimOrEmpty(phone),
                    trimOrEmpty(address),
                    trimOrEmpty(city),
                    trimOrEmpty(postalCode)
                );
                accounts.set(i, updated);
                break;
            }
        }
        if (updated == null) {
            throw new IllegalArgumentException("User not found");
        }
        writeAllAccounts(accounts);
        return updated;
    }

    public synchronized void changePassword(String username, String currentPassword, String newPassword)
        throws IOException {
        if (currentPassword == null || newPassword == null || newPassword.length() < 4) {
            throw new IllegalArgumentException("New password must be at least 4 characters");
        }
        List<UserAccount> accounts = readAllAccounts();
        String target = username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
        boolean found = false;
        for (int i = 0; i < accounts.size(); i++) {
            UserAccount current = accounts.get(i);
            if (current.username().toLowerCase(Locale.ROOT).equals(target)) {
                if (!verifyPassword(currentPassword, current.passwordHash())) {
                    throw new InvalidCredentialsException("Current password is incorrect");
                }
                String salt = randomSalt();
                UserAccount updated = new UserAccount(
                    current.username(),
                    hashWithSalt(salt, newPassword),
                    current.role(),
                    current.fullName(),
                    current.email(),
                    current.phone(),
                    current.address(),
                    current.city(),
                    current.postalCode()
                );
                accounts.set(i, updated);
                found = true;
                break;
            }
        }
        if (!found) {
            throw new IllegalArgumentException("User not found");
        }
        writeAllAccounts(accounts);
    }

    public synchronized Path getCsvPath() {
        return csvPath;
    }

    private Path resolveCsvPath() {
        if (configuredFile != null && !configuredFile.isBlank()) {
            return Paths.get(configuredFile.trim());
        }
        Path rootRelative = Paths.get("data", "credentials.csv");
        if (Files.exists(rootRelative)) {
            return rootRelative;
        }
        Path parentRelative = Paths.get("..", "data", "credentials.csv");
        if (Files.exists(parentRelative)) {
            return parentRelative;
        }
        return rootRelative;
    }

    private List<UserAccount> readAllAccounts() throws IOException {
        if (!Files.exists(csvPath)) {
            init();
        }
        List<String> lines = Files.readAllLines(csvPath, StandardCharsets.UTF_8);
        List<UserAccount> accounts = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (i == 0 && line.startsWith("\uFEFF")) {
                line = line.substring(1);
            }
            if (line.isEmpty() || line.toLowerCase(Locale.ROOT).startsWith("username,")) {
                continue;
            }
            List<String> fields = parseCsvLine(line);
            if (fields.size() >= 4) {
                accounts.add(new UserAccount(
                    fields.get(0),
                    fields.get(1),
                    fields.get(2),
                    fields.get(3),
                    fieldAt(fields, 4),
                    fieldAt(fields, 5),
                    fieldAt(fields, 6),
                    fieldAt(fields, 7),
                    fieldAt(fields, 8)
                ));
            }
        }
        return accounts;
    }

    private void writeAllAccounts(List<UserAccount> accounts) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(CSV_HEADER);
        for (UserAccount account : accounts) {
            lines.add(formatRow(account));
        }
        Files.write(csvPath, lines, StandardCharsets.UTF_8);
    }

    private static String randomSalt() {
        byte[] saltBytes = new byte[12];
        RANDOM.nextBytes(saltBytes);
        return HexFormat.of().formatHex(saltBytes);
    }

    private static String fieldAt(List<String> fields, int index) {
        return index < fields.size() ? fields.get(index) : "";
    }

    private static String trimOrEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean verifyPassword(String rawPassword, String storedHash) {
        if (storedHash == null) {
            return false;
        }
        String[] parts = storedHash.split("\\$");
        if (parts.length == 3 && "sha256".equals(parts[0])) {
            String expected = hashWithSalt(parts[1], rawPassword);
            return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                storedHash.getBytes(StandardCharsets.UTF_8)
            );
        }
        return storedHash.equals(rawPassword);
    }

    private static String hashWithSalt(String salt, String rawPassword) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((salt + ":" + rawPassword).getBytes(StandardCharsets.UTF_8));
            return "sha256$" + salt + "$" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static String formatRow(UserAccount account) {
        return String.join(",",
            escapeCsv(account.username()),
            escapeCsv(account.passwordHash()),
            escapeCsv(account.role()),
            escapeCsv(account.fullName()),
            escapeCsv(account.email()),
            escapeCsv(account.phone()),
            escapeCsv(account.address()),
            escapeCsv(account.city()),
            escapeCsv(account.postalCode())
        );
    }

    private static String escapeCsv(String value) {
        String safe = value == null ? "" : value;
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }

    private static List<String> parseCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (inQuotes) {
                if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else if (ch == '"') {
                    inQuotes = false;
                } else {
                    current.append(ch);
                }
            } else if (ch == '"') {
                inQuotes = true;
            } else if (ch == ',') {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        fields.add(current.toString());
        return fields;
    }

    public static class DuplicateUserException extends RuntimeException {
        public DuplicateUserException(String message) {
            super(message);
        }
    }

    public static class InvalidCredentialsException extends RuntimeException {
        public InvalidCredentialsException(String message) {
            super(message);
        }
    }
}
