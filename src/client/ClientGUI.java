package client;

import common.Message;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.util.List;

/**
 * ClientGUI.java — The main chat window for each connected user.
 *
 * CHANGE: Clients no longer have a hardcoded SERVER_IP = "127.0.0.1".
 * Instead, a dialog box appears on startup asking the user to type the
 * server's LAN IP address (e.g. 192.168.1.5). This makes the client
 * work on ANY computer in the same network without recompiling.
 */
public class ClientGUI extends JFrame {

    // ── Constants ──────────────────────────────────────────────────────────
    // CHANGE: SERVER_IP is no longer hardcoded here.
    // It is now collected from the user via a dialog box at startup.
    // SERVER_PORT stays the same — all machines use port 5000.
    private static final int SERVER_PORT = 5000;

    // ── Core components ────────────────────────────────────────────────────
    private ChatClient         client;
    private ChatHistoryManager historyManager;
    private String             username;

    // CHANGE: serverIp is now a variable, not a constant.
    // It gets filled in by promptServerIp() before connecting.
    private String serverIp;

    // ── Swing widgets ──────────────────────────────────────────────────────
    private JTextPane  chatPane;
    private StyledDocument chatDoc;

    private JTextField inputField;
    private JButton    sendButton;
    private JButton    sendFileButton;

    private DefaultListModel<String> userListModel;
    private JList<String>            onlineUsersList;
    private JComboBox<String>        sendToCombo;

    private JLabel statusLabel;
    private JLabel addressLabel;
    private JPanel statusDot;

    // ── Colors for styled text ─────────────────────────────────────────────
    private static final Color COLOR_MY_MSG      = new Color(0, 100, 200);
    private static final Color COLOR_OTHER_MSG   = new Color(30, 100, 30);
    private static final Color COLOR_SYSTEM_MSG  = new Color(150, 100, 0);
    private static final Color COLOR_PRIVATE_MSG = new Color(160, 0, 160);
    private static final Color COLOR_TIMESTAMP   = new Color(130, 130, 130);
    private static final Color COLOR_ERROR       = new Color(200, 0, 0);

    private static final String EMOJI_HINT =
        "Emoji: :) 😊  :( 😢  :D 😄  ;) 😉  :P 😛  <3 ❤️  :+1: 👍  :fire: 🔥  :wave: 👋";

    // ── Constructor ────────────────────────────────────────────────────────
    public ClientGUI() {
        // CHANGE: We now ask for the server IP BEFORE asking for the username.
        // This order matters: the client PC needs to know where to connect.
        promptServerIp();   // Step 1: Ask "What is the server's IP?"
        promptUsername();   // Step 2: Ask "What is your username?"
    }

    // ── NEW: Step 1 — Ask the user to enter the server's LAN IP ───────────
    /**
     * CHANGE: This method is entirely new.
     *
     * On a LAN setup, the server computer has its own IP address
     * (e.g. 192.168.1.5). Every client PC must type this address
     * so Java knows where to open the TCP socket.
     *
     * The default value shown in the dialog is "192.168.1." as a hint,
     * so students only need to type the last number (e.g. .5).
     *
     * Why not hardcode it? Because:
     *   - Different labs have different IP ranges.
     *   - The server IP can change if the router restarts.
     *   - This way, no recompiling is needed.
     */
    private void promptServerIp() {

        client = new ChatClient(serverIp, SERVER_PORT, username);
        
    while (true) {

        String input = JOptionPane.showInputDialog(
            null,
            "Enter the Server IP Address:\nExample: 192.168.1.5",
            "Connect to Chat Server",
            JOptionPane.PLAIN_MESSAGE
        );

        if (input == null) {
            System.exit(0);
        }

        input = input.trim();

        if (!input.isEmpty()) {
            serverIp = input;
            break;
        } else {
            JOptionPane.showMessageDialog(
                null,
                "IP address cannot be empty.",
                "Invalid IP",
                JOptionPane.WARNING_MESSAGE
            );
        }
    }
}
    // ── Step 2 — Username prompt (unchanged logic) ─────────────────────────
    private void promptUsername() {
        while (true) {
            String input = JOptionPane.showInputDialog(
                null,
                "Enter your username:",
                "Welcome to ChatSystem",
                JOptionPane.PLAIN_MESSAGE
            );

            if (input == null) {
                System.exit(0);
            }

            input = input.trim();
            if (!input.isEmpty()) {
                username = input;
                break;
            } else {
                JOptionPane.showMessageDialog(
                    null,
                    "Username cannot be empty. Please try again.",
                    "Invalid Username",
                    JOptionPane.WARNING_MESSAGE
                );
            }
        }

        historyManager = new ChatHistoryManager(username);
        initUI();
        connectToServer();
    }

