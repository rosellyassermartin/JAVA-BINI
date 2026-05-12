package client;

import common.Message;

import java.io.*;
import java.net.Socket;
import java.util.function.Consumer;

/**
 * ChatClient.java — Manages the TCP connection from the client side.
 *
 * Responsibilities:
 *   • Connects to the server via a Socket.
 *   • Sends Message objects to the server.
 *   • Runs a background listener thread that reads incoming messages.
 *   • Fires callbacks to the ClientGUI for each received message type
 *     (chat message, user list update, server info, file transfer).
 *   • Handles errors gracefully (server not running, disconnection).
 */
public class ChatClient {

    // ── Configuration ──────────────────────────────────────────────────────
    private final String serverIp;
    private final int    serverPort;
    private final String username;

    // ── State ──────────────────────────────────────────────────────────────
    private Socket             socket;
    private ObjectOutputStream outputStream;
    private ObjectInputStream  inputStream;
    private boolean            connected = false;

    // ── GUI callbacks ──────────────────────────────────────────────────────
    // The GUI registers these so the client can push updates to Swing
    // without this class having any Swing dependency.

    /** Called when a chat/system message arrives to display in the text area. */
    private Consumer<Message> onMessageReceived;

    /** Called with an updated comma-separated user list string. */
    private Consumer<String> onUserListUpdated;

    /** Called when connection status changes (true = connected). */
    private Consumer<Boolean> onConnectionStatusChanged;

    /** Called when a file transfer message arrives. */
    private Consumer<Message> onFileReceived;

    // ── Constructor ────────────────────────────────────────────────────────
    public ChatClient(String serverIp, int serverPort, String username) {
        this.serverIp   = serverIp;
        this.serverPort = serverPort;
        this.username   = username;
    }

    // ── Callback setters ───────────────────────────────────────────────────
    public void setOnMessageReceived(Consumer<Message> cb)        { this.onMessageReceived        = cb; }
    public void setOnUserListUpdated(Consumer<String> cb)         { this.onUserListUpdated         = cb; }
    public void setOnConnectionStatusChanged(Consumer<Boolean> cb){ this.onConnectionStatusChanged = cb; }
    public void setOnFileReceived(Consumer<Message> cb)           { this.onFileReceived            = cb; }

    // ── Connect ────────────────────────────────────────────────────────────
    /**
     * Opens the TCP connection to the server, sets up streams, sends the
     * JOIN message, and starts the background listener thread.
     *
     * @throws IOException if the server is not running or the connection fails
     */
    public void connect() throws IOException {
        socket       = new Socket(serverIp, serverPort);

        // Same ordering rule as server: output stream first, then input stream
        outputStream = new ObjectOutputStream(socket.getOutputStream());
        outputStream.flush();
        inputStream  = new ObjectInputStream(socket.getInputStream());

        connected = true;

        // Tell the server who we are
        sendMessage(new Message(Message.Type.JOIN, username, null,
                                username + " has connected."));

        // Notify the GUI: we are now connected
        fireConnectionStatus(true);

        // Start the background thread that reads server responses
        startListenerThread();
    }

    // ── Disconnect ─────────────────────────────────────────────────────────
    /** Gracefully closes the connection and notifies the GUI. */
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

    // ── Send a text message ────────────────────────────────────────────────
    /**
     * Builds and sends a BROADCAST or PRIVATE message depending on the receiver.
     *
     * @param content  The text the user typed
     * @param receiver "All" for broadcast, or a specific username for private
     */
    public void sendChatMessage(String content, String receiver) {
        if (content == null || content.trim().isEmpty()) return;

        Message.Type type = (receiver == null || receiver.equals("All"))
                            ? Message.Type.BROADCAST
                            : Message.Type.PRIVATE;

        sendMessage(new Message(type, username, receiver, content.trim()));
    }

    // ── Send a file ────────────────────────────────────────────────────────
    /**
     * Reads a file from disk, wraps the bytes in a FILE_TRANSFER Message,
     * and sends it to the server.
     *
     * @param file     The File object chosen via JFileChooser
     * @param receiver "All" or a specific username
     * @throws IOException if the file cannot be read
     */
    public void sendFile(java.io.File file, String receiver) throws IOException {
        // Read all bytes from the file
        byte[] fileBytes = java.nio.file.Files.readAllBytes(file.toPath());

        Message.Type type = (receiver == null || receiver.equals("All"))
                            ? Message.Type.BROADCAST
                            : Message.Type.PRIVATE;

        Message fileMsg = new Message(type, username, receiver,
                                      "📎 File: " + file.getName());
        fileMsg.setFileData(fileBytes, file.getName());
        sendMessage(fileMsg);
    }

