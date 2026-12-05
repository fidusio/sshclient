package io.xlogistx.jssh.ui;

import io.xlogistx.gui.FontSizeWidget;
import io.xlogistx.gui.UIFontSize;
import io.xlogistx.jssh.config.AppSettings;
import io.xlogistx.jssh.config.JSSHConst;
import io.xlogistx.jssh.config.KnownHostsManager;
import io.xlogistx.jssh.sftp.SFTPPanel;
import io.xlogistx.jssh.ssh.SSHConnection;
import io.xlogistx.jssh.terminal.TerminalPanel;
import org.apache.sshd.client.channel.ChannelShell;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Main application frame for JSSH
 */
public class MainFrame extends JFrame {

    private JTabbedPane tabbedPane;
    private final List<SessionTab> sessions = new ArrayList<>();
    private JLabel statusLabel;
    private final AppSettings settings;

    // true when JSSH owns the JVM (launched via JSSHMain): closing the main
    // window ends the process. false when embedded in a host application:
    // closing only releases JSSH's own sessions and windows.
    private final boolean standalone;
    // Windows this frame opened that are not Swing-owned by it (detached and
    // cloned sessions, SFTP browsers) so shutdown() can close them too
    private final java.util.Set<Window> childWindows = new java.util.LinkedHashSet<>();
    // Control text size of JSSH's windows: the whole application's when
    // standalone, JSSH's own windows only when embedded
    final JSSHFontSize fontSize;
    private boolean shutDown = false;
    // Embedded only: told about every session of this frame (see trackSession)
    private SessionObserver sessionObserver;

    /** Embedded use: closing the window never terminates the JVM. */
    public MainFrame() {
        this(false);
    }

    /**
     * @param standalone true if JSSH is the application (exit the JVM when the
     *                   main window closes); false when hosted by another
     *                   application (clean shutdown only, the JVM keeps running)
     */
    public MainFrame(boolean standalone) {
        super(JSSHConst.APP_NAME);
        this.standalone = standalone;
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setSize(JSSHConst.MAIN_WINDOW_WIDTH, JSSHConst.MAIN_WINDOW_HEIGHT);
        setLocationRelativeTo(null);

        // Control text size: restore the remembered size before any control exists
        // (new components pick it up from the look and feel), remember every change.
        settings = new AppSettings();
        fontSize = new JSSHFontSize(!standalone, settings);

        initUI();
        initMenuBar();
        // Embedded: bring this window (only) to JSSH's remembered text size
        fontSize.register(this);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                exitApplication();
            }

