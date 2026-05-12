package client;

import common.Message;

import java.io.*;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * ChatHistoryManager.java — Persists chat messages to a local text file.
 *
 * Each user gets their own daily log file:
 *   chat_history/<username>_<YYYY-MM-DD>.txt
 *
 * On startup, ClientGUI calls loadHistory() to retrieve previous messages.
 * After each message, appendMessage() adds a line to the file.
 *
 * File format (one line per message):
 *   [10:32 AM] Alice: Hello everybody :)
 *   [10:33 AM] SERVER: Bob has joined the chat!
 */
public class ChatHistoryManager {

    // ── Config ─────────────────────────────────────────────────────────────
    /** Folder where history files are stored (relative to working directory). */
    private static final String HISTORY_DIR = "chat_history";

    private final String username;
    private final Path   historyFile;

    // ── Constructor ────────────────────────────────────────────────────────
    /**
     * @param username The logged-in user's name (used to name the file).
     */
    public ChatHistoryManager(String username) {
        this.username = username;

        // Build path: chat_history/Alice_2025-06-01.txt
        String today    = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        String fileName = username + "_" + today + ".txt";
        this.historyFile = Paths.get(HISTORY_DIR, fileName);

        ensureDirectoryExists();
    }

    // ── Load ───────────────────────────────────────────────────────────────
    /**
     * Reads the history file and returns each line as a display string.
     * Returns an empty list if no history file exists yet.
     */
    public List<String> loadHistory() {
        List<String> lines = new ArrayList<>();
        if (!Files.exists(historyFile)) {
            return lines; // no history yet — that's fine
        }

        try (BufferedReader reader = new BufferedReader(
                new FileReader(historyFile.toFile()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
            }
        } catch (IOException e) {
            System.err.println("[History] Load error: " + e.getMessage());
        }
        return lines;
    }

    // ── Append ─────────────────────────────────────────────────────────────
    /**
     * Appends a single message line to the history file.
     * Creates the file if it doesn't exist.
     *
     * @param displayLine The formatted string exactly as shown in the chat area.
     */
    public void appendMessage(String displayLine) {
        try (BufferedWriter writer = new BufferedWriter(
                new FileWriter(historyFile.toFile(), true))) { // true = append
            writer.write(displayLine);
            writer.newLine();
        } catch (IOException e) {
            System.err.println("[History] Write error: " + e.getMessage());
        }
    }

    /**
     * Convenience method: formats a Message and appends it.
     * Skips USER_LIST messages (those are not chat content).
     */
    public void appendMessage(Message message) {
        if (message.getType() == Message.Type.USER_LIST) return;

        String displayLine;
        if (message.getType() == Message.Type.SERVER_INFO) {
            // System messages don't need a sender prefix beyond what's in content
            displayLine = "[" + message.getTimestamp() + "] *** "
                        + message.getContent() + " ***";
        } else if (message.getType() == Message.Type.FILE_TRANSFER) {
            displayLine = "[" + message.getTimestamp() + "] "
                        + message.getSender() + " sent file: "
                        + message.getFileName();
        } else {
            displayLine = message.toDisplayString();
        }
        appendMessage(displayLine);
    }

    // ── Clear ──────────────────────────────────────────────────────────────
    /** Deletes today's history file (useful for testing). */
    public void clearHistory() {
        try {
            Files.deleteIfExists(historyFile);
        } catch (IOException e) {
            System.err.println("[History] Clear error: " + e.getMessage());
        }
    }

    // ── Helpers ────────────────────────────────────────────────────────────
    /** Creates the chat_history directory if it doesn't exist. */
    private void ensureDirectoryExists() {
        try {
            Files.createDirectories(Paths.get(HISTORY_DIR));
        } catch (IOException e) {
            System.err.println("[History] Cannot create directory: " + e.getMessage());
        }
    }

    public Path getHistoryFilePath() { return historyFile; }
}