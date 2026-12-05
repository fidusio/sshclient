package io.xlogistx.jssh.control;

import org.zoxweb.shared.io.BytesArray;
import org.zoxweb.shared.session.SessionActionResult;
import org.zoxweb.shared.session.SessionInfo;
import org.zoxweb.shared.session.SessionListener;
import org.zoxweb.shared.data.VMInfo;

import java.io.InputStream;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Lets a host application drive JSSH when JSSH is embedded in it: open the
 * window, see the open sessions, type a script into a session, or install a
 * file on the server a session is connected to.
 *
 * <p>The host owns the scripts; JSSH stores none. Get the controller from
 * {@code JSSHMain.controller()} or through {@link java.util.ServiceLoader}.
 * It is not available to a standalone JSSH.
 *
 * <p>Every method may be called from any thread and returns immediately.
 * {@code connect}, {@code run} and {@code install} report through a future that always
 * completes with a {@link SessionActionResult} - success or failure, never an
 * exception - once the work is done. Each call addresses one session; to reach
 * several, call once per session id.
 */
public interface SSHClientController {

    /** Show the JSSH window, creating it if needed. */
    void open();

    /**
     * Show the JSSH window and the Connect dialog pre-filled; the user supplies
     * the credentials and connects.
     *
     * @param port    SSH port; outside 1..65535 leaves the dialog's default (22)
     * @param subject login name to pre-fill, or {@code null}
     */
    void open(String host, int port, String subject);

    /**
     * Show the JSSH window and log in with a password, without the Connect
     * dialog. The session opens as a new tab with the default terminal
     * settings. JSSH still asks the user about an unknown or changed server
     * key. A failed login is reported in the result only; JSSH shows no error
     * box.
     *
     * <p>On success the result's {@code sessionId()} is the new session, which
     * is already in {@link #sessions()}. On failure it is {@code null}.
     *
     * @param port     SSH port; outside 1..65535 means 22
     * @param subject  login name, required
     * @param password copied before this method returns, so the caller can
     *                 wipe its array straight away
     */
    CompletableFuture<SessionActionResult> connect(String host, int port, String subject, char[] password);

    /**
     * Same as {@link #connect(String, int, String, char[])} but logs in with a
     * private key the host application holds, instead of a password. The
     * server must already have the matching public key.
     *
     * @param privateKey the content of a private key file (OpenSSH or PEM),
     *                   copied before this method returns; JSSH keeps its copy
     *                   in memory until the session closes, then wipes it
     * @param passphrase the key's passphrase, or {@code null} or empty for a
     *                   key that is not encrypted
     */
    CompletableFuture<SessionActionResult> connect(String host, int port, String subject,
                                                   BytesArray privateKey, char[] passphrase);

    /** Close every session and the JSSH window. The JVM keeps running. */
    void close();

    /** @return the sessions open right now, oldest first */
    List<SessionInfo> sessions();

    /**
     * @return the session the user last looked at (or the only open one), or
     * {@code null} if that cannot be told
     */
    SessionInfo currentSession();

    /**
     * Be told when sessions open and close. A session closes when its tab or
     * window is closed or its connection drops. Listeners are called on the
     * Swing event thread and must return quickly.
     */
    void addSessionListener(SessionListener listener);

    void removeSessionListener(SessionListener listener);

    /**
     * Type {@code script} into the session's terminal as if the user had typed
     * it: each line is followed by Enter, so each line runs. The command and
     * its output appear in the terminal; they are not returned. Success means
     * the text was sent, not that the commands succeeded.
     *
     * @param script one command or several lines
     */
    CompletableFuture<SessionActionResult> run(String sessionId, String script);

    /**
     * Write {@code text} as a file on the server the session is connected to.
     * The text is stored as UTF-8; on a non-Windows server its line breaks are
     * stored as LF, so a script kept with Windows line breaks still runs.
     *
     * @param remotePath  file to create or replace; a path that does not start
     *                    with {@code /} is relative to the login's home folder.
     *                    Missing parent folders are created.
     * @param permissions POSIX mode such as {@code 0755}; negative leaves the
     *                    server's default
     */
    CompletableFuture<SessionActionResult> install(String sessionId, String text,
                                                   String remotePath, int permissions);

    /**
     * Write {@code content} as a file on the server, byte for byte. The same
     * {@code BytesArray} can be installed on any number of sessions; it is read,
     * never copied or changed.
     *
     * @see #install(String, String, String, int)
     */
    CompletableFuture<SessionActionResult> install(String sessionId, BytesArray content,
                                                   String remotePath, int permissions);

    /**
     * Write everything {@code content} delivers as a file on the server, byte
     * for byte, without holding it in memory. The stream is read once and
     * always closed, also on failure.
     *
     * @see #install(String, String, String, int)
     */
    CompletableFuture<SessionActionResult> install(String sessionId, InputStream content,
                                                   String remotePath, int permissions);

    /**
     * Let the user pick a folder on the server the session is connected to:
     * JSSH's remote folder dialog (the one of its SFTP browser) opens, modal,
     * over {@code owner}. It lists folder names only, on the session's own
     * connection, and nothing is created or changed on the server.
     *
     * <p>Unlike the other calls, the future carries a value: the absolute
     * path of the folder picked, or {@code null} if the user cancelled. It
     * completes exceptionally (with the reason as the message) if there is no
     * such session, it is not connected or its SFTP channel does not open.
     *
     * @param startPath folder shown first; {@code null}, blank or one that
     *                  does not exist means the login's home folder
     * @param owner     window the dialog belongs to (the host's own, so the
     *                  dialog shows over it); {@code null} means the JSSH
     *                  window of the session
     */
    CompletableFuture<String> chooseDirectory(String sessionId, String startPath, java.awt.Window owner);

    /**
     * The figures of JSSH's Help &gt; Statistics window as raw values, read at
     * the moment of the call. Read-only; a fresh map every time. Unlike the
     * other calls this one answers directly, and does not need the JSSH
     * window to be open.
     *
     * <p>Everything is carried by one zoxweb-core {@link VMInfo}. Its own
     * fields hold the core count and the memory figures in bytes
     * ({@code getCoreCount()}, {@code getUsedMemory()},
     * {@code getFreeMemory()}, {@code getTotalMemory()},
     * {@code getMaxMemory()}, {@code getTimeStamp()}). The rest is in its
     * properties map, {@code getProperties()}:
     * <ul>
     * <li>{@code cpu_load} (0..1 of all cores, negative when unknown),
     * {@code cores_in_use}, {@code thread_count}, {@code uptime_millis}</li>
     * <li>{@code task-processor} and {@code task-scheduler}: nested maps with
     * the queues of zoxweb-core's default task processor and scheduler</li>
     * <li>{@code ssh}: a nested map with {@code sessions_open},
     * {@code sessions_connected}, and {@code sessions}, a map with one entry
     * per session id holding its {@code host}, {@code port}, {@code subject},
     * {@code title} and {@code connected}</li>
     * </ul>
     * All but {@code ssh} are the whole JVM's, the host application included.
     */
    VMInfo statistics();
}