    // ── Low-level send ─────────────────────────────────────────────────────
    /**
     * Writes any Message object to the socket's output stream.
     * Synchronized so only one thread writes at a time.
     */
    public synchronized void sendMessage(Message message) {
        if (!connected || outputStream == null) return;
        try {
            outputStream.writeObject(message);
            outputStream.reset(); // clear object cache to avoid stale references
            outputStream.flush();
        } catch (IOException e) {
            System.err.println("[Client] Send error: " + e.getMessage());
            handleDisconnect();
        }
    }

    // ── Background listener thread ─────────────────────────────────────────
    /**
     * Creates a daemon thread that sits in a read loop.
     * When a Message arrives, this thread dispatches it to the correct callback.
     * Being a daemon thread means it dies automatically when the JVM exits.
     */
    private void startListenerThread() {
        Thread listener = new Thread(() -> {
            try {
                while (connected) {
                    // readObject() blocks until a message arrives
                    Message incoming = (Message) inputStream.readObject();
                    dispatchIncoming(incoming);
                }
            } catch (EOFException | java.net.SocketException e) {
                // Server closed the connection
                System.out.println("[Client] Server closed the connection.");
                handleDisconnect();
            } catch (IOException | ClassNotFoundException e) {
                if (connected) {
                    System.err.println("[Client] Listener error: " + e.getMessage());
                    handleDisconnect();
                }
            }
        }, "ClientListenerThread");
        listener.setDaemon(true);
        listener.start();
    }

    // ── Dispatch incoming messages ─────────────────────────────────────────
    /**
     * Examines the message type and fires the appropriate GUI callback.
     * All callbacks are invoked on whatever thread this runs on (the listener
     * thread); the GUI wraps them in SwingUtilities.invokeLater().
     */
   private void dispatchIncoming(Message message) {
    switch (message.getType()) {
        case BROADCAST:
        case PRIVATE:
        case SERVER_INFO:
            if (message.getType() == Message.Type.SERVER_INFO
                    && message.getContent().startsWith("ERROR:")) {
                handleServerError(message.getContent().substring(6));
            } else {
                if (onMessageReceived != null) onMessageReceived.accept(message);
            }
            break;

        case USER_LIST:
            if (onUserListUpdated != null)
                onUserListUpdated.accept(message.getContent());
            break;

        case FILE_TRANSFER:
            if (onFileReceived != null) onFileReceived.accept(message);
            break;

        // ── NEW: handle group history sent by server on join ───────────────
        case HISTORY_LOAD:
            if (onMessageReceived != null) onMessageReceived.accept(message);
            break;

        default:
            System.out.println("[Client] Unhandled message type: "
                    + message.getType());
    }
}
    // ── Error / disconnect helpers ─────────────────────────────────────────
    /** Called when a serious server error is received (e.g. duplicate username). */
    private void handleServerError(String errorText) {
        System.err.println("[Client] Server error: " + errorText);
        // Treat server errors as system messages for the GUI to display
        if (onMessageReceived != null) {
            onMessageReceived.accept(new Message(
                Message.Type.SERVER_INFO, "Server", username,
                "⚠ " + errorText
            ));
        }
    }

    /** Called when the connection drops unexpectedly. */
    private void handleDisconnect() {
        if (!connected) return; // already handled
        connected = false;
        fireConnectionStatus(false);
        if (onMessageReceived != null) {
            onMessageReceived.accept(new Message(
                Message.Type.SERVER_INFO, "Server", username,
                "⚠ Disconnected from server."
            ));
        }
    }
    
    /** Thread-safely fires the connection status callback. */
    private void fireConnectionStatus(boolean isConnected) {
        if (onConnectionStatusChanged != null)
            onConnectionStatusChanged.accept(isConnected);
    }

    // ── Getters ────────────────────────────────────────────────────────────
    public boolean isConnected() { return connected; }
    public String  getUsername() { return username; }
    public String  getServerIp() { return serverIp; }
    public int     getPort()     { return serverPort; }
}