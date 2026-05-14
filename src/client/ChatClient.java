package client;

import common.Message;

import java.io.*;
import java.net.Socket;
import java.util.function.Consumer;

/**
 * ChatClient.java — Fixed version.
 *
 * BUG FIXES:
 *   1. CONNECTION STATUS BUG — fireConnectionStatus(true) is now called
 *      right after a successful login, before startListenerThread().
 *      Previously the callback was only ever fired on disconnect, so the
 *      GUI always showed "Disconnected" even while chatting.
 *
 *   2. TYPING NULL SAFETY — sendTyping() guards against null username and
 *      null currentRoom so no NullPointerException on rapid input.
 *
 *   3. currentRoom is cleared to null on LEAVE confirmation so
 *      leaveCurrentRoom() can't accidentally send a stale room name.
 */
public class ChatClient {

    private final String serverIp;
    private final int    serverPort;

    private String username;

    private Socket             socket;
    private ObjectOutputStream outputStream;
    private ObjectInputStream  inputStream;

    private boolean connected = false;

    // Current room — null means "Lobby"
    private String currentRoom = null;

    // ── Callbacks ──────────────────────────────────────────────────────────
    private Consumer<Message> onMessageReceived;
    private Consumer<String>  onUserListUpdated;
    private Consumer<Boolean> onConnectionStatusChanged;
    private Consumer<Message> onFileReceived;
    private Consumer<Message> onRoomActionReceived;
    private Consumer<Message> onTypingReceived;

    public ChatClient(String serverIp, int serverPort) {
        this.serverIp   = serverIp;
        this.serverPort = serverPort;
    }

    // ── Callback setters ───────────────────────────────────────────────────
    public void setOnMessageReceived(Consumer<Message> cb)         { this.onMessageReceived          = cb; }
    public void setOnUserListUpdated(Consumer<String> cb)          { this.onUserListUpdated           = cb; }
    public void setOnConnectionStatusChanged(Consumer<Boolean> cb) { this.onConnectionStatusChanged   = cb; }
    public void setOnFileReceived(Consumer<Message> cb)            { this.onFileReceived              = cb; }
    public void setOnRoomActionReceived(Consumer<Message> cb)      { this.onRoomActionReceived        = cb; }
    public void setOnTypingReceived(Consumer<Message> cb)          { this.onTypingReceived            = cb; }

    // ── Open connection ────────────────────────────────────────────────────
    public void openConnection() throws IOException {
        socket       = new Socket(serverIp, serverPort);
        outputStream = new ObjectOutputStream(socket.getOutputStream());
        outputStream.flush();
        inputStream  = new ObjectInputStream(socket.getInputStream());
    }

    // ── Login ──────────────────────────────────────────────────────────────
    /**
     * FIX #1: fireConnectionStatus(true) is called here, immediately after
     * the server confirms OK.  Previously it was never called on success —
     * only called on disconnect — so the GUI always showed "Disconnected".
     */
    public boolean login(String username, String password) throws IOException {

        Message loginMsg = new Message(
                Message.Type.LOGIN, username, null, "LOGIN");
        loginMsg.setPassword(password);

        try {
            outputStream.writeObject(loginMsg);
            outputStream.reset();
            outputStream.flush();

            Message reply = (Message) inputStream.readObject();

            if (reply.getType() == Message.Type.LOGIN
                    && "OK".equals(reply.getRoomAction())) {

                this.username = username.trim().toLowerCase();
                connected     = true;

                // Tell the server we're in (JOIN handshake)
                Message joinMsg = new Message(
                        Message.Type.JOIN, this.username, null, "joined");
                outputStream.writeObject(joinMsg);
                outputStream.reset();
                outputStream.flush();

                // ★ FIX: fire CONNECTED status NOW, not just on disconnect
                fireConnectionStatus(true);

                startListenerThread();
                return true;
            }

            return false;

        } catch (ClassNotFoundException e) {
            throw new IOException("Unexpected login response", e);
        }
    }

    // ── Disconnect ─────────────────────────────────────────────────────────
    public void disconnect() {
        connected = false;
        try {
            if (outputStream != null) outputStream.close();
            if (inputStream  != null) inputStream.close();
            if (socket       != null) socket.close();
        } catch (IOException e) {
            System.err.println("[Client] Disconnect error: " + e.getMessage());
        }
        fireConnectionStatus(false);
    }

    // ── Send chat message ──────────────────────────────────────────────────
    public void sendChatMessage(String content, String receiver) {
        if (content == null || content.trim().isEmpty()) return;

        Message.Type type = (receiver == null || receiver.equals("All"))
                ? Message.Type.BROADCAST
                : Message.Type.PRIVATE;

        Message msg = new Message(type, username, receiver, content.trim());

        if (currentRoom != null && type == Message.Type.BROADCAST) {
            msg.setRoomName(currentRoom);
        }

        sendMessage(msg);
    }

    // ── Typing indicator ───────────────────────────────────────────────────
    /**
     * FIX #2: Added null checks so this can't crash if called before login
     * completes or after disconnect.
     */
    public void sendTyping(String status) {
        if (!connected || username == null) return;

        Message typingMsg = new Message(
                Message.Type.TYPING, username, null, status);

        if (currentRoom != null) {
            typingMsg.setRoomName(currentRoom);
        }

        sendMessage(typingMsg);
    }

