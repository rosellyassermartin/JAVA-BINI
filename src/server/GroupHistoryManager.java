package server;

import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

public class GroupHistoryManager {

    private static final String HISTORY_DIR  = "chat_history";
    private static final String HISTORY_FILE = "group_chat.txt";
    private final Path historyPath;

    public GroupHistoryManager() {
        historyPath = Paths.get(HISTORY_DIR, HISTORY_FILE);
        ensureDirectoryExists();
    }

    public synchronized void appendMessage(String displayLine) {
        try (BufferedWriter writer = new BufferedWriter(
                new FileWriter(historyPath.toFile(), true))) {
            writer.write(displayLine);
            writer.newLine();
        } catch (IOException e) {
            System.err.println("[GroupHistory] Write error: " + e.getMessage());
        }
    }

    public synchronized List<String> loadHistory() {
        List<String> lines = new ArrayList<>();
        if (!Files.exists(historyPath)) return lines;
        try (BufferedReader reader = new BufferedReader(
                new FileReader(historyPath.toFile()))) {
            String line;
            while ((line = reader.readLine()) != null) lines.add(line);
        } catch (IOException e) {
            System.err.println("[GroupHistory] Read error: " + e.getMessage());
        }
        return lines;
    }

    private void ensureDirectoryExists() {
        try {
            Files.createDirectories(Paths.get(HISTORY_DIR));
        } catch (IOException e) {
            System.err.println("[GroupHistory] Cannot create dir: " + e.getMessage());
        }
    }
}