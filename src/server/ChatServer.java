package server;

import common.Message;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * ChatServer.java — Fixed version.
 *
 * BUG FIXES:
 *   1. joinRoom() now removes the user from their previous room FIRST
 *      → fixes "user still visible in old room" and wrong member counts.
 *
 *   2. announceToRoom() is now called AFTER addMember(), so the joining
 *      user no longer receives their OWN "has joined" message.
 *
 *   3. unregisterClient() only announces leave for the ONE room the user
 *      was actually in — no more duplicate leave messages.
 *
 *   4. FILE_TRANSFER routing now respects rooms (same as BROADCAST).
 *
 *   5. sendRoomUserList() is called after every join/leave so the right
 *      panel always shows only the members of the current room.
 *
 *   6. broadcastRoomList() is called after join/leave so room counts
 *      stay accurate on every client.
 */
public class ChatServer {

    private final int port;
    private ServerSocket serverSocket;
    private boolean      running = false;

    // username → ClientHandler (only authenticated clients are here)
    private final ConcurrentHashMap<String, ClientHandler> connectedClients
            = new ConcurrentHashMap<>();

    // roomName → ChatRoom
    private final ConcurrentHashMap<String, ChatRoom> chatRooms
            = new ConcurrentHashMap<>();

    // Shared group history (lobby / no-room messages)
    private final GroupHistoryManager groupHistory = new GroupHistoryManager();

    // Validates username + password before allowing chat
    private final UserAccountManager accountManager = new UserAccountManager();

    private Consumer<String> onLogMessage;
    private Runnable         onClientUpdate;
    private Runnable         onRoomUpdate;

    public ChatServer(int port) {
        this.port = port;
        createDefaultRooms();
    }

    // ── Callbacks ──────────────────────────────────────────────────────────
    public void setOnLogMessage(Consumer<String> cb)  { this.onLogMessage  = cb; }
    public void setOnClientUpdate(Runnable cb)         { this.onClientUpdate = cb; }
    public void setOnRoomUpdate(Runnable cb)           { this.onRoomUpdate   = cb; }