    // ── Room actions ───────────────────────────────────────────────────────
    public void createRoom(String roomName) {
        Message msg = new Message(
                Message.Type.ROOM_ACTION, username, null, roomName);
        msg.setRoomAction("CREATE");
        sendMessage(msg);
    }

    public void joinRoom(String roomName) {
        Message msg = new Message(
                Message.Type.ROOM_ACTION, username, null, roomName);
        msg.setRoomAction("JOIN");
        sendMessage(msg);
    }

    public void leaveCurrentRoom() {
        if (currentRoom == null) return;
        Message msg = new Message(
                Message.Type.ROOM_ACTION, username, null, currentRoom);
        msg.setRoomAction("LEAVE");
        sendMessage(msg);
    }

    public void requestRoomList() {
        Message msg = new Message(
                Message.Type.ROOM_ACTION, username, null, "");
        msg.setRoomAction("LIST");
        sendMessage(msg);
    }

    // ── Send file ──────────────────────────────────────────────────────────
    public void sendFile(File file, String receiver) throws IOException {
        byte[] fileBytes = java.nio.file.Files.readAllBytes(file.toPath());

        Message.Type type = (receiver == null || receiver.equals("All"))
                ? Message.Type.BROADCAST
                : Message.Type.PRIVATE;

        Message fileMsg = new Message(
                type, username, receiver,
                "📎 File: " + file.getName());
        fileMsg.setFileData(fileBytes, file.getName());

        // Tag with current room so server routes it correctly
        if (currentRoom != null && type == Message.Type.BROADCAST) {
            fileMsg.setRoomName(currentRoom);
        }

        // Mark as FILE_TRANSFER so the server routing picks the right case
        // (re-create with FILE_TRANSFER type)
        Message ftMsg = new Message(
                Message.Type.FILE_TRANSFER, username, receiver,
                "📎 File: " + file.getName());
        ftMsg.setFileData(fileBytes, file.getName());
        if (currentRoom != null
                && (receiver == null || receiver.equals("All"))) {
            ftMsg.setRoomName(currentRoom);
        }

        sendMessage(ftMsg);
    }

    // ── Low-level send ─────────────────────────────────────────────────────
    public synchronized void sendMessage(Message message) {
        if (!connected || outputStream == null) return;
        try {
            outputStream.writeObject(message);
            outputStream.reset();
            outputStream.flush();
        } catch (IOException e) {
            System.err.println("[Client] Send error: " + e.getMessage());
            handleDisconnect();
        }
    }

    // ── Listener thread ────────────────────────────────────────────────────
    private void startListenerThread() {
        Thread listener = new Thread(() -> {
            try {
                while (connected) {
                    Message incoming = (Message) inputStream.readObject();
                    dispatchIncoming(incoming);
                }
            } catch (EOFException | java.net.SocketException e) {
                System.out.println("[Client] Server disconnected.");
                handleDisconnect();
            } catch (IOException | ClassNotFoundException e) {
                if (connected) {
                    System.err.println("[Client] Listener error: "
                            + e.getMessage());
                    handleDisconnect();
                }
            }
        }, "ClientListenerThread");
        listener.setDaemon(true);
        listener.start();
    }

    // ── Dispatch incoming messages ─────────────────────────────────────────
    private void dispatchIncoming(Message message) {
        switch (message.getType()) {

            case BROADCAST:
            case PRIVATE:
            case SERVER_INFO:
                if (onMessageReceived != null)
                    onMessageReceived.accept(message);
                break;

            case USER_LIST:
                if (onUserListUpdated != null)
                    onUserListUpdated.accept(message.getContent());
                break;

            case FILE_TRANSFER:
                if (onFileReceived != null)
                    onFileReceived.accept(message);
                break;

            case HISTORY_LOAD:
                if (onMessageReceived != null)
                    onMessageReceived.accept(message);
                break;

            case ROOM_ACTION:
                // FIX #3: track currentRoom from server confirmations
                if ("SUCCESS".equals(message.getRoomAction())) {
                    currentRoom = message.getRoomName();
                } else if ("LEAVE".equals(message.getRoomAction())) {
                    currentRoom = null;   // ★ clear on LEAVE confirmation
                }
                if (onRoomActionReceived != null)
                    onRoomActionReceived.accept(message);
                break;

            case TYPING:
                if (onTypingReceived != null)
                    onTypingReceived.accept(message);
                break;

            default:
                System.out.println("[Client] Unknown message type: "
                        + message.getType());
        }
    }

    // ── Handle unexpected disconnect ───────────────────────────────────────
    private void handleDisconnect() {
        if (!connected) return;
        connected = false;
        fireConnectionStatus(false);

        if (onMessageReceived != null) {
            onMessageReceived.accept(new Message(
                    Message.Type.SERVER_INFO, "Server", username,
                    "⚠ Disconnected from server."));
        }
    }

    private void fireConnectionStatus(boolean isConnected) {
        if (onConnectionStatusChanged != null)
            onConnectionStatusChanged.accept(isConnected);
    }

    // ── Getters ────────────────────────────────────────────────────────────
    public boolean isConnected()   { return connected;   }
    public String  getUsername()   { return username;    }
    public String  getServerIp()   { return serverIp;    }
    public int     getPort()       { return serverPort;  }
    public String  getCurrentRoom(){ return currentRoom; }
}