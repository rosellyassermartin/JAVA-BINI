package server;

import common.Message;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * ChatRoom.java — One chat room with its own members and history.
 *
 * HOW ROOMS WORK:
 *   - ChatServer keeps a map of roomName → ChatRoom
 *   - When a client joins a room, their ClientHandler is added here
 *   - broadcastToRoom() only delivers to members of THIS room
 *   - getHistory() sends recent messages to new joiners
 */
public class ChatRoom {

    private final String name;
    private final String createdBy;

    // Thread-safe list — safe to iterate while others add/remove
    private final CopyOnWriteArrayList<ClientHandler> members
            = new CopyOnWriteArrayList<>();

    // Rolling history — keeps last 200 messages
    private final List<String> messageHistory = new ArrayList<>();
    private static final int MAX_HISTORY = 200;

    public ChatRoom(String name, String createdBy) {
        this.name      = name;
        this.createdBy = createdBy;
    }

    // ── Member management ──────────────────────────────────────────────────
    public void addMember(ClientHandler handler) {
        if (!members.contains(handler)) members.add(handler);
    }

    public void removeMember(ClientHandler handler) {
        members.remove(handler);
    }

    public boolean hasMember(ClientHandler handler) {
        return members.contains(handler);
    }

    public int getMemberCount() { return members.size(); }

    /** Returns the live list of members (used for typing indicator delivery). */
    public CopyOnWriteArrayList<ClientHandler> getMembers() { return members; }

    // ── Messaging ──────────────────────────────────────────────────────────
    /** Sends a message to every member of this room ONLY. */
    public void broadcastToRoom(Message message) {
        addToHistory(message.toDisplayString());
        for (ClientHandler member : members) {
            member.sendMessage(message);
        }
    }

    /** Sends a system text announcement to all room members. */
    public void announceToRoom(String text, String timestamp) {
        String line = "[" + timestamp + "] *** " + text + " ***";
        addToHistory(line);
        Message sysMsg = new Message(
            Message.Type.SERVER_INFO, "Server", null, text);
        sysMsg.setRoomName(name);
        for (ClientHandler member : members) {
            member.sendMessage(sysMsg);
        }
    }

    // ── History ────────────────────────────────────────────────────────────
    public List<String> getHistory() {
        synchronized (messageHistory) {
            return new ArrayList<>(messageHistory);
        }
    }

    private void addToHistory(String line) {
        synchronized (messageHistory) {
            messageHistory.add(line);
            if (messageHistory.size() > MAX_HISTORY) {
                messageHistory.remove(0);
            }
        }
    }

    // ── Comma-separated member names ───────────────────────────────────────
    public String getMemberNames() {
        StringBuilder sb = new StringBuilder();
        for (ClientHandler h : members) {
            if (sb.length() > 0) sb.append(",");
            sb.append(h.getUsername());
        }
        return sb.toString();
    }

    public String getName()      { return name; }
    public String getCreatedBy() { return createdBy; }

    @Override
    public String toString() {
        return name + " (" + members.size() + " members)";
    }
}