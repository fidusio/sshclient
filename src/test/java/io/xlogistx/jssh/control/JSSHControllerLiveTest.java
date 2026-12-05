package io.xlogistx.jssh.control;

import io.xlogistx.jssh.ssh.SSHConnection;
import io.xlogistx.jssh.terminal.TerminalPanel;
import io.xlogistx.jssh.ui.MainFrame;
import org.apache.sshd.client.channel.ChannelShell;
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory;
import org.apache.sshd.server.Environment;
import org.apache.sshd.server.ExitCallback;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.channel.ChannelSession;
import org.apache.sshd.server.command.Command;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.zoxweb.shared.io.BytesArray;
import org.zoxweb.shared.session.SessionActionResult;
import org.zoxweb.shared.session.SessionInfo;
import org.zoxweb.shared.session.SessionListener;

import javax.swing.SwingUtilities;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link JSSHController} against a real SSH server running in this JVM
 * (loopback, MINA's own server): a real session, a shell that records what it
 * is sent, and SFTP onto a temporary folder. Headless - the session is wired
 * the way {@code MainFrame.attachShell} does it, without any window.
 */
public class JSSHControllerLiveTest {

    private static final char CR = (char) 13;
    private static final char LF = (char) 10;

    @TempDir
    static Path tmp;

    private static Path home;
    private static SshServer server;
    private static final ByteArrayOutputStream shellInput = new ByteArrayOutputStream();

    private static SSHConnection connection;
    private static MainFrame.SessionTab tab;
    private static final List<String> events = Collections.synchronizedList(new ArrayList<>());
    private static final SSHClientController controller = new JSSHController();

    /** A shell that only records the bytes typed into it. */
    private static final class RecordingShell implements Command {
        private InputStream in;
        private ExitCallback exit;

        @Override
        public void setInputStream(InputStream in) {
            this.in = in;
        }

        @Override
        public void setOutputStream(OutputStream out) {
        }

        @Override
        public void setErrorStream(OutputStream err) {
        }

        @Override
        public void setExitCallback(ExitCallback callback) {
            this.exit = callback;
        }

        @Override
        public void start(ChannelSession channel, Environment env) {
            Thread t = new Thread(() -> {
                byte[] buf = new byte[4096];
                try {
                    int n;
                    while ((n = in.read(buf)) >= 0) {
                        synchronized (shellInput) {
                            shellInput.write(buf, 0, n);
                        }
                    }
                } catch (IOException e) {
                    // channel closed
                }
                exit.onExit(0);
            }, "test-recording-shell");
            t.setDaemon(true);
            t.start();
        }

        @Override
        public void destroy(ChannelSession channel) {
        }
    }

    @BeforeAll
    static void start() throws Exception {
        System.setProperty("java.awt.headless", "true");
        JSSHController.reset();

        home = Files.createDirectory(tmp.resolve("home"));
        server = SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");
        server.setPort(0);
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider(tmp.resolve("hostkey")));
        server.setPasswordAuthenticator((user, password, session) -> true);
        server.setShellFactory(channel -> new RecordingShell());
        server.setSubsystemFactories(Collections.singletonList(new SftpSubsystemFactory()));
        server.setFileSystemFactory(new VirtualFileSystemFactory(home));
        server.start();

        connection = new SSHConnection();
        connection.setHostKeyVerifier((host, port, keyType, fingerprint, key) -> true);
        connection.connect("127.0.0.1", server.getPort(), 15_000);
        assertTrue(connection.authenticatePassword("tester", "secret".toCharArray(), 15_000));
        ChannelShell shell = connection.openShell("xterm", 80, 24);

        controller.addSessionListener(new SessionListener() {
            @Override
            public void sessionOpened(SessionInfo s) {
                events.add("opened " + s.sessionId());
            }

            @Override
            public void sessionClosed(SessionInfo s) {
                events.add("closed " + s.sessionId());
            }
        });

        SwingUtilities.invokeAndWait(() -> {
            TerminalPanel terminal = new TerminalPanel(80, 24);
            terminal.setOutputStream(shell.getInvertedIn());
            tab = new MainFrame.SessionTab(connection, terminal);
            tab.setTitle("tester@127.0.0.1");
            tab.setConnectionInfo("127.0.0.1", server.getPort(), "tester", null, null, null);
            JSSHController.observer().sessionOpened(tab);
        });
    }

    @AfterAll
    static void stop() throws Exception {
        if (tab != null) {
            SwingUtilities.invokeAndWait(() -> JSSHController.observer().sessionClosed(tab));
        }
        if (connection != null) {
            connection.close();
        }
        if (server != null) {
            server.stop(true);
        }
        JSSHController.reset();
    }

    private static SessionActionResult await(java.util.concurrent.Future<SessionActionResult> f) throws Exception {
        return f.get(20, TimeUnit.SECONDS);
    }

    private static String id() {
        return tab.getSessionId();
    }

    private static String typedSoFar() {
        synchronized (shellInput) {
            return new String(shellInput.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void waitForTyped(String expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!typedSoFar().contains(expected) && System.currentTimeMillis() < deadline) {
            Thread.sleep(25);
        }
        assertTrue(typedSoFar().contains(expected), "the shell received: [" + typedSoFar() + "]");
    }

    private static List<String> filesIn(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString()).sorted().collect(Collectors.toList());
        }
    }

    @Test
    void theSessionIsListedAndReported() {
        List<SessionInfo> open = controller.sessions();
        assertEquals(1, open.size());
        SessionInfo s = open.get(0);
        assertEquals(id(), s.sessionId());
        assertEquals("127.0.0.1", s.host());
        assertEquals(server.getPort(), s.port());
        assertEquals("tester", s.subject());
        assertEquals("tester@127.0.0.1", s.title());
        assertEquals(id(), controller.currentSession().sessionId());
        assertTrue(events.contains("opened " + id()));
    }

    @Test
    void statisticsCountTheLiveSessionAsConnected() {
        org.zoxweb.shared.util.NVGenericMap ssh =
                (org.zoxweb.shared.util.NVGenericMap) controller.statistics().getProperties().get("ssh");
        assertEquals(1, (int) ssh.getValue("sessions_open"));
        assertEquals(1, (int) ssh.getValue("sessions_connected"));
        org.zoxweb.shared.util.NVGenericMap session = (org.zoxweb.shared.util.NVGenericMap)
                ((org.zoxweb.shared.util.NVGenericMap) ssh.get("sessions")).get(id());
        assertEquals("127.0.0.1", session.getValue("host"));
        assertTrue((boolean) session.getValue("connected"));
    }

    @Test
    void runTypesEveryLineIntoTheShell() throws Exception {
        SessionActionResult r = await(controller.run(id(), "echo one" + CR + LF + "echo two"));
        assertTrue(r.success(), r.message());
        assertEquals(id(), r.sessionId());
        assertNull(r.error());
        waitForTyped("echo one" + LF + "echo two" + LF);
    }

    @Test
    void installTextCreatesFoldersStoresUnixLineBreaksAndLeavesNoTempFile() throws Exception {
        String script = "#!/bin/sh" + CR + LF + "echo hi" + CR + LF;
        SessionActionResult r = await(controller.install(id(), script, "~/scripts/tools/hi.sh", 0755));
        assertTrue(r.success(), r.message() + " " + r.error());

        Path file = home.resolve("scripts").resolve("tools").resolve("hi.sh");
        assertEquals("#!/bin/sh" + LF + "echo hi" + LF, new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        assertEquals(Collections.singletonList("hi.sh"), filesIn(file.getParent()));
    }

    @Test
    void installBytesIsExactRepeatableAndReplacesAnExistingFile() throws Exception {
        byte[] first = new byte[70_000];
        for (int i = 0; i < first.length; i++) {
            first[i] = (byte) (i * 31);
        }
        first[10] = 13;
        first[11] = 10; // a CRLF inside binary content must survive
        BytesArray content = new BytesArray(first);

        assertTrue(await(controller.install(id(), content, "bin/tool", 0755)).success());
        Path file = home.resolve("bin").resolve("tool");
        assertArrayEquals(first, Files.readAllBytes(file));

        // The same BytesArray again, to another path
        assertTrue(await(controller.install(id(), content, "bin/tool-copy", -1)).success());
        assertArrayEquals(first, Files.readAllBytes(home.resolve("bin").resolve("tool-copy")));

        // A new version over the first one
        byte[] second = "version two".getBytes(StandardCharsets.UTF_8);
        SessionActionResult r = await(controller.install(id(), new BytesArray(second), "bin/tool", 0755));
        assertTrue(r.success(), r.message() + " " + r.error());
        assertArrayEquals(second, Files.readAllBytes(file));
        assertEquals(List.of("tool", "tool-copy"), filesIn(file.getParent()));
    }

    @Test
    void installStreamIsWrittenAndClosed() throws Exception {
        byte[] data = "from a stream".getBytes(StandardCharsets.UTF_8);
        AtomicBoolean closed = new AtomicBoolean();
        InputStream in = new ByteArrayInputStream(data) {
            @Override
            public void close() throws IOException {
                closed.set(true);
                super.close();
            }
        };
        assertTrue(await(controller.install(id(), in, "stream.bin", 0644)).success());
        assertArrayEquals(data, Files.readAllBytes(home.resolve("stream.bin")));
        assertTrue(closed.get());
    }

    @Test
    void aBrokenUploadLeavesTheOldFileAndNoTempFile() throws Exception {
        Path dir = Files.createDirectories(home.resolve("keep"));
        Files.write(dir.resolve("data.bin"), "original".getBytes(StandardCharsets.UTF_8));

        InputStream failing = new InputStream() {
            private int sent;

            @Override
            public int read() throws IOException {
                if (sent++ < 1000) {
                    return 'x';
                }
                throw new IOException("source failed");
            }
        };
        SessionActionResult r = await(controller.install(id(), failing, "keep/data.bin", 0644));
        assertFalse(r.success());
        assertNotNull(r.error());
        assertTrue(r.message().contains("source failed"), r.message());
        assertEquals("original", new String(Files.readAllBytes(dir.resolve("data.bin")), StandardCharsets.UTF_8));
        assertEquals(Collections.singletonList("data.bin"), filesIn(dir));
    }

    @Test
    void theFolderChooserStartsInTheAskedFolderOrAtHome() throws Exception {
        Files.createDirectories(home.resolve("opt").resolve("tools"));
        Files.write(home.resolve("opt").resolve("a-file"), new byte[]{1});
        try (org.apache.sshd.sftp.client.SftpClient sftp = connection.openSftp()) {
            String homePath = sftp.canonicalPath(".");
            assertEquals(homePath, JSSHController.startDirectory(sftp, null));
            assertEquals(homePath, JSSHController.startDirectory(sftp, "  "));
            assertEquals(homePath, JSSHController.startDirectory(sftp, "~"));
            assertEquals(sftp.canonicalPath("opt/tools"), JSSHController.startDirectory(sftp, "opt/tools"));
            assertEquals(sftp.canonicalPath("opt/tools"), JSSHController.startDirectory(sftp, "~/opt/tools"));
            // not there, or a file: home
            assertEquals(homePath, JSSHController.startDirectory(sftp, "no/such/folder"));
            assertEquals(homePath, JSSHController.startDirectory(sftp, "opt/a-file"));
        }
    }

    @Test
    void badPathOrPermissionsFailCleanly() throws Exception {
        SessionActionResult r = await(controller.install(id(), "x", "folder/", 0755));
        assertFalse(r.success());
        assertTrue(r.message().contains("must name a file"), r.message());

        r = await(controller.install(id(), "x", "ok.sh", 99_999));
        assertFalse(r.success());
        assertTrue(r.message().contains("Invalid permissions"), r.message());
        assertFalse(Files.exists(home.resolve("ok.sh")));
    }
}
