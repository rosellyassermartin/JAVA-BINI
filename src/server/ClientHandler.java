package server;

import common.Message;

import java.io.*;
import java.net.Socket;

/**
 * ClientHandler.java — One instance per connected client, running on its own thread.
 *
 * Each ClientHandler:
 *   • Owns the Socket for exactly one client.
 *   • Reads incoming Message objects from the client (blocking read loop).
 *   • Hands each received message to ChatServer.routeMessage() for delivery.
 *   • Provides a sendMessage() method used by the server to push messages out.
 *   • Cleans up and unregisters from the server when the client disconnects.
 */
public class ClientHandler implements Runnable {

    // ── Fields ─────────────────────────────────────────────────────────────
    private final Socket     clientSocket; // The TCP connection to this client
    private final ChatServer server;       // Reference to route messages through

    private ObjectOutputStream outputStream; // We write Message objects here
    private ObjectInputStream  inputStream;  // We read Message objects from here

    private String   username;    // Set after the JOIN message arrives
    private String   threadName;  // Stored for the admin GUI display
    private boolean  running = false;

    // ── Constructor ────────────────────────────────────────────────────────
    public ClientHandler(Socket socket, ChatServer server) {
        this.clientSocket = socket;
        this.server       = server;
        this.threadName   = Thread.currentThread().getName();
    }

    // ── Runnable entry point ───────────────────────────────────────────────
    @Override
    public void run() {
        // Save the actual thread name (assigned by JVM when thread starts)
        this.threadName = Thread.currentThread().getName();
        running = true;

        try {
            // ── Step 1: Open streams ───────────────────────────────────────
            // IMPORTANT: ObjectOutputStream must be created BEFORE
            // ObjectInputStream — otherwise both sides deadlock waiting for
            // the other's stream header.
            outputStream = new ObjectOutputStream(clientSocket.getOutputStream());
            outputStream.flush(); // flush the stream header immediately

            inputStream  = new ObjectInputStream(clientSocket.getInputStream());

            server.log("Streams opened for new client from "
                    + clientSocket.getInetAddress());

            // ── Step 2: Read the JOIN message with the username ────────────
            Message joinMessage = (Message) inputStream.readObject();

            if (joinMessage.getType() != Message.Type.JOIN) {
                server.log("Expected JOIN but got: " + joinMessage.getType());
                cleanup();
                return;
            }

            username = joinMessage.getSender().trim();

            // Validate: username must not be empty
            if (username.isEmpty()) {
                sendMessage(new Message(
                    Message.Type.SERVER_INFO,
                    "Server", null,
                    "ERROR:Username cannot be empty."
                ));
                cleanup();
                return;
            }

            // Try to register with the server (fails if username is taken)
            boolean accepted = server.registerClient(username, this);
            if (!accepted) {
                sendMessage(new Message(
                    Message.Type.SERVER_INFO,
                    "Server", null,
                    "ERROR:Username '" + username + "' is already taken."
                ));
                cleanup();
                return;
            }

            // Send a welcome confirmation to this specific client
            sendMessage(new Message(
                Message.Type.SERVER_INFO,
                "Server", username,
                "Welcome to the chat, " + username + "!"
            ));

            // ── Step 3: Main read loop ─────────────────────────────────────
            // Block waiting for messages; each one gets routed by the server.
            while (running) {
                Message incoming = (Message) inputStream.readObject();
                server.routeMessage(incoming);
            }

        } catch (EOFException | java.net.SocketException e) {
            // These are normal — client closed the window / disconnected
            server.log("Client '" + username + "' disconnected normally.");
        } catch (IOException e) {
            server.log("IO error for client '" + username + "': " + e.getMessage());
        } catch (ClassNotFoundException e) {
            server.log("Unknown object received from '" + username + "': "
                    + e.getMessage());
        } finally {
            cleanup();
        }
    }

    // ── Outbound sending ───────────────────────────────────────────────────
    /**
     * Sends a Message to this client over the socket.
     * Synchronized so two threads can't write to the stream simultaneously.
     */
    public synchronized void sendMessage(Message message) {
        try {
            if (outputStream != null) {
                outputStream.writeObject(message);
                // Reset clears the stream's object cache — without this,
                // if you send the "same" object twice, the second send is
                // a back-reference and the client may see stale data.
                outputStream.reset();
                outputStream.flush();
            }
        } catch (IOException e) {
            server.log("Failed to send message to '" + username + "': "
                    + e.getMessage());
            running = false;
        }
    }

    // ── Cleanup ────────────────────────────────────────────────────────────
    /** Closes streams and socket, and removes this handler from the server. */
    private void cleanup() {
        running = false;
        server.unregisterClient(username);
        try {
            if (inputStream  != null) inputStream.close();
            if (outputStream != null) outputStream.close();
            if (clientSocket != null && !clientSocket.isClosed())
                clientSocket.close();
        } catch (IOException e) {
            server.log("Cleanup error for '" + username + "': " + e.getMessage());
        }
    }

    // ── Getters ────────────────────────────────────────────────────────────
    public String getUsername()   { return username; }
    public String getThreadName() { return threadName; }
}