    // ── UI construction (unchanged) ────────────────────────────────────────
    private void initUI() {
        setTitle("ChatSystem — " + username);
        setSize(900, 650);
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setLocationRelativeTo(null);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (client != null && client.isConnected()) {
                    client.disconnect();
                }
                System.exit(0);
            }
        });

        setLayout(new BorderLayout(4, 4));
        add(buildStatusBar(),   BorderLayout.NORTH);
        add(buildChatPanel(),   BorderLayout.CENTER);
        add(buildRightPanel(),  BorderLayout.EAST);
        add(buildInputPanel(),  BorderLayout.SOUTH);

        JLabel hintLabel = new JLabel("  " + EMOJI_HINT);
        hintLabel.setFont(new Font("SansSerif", Font.PLAIN, 11));
        hintLabel.setForeground(Color.GRAY);
        hintLabel.setBorder(BorderFactory.createEmptyBorder(2, 5, 2, 5));
        JPanel northWrapper = new JPanel(new BorderLayout());
        northWrapper.add(buildStatusBar(), BorderLayout.NORTH);
        northWrapper.add(hintLabel, BorderLayout.SOUTH);
        add(northWrapper, BorderLayout.NORTH);
    }

    // ── Status bar ─────────────────────────────────────────────────────────
    private JPanel buildStatusBar() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 6));
        panel.setBackground(new Color(50, 50, 50));

        statusDot = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                g.setColor(getBackground());
                g.fillOval(0, 0, 12, 12);
            }
        };
        statusDot.setPreferredSize(new Dimension(12, 12));
        statusDot.setOpaque(false);
        statusDot.setBackground(Color.RED);

        statusLabel = new JLabel("Disconnected");
        statusLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
        statusLabel.setForeground(Color.RED);

        // CHANGE: addressLabel now shows the actual serverIp entered by the user,
        // not a hardcoded "127.0.0.1". This confirms which server they connected to.
        addressLabel = new JLabel(serverIp + ":" + SERVER_PORT);
        addressLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        addressLabel.setForeground(Color.LIGHT_GRAY);

        JLabel userLabel = new JLabel("  Logged in as: " + username);
        userLabel.setFont(new Font("SansSerif", Font.ITALIC, 12));
        userLabel.setForeground(new Color(180, 220, 255));

        panel.add(statusDot);
        panel.add(statusLabel);
        panel.add(new JSeparator(SwingConstants.VERTICAL));
        panel.add(addressLabel);
        panel.add(new JSeparator(SwingConstants.VERTICAL));
        panel.add(userLabel);
        return panel;
    }

    // ── Chat display (unchanged) ───────────────────────────────────────────
    private JScrollPane buildChatPanel() {
        chatPane = new JTextPane();
        chatPane.setEditable(false);
        chatPane.setFont(new Font("SansSerif", Font.PLAIN, 14));
        chatPane.setBackground(new Color(252, 252, 252));
        chatPane.setMargin(new Insets(8, 8, 8, 8));
        chatDoc = chatPane.getStyledDocument();

        JScrollPane scroll = new JScrollPane(chatPane);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        return scroll;
    }

    // ── Right panel (unchanged) ────────────────────────────────────────────
    private JPanel buildRightPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 5));
        panel.setBorder(BorderFactory.createEmptyBorder(5, 3, 5, 5));
        panel.setPreferredSize(new Dimension(180, 0));
        panel.setBackground(new Color(245, 245, 248));

        userListModel = new DefaultListModel<>();
        onlineUsersList = new JList<>(userListModel);
        onlineUsersList.setFont(new Font("SansSerif", Font.PLAIN, 13));
        onlineUsersList.setBackground(Color.WHITE);
        onlineUsersList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        onlineUsersList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                String selected = onlineUsersList.getSelectedValue();
                if (selected != null && !selected.equals(username)) {
                    sendToCombo.setSelectedItem(selected);
                }
            }
        });

        JScrollPane userScroll = new JScrollPane(onlineUsersList);
        userScroll.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createEtchedBorder(), "Online Users",
            javax.swing.border.TitledBorder.LEFT,
            javax.swing.border.TitledBorder.TOP,
            new Font("SansSerif", Font.BOLD, 11)
        ));

        JPanel sendToPanel = new JPanel(new BorderLayout(3, 3));
        sendToPanel.setBackground(new Color(245, 245, 248));

        JLabel sendToLabel = new JLabel("Send to:");
        sendToLabel.setFont(new Font("SansSerif", Font.BOLD, 12));

        sendToCombo = new JComboBox<>();
        sendToCombo.addItem("All");
        sendToCombo.setFont(new Font("SansSerif", Font.PLAIN, 12));

        sendToPanel.add(sendToLabel, BorderLayout.NORTH);
        sendToPanel.add(sendToCombo, BorderLayout.CENTER);

        panel.add(userScroll,  BorderLayout.CENTER);
        panel.add(sendToPanel, BorderLayout.SOUTH);
        return panel;
    }

    // ── Input panel (unchanged) ────────────────────────────────────────────
    private JPanel buildInputPanel() {
        JPanel panel = new JPanel(new BorderLayout(5, 5));
        panel.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Color.LIGHT_GRAY),
            BorderFactory.createEmptyBorder(6, 8, 8, 8)
        ));
        panel.setBackground(new Color(248, 248, 250));

        inputField = new JTextField();
        inputField.setFont(new Font("SansSerif", Font.PLAIN, 14));
        inputField.setToolTipText("Type a message and press Enter or click Send");
        inputField.addActionListener(e -> sendMessage());

        sendButton = new JButton("Send ▶");
        sendButton.setFont(new Font("SansSerif", Font.BOLD, 13));
        sendButton.setBackground(new Color(0, 120, 215));
        sendButton.setForeground(Color.WHITE);
        sendButton.setFocusPainted(false);
        sendButton.setPreferredSize(new Dimension(95, 35));
        sendButton.addActionListener(e -> sendMessage());

        sendFileButton = new JButton("📎 File");
        sendFileButton.setFont(new Font("SansSerif", Font.PLAIN, 12));
        sendFileButton.setPreferredSize(new Dimension(80, 35));
        sendFileButton.addActionListener(e -> sendFile());

        JPanel buttonPanel = new JPanel(new GridLayout(1, 2, 4, 0));
        buttonPanel.setOpaque(false);
        buttonPanel.add(sendFileButton);
        buttonPanel.add(sendButton);

        panel.add(inputField,  BorderLayout.CENTER);
        panel.add(buttonPanel, BorderLayout.EAST);
        return panel;
    }

    // ── Connect to server ──────────────────────────────────────────────────
    /**
     * CHANGE: client = new ChatClient(serverIp, SERVER_PORT, username)
     *
     * Previously this used the hardcoded constant SERVER_IP = "127.0.0.1".
     * Now it uses the serverIp variable that was filled in by promptServerIp().
     * This is the ONLY line that needed to change in connectToServer().
     */
    private void connectToServer() {
        // CHANGE: serverIp (variable) instead of SERVER_IP (hardcoded constant)
        client = new ChatClient(serverIp, SERVER_PORT, username);

        client.setOnMessageReceived(msg ->
            SwingUtilities.invokeLater(() -> displayMessage(msg))
        );

        client.setOnUserListUpdated(userListStr ->
            SwingUtilities.invokeLater(() -> updateUserList(userListStr))
        );

        client.setOnConnectionStatusChanged(connected ->
            SwingUtilities.invokeLater(() -> setConnectionStatus(connected))
        );

        client.setOnFileReceived(fileMsg ->
            SwingUtilities.invokeLater(() -> handleIncomingFile(fileMsg))
        );

        new Thread(() -> {
            try {
                client.connect();
                SwingUtilities.invokeLater(this::loadAndDisplayHistory);
            } catch (IOException e) {
                SwingUtilities.invokeLater(() -> {
                    // CHANGE: Error message now shows the actual serverIp they typed,
                    // which helps them realize they might have typed the wrong IP.
                    appendSystemText("⚠ Could not connect to server at "
                        + serverIp + ":" + SERVER_PORT
                        + ".\nMake sure:\n"
                        + "  1. The server is running on that computer.\n"
                        + "  2. You typed the correct IP address.\n"
                        + "  3. Both computers are on the same Wi-Fi/LAN.\n"
                        + "  4. Windows Firewall allows port " + SERVER_PORT + ".",
                        COLOR_ERROR);
                });
            }
        }, "ConnectThread").start();

        setVisible(true);
    }

    // ── Load chat history (unchanged) ──────────────────────────────────────
    private void loadAndDisplayHistory() {
        List<String> history = historyManager.loadHistory();
        if (history.isEmpty()) return;

        appendSystemText(
            "── Previous session history (" + history.size() + " messages) ──",
            COLOR_TIMESTAMP
        );
        for (String line : history) {
            appendRawText(line + "\n", Color.DARK_GRAY);
        }
        appendSystemText("── Current session starts here ──", COLOR_TIMESTAMP);
    }

    // ── Send message (unchanged) ───────────────────────────────────────────
    private void sendMessage() {
        String text = inputField.getText().trim();
        if (text.isEmpty()) return;

        if (client == null || !client.isConnected()) {
            appendSystemText("⚠ Not connected to server.", COLOR_ERROR);
            return;
        }

        String receiver = (String) sendToCombo.getSelectedItem();
        client.sendChatMessage(text, receiver);
        inputField.setText("");
        inputField.requestFocus();
    }

    // ── Send file (unchanged) ──────────────────────────────────────────────
    private void sendFile() {
        if (client == null || !client.isConnected()) {
            appendSystemText("⚠ Not connected to server.", COLOR_ERROR);
            return;
        }

        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Select a file to send");
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
            "Supported files (txt, pdf, jpg, png, docx)",
            "txt", "pdf", "jpg", "jpeg", "png", "docx"
        ));
        chooser.setAcceptAllFileFilterUsed(true);

        int result = chooser.showOpenDialog(this);
        if (result != JFileChooser.APPROVE_OPTION) return;

        File selectedFile = chooser.getSelectedFile();

        long fileSizeMB = selectedFile.length() / (1024 * 1024);
        if (fileSizeMB > 10) {
            int ok = JOptionPane.showConfirmDialog(
                this,
                "This file is " + fileSizeMB + " MB. Send anyway?",
                "Large File Warning",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
            );
            if (ok != JOptionPane.YES_OPTION) return;
        }

        String receiver = (String) sendToCombo.getSelectedItem();

        new Thread(() -> {
            try {
                client.sendFile(selectedFile, receiver);
                SwingUtilities.invokeLater(() ->
                    appendSystemText("📎 Sent file: " + selectedFile.getName(),
                                     COLOR_SYSTEM_MSG)
                );
            } catch (IOException e) {
                SwingUtilities.invokeLater(() ->
                    appendSystemText("⚠ File send failed: " + e.getMessage(),
                                     COLOR_ERROR)
                );
            }
        }, "FileSendThread").start();
    }

    // ── Handle incoming file (unchanged) ───────────────────────────────────
    private void handleIncomingFile(Message fileMsg) {
        if (fileMsg.getSender().equals(username)) return;

        appendSystemText("📎 " + fileMsg.getSender()
            + " is sending you a file: " + fileMsg.getFileName(),
            COLOR_SYSTEM_MSG);

        JFileChooser saveChooser = new JFileChooser();
        saveChooser.setDialogTitle("Save received file");
        saveChooser.setSelectedFile(new File(fileMsg.getFileName()));

        int saveResult = saveChooser.showSaveDialog(this);
        if (saveResult != JFileChooser.APPROVE_OPTION) {
            appendSystemText("⚠ File save cancelled.", COLOR_SYSTEM_MSG);
            return;
        }

        File saveLocation = saveChooser.getSelectedFile();

        new Thread(() -> {
            try {
                Files.write(saveLocation.toPath(), fileMsg.getFileData());
                SwingUtilities.invokeLater(() ->
                    appendSystemText("✅ File saved: " + saveLocation.getAbsolutePath(),
                                     new Color(0, 140, 0))
                );
            } catch (IOException e) {
                SwingUtilities.invokeLater(() ->
                    appendSystemText("⚠ Could not save file: " + e.getMessage(),
                                     COLOR_ERROR)
                );
            }
        }, "FileSaveThread").start();
    }

    // ── Display a Message in the chat area (unchanged) ─────────────────────
    private void displayMessage(Message msg) {
        if (msg.getType() == Message.Type.USER_LIST) return;

        String  displayLine;
        Color   textColor;
        boolean italic = false;

        switch (msg.getType()) {

            case HISTORY_LOAD:
                String[] lines = msg.getContent().split("\n");
                appendSystemText(
                    "── Group chat history (" + lines.length + " messages) ──",
                    COLOR_TIMESTAMP
                );
                for (String line : lines) {
                    appendRawText(line + "\n", Color.DARK_GRAY);
                }
                appendSystemText(
                    "── Current session starts here ──",
                    COLOR_TIMESTAMP
                );
                return;

            case SERVER_INFO:
                displayLine = "[" + msg.getTimestamp() + "] *** "
                            + msg.getContent() + " ***";
                textColor   = COLOR_SYSTEM_MSG;
                italic      = true;
                break;

            case PRIVATE:
                displayLine = "[" + msg.getTimestamp() + "] [PM] "
                            + msg.getSender() + " → " + msg.getReceiver()
                            + ": " + Message.applyEmojiSubstitutions(
                                            msg.getContent());
                textColor   = COLOR_PRIVATE_MSG;
                break;

            case FILE_TRANSFER:
                displayLine = "[" + msg.getTimestamp() + "] 📎 "
                            + msg.getSender() + " sent: " + msg.getFileName();
                textColor   = COLOR_SYSTEM_MSG;
                break;

            default:
                displayLine = msg.toDisplayString();
                textColor   = msg.getSender().equals(username)
                              ? COLOR_MY_MSG
                              : COLOR_OTHER_MSG;
        }

        appendStyledText(displayLine + "\n", textColor, italic);
        historyManager.appendMessage(displayLine);
    }

    // ── Update user list (unchanged) ───────────────────────────────────────
    private void updateUserList(String userListStr) {
        userListModel.clear();

        String currentSelection = (String) sendToCombo.getSelectedItem();
        sendToCombo.removeAllItems();
        sendToCombo.addItem("All");

        if (userListStr != null && !userListStr.isEmpty()) {
            String[] users = userListStr.split(",");
            for (String u : users) {
                if (!u.trim().isEmpty()) {
                    userListModel.addElement(u.trim());
                    if (!u.trim().equals(username)) {
                        sendToCombo.addItem(u.trim());
                    }
                }
            }
        }

        if (currentSelection != null) {
            sendToCombo.setSelectedItem(currentSelection);
        }
    }

    // ── Connection status (unchanged logic, uses serverIp variable) ────────
    private void setConnectionStatus(boolean isConnected) {
        if (isConnected) {
            statusLabel.setText("Connected");
            statusLabel.setForeground(new Color(0, 180, 0));
            statusDot.setBackground(new Color(0, 200, 0));
            // CHANGE: uses serverIp variable instead of SERVER_IP constant
            addressLabel.setText(serverIp + ":" + SERVER_PORT);
            sendButton.setEnabled(true);
            sendFileButton.setEnabled(true);
        } else {
            statusLabel.setText("Disconnected");
            statusLabel.setForeground(Color.RED);
            statusDot.setBackground(Color.RED);
            sendButton.setEnabled(false);
            sendFileButton.setEnabled(false);
        }
        statusDot.repaint();
    }

    // ── Styled text helpers (unchanged) ────────────────────────────────────
    private void appendStyledText(String text, Color color, boolean italic) {
        Style style = chatPane.addStyle("style", null);
        StyleConstants.setForeground(style, color);
        StyleConstants.setItalic(style, italic);
        StyleConstants.setFontSize(style, 14);
        StyleConstants.setFontFamily(style, "SansSerif");
        try {
            chatDoc.insertString(chatDoc.getLength(), text, style);
        } catch (BadLocationException e) {
            System.err.println("[GUI] Text insert error: " + e.getMessage());
        }
        chatPane.setCaretPosition(chatDoc.getLength());
    }

    private void appendSystemText(String text, Color color) {
        appendStyledText(text + "\n", color, true);
    }

    private void appendRawText(String text, Color color) {
        appendStyledText(text, color, false);
    }

    // ── Main entry point (unchanged) ───────────────────────────────────────
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {}
            new ClientGUI();
        });
    }
}