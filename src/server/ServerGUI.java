package server;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.net.InetAddress;       // CHANGE: new import to detect LAN IP
import java.net.NetworkInterface;  // CHANGE: new import to scan all network adapters
import java.net.SocketException;
import java.util.Enumeration;
import java.util.List;

public class ServerGUI extends JFrame {

    private final ChatServer server;

    private JLabel    statusLabel;
    private JLabel    portLabel;
    private JLabel    clientCountLabel;
    private JTextArea logArea;
    private JList<String> userList;
    private JList<String> threadList;
    private DefaultListModel<String> userListModel;
    private DefaultListModel<String> threadListModel;
    private JButton   startButton;
    private JButton   stopButton;

    // CHANGE: Added a label to display the detected LAN IP address.
    // Clients on other computers need to see this IP to know where to connect.
    private JLabel    ipAddressLabel;

    private static final int DEFAULT_PORT = 5000;

    public ServerGUI() {
        server = new ChatServer(DEFAULT_PORT);
        initUI();
        registerServerCallbacks();
    }

    private void initUI() {
        setTitle("Chat Server — Admin Monitor");
        setSize(850, 620);   // CHANGE: slightly taller to fit the IP address display
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setLocationRelativeTo(null);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                int choice = JOptionPane.showConfirmDialog(
                    ServerGUI.this,
                    "Stop the server and exit?",
                    "Confirm Exit",
                    JOptionPane.YES_NO_OPTION
                );
                if (choice == JOptionPane.YES_OPTION) {
                    server.stop();
                    System.exit(0);
                }
            }
        });

        setLayout(new BorderLayout(5, 5));
        add(buildStatusPanel(), BorderLayout.NORTH);
        add(buildCenterPanel(), BorderLayout.CENTER);
        add(buildButtonPanel(), BorderLayout.SOUTH);
    }

    // ── Status panel with auto-detected LAN IP ─────────────────────────────
    /**
     * CHANGE: This panel now shows the server's LAN IP address so the teacher
     * can tell students "connect to 192.168.1.X port 5000".
     *
     * detectLanIp() scans all network adapters to find the LAN IP.
     * It skips 127.0.0.1 (loopback) because that only works on one machine.
     */
    private JPanel buildStatusPanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 15, 8));
        panel.setBackground(new Color(40, 40, 40));

        statusLabel = new JLabel("● Stopped");
        statusLabel.setFont(new Font("SansSerif", Font.BOLD, 14));
        statusLabel.setForeground(Color.RED);

        portLabel = new JLabel("Port: " + DEFAULT_PORT);
        portLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
        portLabel.setForeground(Color.LIGHT_GRAY);

        clientCountLabel = new JLabel("Connected Clients: 0");
        clientCountLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
        clientCountLabel.setForeground(Color.LIGHT_GRAY);

        // CHANGE: Detect and display the server's LAN IP address.
        // This is what students must type in the client's "Server IP" dialog.
        String detectedIp = detectLanIp();
        ipAddressLabel = new JLabel("📡 Server IP: " + detectedIp);
        ipAddressLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
        // Bright cyan so it stands out — the teacher needs to read this to students
        ipAddressLabel.setForeground(new Color(100, 220, 255));
        ipAddressLabel.setToolTipText(
            "Tell students to enter this IP address when they start their client."
        );

        panel.add(statusLabel);
        panel.add(new JSeparator(SwingConstants.VERTICAL));
        panel.add(portLabel);
        panel.add(new JSeparator(SwingConstants.VERTICAL));
        panel.add(clientCountLabel);
        panel.add(new JSeparator(SwingConstants.VERTICAL));
        // CHANGE: Add the IP label to the panel so it's always visible
        panel.add(ipAddressLabel);
        return panel;
    }

    // ── CHANGE: New helper method to find the LAN IP address ──────────────
    /**
     * Scans all network interfaces on this computer and returns the first
     * IPv4 address that is NOT 127.0.0.1 (localhost).
     *
     * Why not just use InetAddress.getLocalHost().getHostAddress()?
     * Because on some Windows machines, getLocalHost() returns "127.0.0.1"
     * if the hostname is not properly configured, which is useless for LAN.
     *
     * This method loops through all adapters (Wi-Fi, Ethernet, etc.) and
     * picks the first real LAN address it finds (usually 192.168.x.x or
     * 10.x.x.x).
     *
     * @return A LAN IP string like "192.168.1.5", or "127.0.0.1" as fallback.
     */
    private String detectLanIp() {
        try {
            // First try the simple approach — works on most machines
            String simpleIp = InetAddress.getLocalHost().getHostAddress();
            if (!simpleIp.equals("127.0.0.1") && !simpleIp.startsWith("169.254")) {
                return simpleIp;
            }

            // Fallback: manually scan all network interfaces
            // This is needed when getLocalHost() returns loopback
            Enumeration<NetworkInterface> interfaces =
                NetworkInterface.getNetworkInterfaces();

            while (interfaces.hasMoreElements()) {
                NetworkInterface iface = interfaces.nextElement();

                // Skip loopback (127.x.x.x) and inactive adapters
                if (iface.isLoopback() || !iface.isUp()) continue;

                Enumeration<InetAddress> addresses = iface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();

                    // Only IPv4 (not IPv6 like "fe80::...")
                    if (addr instanceof java.net.Inet4Address) {
                        String ip = addr.getHostAddress();
                        // Skip loopback and link-local addresses
                        if (!ip.startsWith("127.") && !ip.startsWith("169.254")) {
                            return ip;
                        }
                    }
                }
            }
        } catch (Exception e) {
            // If detection fails, fall through to the fallback below
            System.err.println("[ServerGUI] IP detection error: " + e.getMessage());
        }

        // Final fallback — shouldn't normally reach here
        return "127.0.0.1 (check your network)";
    }

    private JSplitPane buildCenterPanel() {
        JPanel leftPanel = new JPanel(new GridLayout(2, 1, 0, 5));
        leftPanel.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 3));

        userListModel = new DefaultListModel<>();
        userList      = new JList<>(userListModel);
        userList.setFont(new Font("Monospaced", Font.PLAIN, 13));
        userList.setBackground(new Color(245, 245, 245));

        JScrollPane userScroll = new JScrollPane(userList);
        userScroll.setBorder(new TitledBorder(
            BorderFactory.createEtchedBorder(), "Connected Users",
            TitledBorder.LEFT, TitledBorder.TOP,
            new Font("SansSerif", Font.BOLD, 12)
        ));
        leftPanel.add(userScroll);

        threadListModel = new DefaultListModel<>();
        threadList      = new JList<>(threadListModel);
        threadList.setFont(new Font("Monospaced", Font.PLAIN, 13));
        threadList.setBackground(new Color(245, 245, 245));

        JScrollPane threadScroll = new JScrollPane(threadList);
        threadScroll.setBorder(new TitledBorder(
            BorderFactory.createEtchedBorder(), "Active Threads",
            TitledBorder.LEFT, TitledBorder.TOP,
            new Font("SansSerif", Font.BOLD, 12)
        ));
        leftPanel.add(threadScroll);

        logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        logArea.setBackground(new Color(30, 30, 30));
        logArea.setForeground(new Color(180, 255, 180));
        logArea.setMargin(new Insets(5, 5, 5, 5));

        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setBorder(new TitledBorder(
            BorderFactory.createEtchedBorder(), "Server Log",
            TitledBorder.LEFT, TitledBorder.TOP,
            new Font("SansSerif", Font.BOLD, 12)
        ));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                                          leftPanel, logScroll);
        split.setDividerLocation(280);
        split.setResizeWeight(0.35);
        return split;
    }

    private JPanel buildButtonPanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.CENTER, 15, 8));
        panel.setBackground(new Color(240, 240, 240));

        startButton = new JButton("Start Server");
        startButton.setFont(new Font("SansSerif", Font.BOLD, 13));
        startButton.setOpaque(true);
        startButton.setBorderPainted(true);
        startButton.setFocusPainted(false);
        startButton.setBackground(new Color(70, 150, 70));
        startButton.setForeground(Color.WHITE);
        startButton.setPreferredSize(new Dimension(140, 35));
        startButton.addActionListener(e -> startServer());

        stopButton = new JButton("Stop Server");
        stopButton.setFont(new Font("SansSerif", Font.BOLD, 13));
        stopButton.setOpaque(true);
        stopButton.setBorderPainted(true);
        stopButton.setFocusPainted(false);
        stopButton.setBackground(new Color(180, 60, 60));
        stopButton.setForeground(Color.WHITE);
        stopButton.setPreferredSize(new Dimension(140, 35));
        stopButton.setEnabled(false);
        stopButton.addActionListener(e -> stopServer());

        JButton clearLogButton = new JButton("Clear Log");
        clearLogButton.setFont(new Font("SansSerif", Font.PLAIN, 12));
        clearLogButton.setPreferredSize(new Dimension(100, 35));
        clearLogButton.addActionListener(e -> logArea.setText(""));

        panel.add(startButton);
        panel.add(stopButton);
        panel.add(clearLogButton);
        return panel;
    }

    private void registerServerCallbacks() {
        server.setOnLogMessage(msg ->
            SwingUtilities.invokeLater(() -> {
                logArea.append(msg + "\n");
                logArea.setCaretPosition(logArea.getDocument().getLength());
            })
        );
        server.setOnClientUpdate(() ->
            SwingUtilities.invokeLater(this::refreshClientLists)
        );
    }

    private void startServer() {
        server.start();
        statusLabel.setText("● Running");
        statusLabel.setForeground(new Color(50, 200, 50));
        startButton.setEnabled(false);
        stopButton.setEnabled(true);
        appendLog("Server started on port " + DEFAULT_PORT);

        // CHANGE: Show a reminder in the log so the teacher can confirm
        // the correct IP is displayed and tell students.
        appendLog("► Clients should connect to: "
            + ipAddressLabel.getText().replace("📡 Server IP: ", "")
            + " : " + DEFAULT_PORT);
    }

    private void stopServer() {
        server.stop();
        statusLabel.setText("● Stopped");
        statusLabel.setForeground(Color.RED);
        startButton.setEnabled(true);
        stopButton.setEnabled(false);
        userListModel.clear();
        threadListModel.clear();
        clientCountLabel.setText("Connected Clients: 0");
        appendLog("Server stopped.");
    }

    private void refreshClientLists() {
        userListModel.clear();
        threadListModel.clear();

        List<String> users   = server.getConnectedUsernames();
        List<String> threads = server.getActiveThreadNames();

        for (String u : users)   userListModel.addElement("  " + u);
        for (String t : threads) threadListModel.addElement("  " + t);

        clientCountLabel.setText("Connected Clients: " + users.size());
    }

    private void appendLog(String msg) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(msg + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(
                    "javax.swing.plaf.nimbus.NimbusLookAndFeel"
                );
            } catch (Exception ignored) {}

            ServerGUI gui = new ServerGUI();
            gui.setVisible(true);
        });
    }
}