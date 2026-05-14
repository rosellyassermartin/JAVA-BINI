package server;

import common.Message;

import java.io.*;
import java.net.Socket;

/**
 * ClientHandler.java — Fixed version.
 *
 * BUG FIXES:
 *   1. currentRoom is now the SINGLE SOURCE OF TRUTH for room membership.
 *      ChatServer.joinRoom() and leaveRoom() always call setCurrentRoom()
 *      so handler.getCurrentRoom() is always accurate.
 *
 *   2. cleanup() calls unregisterClient() exactly ONCE.
 *      The running flag prevents double-cleanup races.
 */
public class ClientHandler implements Runnable {

    private final Socket     clientSocket;
    private final ChatServer server;

    private ObjectOutputStream outputStream;
    private ObjectInputStream  inputStream;

    private String  username;
    private String  threadName;
    private boolean running = false;

    // Single source of truth for room membership.
    // Set by ChatServer.joinRoom() / leaveRoom() / unregisterClient().
    private volatile String currentRoom = null;

    public ClientHandler(Socket socket, ChatServer server) {
        this.clientSocket = socket;
        this.server       = server;
        this.threadName   = Thread.currentThread().getName();
    }

    @Override
    public void run() {
        this.threadName = Thread.currentThread().getName();
        running = true;

        try {
            outputStream = new ObjectOutputStream(clientSocket.getOutputStream());
            outputStream.flush();
            inputStream  = new ObjectInputStream(clientSocket.getInputStream());

            // ── LOGIN ──────────────────────────────────────────────────────
            Message loginMsg = (Message) inputStream.readObject();

            if (loginMsg.getType() != Message.Type.LOGIN) {
                sendMessage(new Message(
                        Message.Type.SERVER_INFO, "Server", null,
                        "ERROR:Please login first."));
                cleanup();
                return;
            }

            String loginUsername = loginMsg.getSender().trim().toLowerCase();
            String loginPassword = loginMsg.getPassword();
            boolean valid = server.validateLogin(loginUsername, loginPassword);

            if (!valid) {
                Message failMsg = new Message(
                        Message.Type.LOGIN, "Server", null, "FAIL");
                failMsg.setRoomAction("FAIL");
                sendMessage(failMsg);
                cleanup();
                return;
            }

            Message okMsg = new Message(
                    Message.Type.LOGIN, "Server", loginUsername, "OK");
            okMsg.setRoomAction("OK");
            sendMessage(okMsg);

            // ── JOIN CONFIRM ───────────────────────────────────────────────
            Message joinMsg = (Message) inputStream.readObject();
            if (joinMsg.getType() != Message.Type.JOIN) {
                cleanup();
                return;
            }

            username = loginUsername;
            boolean accepted = server.registerClient(username, this);

            if (!accepted) {
                sendMessage(new Message(
                        Message.Type.SERVER_INFO, "Server", null,
                        "ERROR:Username already connected."));
                cleanup();
                return;
            }

            sendMessage(new Message(
                    Message.Type.SERVER_INFO, "Server", username,
                    "Welcome to the chat, " + username + "!"));

            sendInitialRoomList();

            // ── MAIN LOOP ──────────────────────────────────────────────────
            while (running) {
                Message incoming = (Message) inputStream.readObject();
                server.routeMessage(incoming);
            }

        } catch (EOFException | java.net.SocketException e) {
            server.log("Client disconnected: " + username);

        } catch (IOException e) {
            server.log("IO error (" + username + "): " + e.getMessage());

        } catch (ClassNotFoundException e) {
            server.log("Unknown object: " + e.getMessage());

        } finally {
            cleanup();
        }
    }

    private void sendInitialRoomList() {
        Message listReq = new Message(
                Message.Type.ROOM_ACTION, username, null, "");
        listReq.setRoomAction("LIST");
        server.routeMessage(listReq);
    }

    public synchronized void sendMessage(Message message) {
        try {
            if (outputStream != null) {
                outputStream.writeObject(message);
                outputStream.reset();
                outputStream.flush();
            }
        } catch (IOException e) {
            running = false;
            server.log("Send error to '" + username + "': " + e.getMessage());
        }
    }

    /**
     * FIX: cleanup() guards with a flag so it can only run once,
     * preventing double-unregister races when both the listener
     * thread and an IO-error path try to clean up simultaneously.
     */
    private volatile boolean cleanedUp = false;

    private void cleanup() {
        synchronized (this) {
            if (cleanedUp) return;
            cleanedUp = true;
        }
        running = false;

        // Unregister handles room removal and user-list broadcasts
        server.unregisterClient(username);

        try {
            if (inputStream  != null) inputStream.close();
            if (outputStream != null) outputStream.close();
            if (clientSocket != null && !clientSocket.isClosed())
                clientSocket.close();
        } catch (IOException e) {
            server.log("Cleanup error: " + e.getMessage());
        }
    }

    // ── Room state ─────────────────────────────────────────────────────────
    public synchronized String getCurrentRoom() { return currentRoom; }

    public synchronized void setCurrentRoom(String room) {
        this.currentRoom = room;
    }

    // ── Getters ────────────────────────────────────────────────────────────
    public String getUsername()   { return username;   }
    public String getThreadName() { return threadName; }
}