            @Override
            public void windowActivated(WindowEvent e) {
                noteCurrentSession(getCurrentSession());
            }
        });
    }

    /**
     * Report this frame's sessions to {@code observer} (the controller a host
     * application drives JSSH through). Set it before the first session opens;
     * sessions opened earlier are not reported. EDT only.
     */
    public void setSessionObserver(SessionObserver observer) {
        this.sessionObserver = observer;
    }

    /**
     * Start reporting {@code tab} to the observer: opened now, closed when its
     * tab/window closes or its connection drops. Every place that puts a
     * session into a JSSH window calls this; repeat calls (a tab being
     * detached) are ignored.
     */
    void trackSession(SessionTab tab) {
        SessionObserver observer = sessionObserver;
        if (observer == null || shutDown || !tab.markTracked()) {
            return;
        }
        tab.setOnEnd(() -> observer.sessionClosed(tab));
        tab.getConnection().setConnectionListener(new SSHConnection.ConnectionListener() {
            @Override
            public void onConnected(String serverVersion) {
            }

            @Override
            public void onDisconnected(String reason) {
                // Called on a MINA thread; the tab stays open but the session is over
                SwingUtilities.invokeLater(tab::endSession);
            }

            @Override
            public void onError(String message) {
            }
        });
        observer.sessionOpened(tab);
    }

    /** Tell the observer which session the user is looking at (EDT only). */
    void noteCurrentSession(SessionTab tab) {
        if (sessionObserver != null && !shutDown) {
            sessionObserver.sessionCurrent(tab);
        }
    }

    private void initUI() {
        setLayout(new BorderLayout());

        // Tabbed pane for sessions
        tabbedPane = new JTabbedPane();
        tabbedPane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        tabbedPane.addChangeListener(e -> noteCurrentSession(getCurrentSession()));
        add(tabbedPane, BorderLayout.CENTER);

        // Status bar
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBorder(BorderFactory.createLoweredBevelBorder());
        statusLabel = new JLabel(" Ready");
        statusBar.add(statusLabel, BorderLayout.WEST);
        add(statusBar, BorderLayout.SOUTH);

        // Toolbar
        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);

        JButton connectBtn = new JButton("Connect");
        connectBtn.addActionListener(e -> showConnectDialog());
        toolbar.add(connectBtn);

        JButton disconnectBtn = new JButton("Disconnect");
        disconnectBtn.addActionListener(e -> disconnectCurrentSession());
        toolbar.add(disconnectBtn);

        JButton detachBtn = new JButton("Detach");
        detachBtn.setToolTipText("Detach current tab to separate window (Ctrl+Shift+D)");
        detachBtn.addActionListener(e -> detachCurrentSession());
        toolbar.add(detachBtn);

        JButton cloneBtn = new JButton("Clone");
        cloneBtn.setToolTipText("Clone current session in a new window (Ctrl+Shift+C)");
        cloneBtn.addActionListener(e -> cloneCurrentSession());
        toolbar.add(cloneBtn);

        toolbar.addSeparator();

        JButton sftpBtn = new JButton("SFTP");
        sftpBtn.addActionListener(e -> openSFTPForCurrentSession());
        toolbar.add(sftpBtn);

        JButton tunnelBtn = new JButton("Tunnels");
        tunnelBtn.addActionListener(e -> showTunnelDialog());
        toolbar.add(tunnelBtn);

        // Control text size spinner at the far end, like the PDF viewer's toolbar
        toolbar.add(Box.createHorizontalGlue());
        toolbar.add(fontSize.newWidget(this));

        add(toolbar, BorderLayout.NORTH);
    }

    private void initMenuBar() {
        JMenuBar menuBar = new JMenuBar();

        // File menu
        JMenu fileMenu = new JMenu("File");
        fileMenu.setMnemonic(KeyEvent.VK_F);

        JMenuItem connectItem = new JMenuItem("Connect...", KeyEvent.VK_C);
        connectItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N, InputEvent.CTRL_DOWN_MASK));
        connectItem.addActionListener(e -> showConnectDialog());
        fileMenu.add(connectItem);

        JMenuItem quickConnectItem = new JMenuItem("Quick Connect...", KeyEvent.VK_Q);
        quickConnectItem.addActionListener(e -> showQuickConnectDialog());
        fileMenu.add(quickConnectItem);

        fileMenu.addSeparator();

        JMenuItem disconnectItem = new JMenuItem("Disconnect", KeyEvent.VK_D);
        disconnectItem.addActionListener(e -> disconnectCurrentSession());
        fileMenu.add(disconnectItem);

        JMenuItem closeTabItem = new JMenuItem("Close Tab", KeyEvent.VK_W);
        closeTabItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_W, InputEvent.CTRL_DOWN_MASK));
        closeTabItem.addActionListener(e -> closeCurrentTab());
        fileMenu.add(closeTabItem);

        JMenuItem detachTabItem = new JMenuItem("Detach Tab", KeyEvent.VK_T);
        detachTabItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_D, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
        detachTabItem.addActionListener(e -> detachCurrentSession());
        fileMenu.add(detachTabItem);

        JMenuItem cloneTabItem = new JMenuItem("Clone Session", KeyEvent.VK_L);
        cloneTabItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
        cloneTabItem.addActionListener(e -> cloneCurrentSession());
        fileMenu.add(cloneTabItem);

        fileMenu.addSeparator();

        JMenuItem exitItem = new JMenuItem("Exit", KeyEvent.VK_X);
        exitItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Q, InputEvent.CTRL_DOWN_MASK));
        exitItem.addActionListener(e -> exitApplication());
        fileMenu.add(exitItem);

        menuBar.add(fileMenu);

        // Edit menu
        JMenu editMenu = new JMenu("Edit");
        editMenu.setMnemonic(KeyEvent.VK_E);

        addCopyPasteItems(editMenu, this::getCurrentTerminal);

        editMenu.addSeparator();

        JMenuItem clearItem = new JMenuItem("Clear Screen");
        clearItem.addActionListener(e -> clearCurrentTerminal());
        editMenu.add(clearItem);

        menuBar.add(editMenu);

        // View menu
        JMenu viewMenu = new JMenu("View");
        viewMenu.setMnemonic(KeyEvent.VK_V);
        addZoomItems(viewMenu, this::getCurrentTerminal);
        viewMenu.addSeparator();
        addTextSizeItems(viewMenu, fontSize);
        menuBar.add(viewMenu);

        // Tools menu
        JMenu toolsMenu = new JMenu("Tools");
        toolsMenu.setMnemonic(KeyEvent.VK_T);

        JMenuItem sftpItem = new JMenuItem("SFTP Browser", KeyEvent.VK_S);
        sftpItem.addActionListener(e -> openSFTPForCurrentSession());
        toolsMenu.add(sftpItem);

        JMenuItem tunnelItem = new JMenuItem("Port Tunnels...", KeyEvent.VK_T);
        tunnelItem.addActionListener(e -> showTunnelDialog());
        toolsMenu.add(tunnelItem);

        toolsMenu.addSeparator();

        JMenuItem keysItem = new JMenuItem("Key Manager...", KeyEvent.VK_K);
        keysItem.addActionListener(e -> showKeyManager());
        toolsMenu.add(keysItem);

        menuBar.add(toolsMenu);

        // Help menu
        JMenu helpMenu = new JMenu("Help");
        helpMenu.setMnemonic(KeyEvent.VK_H);

        JMenuItem howToItem = new JMenuItem("How to Use JSSH", KeyEvent.VK_H);
        howToItem.addActionListener(e -> showHowTo());
        helpMenu.add(howToItem);

        JMenuItem statisticsItem = new JMenuItem("Statistics", KeyEvent.VK_S);
        statisticsItem.addActionListener(e -> showStatistics());
        helpMenu.add(statisticsItem);

        helpMenu.addSeparator();

        JMenuItem aboutItem = new JMenuItem("About", KeyEvent.VK_A);
        aboutItem.addActionListener(e -> showAbout());
        helpMenu.add(aboutItem);

        menuBar.add(helpMenu);

        setJMenuBar(menuBar);
    }

    public void showConnectDialog() {
        showConnectDialog(null, 0, null);
    }

    /**
     * Show the Connect dialog pre-filled with an endpoint (the launch path used
     * by {@link io.xlogistx.jssh.JSSHMain#open(String, int)}); the user supplies
     * the credentials and connects. Blocks until the dialog closes.
     *
     * @param host host to pre-fill, or {@code null} for an empty dialog
     * @param port port to pre-fill; ignored unless within 1..65535
     * @param user user name to pre-fill, or {@code null} for the default
     */
    public void showConnectDialog(String host, int port, String user) {
        ConnectDialog dialog = new ConnectDialog(this);
        if (host != null && !host.trim().isEmpty()) {
            dialog.setQuickConnect(host.trim(),
                    port >= JSSHConst.MIN_PORT && port <= JSSHConst.MAX_PORT ? port : 0, user);
        }
        fontSize.registerPacked(dialog);
        dialog.setVisible(true);

        if (dialog.isConnected() && shutDown) {
            // The window was closed while the dialog was up
            dialog.getSessionTab().close();
            return;
        }
        if (dialog.isConnected()) {
            SessionTab tab = dialog.getSessionTab();
            addSession(tab);
        }
    }

    private void showQuickConnectDialog() {
        String input = JOptionPane.showInputDialog(this,
                "Enter connection (user@host:port):",
                "Quick Connect",
                JOptionPane.PLAIN_MESSAGE);

        if (input != null && !input.trim().isEmpty()) {
            parseAndConnect(input.trim());
        }
    }

    private void parseAndConnect(String input) {
        String user = System.getProperty("user.name");
        String host;
        int port = JSSHConst.DEFAULT_SSH_PORT;

        // Use the last '@' as separator so usernames containing '@' still work
        int at = input.lastIndexOf('@');
        if (at >= 0) {
            if (at > 0) {
                user = input.substring(0, at);
            }
            input = input.substring(at + 1);
        }

        try {
            if (input.startsWith("[")) {
                // Bracketed IPv6: [addr] or [addr]:port
                int end = input.indexOf(']');
                if (end < 0) {
                    throw new IllegalArgumentException("missing ']'");
                }
                host = input.substring(1, end);
                if (end + 1 < input.length()) {
                    if (input.charAt(end + 1) != ':') {
                        throw new IllegalArgumentException("expected ':' after ']'");
                    }
                    port = Integer.parseInt(input.substring(end + 2));
                }
            } else {
                int colon = input.indexOf(':');
                // A single colon separates host:port; multiple colons mean a bare IPv6 address
                if (colon >= 0 && colon == input.lastIndexOf(':')) {
                    host = input.substring(0, colon);
                    port = Integer.parseInt(input.substring(colon + 1));
                } else {
                    host = input;
                }
            }

            if (host.isEmpty()) {
                throw new IllegalArgumentException("empty host");
            }
            if (port < JSSHConst.MIN_PORT || port > JSSHConst.MAX_PORT) {
                throw new IllegalArgumentException("port out of range: " + port);
            }
        } catch (IllegalArgumentException e) {
            JOptionPane.showMessageDialog(this,
                    "Invalid connection string.\n" +
                            "Expected: user@host, user@host:port or user@[ipv6]:port\n" +
                            "(" + e.getMessage() + ")",
                    "Quick Connect",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        quickConnect(host, port, user);
    }

    public void quickConnect(String host, int port, String user) {
        if (user == null) {
            user = System.getProperty("user.name");
        }

        char[] password = showPasswordDialog("Password for " + user + "@" + host);
        if (password == null) return;

        connectWithPassword(host, port, user, password);
    }

    private char[] showPasswordDialog(String prompt) {
        JPasswordField passwordField = new JPasswordField();
        int result = JOptionPane.showConfirmDialog(this,
                new Object[]{prompt, passwordField},
                "Authentication",
                JOptionPane.OK_CANCEL_OPTION);

        if (result == JOptionPane.OK_OPTION) {
            return passwordField.getPassword();
        }
        return null;
    }

    public void connectWithPassword(String host, int port, String username, char[] password) {
        // Quick connect: password auth with the default terminal settings
        SessionSpec spec = new SessionSpec(host, port, username, password, null, null,
                JSSHConst.DEFAULT_TERMINAL_TYPE, JSSHConst.DEFAULT_TERMINAL_COLS, JSSHConst.DEFAULT_TERMINAL_ROWS,
                false, null, 0);
        // The spec holds its own copy - wipe the caller's array now
        java.util.Arrays.fill(password, '\0');

        connect(spec, tab -> {
        }, error -> {
            if (!shutDown) {
                JOptionPane.showMessageDialog(MainFrame.this,
                        "Connection failed: " + error,
                        "Error",
                        JOptionPane.ERROR_MESSAGE);
            }
        });
    }

    /**
     * Open a session for {@code spec} as a new tab, without any dialog of
     * JSSH's own except the host-key question. Exactly one of the callbacks
     * runs, on the EDT: {@code onConnected} once the tab is in the window, or
     * {@code onFailed} with the reason - no error box is shown here, the
     * caller decides how to report it. EDT only.
     */
    public void connect(SessionSpec spec, java.util.function.Consumer<SessionTab> onConnected,
                        java.util.function.Consumer<String> onFailed) {
        String host = spec.host;
        statusLabel.setText(" Connecting to " + host + "...");
        openSession(this, spec, spec.username + "@" + host,
                () -> statusLabel.setText(" Disconnected"),
                tab -> {
                    if (shutDown) {
                        // The frame was closed while the connect was in flight
                        tab.close();
                        onFailed.accept("The JSSH window was closed");
                        return;
                    }
                    addSession(tab);
                    statusLabel.setText(" Connected to " + host);
                    onConnected.accept(tab);
                },
                error -> {
                    statusLabel.setText(" Connection failed");
                    onFailed.accept(error);
                });
    }

    /**
     * Everything needed to open a session: endpoint, credentials and the
     * terminal/X11 settings the shell is requested with. Holds its own copies of
     * the secret arrays; {@link #wipe()} zeroes them once a {@link SessionTab}
     * has taken its own copies. Build it on the EDT (it reads nothing from
     * Swing itself, but its inputs usually come from Swing fields).
     */
    public static final class SessionSpec {
        final String host;
        final int port;
        final String username;
        final char[] password;   // null if using key auth
        final String keyFile;    // null if using password auth
        final byte[] keyData;    // private key content instead of a file; null otherwise
        final char[] passphrase;
        final String termType;
        final int cols;
        final int rows;
        final boolean x11Forwarding;
        final String x11Host;
        final int x11DisplayNum;
        final String pasteLineEnding;   // AUTO / LF / CR / CRLF

        public SessionSpec(String host, int port, String username, char[] password, String keyFile, char[] passphrase,
                           String termType, int cols, int rows,
                           boolean x11Forwarding, String x11Host, int x11DisplayNum) {
            this(host, port, username, password, keyFile, passphrase, termType, cols, rows,
                    x11Forwarding, x11Host, x11DisplayNum, JSSHConst.PASTE_LINE_ENDING_AUTO);
        }

        public SessionSpec(String host, int port, String username, char[] password, String keyFile, char[] passphrase,
                           String termType, int cols, int rows,
                           boolean x11Forwarding, String x11Host, int x11DisplayNum, String pasteLineEnding) {
            this(host, port, username, password, keyFile, null, passphrase, termType, cols, rows,
                    x11Forwarding, x11Host, x11DisplayNum, pasteLineEnding);
        }

        private SessionSpec(String host, int port, String username, char[] password, String keyFile, byte[] keyData,
                            char[] passphrase, String termType, int cols, int rows,
                            boolean x11Forwarding, String x11Host, int x11DisplayNum, String pasteLineEnding) {
            this.keyData = keyData != null ? keyData.clone() : null;
            this.pasteLineEnding = pasteLineEnding != null ? pasteLineEnding : JSSHConst.PASTE_LINE_ENDING_AUTO;
            this.host = host;
            this.port = port;
            this.username = username;
            this.password = password != null ? password.clone() : null;
            this.keyFile = keyFile;
            this.passphrase = passphrase != null ? passphrase.clone() : null;
            this.termType = termType != null ? termType : JSSHConst.DEFAULT_TERMINAL_TYPE;
            this.cols = cols > 0 ? cols : JSSHConst.DEFAULT_TERMINAL_COLS;
            this.rows = rows > 0 ? rows : JSSHConst.DEFAULT_TERMINAL_ROWS;
            this.x11Forwarding = x11Forwarding;
            this.x11Host = x11Host;
            this.x11DisplayNum = x11DisplayNum;
        }

        /**
         * Snapshot an existing tab for cloning. Must run on the EDT: it copies the
         * credentials before any worker starts (so a source tab closed and wiped
         * mid-clone cannot blank them) and reads the terminal's current size so
         * the clone opens at the size the user is actually looking at.
         */
        static SessionSpec forClone(SessionTab tab) {
            int cols = tab.getTerminal().getCols();
            int rows = tab.getTerminal().getRows();
            if (cols <= 0 || rows <= 0) {
                cols = tab.getCols();
                rows = tab.getRows();
            }
            return new SessionSpec(tab.getHost(), tab.getPort(), tab.getUsername(),
                    tab.getPassword(), tab.getKeyFile(), tab.getKeyData(), tab.getPassphrase(),
                    tab.getTermType(), cols, rows,
                    tab.isX11Forwarding(), tab.getX11Host(), tab.getX11DisplayNum(),
                    tab.getPasteLineEnding());
        }

        /** Password login with the default terminal settings. The password is copied. */
        public static SessionSpec withPassword(String host, int port, String username, char[] password) {
            return new SessionSpec(host, port, username, password, null, null,
                    JSSHConst.DEFAULT_TERMINAL_TYPE, JSSHConst.DEFAULT_TERMINAL_COLS, JSSHConst.DEFAULT_TERMINAL_ROWS,
                    false, null, 0);
        }

        /**
         * Key login from the private key's content rather than a file, with the
         * default terminal settings. Key and passphrase are copied; a null or
         * empty passphrase means the key is not encrypted.
         */
        public static SessionSpec withKeyContent(String host, int port, String username, byte[] privateKey,
                                                 char[] passphrase) {
            return new SessionSpec(host, port, username, null, null, privateKey, passphrase,
                    JSSHConst.DEFAULT_TERMINAL_TYPE, JSSHConst.DEFAULT_TERMINAL_COLS, JSSHConst.DEFAULT_TERMINAL_ROWS,
                    false, null, 0, JSSHConst.PASTE_LINE_ENDING_AUTO);
        }

        boolean isKeyAuth() {
            return keyData != null || (keyFile != null && !keyFile.isEmpty());
        }

        public void wipe() {
            if (keyData != null) {
                java.util.Arrays.fill(keyData, (byte) 0);
            }
            if (password != null) {
                java.util.Arrays.fill(password, '\0');
            }
            if (passphrase != null) {
                java.util.Arrays.fill(passphrase, '\0');
            }
        }
    }

    /**
     * Host key verifier backed by {@code ~/.jssh/known_hosts}: silently accepts a
     * known key, warns loudly on a changed key, and asks (with "remember") for an
     * unknown one. {@link SSHConnection} marshals the call onto the EDT, so the
     * dialogs are safe to show here.
     */
    static SSHConnection.HostKeyVerifier createHostKeyVerifier(Component parent) {
        return (h, p, keyType, fingerprint, key) -> {
            KnownHostsManager knownHosts = KnownHostsManager.getInstance();
            KnownHostsManager.VerifyResult verifyResult = knownHosts.verify(h, p, fingerprint, key);

            switch (verifyResult) {
                case KNOWN_OK:
                    // Host key is known and matches - auto accept
                    return true;

                case KNOWN_CHANGED:
                    // Host key has changed - security warning!
                    String oldFingerprint = knownHosts.getStoredFingerprint(h, p);
                    int changeResult = JOptionPane.showConfirmDialog(parent,
                            "WARNING: HOST KEY HAS CHANGED!\n\n" +
                                    "Host: " + h + (p != JSSHConst.DEFAULT_SSH_PORT ? ":" + p : "") + "\n" +
                                    "Key type: " + keyType + "\n\n" +
                                    "Old fingerprint:\n" + oldFingerprint + "\n\n" +
                                    "New fingerprint:\n" + fingerprint + "\n\n" +
                                    "This could indicate a man-in-the-middle attack,\n" +
                                    "or the server's host key has been changed.\n\n" +
                                    "Accept the new key?",
                            "Host Key Changed",
                            JOptionPane.YES_NO_OPTION,
                            JOptionPane.ERROR_MESSAGE);

                    if (changeResult == JOptionPane.YES_OPTION) {
                        // Update the stored key
                        knownHosts.addHost(h, p, keyType, fingerprint, key);
                        return true;
                    }
                    return false;

                case UNKNOWN:
                default:
                    // New host - show dialog with remember checkbox
                    JCheckBox rememberCheckbox = new JCheckBox("Remember this host", true);
                    Object[] message = {
                            "Host key for " + h + (p != JSSHConst.DEFAULT_SSH_PORT ? ":" + p : "") + ":\n\n" +
                                    "Type: " + keyType + "\n" +
                                    "Fingerprint: " + fingerprint + "\n\n" +
                                    "Accept this key?",
                            rememberCheckbox
                    };

                    int result = JOptionPane.showConfirmDialog(parent,
                            message,
                            "Host Key Verification",
                            JOptionPane.YES_NO_OPTION,
                            JOptionPane.WARNING_MESSAGE);

                    if (result == JOptionPane.YES_OPTION) {
                        if (rememberCheckbox.isSelected()) {
                            knownHosts.addHost(h, p, keyType, fingerprint, key);
                        }
                        return true;
                    }
                    return false;
            }
        };
    }

    /**
     * Connect, authenticate and open a shell for {@code spec} on a worker
     * thread, then build the {@link SessionTab} on the EDT. Exactly one of
     * {@code onSuccess} / {@code onFailure} runs, on the EDT; the spec's secrets
     * are wiped afterwards either way.
     *
     * @param onRemoteClose run on the EDT when the shell stream ends (may be null)
     */
    static void openSession(Component parent, SessionSpec spec, String title, Runnable onRemoteClose,
                            java.util.function.Consumer<SessionTab> onSuccess,
                            java.util.function.Consumer<String> onFailure) {
        SwingWorker<ChannelShell, Void> worker = new SwingWorker<ChannelShell, Void>() {
            private SSHConnection conn;

            @Override
            protected ChannelShell doInBackground() throws Exception {
                conn = new SSHConnection();
                conn.setHostKeyVerifier(createHostKeyVerifier(parent));
                conn.connect(spec.host, spec.port, JSSHConst.CONNECTION_TIMEOUT_MS);

                boolean authSuccess;
                if (spec.keyData != null) {
                    authSuccess = conn.authenticatePublicKey(spec.username, spec.keyData,
                            spec.passphrase, JSSHConst.AUTH_TIMEOUT_MS);
                } else if (spec.isKeyAuth()) {
                    authSuccess = conn.authenticatePublicKey(spec.username, spec.keyFile,
                            spec.passphrase, JSSHConst.AUTH_TIMEOUT_MS);
                } else {
                    authSuccess = conn.authenticatePassword(spec.username, spec.password,
                            JSSHConst.AUTH_TIMEOUT_MS);
                }
                if (!authSuccess) {
                    throw new IOException("Authentication failed");
                }

                return conn.openShell(spec.termType, spec.cols, spec.rows,
                        spec.x11Forwarding, spec.x11Host, spec.x11DisplayNum);
            }

            @Override
            protected void done() {
                try {
                    ChannelShell shell = get();
                    SessionTab tab = attachShell(conn, shell, spec, title, onRemoteClose);
                    onSuccess.accept(tab);
                } catch (Exception e) {
                    if (conn != null) {
                        conn.closeAsync();
                    }
                    Throwable cause = (e instanceof java.util.concurrent.ExecutionException && e.getCause() != null)
                            ? e.getCause() : e;
                    onFailure.accept(cause.getMessage() != null ? cause.getMessage() : cause.toString());
                } finally {
                    // The session tab keeps its own copies - wipe ours
                    spec.wipe();
                }
            }
        };
        worker.execute();
    }

    /**
     * Wire an already-open shell to a fresh terminal and wrap both in a
     * {@link SessionTab}. Must be called on the EDT: it constructs a Swing
     * component. The tab remembers the spec's terminal/X11 settings so a later
     * clone reopens the shell the same way.
     */
    static SessionTab attachShell(SSHConnection conn, ChannelShell shell, SessionSpec spec, String title,
                                  Runnable onRemoteClose) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("attachShell must run on the EDT");
        }
        TerminalPanel terminal = new TerminalPanel(spec.cols, spec.rows);
        terminal.setOutputStream(shell.getInvertedIn());
        terminal.setPasteLineEnding(conn.resolvePasteLineEnding(spec.pasteLineEnding));
        startShellReader(shell, terminal, onRemoteClose);

        // X11 was requested but no local MIT-MAGIC-COOKIE was found: GUI apps
        // will be rejected by the X server, so tell the user up front.
        String x11Warning = conn.getX11Warning();
        if (spec.x11Forwarding && x11Warning != null) {
            terminal.displayMessage("*** X11: " + x11Warning + " ***", 11); // Bright yellow
        }

        SessionTab tab = new SessionTab(conn, terminal);
        tab.setTitle(title);
        tab.setConnectionInfo(spec.host, spec.port, spec.username, spec.password, spec.keyFile, spec.passphrase);
        tab.setKeyData(spec.keyData);
        tab.setTerminalSettings(spec.termType, spec.cols, spec.rows,
                spec.x11Forwarding, spec.x11Host, spec.x11DisplayNum, spec.pasteLineEnding);
        return tab;
    }

    /**
     * Pump the shell's output into the terminal from a daemon thread; all
     * terminal writes are marshaled onto the EDT.
     */
    static void startShellReader(ChannelShell shell, TerminalPanel terminal, Runnable onRemoteClose) {
        Thread reader = new Thread(() -> {
            byte[] buf = new byte[JSSHConst.SHELL_READ_BUFFER_SIZE];
            try {
                InputStream in = shell.getInvertedOut();
                int n;
                while ((n = in.read(buf)) >= 0) {
                    // Copy only what arrived (often a few bytes), not the whole buffer
                    final byte[] data = java.util.Arrays.copyOf(buf, n);
                    final int len = n;
                    SwingUtilities.invokeLater(() -> terminal.write(data, 0, len));
                }
                // Stream ended normally - connection closed
                SwingUtilities.invokeLater(() -> {
                    terminal.displayMessage("*** Connection closed by remote host ***", 9); // Bright red
                    if (onRemoteClose != null) {
                        onRemoteClose.run();
                    }
                });
            } catch (IOException e) {
                // Connection error
                final String errorMsg = e.getMessage();
                SwingUtilities.invokeLater(() -> {
                    terminal.displayMessage("*** Connection lost: " + (errorMsg != null ? errorMsg : "Unknown error") + " ***", 9);
                    if (onRemoteClose != null) {
                        onRemoteClose.run();
                    }
                });
            }
        }, "jssh-shell-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private void addSession(SessionTab tab) {
        sessions.add(tab);
        // Before the tab is selected below, so the observer knows the session
        // by the time it is reported as the current one
        trackSession(tab);

        // Create tab with detach and close buttons
        JPanel tabPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        tabPanel.setOpaque(false);

        JLabel titleLabel = new JLabel(tab.getTitle() + " ");
        tabPanel.add(titleLabel);

        JButton detachBtn = new JButton("\u2197"); // ↗ arrow symbol for detach
        detachBtn.setToolTipText("Detach to separate window");
        detachBtn.setMargin(new Insets(0, 2, 0, 2));
        detachBtn.setFocusable(false);
        detachBtn.addActionListener(e -> detachSession(tab));
        tabPanel.add(detachBtn);

        JButton closeBtn = new JButton("\u00d7"); // × symbol
        closeBtn.setToolTipText("Close tab");
        closeBtn.setMargin(new Insets(0, 2, 0, 2));
        closeBtn.setFocusable(false);
        closeBtn.addActionListener(e -> closeTab(tab));
        tabPanel.add(closeBtn);

        tabbedPane.addTab(null, tab.getPanel());
        tabbedPane.setTabComponentAt(tabbedPane.getTabCount() - 1, tabPanel);
        tabbedPane.setSelectedIndex(tabbedPane.getTabCount() - 1);
        // The new tab's controls did not exist when the window was sized
        fontSize.refresh(this);

        // Set up terminal listener
        tab.getTerminal().setTerminalListener(new TerminalPanel.TerminalListener() {
            @Override
            public void onTitleChange(String title) {
                titleLabel.setText(title + " ");
            }

            @Override
            public void onBell() {
                Toolkit.getDefaultToolkit().beep();
            }

            @Override
            public void onResize(int cols, int rows) {
                try {
                    tab.getConnection().resizeTerminal(cols, rows);
                } catch (IOException e) {
                }
            }
        });

        // Focus terminal after a short delay to ensure it's visible
        SwingUtilities.invokeLater(() -> {
            tab.getPanel().revalidate();
            tab.getPanel().repaint();
            tab.getTerminal().requestFocusInWindow();
        });
    }

    private void closeTab(SessionTab tab) {
        int index = sessions.indexOf(tab);
        if (index >= 0) {
            tab.close();
            sessions.remove(index);
            tabbedPane.removeTabAt(index);
        }
    }

    private void detachSession(SessionTab tab) {
        int index = sessions.indexOf(tab);
        if (index >= 0) {
            // Remove from tabbed pane and session list
            sessions.remove(index);
            tabbedPane.removeTabAt(index);

            // Create detached window
            DetachedSessionFrame detachedFrame = new DetachedSessionFrame(this, tab);
            detachedFrame.setVisible(true);

            statusLabel.setText(" Session detached: " + tab.getTitle());
        }
    }

    private void detachCurrentSession() {
        SessionTab tab = getCurrentSession();
        if (tab != null) {
            detachSession(tab);
        }
    }

    /**
     * Clone the current session - creates a new connection with same credentials in a separate frame
     */
    private void cloneCurrentSession() {
        SessionTab tab = getCurrentSession();
        if (tab == null) {
            JOptionPane.showMessageDialog(this,
                    "No active session to clone",
                    "Error",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }
        cloneSession(tab);
    }

    /**
     * Clone a session - creates a new SSH connection with same credentials
     */
    public void cloneSession(SessionTab sourceTab) {
        if (sourceTab.getHost() == null) {
            JOptionPane.showMessageDialog(this,
                    "Cannot clone this session - connection info not available",
                    "Error",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        // Snapshot credentials + terminal/X11 settings on the EDT, before the
        // worker starts (the source tab may be closed and wiped meanwhile)
        SessionSpec spec = SessionSpec.forClone(sourceTab);
        String host = spec.host;

        statusLabel.setText(" Cloning session to " + host + "...");

        openSession(this, spec, spec.username + "@" + host + " (clone)", null,
                tab -> {
                    if (shutDown) {
                        // The frame was closed while the clone was in flight
                        tab.close();
                        return;
                    }
                    // Open in detached frame
                    DetachedSessionFrame detachedFrame = new DetachedSessionFrame(this, tab);
                    detachedFrame.setVisible(true);
                    statusLabel.setText(" Cloned session: " + tab.getTitle());
                },
                error -> {
                    statusLabel.setText(" Clone failed");
                    JOptionPane.showMessageDialog(MainFrame.this,
                            "Clone failed: " + error,
                            "Error",
                            JOptionPane.ERROR_MESSAGE);
                });
    }

    private void closeCurrentTab() {
        int index = tabbedPane.getSelectedIndex();
        if (index >= 0 && index < sessions.size()) {
            closeTab(sessions.get(index));
        }
    }

    private void disconnectCurrentSession() {
        SessionTab tab = getCurrentSession();
        if (tab != null) {
            tab.getConnection().disconnectAsync();
            statusLabel.setText(" Disconnected");
        }
    }

    private void clearCurrentTerminal() {
        SessionTab tab = getCurrentSession();
        if (tab != null) {
            tab.getTerminal().clear();
        }
    }

    /** @return the terminal of the selected tab, or {@code null} if there is none */
    private TerminalPanel getCurrentTerminal() {
        SessionTab tab = getCurrentSession();
        return tab != null ? tab.getTerminal() : null;
    }

    /**
     * Add "Zoom In" (Ctrl+Plus), "Zoom Out" (Ctrl+Minus) and "Reset Zoom" (Ctrl+0)
     * items to a View menu. The terminal is resolved at click time via
     * {@code terminalSupplier} so the same code serves the main window (current
     * tab) and detached windows (their single session). When a terminal has
     * focus it handles these chords itself and consumes the event, so the
     * accelerators only fire while focus is elsewhere (e.g. the SFTP pane).
     */
    static void addZoomItems(JMenu viewMenu, java.util.function.Supplier<TerminalPanel> terminalSupplier) {
        JMenuItem zoomInItem = new JMenuItem("Zoom In", KeyEvent.VK_I);
        zoomInItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, InputEvent.CTRL_DOWN_MASK));
        zoomInItem.addActionListener(e -> {
            TerminalPanel t = terminalSupplier.get();
            if (t != null) t.increaseFontSize();
        });
        viewMenu.add(zoomInItem);

        JMenuItem zoomOutItem = new JMenuItem("Zoom Out", KeyEvent.VK_O);
        zoomOutItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, InputEvent.CTRL_DOWN_MASK));
        zoomOutItem.addActionListener(e -> {
            TerminalPanel t = terminalSupplier.get();
            if (t != null) t.decreaseFontSize();
        });
        viewMenu.add(zoomOutItem);

        JMenuItem zoomResetItem = new JMenuItem("Reset Zoom", KeyEvent.VK_R);
        zoomResetItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_0, InputEvent.CTRL_DOWN_MASK));
        zoomResetItem.addActionListener(e -> {
            TerminalPanel t = terminalSupplier.get();
            if (t != null) t.resetFontSize();
        });
        viewMenu.add(zoomResetItem);
    }

    /**
     * Add "Copy" (Ctrl+C) and "Paste" (Ctrl+V) items to an Edit menu, acting on
     * the terminal resolved at click time (same pattern as
     * {@link #addZoomItems}). A focused terminal handles these chords itself
     * and consumes the event (Ctrl+C is also the interrupt key there), so the
     * accelerators only fire while focus is elsewhere; the items exist for the
     * mouse.
     */
    static void addCopyPasteItems(JMenu editMenu, java.util.function.Supplier<TerminalPanel> terminalSupplier) {
        JMenuItem copyItem = new JMenuItem("Copy", KeyEvent.VK_C);
        copyItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK));
        copyItem.addActionListener(e -> {
            TerminalPanel t = terminalSupplier.get();
            if (t != null) t.copySelectionToClipboard();
        });
        editMenu.add(copyItem);

        JMenuItem pasteItem = new JMenuItem("Paste", KeyEvent.VK_P);
        pasteItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK));
        pasteItem.addActionListener(e -> {
            TerminalPanel t = terminalSupplier.get();
            if (t != null) t.pasteFromClipboard();
        });
        editMenu.add(pasteItem);
    }

    /**
     * Add a "Control Text Size" submenu (Larger / Smaller / Reset) that drives
     * {@link UIFontSize}: the size of menus, buttons, labels and fields in every
     * window, as opposed to the terminal zoom above. The items carry no
     * accelerators on purpose: Ctrl+Alt chords are AltGr on Windows and would
     * fire while a user types a closing brace or an at-sign on a non-US layout.
     */
    static void addTextSizeItems(JMenu viewMenu) {
        addTextSizeItems(viewMenu, null);
    }

    /**
     * @param fontSize the size the items drive: JSSH's own windows when it is
     *                 scoped, the whole application otherwise (or when null)
     */
    static void addTextSizeItems(JMenu viewMenu, JSSHFontSize fontSize) {
        JMenu textSize = new JMenu("Control Text Size");
        textSize.setMnemonic(KeyEvent.VK_T);
        textSize.setToolTipText(FontSizeWidget.TIP);

        JMenuItem larger = new JMenuItem("Larger", KeyEvent.VK_L);
        larger.addActionListener(e -> { if (fontSize != null) fontSize.larger(); else UIFontSize.larger(); });
        textSize.add(larger);

        JMenuItem smaller = new JMenuItem("Smaller", KeyEvent.VK_S);
        smaller.addActionListener(e -> { if (fontSize != null) fontSize.smaller(); else UIFontSize.smaller(); });
        textSize.add(smaller);

        JMenuItem reset = new JMenuItem("Reset", KeyEvent.VK_R);
        reset.addActionListener(e -> { if (fontSize != null) fontSize.reset(); else UIFontSize.reset(); });
        textSize.add(reset);

        viewMenu.add(textSize);
    }

    /**
     * Set the status bar text, marshaling to the EDT if called from another thread.
     */
    private void setStatus(String text) {
        if (SwingUtilities.isEventDispatchThread()) {
            statusLabel.setText(text);
        } else {
            SwingUtilities.invokeLater(() -> statusLabel.setText(text));
        }
    }

    private SessionTab getCurrentSession() {
        int index = tabbedPane.getSelectedIndex();
        if (index >= 0 && index < sessions.size()) {
            return sessions.get(index);
        }
        return null;
    }

    private void openSFTPForCurrentSession() {
        SessionTab tab = getCurrentSession();
        if (tab == null || !tab.getConnection().isConnected()) {
            JOptionPane.showMessageDialog(this,
                    "No active connection",
                    "Error",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        try {
            SFTPPanel sftpPanel = new SFTPPanel(tab.getConnection());

            JFrame sftpFrame = new JFrame("SFTP - " + tab.getTitle());
            sftpFrame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            sftpFrame.add(sftpPanel);
            sftpFrame.setSize(JSSHConst.SFTP_WINDOW_WIDTH, JSSHConst.SFTP_WINDOW_HEIGHT);
            sftpFrame.setLocationRelativeTo(this);

            // Close SFTP client when window is closed - by the user (closing) or
            // by shutdown() disposing it (closed); SFTPPanel.close() is idempotent
            childWindows.add(sftpFrame);
            fontSize.register(sftpFrame);
            sftpFrame.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowClosing(java.awt.event.WindowEvent e) {
                    sftpPanel.close();
                }

                @Override
                public void windowClosed(java.awt.event.WindowEvent e) {
                    sftpPanel.close();
                    childWindows.remove(sftpFrame);
                    fontSize.unregister(sftpFrame);
                }
            });

            sftpFrame.setVisible(true);

        } catch (Exception e) {
            JOptionPane.showMessageDialog(this,
                    "Failed to open SFTP: " + e.getMessage(),
                    "Error",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    private void showTunnelDialog() {
        SessionTab tab = getCurrentSession();
        if (tab == null || !tab.getConnection().isConnected()) {
            JOptionPane.showMessageDialog(this,
                    "No active connection",
                    "Error",
                    JOptionPane.ERROR_MESSAGE);
            return;
        }

        TunnelDialog dialog = new TunnelDialog(this, tab.getConnection());
        fontSize.register(dialog);
        dialog.setVisible(true);
    }

    private void showKeyManager() {
        KeyManagerDialog dialog = new KeyManagerDialog(this);
        fontSize.register(dialog);
        dialog.setVisible(true);
    }

    // The one statistics window of this frame, or null; EDT only
    private StatisticsDialog statisticsDialog;

    /** Help > Statistics: read-only figures and the open sessions; one window, reused. */
    private void showStatistics() {
        if (statisticsDialog != null && statisticsDialog.isDisplayable()) {
            statisticsDialog.toFront();
            return;
        }
        StatisticsDialog dialog = new StatisticsDialog(this, !standalone,
                () -> new ArrayList<>(sessions),
                () -> {
                    List<SessionTab> detached = new ArrayList<>();
                    for (Window w : childWindows) {
                        if (w instanceof DetachedSessionFrame) {
                            detached.add(((DetachedSessionFrame) w).session);
                        }
                    }
                    return detached;
                });
        statisticsDialog = dialog;
        // Closed with the frame (shutdown disposes child windows)
        childWindows.add(dialog);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                childWindows.remove(dialog);
                fontSize.unregister(dialog);
                if (statisticsDialog == dialog) {
                    statisticsDialog = null;
                }
            }
        });
        fontSize.register(dialog);
        dialog.setVisible(true);
    }

    private void showAbout() {
        JOptionPane.showMessageDialog(this,
                JSSHConst.APP_NAME + " By XLOGISTX.IO \n\n" +
                        "Version " + JSSHConst.VERSION.version() + "\n\n" +
                        "JVM: " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")\n\n" +
                        "A SSH client based on Apache MINA SSHD\n\n" +
                        "Features:\n" +
                        "• Ed25519, ECDSA, RSA key support\n" +
                        "• VT100/ANSI terminal emulation\n" +
                        "• SFTP file browser\n" +
                        "• Port forwarding tunnels\n" +
                        "• X11 forwarding\n" +
                        "• Password and public key authentication",
                "About JSSH",
                JOptionPane.INFORMATION_MESSAGE);
    }

    /**
     * Render the bundled how-to.md guide (Markdown → HTML via commonmark) in a
     * JEditorPane dialog.
     */
    private void showHowTo() {
        String html;
        try (InputStream is = getClass().getResourceAsStream("/how-to.md")) {
            if (is == null) {
                JOptionPane.showMessageDialog(this, "Guide not found (how-to.md missing from classpath)",
                        "Error", JOptionPane.ERROR_MESSAGE);
                return;
            }
            String markdown = new String(is.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            // GFM extensions: how-to.md uses pipe tables (and may use ~~strike~~ / - [ ] lists),
            // which core CommonMark does not parse.
            java.util.List<org.commonmark.Extension> extensions = java.util.List.of(
                    org.commonmark.ext.gfm.tables.TablesExtension.create(),
                    org.commonmark.ext.gfm.strikethrough.StrikethroughExtension.create(),
                    org.commonmark.ext.task.list.items.TaskListItemsExtension.create());
            org.commonmark.node.Node document = org.commonmark.parser.Parser.builder()
                    .extensions(extensions).build().parse(markdown);
            String body = org.commonmark.renderer.html.HtmlRenderer.builder()
                    .extensions(extensions).build().render(document);
            html = "<html><head><style>"
                    + "body { font-family: sans-serif; margin: 12px; }"
                    + "h1 { font-size: 1.6em; } h2 { font-size: 1.3em; } h3 { font-size: 1.1em; }"
                    + "code, pre { font-family: monospace; background: #f0f0f0; }"
                    + "pre { padding: 6px; }"
                    + "table, th, td { border: 1px solid #999; border-collapse: collapse; padding: 3px; }"
                    + "</style></head><body>" + body + "</body></html>";
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "Failed to load guide: " + e.getMessage(),
                    "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

        JEditorPane editor = new JEditorPane("text/html", html);
        editor.setEditable(false);
        editor.setCaretPosition(0);
        // Open any links in the system browser rather than in the (limited) pane
        editor.addHyperlinkListener(ev -> {
            if (ev.getEventType() == javax.swing.event.HyperlinkEvent.EventType.ACTIVATED && ev.getURL() != null) {
                try {
                    Desktop.getDesktop().browse(ev.getURL().toURI());
                } catch (Exception ignore) {
                }
            }
        });

        JScrollPane scroll = new JScrollPane(editor);
        scroll.setPreferredSize(new Dimension(720, 560));

        JDialog dialog = new JDialog(this, "How to Use JSSH", false);
        dialog.getContentPane().add(scroll);
        dialog.pack();
        dialog.setLocationRelativeTo(this);
        fontSize.registerPacked(dialog);
        dialog.setVisible(true);
    }

    private void exitApplication() {
        shutdown();
        if (standalone) {
            System.exit(0);
        }
    }

    /** @return true once {@link #shutdown()} has run; the frame cannot be reused */
    public boolean isShutDown() {
        return shutDown;
    }

    /** @return true if this frame terminates the JVM when it closes */
    public boolean isStandalone() {
        return standalone;
    }

    /**
     * Clean application exit that leaves the JVM running: closes every session
     * (tabs, detached and cloned windows), the SFTP browsers and this frame,
     * and unregisters the global font-size listener. Safe to call more than
     * once. A host application embedding JSSH calls this to close it; the
     * standalone launcher follows it with {@code System.exit(0)}.
     */
    public void shutdown() {
        if (shutDown) {
            return;
        }
        shutDown = true;

        fontSize.dispose();

        // Detached / cloned session windows and SFTP browsers
        for (Window w : new ArrayList<>(childWindows)) {
            if (w instanceof DetachedSessionFrame) {
                ((DetachedSessionFrame) w).closeSilently();
            } else {
                w.dispose();
            }
        }
        childWindows.clear();

        // Sessions still docked as tabs
        for (SessionTab tab : new ArrayList<>(sessions)) {
            tab.close();
        }
        sessions.clear();
        tabbedPane.removeAll();

        dispose();
    }

    /**
     * Session tab containing connection and terminal
     */
    public static class SessionTab {
        private final SSHConnection connection;
        private final TerminalPanel terminal;
        private final JPanel panel;
        private String title;

        // Authentication info for cloning - secrets kept as char[] so they can
        // be wiped when the tab closes instead of lingering in the heap
        private String host;
        private int port;
        private String username;
        private char[] password;  // null if using key auth
        private String keyFile;   // null if using password auth
        private byte[] keyData;   // private key content given by a host application; wiped on close
        private char[] passphrase;

        // Terminal / X11 settings the shell was opened with, so clone and
        // reconnect reopen it the same way instead of with the defaults
        private String termType = JSSHConst.DEFAULT_TERMINAL_TYPE;
        private int cols = JSSHConst.DEFAULT_TERMINAL_COLS;
        private int rows = JSSHConst.DEFAULT_TERMINAL_ROWS;
        private boolean x11Forwarding = false;
        private String x11Host;
        private int x11DisplayNum;
        private String pasteLineEnding = JSSHConst.PASTE_LINE_ENDING_AUTO;

        // Identity for a host application driving JSSH: unique in this JVM,
        // never reused
        private static final java.util.concurrent.atomic.AtomicLong NEXT_SESSION_ID =
                new java.util.concurrent.atomic.AtomicLong();
        private final String sessionId = "ssh-" + NEXT_SESSION_ID.incrementAndGet();
        private boolean tracked;
        // Run once when the session ends (see MainFrame.trackSession); EDT only
        private Runnable onEnd;

        /** @return this session's id, unique in the JVM for its whole life */
        public String getSessionId() {
            return sessionId;
        }

        /** @return true the first time only */
        boolean markTracked() {
            if (tracked) {
                return false;
            }
            tracked = true;
            return true;
        }

        void setOnEnd(Runnable onEnd) {
            this.onEnd = onEnd;
        }

        /** The session is over (closed or disconnected): report it, once. EDT only. */
        void endSession() {
            Runnable r = onEnd;
            onEnd = null;
            if (r != null) {
                r.run();
            }
        }

        public SessionTab(SSHConnection connection, TerminalPanel terminal) {
            this.connection = connection;
            this.terminal = terminal;
            // The terminal's font is its own (zoom); keep it out of a scoped
            // control-text-size change
            terminal.putClientProperty(UIFontSize.PINNED, Boolean.TRUE);

            panel = new JPanel(new BorderLayout());
            panel.setBackground(Color.BLACK);

            // Don't use scroll pane - terminal handles its own size
            panel.add(terminal, BorderLayout.CENTER);

            // Handle resize
            panel.addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent e) {
                    int newCols = panel.getWidth() / terminal.getCharWidth();
                    int newRows = panel.getHeight() / terminal.getCharHeight();
                    if (newCols > 10 && newRows > 5) {
                        terminal.resize(newCols, newRows);
                    }
                }
            });

            // Request focus when panel is shown
            panel.addHierarchyListener(e -> {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0) {
                    if (panel.isShowing()) {
                        terminal.requestFocusInWindow();
                    }
                }
            });
        }

        public SSHConnection getConnection() {
            return connection;
        }

        public TerminalPanel getTerminal() {
            return terminal;
        }

        public JPanel getPanel() {
            return panel;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        // Authentication info getters/setters for cloning
        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public char[] getPassword() {
            return password;
        }

        public void setPassword(char[] password) {
            this.password = password != null ? password.clone() : null;
        }

        public String getKeyFile() {
            return keyFile;
        }

        public void setKeyFile(String keyFile) {
            this.keyFile = keyFile;
        }

        public char[] getPassphrase() {
            return passphrase;
        }

        public void setPassphrase(char[] passphrase) {
            this.passphrase = passphrase != null ? passphrase.clone() : null;
        }

        public boolean isUsingKeyAuth() {
            return keyData != null || (keyFile != null && !keyFile.isEmpty());
        }

        /** Private key content this session logged in with, when it did not come from a file. */
        byte[] getKeyData() {
            return keyData;
        }

        /** Copied, so the caller can wipe its own array. */
        void setKeyData(byte[] keyData) {
            this.keyData = keyData != null ? keyData.clone() : null;
        }

        /**
         * Store connection info for cloning. The secret arrays are copied so a
         * source tab being closed (and wiped) cannot blank a clone's credentials.
         */
        public void setConnectionInfo(String host, int port, String username, char[] password, String keyFile, char[] passphrase) {
            this.host = host;
            this.port = port;
            this.username = username;
            this.password = password != null ? password.clone() : null;
            this.keyFile = keyFile;
            this.passphrase = passphrase != null ? passphrase.clone() : null;
        }

        /**
         * Remember the terminal type/size and X11 settings the shell was opened
         * with (see {@link SSHConnection#openShell(String, int, int, boolean, String, int)}).
         */
        public void setTerminalSettings(String termType, int cols, int rows,
                                        boolean x11Forwarding, String x11Host, int x11DisplayNum,
                                        String pasteLineEnding) {
            this.termType = termType != null ? termType : JSSHConst.DEFAULT_TERMINAL_TYPE;
            this.cols = cols > 0 ? cols : JSSHConst.DEFAULT_TERMINAL_COLS;
            this.rows = rows > 0 ? rows : JSSHConst.DEFAULT_TERMINAL_ROWS;
            this.x11Forwarding = x11Forwarding;
            this.x11Host = x11Host;
            this.x11DisplayNum = x11DisplayNum;
            this.pasteLineEnding = pasteLineEnding != null ? pasteLineEnding : JSSHConst.PASTE_LINE_ENDING_AUTO;
        }

        public String getPasteLineEnding() {
            return pasteLineEnding;
        }

        public String getTermType() {
            return termType;
        }

        /** Columns the shell was opened with (the terminal may have been resized since). */
        public int getCols() {
            return cols;
        }

        /** Rows the shell was opened with (the terminal may have been resized since). */
        public int getRows() {
            return rows;
        }

        public boolean isX11Forwarding() {
            return x11Forwarding;
        }

        public String getX11Host() {
            return x11Host;
        }

        public int getX11DisplayNum() {
            return x11DisplayNum;
        }

        public void close() {
            endSession();
            // Wipe stored credentials so they don't linger in the heap
            if (password != null) {
                java.util.Arrays.fill(password, '\0');
                password = null;
            }
            if (passphrase != null) {
                java.util.Arrays.fill(passphrase, '\0');
                passphrase = null;
            }
            if (keyData != null) {
                java.util.Arrays.fill(keyData, (byte) 0);
                keyData = null;
            }
            // Stop the blink timer so the panel (and its scrollback) can be GC'd
            terminal.dispose();
            connection.closeAsync();
        }
    }

    /**
     * Detached window for a terminal session
     */
    public static class DetachedSessionFrame extends JFrame {
        private final SessionTab session;
        private JLabel statusLabel;
        private JSplitPane splitPane;
        private SFTPPanel sftpPanel;
        private boolean sftpVisible = false;
        private JMenuItem toggleSftpItem;
        // Main frame that closes this window on shutdown(); null if unowned
        private final MainFrame owner;
        // The owner's text size (shared by all JSSH windows); null if unowned
        private final JSSHFontSize fontSize;

        public DetachedSessionFrame(SessionTab session) {
            this(null, session);
        }

        public DetachedSessionFrame(MainFrame owner, SessionTab session) {
            super(session.getTitle());
            this.session = session;
            this.owner = owner;
            this.fontSize = owner != null ? owner.fontSize : null;
            if (owner != null) {
                owner.childWindows.add(this);
            }

            setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
            setSize(JSSHConst.MAIN_WINDOW_WIDTH, JSSHConst.MAIN_WINDOW_HEIGHT);
            setLocationRelativeTo(null);

            initUI();
            initMenuBar();

            addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(WindowEvent e) {
                    closeWindow();
                }

                @Override
                public void windowActivated(WindowEvent e) {
                    if (owner != null) {
                        owner.noteCurrentSession(session);
                    }
                }
            });

            if (fontSize != null) {
                fontSize.register(this);
            }
            if (owner != null) {
                // A cloned session is new; a detached tab is already tracked
                owner.trackSession(session);
            }

            // Update terminal listener to change this frame's title
            session.getTerminal().setTerminalListener(new TerminalPanel.TerminalListener() {
                @Override
                public void onTitleChange(String title) {
                    setTitle(title);
                }

                @Override
                public void onBell() {
                    Toolkit.getDefaultToolkit().beep();
                }

                @Override
                public void onResize(int cols, int rows) {
                    try {
                        session.getConnection().resizeTerminal(cols, rows);
                    } catch (IOException ex) {
                    }
                }
            });
        }

        private void initUI() {
            setLayout(new BorderLayout());

            // Create split pane with terminal on top
            splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
            splitPane.setTopComponent(session.getPanel());
            splitPane.setResizeWeight(0.6); // Terminal gets 60% by default
            splitPane.setOneTouchExpandable(true);

            // Initially just show the terminal (no bottom component)
            add(splitPane, BorderLayout.CENTER);

            // Status bar
            JPanel statusBar = new JPanel(new BorderLayout());
            statusBar.setBorder(BorderFactory.createLoweredBevelBorder());
            statusLabel = new JLabel(" " + session.getTitle());
            statusBar.add(statusLabel, BorderLayout.WEST);
            statusBar.add(fontSize != null ? fontSize.newWidget(this) : new FontSizeWidget(), BorderLayout.EAST); // no toolbar here: the knob lives in the status bar
            add(statusBar, BorderLayout.SOUTH);

            // Focus terminal
            SwingUtilities.invokeLater(() -> session.getTerminal().requestFocusInWindow());
        }

        private void toggleSFTP() {
            if (!session.getConnection().isConnected()) {
                JOptionPane.showMessageDialog(this,
                        "No active connection",
                        "Error",
                        JOptionPane.ERROR_MESSAGE);
                return;
            }

            if (sftpVisible) {
                // Hide SFTP panel
                splitPane.setBottomComponent(null);
                splitPane.setDividerSize(0);
                sftpVisible = false;
                toggleSftpItem.setText("Show SFTP Browser");
            } else {
                // Show SFTP panel
                try {
                    if (sftpPanel == null) {
                        sftpPanel = new SFTPPanel(session.getConnection());
                        // The panel's Close button closes its SFTP client - remove it
                        // and reset our state so the next Show creates a fresh panel
                        sftpPanel.setOnClose(this::onSftpPanelClosed);
                    }
                    splitPane.setBottomComponent(sftpPanel);
                    if (fontSize != null) fontSize.refresh(this);
                    splitPane.setDividerSize(8);
                    splitPane.setDividerLocation(0.5);
                    sftpVisible = true;
                    toggleSftpItem.setText("Hide SFTP Browser");
                } catch (Exception e) {
                    JOptionPane.showMessageDialog(this,
                            "Failed to open SFTP: " + e.getMessage(),
                            "Error",
                            JOptionPane.ERROR_MESSAGE);
                }
            }
        }

        private void onSftpPanelClosed() {
            splitPane.setBottomComponent(null);
            splitPane.setDividerSize(0);
            sftpPanel = null;
            sftpVisible = false;
            if (toggleSftpItem != null) {
                toggleSftpItem.setText("Show SFTP Browser");
            }
        }

        private void initMenuBar() {
            JMenuBar menuBar = new JMenuBar();

            JMenu fileMenu = new JMenu("File");
            fileMenu.setMnemonic(KeyEvent.VK_F);

            JMenuItem disconnectItem = new JMenuItem("Disconnect", KeyEvent.VK_D);
            disconnectItem.addActionListener(e -> {
                session.getConnection().disconnectAsync();
                statusLabel.setText(" Disconnected");
            });
            fileMenu.add(disconnectItem);

            JMenuItem cloneItem = new JMenuItem("Clone Session", KeyEvent.VK_L);
            cloneItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
            cloneItem.addActionListener(e -> cloneSession());
            fileMenu.add(cloneItem);

            fileMenu.addSeparator();

            JMenuItem closeItem = new JMenuItem("Close Window", KeyEvent.VK_C);
            closeItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_W, InputEvent.CTRL_DOWN_MASK));
            closeItem.addActionListener(e -> closeWindow());
            fileMenu.add(closeItem);

            menuBar.add(fileMenu);

            JMenu viewMenu = new JMenu("View");
            viewMenu.setMnemonic(KeyEvent.VK_V);

            toggleSftpItem = new JMenuItem("Show SFTP Browser", KeyEvent.VK_S);
            toggleSftpItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK));
            toggleSftpItem.addActionListener(e -> toggleSFTP());
            viewMenu.add(toggleSftpItem);

            viewMenu.addSeparator();
            addZoomItems(viewMenu, () -> session.getTerminal());
            viewMenu.addSeparator();
            addTextSizeItems(viewMenu, fontSize);

            menuBar.add(viewMenu);

            JMenu toolsMenu = new JMenu("Tools");
            toolsMenu.setMnemonic(KeyEvent.VK_T);

            JMenuItem tunnelItem = new JMenuItem("Port Tunnels...", KeyEvent.VK_P);
            tunnelItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_T, InputEvent.CTRL_DOWN_MASK));
            tunnelItem.addActionListener(e -> showTunnelDialog());
            toolsMenu.add(tunnelItem);

            menuBar.add(toolsMenu);

            JMenu editMenu = new JMenu("Edit");
            editMenu.setMnemonic(KeyEvent.VK_E);

            addCopyPasteItems(editMenu, () -> session.getTerminal());
            editMenu.addSeparator();

            JMenuItem clearItem = new JMenuItem("Clear Screen");
            clearItem.addActionListener(e -> session.getTerminal().clear());
            editMenu.add(clearItem);

            menuBar.add(editMenu);

            setJMenuBar(menuBar);
        }

        private void showTunnelDialog() {
            if (!session.getConnection().isConnected()) {
                JOptionPane.showMessageDialog(this,
                        "No active connection",
                        "Error",
                        JOptionPane.ERROR_MESSAGE);
                return;
            }

            TunnelDialog dialog = new TunnelDialog(this, session.getConnection());
            if (fontSize != null) fontSize.register(dialog);
            dialog.setVisible(true);
        }

        /**
         * Clone this session - creates a new SSH connection with same credentials
         */
        private void cloneSession() {
            if (session.getHost() == null) {
                JOptionPane.showMessageDialog(this,
                        "Cannot clone this session - connection info not available",
                        "Error",
                        JOptionPane.ERROR_MESSAGE);
                return;
            }

            final DetachedSessionFrame parentFrame = this;

            // Snapshot credentials + terminal/X11 settings on the EDT before the
            // worker starts (this window may be closed and wiped meanwhile)
            SessionSpec spec = SessionSpec.forClone(session);

            statusLabel.setText(" Cloning session...");

            openSession(parentFrame, spec, spec.username + "@" + spec.host + " (clone)", null,
                    tab -> {
                        if (owner != null && owner.shutDown) {
                            // JSSH was closed while the clone was in flight
                            tab.close();
                            return;
                        }
                        DetachedSessionFrame detachedFrame = new DetachedSessionFrame(owner, tab);
                        detachedFrame.setVisible(true);
                        statusLabel.setText(" " + session.getTitle());
                    },
                    error -> {
                        statusLabel.setText(" Clone failed");
                        JOptionPane.showMessageDialog(parentFrame,
                                "Clone failed: " + error,
                                "Error",
                                JOptionPane.ERROR_MESSAGE);
                    });
        }

        private void closeWindow() {
            int result = JOptionPane.showConfirmDialog(this,
                    "Close this session?",
                    "Confirm Close",
                    JOptionPane.YES_NO_OPTION);

            if (result == JOptionPane.YES_OPTION) {
                closeSilently();
            }
        }

        /** Close the session and this window without asking (also used by {@link MainFrame#shutdown()}). */
        void closeSilently() {
            if (sftpPanel != null) {
                sftpPanel.close();
            }
            session.close();
            if (owner != null) {
                owner.childWindows.remove(this);
                owner.fontSize.unregister(this);
            }
            dispose();
        }
    }
}
