package server;

import common.Message;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public class ChatServer {

    private final int port;
    private ServerSocket serverSocket;
    private boolean      running = false;

    private final ConcurrentHashMap<String, ClientHandler> connectedClients
            = new ConcurrentHashMap<>();

    // ── NEW: shared group history manager ─────────────────────────────────
    private final GroupHistoryManager groupHistory = new GroupHistoryManager();

    private Consumer<String> onLogMessage;
    private Runnable         onClientUpdate;

    public ChatServer(int port) {
        this.port = port;
    }

    public void setOnLogMessage(Consumer<String> callback)  { this.onLogMessage   = callback; }
    public void setOnClientUpdate(Runnable callback)         { this.onClientUpdate = callback; }

    public void start() {
        running = true;
        Thread serverThread = new Thread(() -> {
            try {
                serverSocket = new ServerSocket(port);
                log("Server started on port " + port);
                log("Waiting for clients...");

                while (running) {
                    Socket clientSocket = serverSocket.accept();
                    log("New connection from " + clientSocket.getInetAddress());

                    ClientHandler handler = new ClientHandler(clientSocket, this);
                    Thread clientThread  = new Thread(handler);
                    clientThread.setDaemon(true);
                    clientThread.start();
                }
            } catch (IOException e) {
                if (running) {
                    log("Server error: " + e.getMessage());
                }
            }
        }, "ServerAcceptThread");
        serverThread.setDaemon(true);
        serverThread.start();
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException e) {
            log("Error stopping server: " + e.getMessage());
        }
    }

    public synchronized boolean registerClient(String username,
                                               ClientHandler handler) {
        if (connectedClients.containsKey(username)) {
            return false;
        }
        connectedClients.put(username, handler);
        log("'" + username + "' joined. Total clients: "
                + connectedClients.size());

        // ── Send group history to the newly joined client FIRST ────────────
        sendGroupHistoryToClient(handler);

        // Then announce the join to everyone
        broadcastSystemMessage(username + " has joined the chat!");
        broadcastUserList();

        if (onClientUpdate != null) onClientUpdate.run();
        return true;
    }

    public synchronized void unregisterClient(String username) {
        if (username == null) return;
        connectedClients.remove(username);
        log("'" + username + "' left. Total clients: "
                + connectedClients.size());

        broadcastSystemMessage(username + " has left the chat.");
        broadcastUserList();

        if (onClientUpdate != null) onClientUpdate.run();
    }

    public void routeMessage(Message message) {
        switch (message.getType()) {
            case BROADCAST:
                // ── Save to group history before broadcasting ──────────────
                groupHistory.appendMessage(message.toDisplayString());
                broadcastToAll(message);
                log("[BROADCAST] " + message.getSender()
                        + ": " + message.getContent());
                break;

            case PRIVATE:
                // Private messages are NOT saved to group history
                sendPrivateMessage(message);
                break;

            case FILE_TRANSFER:
                if (message.getReceiver() == null
                        || message.getReceiver().equals("All")) {
                    broadcastToAll(message);
                } else {
                    sendPrivateMessage(message);
                }
                log("[FILE] " + message.getSender()
                        + " sent file: " + message.getFileName());
                break;

            default:
                log("Unknown message type: " + message.getType());
        }
    }

    /**
     * Loads all group history lines and sends them to one specific client
     * as a HISTORY_LOAD message. Called right after the client registers.
     */
    private void sendGroupHistoryToClient(ClientHandler handler) {
        List<String> history = groupHistory.loadHistory();
        if (history.isEmpty()) return;

        // Join all lines with a newline separator into one message content
        String historyContent = String.join("\n", history);

        Message historyMsg = new Message(
            Message.Type.HISTORY_LOAD,
            "Server",
            handler.getUsername(),
            historyContent
        );
        handler.sendMessage(historyMsg);
        log("Sent " + history.size() + " history lines to '"
                + handler.getUsername() + "'");
    }

    private void broadcastToAll(Message message) {
        for (ClientHandler handler : connectedClients.values()) {
            handler.sendMessage(message);
        }
    }

    private void sendPrivateMessage(Message message) {
        String receiverName = message.getReceiver();
        String senderName   = message.getSender();

        ClientHandler receiverHandler = connectedClients.get(receiverName);
        ClientHandler senderHandler   = connectedClients.get(senderName);

        if (receiverHandler == null) {
            Message errorMsg = new Message(
                Message.Type.SERVER_INFO,
                "Server", senderName,
                "User '" + receiverName + "' is not online."
            );
            if (senderHandler != null) senderHandler.sendMessage(errorMsg);
            return;
        }

        receiverHandler.sendMessage(message);

        if (senderHandler != null && !senderName.equals(receiverName)) {
            senderHandler.sendMessage(message);
        }

        log("[PRIVATE] " + senderName + " → " + receiverName
                + ": " + message.getContent());
    }

    private void broadcastSystemMessage(String text) {
        Message sysMsg = new Message(
            Message.Type.SERVER_INFO, "Server", null, text
        );
        // Also save join/leave announcements to group history
        groupHistory.appendMessage("[" + sysMsg.getTimestamp()
                + "] *** " + text + " ***");
        broadcastToAll(sysMsg);
    }

    private void broadcastUserList() {
        String userList = String.join(",", connectedClients.keySet());
        Message listMsg = new Message(
            Message.Type.USER_LIST, "Server", null, userList
        );
        broadcastToAll(listMsg);
    }

    public List<String> getConnectedUsernames() {
        return new ArrayList<>(connectedClients.keySet());
    }

    public List<String> getActiveThreadNames() {
        List<String> names = new ArrayList<>();
        for (Map.Entry<String, ClientHandler> entry
                : connectedClients.entrySet()) {
            names.add(entry.getValue().getThreadName()
                    + " handles " + entry.getKey());
        }
        return names;
    }

    public int getPort() { return port; }

    void log(String message) {
        System.out.println("[Server] " + message);
        if (onLogMessage != null) onLogMessage.accept(message);
    }
}