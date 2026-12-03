package io.xlogistx.jssh;

import io.xlogistx.jssh.config.JSSHConst;
import io.xlogistx.jssh.control.JSSHController;
import io.xlogistx.jssh.control.SSHClientController;
import io.xlogistx.jssh.ui.MainFrame;
import javax.swing.*;

/**
 * Main entry point for JSSH - Java SSH Client.
 *
 * <p>{@link #main(String[])} runs JSSH as a standalone program. The static
 * {@code open}/{@code close} methods launch it from another application: the
 * JVM belongs to the host, so closing the JSSH window never exits it (see
 * {@link MainFrame#shutdown()}). There is one such window per JVM; every
 * {@code open} call shows it, creating it if it does not exist yet or was
 * closed, and brings it to the front. These methods may be called from any
 * thread and return immediately; the work happens on the Swing event thread.
 */
public class JSSHMain {

    // The window opened by open(...); only touched on the EDT
    private static MainFrame embeddedFrame;

    private static final SSHClientController CONTROLLER = new JSSHController();

    /** Show the JSSH window (create it if needed) without starting a connection. */
    public static void open() {
        SwingUtilities.invokeLater(JSSHMain::showEmbeddedFrame);
    }

    /**
     * Show the JSSH window and open the Connect dialog pre-filled with
     * {@code host} and {@code port}; the user supplies the credentials (or
     * changes anything else) and connects. The session opens as a new tab.
     *
     * @param port SSH port; values outside 1..65535 leave the dialog's default (22)
     */
    public static void open(String host, int port) {
        open(host, port, null);
    }

    /**
     * Same as {@link #open(String, int)} with the user name pre-filled too.
     *
     * @param user user name, or {@code null} to leave the dialog's default
     */
    public static void open(String host, int port, String user) {
        SwingUtilities.invokeLater(() -> showEmbeddedFrame().showConnectDialog(host, port, user));
    }

    /**
     * Close the window opened by {@code open} and all of its sessions, if it
     * is open. The JVM keeps running.
     */
    public static void close() {
        SwingUtilities.invokeLater(() -> {
            if (embeddedFrame != null) {
                embeddedFrame.shutdown();
                embeddedFrame = null;
            }
        });
    }

    /**
     * The controller a host application drives the embedded JSSH with: list
     * the open sessions, type a script into one, install a file on its server.
     * Also discoverable through {@link java.util.ServiceLoader}. It works on
     * the window opened by {@code open}; a standalone JSSH has none.
     */
    public static SSHClientController controller() {
        return CONTROLLER;
    }

    /**
     * Show the JSSH window and open a session for {@code spec} in it without
     * the Connect dialog (used by the controller's {@code connect}). Exactly
     * one of the callbacks runs, on the Swing event thread.
     */
    public static void connect(MainFrame.SessionSpec spec,
                               java.util.function.Consumer<MainFrame.SessionTab> onConnected,
                               java.util.function.Consumer<String> onFailed) {
        SwingUtilities.invokeLater(() -> {
            try {
                showEmbeddedFrame().connect(spec, onConnected, onFailed);
            } catch (RuntimeException e) {
                spec.wipe();
                onFailed.accept(e.getMessage() != null ? e.getMessage() : e.toString());
            }
        });
    }

    private static MainFrame showEmbeddedFrame() {
        if (embeddedFrame == null || embeddedFrame.isShutDown()) {
            embeddedFrame = new MainFrame(false);
            embeddedFrame.setSessionObserver(JSSHController.observer());
        }
        int state = embeddedFrame.getExtendedState();
        if ((state & java.awt.Frame.ICONIFIED) != 0) {
            embeddedFrame.setExtendedState(state & ~java.awt.Frame.ICONIFIED);
        }
        embeddedFrame.setVisible(true);
        embeddedFrame.toFront();
        return embeddedFrame;
    }


    public static void main(String[] args) {
        // Set system look and feel
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            // Fall back to default
        }
        
        // Parse command line arguments
        String host = null;
        String user = null;
        int port = JSSHConst.DEFAULT_SSH_PORT;
        
        try {
            for (int i = 0; i < args.length; i++) {
                if (args[i].equals("-h") || args[i].equals("--host")) {
                    if (i + 1 < args.length) host = args[++i];
                } else if (args[i].equals("-u") || args[i].equals("--user")) {
                    if (i + 1 < args.length) user = args[++i];
                } else if (args[i].equals("-p") || args[i].equals("--port")) {
                    if (i + 1 < args.length) port = Integer.parseInt(args[++i]);
                } else if (args[i].contains("@")) {
                    // user@host format - use the last '@' so usernames containing '@' still work
                    int at = args[i].lastIndexOf('@');
                    if (at > 0) {
                        user = args[i].substring(0, at);
                    }
                    host = args[i].substring(at + 1);
                    int colon = host.indexOf(':');
                    // A single colon separates host:port; multiple colons mean a bare IPv6 address
                    if (colon >= 0 && colon == host.lastIndexOf(':')) {
                        port = Integer.parseInt(host.substring(colon + 1));
                        host = host.substring(0, colon);
                    }
                }
            }
            if (port < 1 || port > 65535) {
                throw new NumberFormatException("port out of range: " + port);
            }
        } catch (NumberFormatException e) {
            System.err.println("Invalid port (" + e.getMessage() + ")");
            System.err.println("Usage: jssh [-h host] [-p port] [-u user] [user@host[:port]]");
            System.exit(1);
        }
        
        final String finalHost = host;
        final String finalUser = user;
        final int finalPort = port;
        
        // Start GUI on EDT
        SwingUtilities.invokeLater(() -> {
            // Standalone: JSSH owns the JVM, closing the main window exits it
            MainFrame frame = new MainFrame(true);
            frame.setVisible(true);
            
            // If host was provided, open connection dialog
            if (finalHost != null) {
                frame.quickConnect(finalHost, finalPort, finalUser);
            }
        });
    }
}
