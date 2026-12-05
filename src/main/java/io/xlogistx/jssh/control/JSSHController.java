package io.xlogistx.jssh.control;

import io.xlogistx.jssh.JSSHMain;
import io.xlogistx.jssh.config.JSSHConst;
import io.xlogistx.jssh.sftp.SFTPPanel;
import io.xlogistx.jssh.ssh.SSHConnection;
import io.xlogistx.jssh.terminal.TerminalPanel;
import io.xlogistx.jssh.ui.MainFrame;
import io.xlogistx.jssh.ui.SessionObserver;
import org.apache.sshd.sftp.client.SftpClient;
import org.zoxweb.shared.io.BytesArray;
import org.zoxweb.shared.session.SessionActionResult;
import org.zoxweb.shared.session.SessionInfo;
import org.zoxweb.shared.session.SessionListener;
import org.zoxweb.server.util.AppStatistics;
import org.zoxweb.shared.data.VMInfo;
import org.zoxweb.shared.util.NVBoolean;
import org.zoxweb.shared.util.NVGenericMap;
import org.zoxweb.shared.util.NVInt;
import io.xlogistx.jssh.ui.JSSHStatistics;

import javax.swing.SwingUtilities;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * JSSH's {@link SSHClientController}. All instances share one state (the
 * embedded JSSH window is one per JVM), so the instance from
 * {@code JSSHMain.controller()} and one created by {@link java.util.ServiceLoader}
 * are interchangeable.
 *
 * <p>The session table is fed by the embedded {@link MainFrame} through
 * {@link #observer()} on the Swing event thread and read from any thread.
 * Scripts are written to the shell and files uploaded on the shared task
 * processor, never on the Swing event thread.
 */
public final class JSSHController implements SSHClientController {

    /** An open session: what the host sees, and the tab it stands for. */
    private static final class Entry {
        final SessionInfo info;
        final MainFrame.SessionTab tab; // null only in tests

        Entry(SessionInfo info, MainFrame.SessionTab tab) {
            this.info = info;
            this.tab = tab;
        }
    }

    private static final Map<String, Entry> SESSIONS = Collections.synchronizedMap(new LinkedHashMap<>());
    private static final CopyOnWriteArrayList<SessionListener> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile String currentId;

    private static final SessionObserver OBSERVER = new SessionObserver() {
        @Override
        public void sessionOpened(MainFrame.SessionTab tab) {
            register(new Info(tab.getSessionId(), tab.getHost(), tab.getPort(), tab.getUsername(), tab.getTitle()),
                    tab);
        }

        @Override
        public void sessionClosed(MainFrame.SessionTab tab) {
            unregister(tab.getSessionId());
        }

        @Override
        public void sessionCurrent(MainFrame.SessionTab tab) {
            markCurrent(tab != null ? tab.getSessionId() : null);
        }
    };

    /** Required by {@link java.util.ServiceLoader}; prefer {@code JSSHMain.controller()}. */
    public JSSHController() {
    }

    /** The feed the embedded {@link MainFrame} reports its sessions to (set by {@code JSSHMain}). */
    public static SessionObserver observer() {
        return OBSERVER;
    }

    // ── session table ───────────────────────────────────────────────────

    static void register(SessionInfo info, MainFrame.SessionTab tab) {
        if (SESSIONS.putIfAbsent(info.sessionId(), new Entry(info, tab)) != null) {
            return;
        }
        for (SessionListener l : LISTENERS) {
            try {
                l.sessionOpened(info);
            } catch (RuntimeException e) {
                // a host listener must not break JSSH
            }
        }
    }

    static void unregister(String sessionId) {
        Entry entry = SESSIONS.remove(sessionId);
        if (entry == null) {
            return;
        }
        if (sessionId.equals(currentId)) {
            currentId = null;
        }
        for (SessionListener l : LISTENERS) {
            try {
                l.sessionClosed(entry.info);
            } catch (RuntimeException e) {
                // a host listener must not break JSSH
            }
        }
    }

    static void markCurrent(String sessionId) {
        currentId = sessionId;
    }

    /** Forget everything (tests only). */
    static void reset() {
        SESSIONS.clear();
        LISTENERS.clear();
        currentId = null;
    }

    // ── SSHClientController ─────────────────────────────────────────────

    @Override
    public void open() {
        JSSHMain.open();
    }

    @Override
    public void open(String host, int port, String subject) {
        JSSHMain.open(host, port, subject);
    }

    @Override
    public CompletableFuture<SessionActionResult> connect(String host, int port, String subject, char[] password) {
        String problem = checkEndpoint(host, subject);
        if (problem == null && password == null) {
            problem = "No password was given";
        }
        if (problem != null) {
            return failed(problem);
        }
        // The spec copies the password here, on the caller's thread
        return connect(MainFrame.SessionSpec.withPassword(host.trim(), portOrDefault(port), subject.trim(), password));
    }

    @Override
    public CompletableFuture<SessionActionResult> connect(String host, int port, String subject,
                                                          BytesArray privateKey, char[] passphrase) {
        String problem = checkEndpoint(host, subject);
        if (problem == null && (privateKey == null || privateKey.length == 0)) {
            problem = "No private key was given";
        }
        if (problem != null) {
            return failed(problem);
        }
        // Our own copy: it is wiped when the session closes, and the host's
        // BytesArray must never be touched
        byte[] key;
        try (InputStream in = privateKey.toInputStream()) {
            key = in.readAllBytes();
        } catch (IOException | RuntimeException e) {
            return failed("The private key could not be read: " + describe(e));
        }
        try {
            return connect(MainFrame.SessionSpec.withKeyContent(host.trim(), portOrDefault(port), subject.trim(),
                    key, passphrase));
        } finally {
            java.util.Arrays.fill(key, (byte) 0); // the spec has its own copy
        }
    }

    private static CompletableFuture<SessionActionResult> connect(MainFrame.SessionSpec spec) {
        CompletableFuture<SessionActionResult> result = new CompletableFuture<>();
        JSSHMain.connect(spec,
                tab -> result.complete(Result.success(tab.getSessionId(), "Connected to " + tab.getTitle())),
                error -> result.complete(Result.failure(null, "Login failed: " + error, null)));
        return result;
    }

    static String checkEndpoint(String host, String subject) {
        if (host == null || host.trim().isEmpty()) {
            return "No host was given";
        }
        if (subject == null || subject.trim().isEmpty()) {
            return "No user name was given";
        }
        return null;
    }

    static int portOrDefault(int port) {
        return port >= 1 && port <= 65535 ? port : JSSHConst.DEFAULT_SSH_PORT;
    }

    private static CompletableFuture<SessionActionResult> failed(String message) {
        return CompletableFuture.completedFuture(Result.failure(null, message, null));
    }

    @Override
    public void close() {
        JSSHMain.close();
    }

    @Override
    public List<SessionInfo> sessions() {
        List<SessionInfo> list = new ArrayList<>();
        synchronized (SESSIONS) {
            for (Entry e : SESSIONS.values()) {
                list.add(e.info);
            }
        }
        return list;
    }

    @Override
    public SessionInfo currentSession() {
        synchronized (SESSIONS) {
            String id = currentId;
            Entry entry = id != null ? SESSIONS.get(id) : null;
            if (entry == null && SESSIONS.size() == 1) {
                // Nothing else it could be
                entry = SESSIONS.values().iterator().next();
            }
            return entry != null ? entry.info : null;
        }
    }

    @Override
    public void addSessionListener(SessionListener listener) {
        if (listener != null) {
            LISTENERS.addIfAbsent(listener);
        }
    }

    @Override
    public void removeSessionListener(SessionListener listener) {
        LISTENERS.remove(listener);
    }

    @Override
    public CompletableFuture<SessionActionResult> run(String sessionId, String script) {
        CompletableFuture<SessionActionResult> result = new CompletableFuture<>();
        if (script == null || script.trim().isEmpty()) {
            result.complete(Result.failure(sessionId, "Nothing to run: the script is empty", null));
            return result;
        }
        // The terminal belongs to the Swing thread; the write itself can wait
        // on the server, so it runs in the background
        SwingUtilities.invokeLater(() -> {
            try {
                Entry entry = SESSIONS.get(sessionId);
                if (entry == null || entry.tab == null) {
                    result.complete(noSuchSession(sessionId));
                    return;
                }
                MainFrame.SessionTab tab = entry.tab;
                TerminalPanel terminal = tab.getTerminal();
                OutputStream shell = tab.getConnection().isConnected() ? terminal.beginRemoteInput() : null;
                if (shell == null) {
                    result.complete(Result.failure(sessionId, "The session is not connected", null));
                    return;
                }
                byte[] keys = terminal.encodeScript(script);
                String title = entry.info.title();
                inBackground(result, sessionId, () -> {
                    shell.write(keys);
                    shell.flush();
                    return Result.success(sessionId, "Sent to " + title);
                });
            } catch (RuntimeException e) {
                result.complete(Result.failure(sessionId, describe(e), e));
            }
        });
        return result;
    }

    @Override
    public CompletableFuture<SessionActionResult> install(String sessionId, String text,
                                                          String remotePath, int permissions) {
        return install(sessionId, remotePath, permissions, text == null ? null : conn -> {
            // CR is what a Windows OpenSSH server is detected by (see SSHConnection.detectHostLineEnding)
            boolean windows = conn != null && conn.getHostLineEnding() == TerminalPanel.LineEnding.CR;
            String stored = windows ? text : RemoteInstall.toUnixLineBreaks(text);
            return new ByteArrayInputStream(stored.getBytes(StandardCharsets.UTF_8));
        });
    }

    @Override
    public CompletableFuture<SessionActionResult> install(String sessionId, BytesArray content,
                                                          String remotePath, int permissions) {
        return install(sessionId, remotePath, permissions, content == null ? null : conn -> content.toInputStream());
    }

    @Override
    public CompletableFuture<SessionActionResult> install(String sessionId, InputStream content,
                                                          String remotePath, int permissions) {
        return install(sessionId, remotePath, permissions, content == null ? null : conn -> content);
    }

    @Override
    public VMInfo statistics() {
        List<Entry> open;
        synchronized (SESSIONS) {
            open = new ArrayList<>(SESSIONS.values());
        }
        NVGenericMap sessions = new NVGenericMap("sessions");
        int connected = 0;
        for (Entry e : open) {
            boolean up = e.tab != null && e.tab.getConnection() != null && e.tab.getConnection().isConnected();
            if (up) {
                connected++;
            }
            NVGenericMap session = new NVGenericMap(e.info.sessionId());
            session.add("host", e.info.host());
            session.add(new NVInt("port", e.info.port()));
            session.add("subject", e.info.subject());
            session.add("title", e.info.title());
            session.add(new NVBoolean("connected", up));
            sessions.add(session);
        }
        // Everything rides on the one VMInfo: its fields, plus its properties
        VMInfo info = AppStatistics.runtime();
        JSSHStatistics.addSessionCounts(info, open.size(), connected).add(sessions);
        return info;
    }

    @Override
    public CompletableFuture<String> chooseDirectory(String sessionId, String startPath, java.awt.Window owner) {
        CompletableFuture<String> result = new CompletableFuture<>();
        // Opening the SFTP channel talks to the server: not on the Swing thread
        SSHConnection.runInBackground(() -> {
            SftpClient sftp = null;
            try {
                Entry entry = SESSIONS.get(sessionId);
                SSHConnection connection = entry != null && entry.tab != null ? entry.tab.getConnection() : null;
                if (connection == null) {
                    throw new IOException("No open session with id '" + sessionId + "'");
                }
                if (!connection.isConnected()) {
                    throw new IOException("The session is not connected");
                }
                sftp = connection.openSftp();
                String start = startDirectory(sftp, startPath);
                SftpClient client = sftp;
                MainFrame.SessionTab tab = entry.tab;
                SwingUtilities.invokeLater(() -> {
                    try {
                        java.awt.Window over = owner != null ? owner
                                : SwingUtilities.getWindowAncestor(tab.getTerminal());
                        SFTPPanel.RemoteDirChooser chooser = new SFTPPanel.RemoteDirChooser(over, client, start);
                        SFTPPanel.matchTextSize(over, chooser);
                        chooser.setVisible(true); // modal: returns when the user is done
                        result.complete(chooser.getSelectedPath());
                    } catch (RuntimeException e) {
                        result.completeExceptionally(new IOException(describe(e), e));
                    } finally {
                        closeInBackground(client);
                    }
                });
            } catch (Throwable t) {
                closeQuietly(sftp);
                result.completeExceptionally(t instanceof IOException ? t : new IOException(describe(t), t));
            }
        }, "jssh-control");
        return result;
    }

    /**
     * The absolute folder a chooser starts in: {@code startPath} if it is a
     * folder on the server, otherwise the login's home folder.
     */
    static String startDirectory(SftpClient sftp, String startPath) throws IOException {
        String wanted = startPath != null ? startPath.trim() : "";
        while (wanted.startsWith("~/")) {
            wanted = wanted.substring(2);
        }
        if (!wanted.isEmpty() && !wanted.equals("~")) {
            try {
                String path = sftp.canonicalPath(wanted);
                if (sftp.stat(path).isDirectory()) {
                    return path;
                }
            } catch (IOException missing) {
                // fall back to the home folder
            }
        }
        return sftp.canonicalPath(".");
    }

    private static void closeInBackground(SftpClient sftp) {
        SSHConnection.runInBackground(() -> closeQuietly(sftp), "jssh-control");
    }

    private static void closeQuietly(SftpClient sftp) {
        if (sftp != null) {
            try {
                sftp.close();
            } catch (IOException | RuntimeException ignored) {
                // the connection is gone
            }
        }
    }

    // ── internals ───────────────────────────────────────────────────────

    /** Where an install's bytes come from, once the connection is known. */
    private interface Source {
        InputStream open(SSHConnection connection) throws IOException;
    }

    private CompletableFuture<SessionActionResult> install(String sessionId, String remotePath,
                                                           int permissions, Source source) {
        CompletableFuture<SessionActionResult> result = new CompletableFuture<>();
        if (source == null) {
            result.complete(Result.failure(sessionId, "Nothing to install: no content was given", null));
            return result;
        }
        inBackground(result, sessionId, () -> {
            Entry entry = SESSIONS.get(sessionId);
            SSHConnection connection = entry != null && entry.tab != null ? entry.tab.getConnection() : null;
            // Opened first so a caller's stream is closed whatever happens next
            try (InputStream content = source.open(connection)) {
                if (connection == null) {
                    return noSuchSession(sessionId);
                }
                if (!connection.isConnected()) {
                    return Result.failure(sessionId, "The session is not connected", null);
                }
                String path = RemoteInstall.normalizePath(remotePath);
                RemoteInstall.checkPermissions(permissions);
                long bytes;
                try (SftpClient sftp = connection.openSftp()) {
                    bytes = RemoteInstall.install(sftp, content, path, permissions);
                }
                return Result.success(sessionId, "Installed " + path + " (" + bytes + " bytes) on " + entry.info.host());
            }
        });
        return result;
    }

    /**
     * Run {@code work} on the shared task processor and complete {@code result}
     * with what it returns, or with a failure if it throws.
     */
    private static void inBackground(CompletableFuture<SessionActionResult> result, String sessionId,
                                     Callable<SessionActionResult> work) {
        SSHConnection.runInBackground(() -> {
            try {
                result.complete(work.call());
            } catch (Throwable t) {
                result.complete(Result.failure(sessionId, describe(t), t));
            }
        }, "jssh-control");
    }

    private static SessionActionResult noSuchSession(String sessionId) {
        return Result.failure(sessionId, "No open session with id '" + sessionId + "'", null);
    }

    private static String describe(Throwable t) {
        return t.getMessage() != null ? t.getMessage() : t.toString();
    }

    /** Snapshot of a session as the host sees it. */
    static final class Info implements SessionInfo {
        private final String sessionId;
        private final String host;
        private final int port;
        private final String subject;
        private final String title;

        Info(String sessionId, String host, int port, String subject, String title) {
            this.sessionId = sessionId;
            this.host = host;
            this.port = port;
            this.subject = subject;
            this.title = title;
        }

        @Override
        public String sessionId() {
            return sessionId;
        }

        @Override
        public String host() {
            return host;
        }

        @Override
        public int port() {
            return port;
        }

        @Override
        public String subject() {
            return subject;
        }

        @Override
        public String title() {
            return title;
        }

        @Override
        public String toString() {
            return sessionId + " " + subject + "@" + host + ":" + port;
        }
    }

    /** Outcome of a run or install. */
    static final class Result implements SessionActionResult {
        private final String sessionId;
        private final boolean success;
        private final String message;
        private final Throwable error;

        private Result(String sessionId, boolean success, String message, Throwable error) {
            this.sessionId = sessionId;
            this.success = success;
            this.message = message;
            this.error = error;
        }

        static Result success(String sessionId, String message) {
            return new Result(sessionId, true, message, null);
        }

        static Result failure(String sessionId, String message, Throwable error) {
            return new Result(sessionId, false, message, error);
        }

        @Override
        public String sessionId() {
            return sessionId;
        }

        @Override
        public boolean success() {
            return success;
        }

        @Override
        public String message() {
            return message;
        }

        @Override
        public Throwable error() {
            return error;
        }

        @Override
        public String toString() {
            return (success ? "OK " : "FAILED ") + sessionId + ": " + message;
        }
    }
}