    // ── Start / Stop ───────────────────────────────────────────────────────
    public void start() {
        running = true;
        Thread serverThread = new Thread(() -> {
            try {
                serverSocket = new ServerSocket(port);
                log("Server started on port " + port);
                log("Accounts loaded: " + accountManager.getAccountCount());
                log("Default rooms created: " + chatRooms.keySet());
                log("Waiting for clients...");

                while (running) {
                    Socket clientSocket = serverSocket.accept();
                    log("New connection from " + clientSocket.getInetAddress());
                    ClientHandler handler = new ClientHandler(clientSocket, this);
                    Thread t = new Thread(handler);
                    t.setDaemon(true);
                    t.start();
                }
            } catch (IOException e) {
                if (running) log("Server error: " + e.getMessage());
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

    // ── Default rooms ──────────────────────────────────────────────────────
    private void createDefaultRooms() {
        chatRooms.put("General", new ChatRoom("General", "Server"));
        chatRooms.put("Random",  new ChatRoom("Random",  "Server"));
        chatRooms.put("Study",   new ChatRoom("Study",   "Server"));
    }

    // ── Authentication ─────────────────────────────────────────────────────
    public boolean validateLogin(String username, String password) {
        return accountManager.validateLogin(username, password);
    }

    // ── Client registration (after successful login) ───────────────────────
    public synchronized boolean registerClient(String username,
                                               ClientHandler handler) {
        if (connectedClients.containsKey(username)) return false;
        connectedClients.put(username, handler);
        log("'" + username + "' joined. Total: " + connectedClients.size());

        // Send global group history (lobby messages)
        sendGroupHistoryToClient(handler);

        broadcastSystemMessage(username + " has joined the chat!");
        broadcastUserList();
        // NEW: push the user list directly to the newly connected client so
        // their Online Users panel is filled immediately (they may have missed
        // the broadcast if their listener thread wasn't ready yet).
        sendUserListToClient(handler);
        if (onClientUpdate != null) onClientUpdate.run();
        return true;
    }

    /**
     * FIX #3: Only announce leave for the ONE room the user was in.
     * Previously iterated ALL rooms and announced in each one, causing
     * duplicate leave messages.
     */
    public synchronized void unregisterClient(String username) {
        if (username == null) return;
        ClientHandler handler = connectedClients.get(username);

        if (handler != null) {
            String roomName = handler.getCurrentRoom();
            if (roomName != null) {
                ChatRoom room = chatRooms.get(roomName);
                if (room != null && room.hasMember(handler)) {
                    room.removeMember(handler);
                    String time = nowTime();
                    room.announceToRoom(username + " has left the room.", time);
                    sendRoomUserList(room);
                    broadcastRoomList();
                }
            }
        }

        connectedClients.remove(username);
        log("'" + username + "' left. Total: " + connectedClients.size());
        broadcastSystemMessage(username + " has left the chat.");
        broadcastUserList();
        if (onClientUpdate != null) onClientUpdate.run();
        if (onRoomUpdate   != null) onRoomUpdate.run();
    }

    // ── Message routing ────────────────────────────────────────────────────
    public void routeMessage(Message message) {
        switch (message.getType()) {

            case BROADCAST:
                if (message.getRoomName() != null
                        && !message.getRoomName().isEmpty()) {
                    routeRoomBroadcast(message);
                } else {
                    // Lobby broadcast (no room selected)
                    groupHistory.appendMessage(message.toDisplayString());
                    broadcastToAll(message);
                    log("[LOBBY] " + message.getSender()
                            + ": " + message.getContent());
                }
                break;

            case PRIVATE:
                sendPrivateMessage(message);
                break;

            // FIX #4: Respect room isolation for file transfers.
            // If sender is in a room, deliver only to that room.
            // Private file → deliver to receiver + sender only.
            case FILE_TRANSFER:
                String fileReceiver = message.getReceiver();
                if (fileReceiver == null || fileReceiver.equals("All")) {
                    ClientHandler senderHandler =
                            connectedClients.get(message.getSender());
                    String senderRoom = (senderHandler != null)
                            ? senderHandler.getCurrentRoom() : null;
                    if (senderRoom != null) {
                        ChatRoom room = chatRooms.get(senderRoom);
                        if (room != null) {
                            room.broadcastToRoom(message);
                        } else {
                            broadcastToAll(message);
                        }
                    } else {
                        broadcastToAll(message);
                    }
                } else {
                    sendPrivateMessage(message);
                }
                log("[FILE] " + message.getSender()
                        + " sent: " + message.getFileName());
                break;

            case ROOM_ACTION:
                handleRoomAction(message);
                break;

            case TYPING:
                handleTypingIndicator(message);
                break;

            // NEW: client requests a fresh global user list (e.g. on window open)
            case SERVER_INFO:
                if ("REQUEST_USER_LIST".equals(message.getContent())) {
                    ClientHandler requester =
                            connectedClients.get(message.getSender());
                    if (requester != null) {
                        sendUserListToClient(requester);
                    }
                }
                break;

            default:
                log("Unknown message type: " + message.getType());
        }
    }

    // ── Room broadcast ─────────────────────────────────────────────────────
    private void routeRoomBroadcast(Message message) {
        String roomName = message.getRoomName();
        ChatRoom room   = chatRooms.get(roomName);
        if (room == null) {
            sendErrorToClient(message.getSender(),
                    "Room '" + roomName + "' does not exist.");
            return;
        }
        room.broadcastToRoom(message);
        log("[" + roomName + "] " + message.getSender()
                + ": " + message.getContent());
    }

    // ── Room action handler ────────────────────────────────────────────────
    private void handleRoomAction(Message message) {
        String action   = message.getRoomAction();
        String roomName = message.getContent();   // room name is in content
        String sender   = message.getSender();
        ClientHandler senderHandler = connectedClients.get(sender);
        if (senderHandler == null) return;

        switch (action) {

            case "CREATE":
                if (roomName == null || roomName.trim().isEmpty()) {
                    sendErrorToClient(sender, "Room name cannot be empty.");
                    return;
                }
                roomName = roomName.trim();
                if (chatRooms.containsKey(roomName)) {
                    sendErrorToClient(sender,
                            "Room '" + roomName + "' already exists.");
                    return;
                }
                ChatRoom newRoom = new ChatRoom(roomName, sender);
                chatRooms.put(roomName, newRoom);
                log("Room created: '" + roomName + "' by " + sender);
                broadcastRoomList();
                if (onRoomUpdate != null) onRoomUpdate.run();
                // Automatically join the room after creating it
                joinRoom(senderHandler, sender, roomName);
                break;

            case "JOIN":
                if (!chatRooms.containsKey(roomName)) {
                    sendErrorToClient(sender,
                            "Room '" + roomName + "' does not exist.");
                    return;
                }
                joinRoom(senderHandler, sender, roomName);
                break;

            case "LEAVE":
                leaveRoom(senderHandler, sender, roomName);
                break;

            case "LIST":
                sendRoomListToClient(senderHandler);
                break;

            default:
                log("Unknown room action: " + action);
        }
    }

    /**
     * FIX #1 + #2:
     *   - Remove user from previous room BEFORE joining the new one
     *     (fixes room sync / wrong member counts).
     *   - Call addMember() BEFORE announceToRoom() so the joining user
     *     does NOT receive their own "has joined" message.
     *   - Announce in old room that the user left, so old members see it.
     */
    private void joinRoom(ClientHandler handler,
                          String username, String roomName) {
        ChatRoom newRoom = chatRooms.get(roomName);
        if (newRoom == null) return;

        // ── Step 1: Leave previous room cleanly ───────────────────────────
        String previousRoomName = handler.getCurrentRoom();
        if (previousRoomName != null
                && !previousRoomName.equals(roomName)) {
            ChatRoom previousRoom = chatRooms.get(previousRoomName);
            if (previousRoom != null
                    && previousRoom.hasMember(handler)) {
                previousRoom.removeMember(handler);
                previousRoom.announceToRoom(
                        username + " has left the room.", nowTime());
                sendRoomUserList(previousRoom);
            }
        }

        // ── Step 2: Guard — already in this room ──────────────────────────
        if (newRoom.hasMember(handler)) {
            // Already a member; just re-send confirmation so GUI updates
            sendJoinSuccess(handler, username, roomName, newRoom);
            return;
        }

        // ── Step 3: Add to new room, update handler state ─────────────────
        newRoom.addMember(handler);
        handler.setCurrentRoom(roomName);
        log(username + " joined room: " + roomName);

        // ── Step 4: Send room history to the joining client ───────────────
        List<String> history = newRoom.getHistory();
        if (!history.isEmpty()) {
            String historyContent = String.join("\n", history);
            Message histMsg = new Message(
                    Message.Type.HISTORY_LOAD,
                    "Server", username, historyContent);
            histMsg.setRoomName(roomName);
            handler.sendMessage(histMsg);
        }

        // ── Step 5: Confirm join success (send before announce) ───────────
        sendJoinSuccess(handler, username, roomName, newRoom);

        // ── Step 6: Announce AFTER addMember so joiner doesn't see it ─────
        newRoom.announceToRoom(username + " has joined the room.", nowTime());

        // ── Step 7: Update room member lists and room list counts ──────────
        sendRoomUserList(newRoom);
        broadcastRoomList();
        if (onRoomUpdate != null) onRoomUpdate.run();
    }

    /** Sends the SUCCESS message that tells the client they joined. */
    private void sendJoinSuccess(ClientHandler handler, String username,
                                 String roomName, ChatRoom room) {
        Message successMsg = new Message(
                Message.Type.ROOM_ACTION,
                "Server", username, roomName);
        successMsg.setRoomAction("SUCCESS");
        successMsg.setRoomName(roomName);
        handler.sendMessage(successMsg);
    }

    /**
     * FIX #3 (partial): leaveRoom also calls broadcastRoomList() so counts
     * update everywhere immediately.
     */
    private void leaveRoom(ClientHandler handler,
                           String username, String roomName) {
        ChatRoom room = chatRooms.get(roomName);
        if (room == null || !room.hasMember(handler)) return;

        room.removeMember(handler);
        handler.setCurrentRoom(null);
        log(username + " left room: " + roomName);

        room.announceToRoom(username + " has left the room.", nowTime());

        // Tell the leaving client they successfully left
        Message leaveConfirm = new Message(
                Message.Type.ROOM_ACTION,
                "Server", username, roomName);
        leaveConfirm.setRoomAction("LEAVE");
        leaveConfirm.setRoomName(roomName);
        handler.sendMessage(leaveConfirm);

        sendRoomUserList(room);
        broadcastRoomList();
        // NEW: client returned to Lobby — push full user list so their
        // Online Users panel immediately shows everyone, not just old room members.
        sendUserListToClient(handler);
        if (onRoomUpdate != null) onRoomUpdate.run();
    }

    // ── Typing indicator ───────────────────────────────────────────────────
    /**
     * Forwards the TYPING message only to members of the same room
     * (or all lobby clients if no room). Excludes the sender.
     */
    private void handleTypingIndicator(Message message) {
        String sender   = message.getSender();
        String roomName = message.getRoomName();

        if (roomName != null && !roomName.isEmpty()) {
            ChatRoom room = chatRooms.get(roomName);
            if (room == null) return;
            for (ClientHandler member : room.getMembers()) {
                if (!member.getUsername().equals(sender)) {
                    member.sendMessage(message);
                }
            }
        } else {
            for (Map.Entry<String, ClientHandler> entry
                    : connectedClients.entrySet()) {
                if (!entry.getKey().equals(sender)) {
                    entry.getValue().sendMessage(message);
                }
            }
        }
    }

    // ── Helpers ────────────────────────────────────────────────────────────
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
            sendErrorToClient(senderName,
                    "User '" + receiverName + "' is not online.");
            return;
        }
        receiverHandler.sendMessage(message);
        if (senderHandler != null && !senderName.equals(receiverName)) {
            senderHandler.sendMessage(message);
        }
        log("[PRIVATE] " + senderName + " → " + receiverName);
    }

    private void broadcastSystemMessage(String text) {
        Message sysMsg = new Message(
                Message.Type.SERVER_INFO, "Server", null, text);
        groupHistory.appendMessage("[" + sysMsg.getTimestamp()
                + "] *** " + text + " ***");
        broadcastToAll(sysMsg);
    }

    /**
     * Broadcasts the global connected-user list to ALL clients.
     * Lobby clients rely on this to populate their Online Users panel.
     */
    private void broadcastUserList() {
        Set<String> unique = new LinkedHashSet<>(connectedClients.keySet());
        String userList = String.join(",", unique);
        Message listMsg = new Message(
                Message.Type.USER_LIST, "Server", null, userList);
        broadcastToAll(listMsg);
    }

    /**
     * NEW: Sends the global user list to ONE specific client immediately.
     * Called right after registerClient() so the new client's Online Users
     * panel fills in without waiting for the next broadcast event.
     * Also called when a client leaves a room back to the Lobby.
     */
    private void sendUserListToClient(ClientHandler handler) {
        Set<String> unique = new LinkedHashSet<>(connectedClients.keySet());
        String userList = String.join(",", unique);
        Message listMsg = new Message(
                Message.Type.USER_LIST, "Server",
                handler.getUsername(), userList);
        handler.sendMessage(listMsg);
    }

    /** Sends the list of all rooms to every connected client. */
    private void broadcastRoomList() {
        String payload = buildRoomListPayload();
        Message roomListMsg = new Message(
                Message.Type.ROOM_ACTION, "Server", null, payload);
        roomListMsg.setRoomAction("ROOM_LIST");
        broadcastToAll(roomListMsg);
    }

    /** Sends the room list to one specific client only. */
    private void sendRoomListToClient(ClientHandler handler) {
        String payload = buildRoomListPayload();
        Message roomListMsg = new Message(
                Message.Type.ROOM_ACTION, "Server",
                handler.getUsername(), payload);
        roomListMsg.setRoomAction("ROOM_LIST");
        handler.sendMessage(roomListMsg);
    }

    private String buildRoomListPayload() {
        StringBuilder sb = new StringBuilder();
        for (ChatRoom room : chatRooms.values()) {
            if (sb.length() > 0) sb.append("|");
            sb.append(room.getName()).append(":")
              .append(room.getMemberCount());
        }
        return sb.toString();
    }

    /**
     * FIX #5: Sends room-specific member list only to members of that room.
     * Format: "ROOM:RoomName:alice,bob"
     */
    private void sendRoomUserList(ChatRoom room) {
        String memberNames = room.getMemberNames();
        Message userListMsg = new Message(
                Message.Type.USER_LIST, "Server", null,
                "ROOM:" + room.getName() + ":" + memberNames);
        for (ClientHandler member : room.getMembers()) {
            member.sendMessage(userListMsg);
        }
    }

    private void sendGroupHistoryToClient(ClientHandler handler) {
        List<String> history = groupHistory.loadHistory();
        if (history.isEmpty()) return;
        String historyContent = String.join("\n", history);
        Message historyMsg = new Message(
                Message.Type.HISTORY_LOAD, "Server",
                handler.getUsername(), historyContent);
        handler.sendMessage(historyMsg);
    }

    private void sendErrorToClient(String username, String errorText) {
        ClientHandler handler = connectedClients.get(username);
        if (handler == null) return;
        handler.sendMessage(new Message(
                Message.Type.SERVER_INFO, "Server", username,
                "⚠ " + errorText));
    }

    /** Returns current time as a formatted string. */
    private String nowTime() {
        return java.time.LocalTime.now().format(
                java.time.format.DateTimeFormatter.ofPattern("hh:mm a"));
    }

    // ── Admin GUI getters ──────────────────────────────────────────────────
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

    public List<String> getRoomSummaries() {
        List<String> list = new ArrayList<>();
        for (ChatRoom room : chatRooms.values()) {
            list.add(room.getName()
                    + "  [" + room.getMemberCount() + " online]");
        }
        return list;
    }

    public int getPort() { return port; }
    public UserAccountManager getAccountManager() { return accountManager; }

    void log(String message) {
        System.out.println("[Server] " + message);
        if (onLogMessage != null) onLogMessage.accept(message);
    }
}