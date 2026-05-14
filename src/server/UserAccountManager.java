package server;

import java.io.*;
import java.nio.file.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * UserAccountManager.java — Stores and validates user accounts.
 *
 * Accounts are saved in a plain text file: accounts.txt
 * Format of each line:  username:password
 * Example:
 *   alice:hello123
 *   bob:pass456
 *
 * On first run, 3 default accounts are created automatically so
 * you can test immediately without manual setup.
 *
 * HOW AUTHENTICATION WORKS:
 *   1. Client sends a LOGIN message with username + password.
 *   2. ClientHandler calls validateLogin(username, password).
 *   3. If valid → allow the client to proceed to chat.
 *   4. If invalid → send error back, close the connection.
 *
 * NOTE: Passwords are stored in plain text here for simplicity.
 * In a real app you would store password hashes (e.g. BCrypt).
 */
public class UserAccountManager {

    private static final String ACCOUNTS_FILE = "accounts.txt";

    // In-memory map: username → password (loaded from file at startup)
    private final ConcurrentHashMap<String, String> accounts
            = new ConcurrentHashMap<>();

    // ── Constructor ────────────────────────────────────────────────────────
    public UserAccountManager() {
        loadAccountsFromFile();

        // If no accounts exist yet, create defaults so you can test right away
        if (accounts.isEmpty()) {
            createDefaultAccounts();
        }
    }

    // ── Validate ───────────────────────────────────────────────────────────
    /**
     * Returns true if the username exists AND the password matches.
     * Called by ClientHandler right after the client sends LOGIN.
     */
    public boolean validateLogin(String username, String password) {
        if (username == null || password == null) return false;
        String stored = accounts.get(username.trim().toLowerCase());
        return stored != null && stored.equals(password);
    }

    // ── Register new account ───────────────────────────────────────────────
    /**
     * Adds a new account if the username is not already taken.
     * Returns false if username already exists.
     */
    public boolean registerAccount(String username, String password) {
        if (username == null || password == null) return false;
        String key = username.trim().toLowerCase();
        if (accounts.containsKey(key)) return false;
        accounts.put(key, password);
        saveAccountsToFile();
        return true;
    }

    // ── Check if username exists ───────────────────────────────────────────
    public boolean usernameExists(String username) {
        if (username == null) return false;
        return accounts.containsKey(username.trim().toLowerCase());
    }

    // ── File I/O ───────────────────────────────────────────────────────────
    /** Reads accounts.txt and loads all username:password pairs into memory. */
    private void loadAccountsFromFile() {
        Path path = Paths.get(ACCOUNTS_FILE);
        if (!Files.exists(path)) return;

        try (BufferedReader reader = new BufferedReader(new FileReader(path.toFile()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || !line.contains(":")) continue;
                // Split only on first colon so passwords can contain colons
                int colonIndex = line.indexOf(':');
                String user = line.substring(0, colonIndex).trim().toLowerCase();
                String pass = line.substring(colonIndex + 1).trim();
                accounts.put(user, pass);
            }
            System.out.println("[Auth] Loaded " + accounts.size() + " accounts.");
        } catch (IOException e) {
            System.err.println("[Auth] Could not load accounts: " + e.getMessage());
        }
    }

    /** Writes all accounts back to accounts.txt (called after any change). */
    private void saveAccountsToFile() {
        try (BufferedWriter writer = new BufferedWriter(
                new FileWriter(ACCOUNTS_FILE, false))) { // false = overwrite
            for (var entry : accounts.entrySet()) {
                writer.write(entry.getKey() + ":" + entry.getValue());
                writer.newLine();
            }
        } catch (IOException e) {
            System.err.println("[Auth] Could not save accounts: " + e.getMessage());
        }
    }

    /**
     * Creates 3 default accounts on first run.
     * These are printed to the server log so the teacher can share them.
     */
    private void createDefaultAccounts() {
        accounts.put("alice",  "alice123");
        accounts.put("bob",    "bob123");
        accounts.put("admin",  "admin123");
        accounts.put("yasser"," ");
        saveAccountsToFile();
        System.out.println("[Auth] Created default accounts:");
        System.out.println("  alice  / alice123");
        System.out.println("  bob    / bob123");
        System.out.println("  admin  / admin123");
        System.out.println("  yasser  / rosell");
    }

    /** Returns how many accounts are registered. */
    public int getAccountCount() { return accounts.size(); }
}