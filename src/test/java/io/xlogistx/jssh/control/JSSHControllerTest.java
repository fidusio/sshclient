package io.xlogistx.jssh.control;

import io.xlogistx.jssh.JSSHMain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.zoxweb.shared.io.BytesArray;
import org.zoxweb.shared.session.SessionActionResult;
import org.zoxweb.shared.session.SessionInfo;
import org.zoxweb.shared.session.SessionListener;
import org.zoxweb.shared.data.VMInfo;
import org.zoxweb.shared.util.NVGenericMap;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link JSSHController} without a connection: the session table, the
 * listeners, how it is obtained, and that every request on a missing session
 * ends in a failure result rather than an exception or a hanging future.
 */
public class JSSHControllerTest {

    private final SSHClientController controller = new JSSHController();

    @BeforeAll
    static void headless() {
        System.setProperty("java.awt.headless", "true");
    }

    @BeforeEach
    @AfterEach
    void reset() {
        JSSHController.reset();
    }

    private static SessionInfo info(String id, String host) {
        return new JSSHController.Info(id, host, 22, "root", "root@" + host);
    }

    private static SessionActionResult await(java.util.concurrent.Future<SessionActionResult> f) throws Exception {
        return f.get(10, TimeUnit.SECONDS);
    }

    @Test
    void sessionsAreListedOldestFirstAndReportedToListeners() {
        List<String> events = new ArrayList<>();
        SessionListener listener = new SessionListener() {
            @Override
            public void sessionOpened(SessionInfo s) {
                events.add("opened " + s.sessionId());
            }

            @Override
            public void sessionClosed(SessionInfo s) {
                events.add("closed " + s.sessionId());
            }
        };
        controller.addSessionListener(listener);
        controller.addSessionListener(listener); // adding twice still reports once

        JSSHController.register(info("s1", "web01"), null);
        JSSHController.register(info("s2", "db01"), null);
        JSSHController.register(info("s1", "web01"), null); // a repeat is ignored

        List<SessionInfo> open = controller.sessions();
        assertEquals(2, open.size());
        assertEquals("s1", open.get(0).sessionId());
        assertEquals("web01", open.get(0).host());
        assertEquals(22, open.get(0).port());
        assertEquals("root", open.get(0).subject());
        assertEquals("db01", open.get(1).host());

        JSSHController.unregister("s1");
        JSSHController.unregister("s1"); // closing twice reports once
        assertEquals(1, controller.sessions().size());
        assertEquals(List.of("opened s1", "opened s2", "closed s1"), events);

        controller.removeSessionListener(listener);
        JSSHController.unregister("s2");
        assertEquals(3, events.size(), "a removed listener hears nothing more");
    }

    @Test
    void aSeparateControllerInstanceSeesTheSameSessions() {
        JSSHController.register(info("s1", "web01"), null);
        assertEquals(1, new JSSHController().sessions().size());
        assertEquals(1, JSSHMain.controller().sessions().size());
    }

    @Test
    void currentSessionIsTheOneLastLookedAtOrTheOnlyOne() {
        assertNull(controller.currentSession(), "no sessions");

        JSSHController.register(info("s1", "web01"), null);
        assertEquals("s1", controller.currentSession().sessionId(), "the only one");

        JSSHController.register(info("s2", "db01"), null);
        assertNull(controller.currentSession(), "two open and none looked at: cannot tell");

        JSSHController.markCurrent("s2");
        assertEquals("s2", controller.currentSession().sessionId());

        JSSHController.unregister("s2");
        assertEquals("s1", controller.currentSession().sessionId(), "the current one closed; one is left");

        JSSHController.markCurrent(null);
        assertEquals("s1", controller.currentSession().sessionId());
    }

    @Test
    void aFailingListenerDoesNotStopTheOthers() {
        List<String> heard = new ArrayList<>();
        controller.addSessionListener(new SessionListener() {
            @Override
            public void sessionOpened(SessionInfo s) {
                throw new IllegalStateException("host bug");
            }

            @Override
            public void sessionClosed(SessionInfo s) {
                throw new IllegalStateException("host bug");
            }
        });
        controller.addSessionListener(new SessionListener() {
            @Override
            public void sessionOpened(SessionInfo s) {
                heard.add("opened");
            }

            @Override
            public void sessionClosed(SessionInfo s) {
                heard.add("closed");
            }
        });
        JSSHController.register(info("s1", "web01"), null);
        JSSHController.unregister("s1");
        assertEquals(List.of("opened", "closed"), heard);
    }

    @Test
    void runOnAMissingSessionFails() throws Exception {
        SessionActionResult r = await(controller.run("nope", "df -h"));
        assertFalse(r.success());
        assertEquals("nope", r.sessionId());
        assertTrue(r.message().contains("nope"), r.message());

        assertFalse(await(controller.run(null, "df -h")).success());
    }

    @Test
    void choosingAFolderOnAMissingSessionFailsWithTheReason() {
        for (String id : new String[]{"nope", null}) {
            java.util.concurrent.ExecutionException e = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> controller.chooseDirectory(id, null, null).get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(e.getCause() instanceof IOException, String.valueOf(e.getCause()));
            assertTrue(e.getCause().getMessage().contains("No open session"), e.getCause().getMessage());
        }
    }

    @Test
    void runWithNothingToSendFails() throws Exception {
        JSSHController.register(info("s1", "web01"), null);
        assertFalse(await(controller.run("s1", null)).success());
        assertFalse(await(controller.run("s1", "   ")).success());
    }

    @Test
    void installOnAMissingSessionFailsAndStillClosesTheStream() throws Exception {
        AtomicBoolean closed = new AtomicBoolean();
        InputStream content = new ByteArrayInputStream(new byte[]{1, 2, 3}) {
            @Override
            public void close() throws IOException {
                closed.set(true);
                super.close();
            }
        };
        SessionActionResult r = await(controller.install("nope", content, "x.bin", 0644));
        assertFalse(r.success());
        assertTrue(closed.get(), "the caller's stream is always closed");

        assertFalse(await(controller.install("nope", "echo hi", "x.sh", 0755)).success());
        assertFalse(await(controller.install("nope", new BytesArray(new byte[]{1}), "x.bin", 0644)).success());
    }

    @Test
    void installWithoutContentFails() throws Exception {
        assertFalse(await(controller.install("s1", (String) null, "x.sh", 0755)).success());
        assertFalse(await(controller.install("s1", (BytesArray) null, "x.bin", 0755)).success());
        assertFalse(await(controller.install("s1", (InputStream) null, "x.bin", 0755)).success());
    }

    @Test
    void connectWithoutWhatItNeedsFailsBeforeAnyWindowOpens() throws Exception {
        char[] pw = "secret".toCharArray();
        BytesArray key = new BytesArray(new byte[]{1, 2, 3});

        SessionActionResult r = await(controller.connect(null, 22, "root", pw));
        assertFalse(r.success());
        assertNull(r.sessionId());
        assertTrue(r.message().contains("host"), r.message());

        r = await(controller.connect("web01", 22, "  ", pw));
        assertFalse(r.success());
        assertTrue(r.message().contains("user name"), r.message());

        r = await(controller.connect("web01", 22, "root", (char[]) null));
        assertFalse(r.success());
        assertTrue(r.message().contains("password"), r.message());

        r = await(controller.connect("web01", 22, "root", (BytesArray) null, null));
        assertFalse(r.success());
        assertTrue(r.message().contains("private key"), r.message());

        assertFalse(await(controller.connect("web01", 22, "root", BytesArray.EMPTY, null)).success());
        assertFalse(await(controller.connect(" ", 22, "root", key, null)).success());
        assertFalse(await(controller.connect("web01", 22, null, key, null)).success());

        assertArrayEquals("secret".toCharArray(), pw, "the caller's password is never wiped by JSSH");
        assertTrue(controller.sessions().isEmpty());
    }

    @Test
    void aPortOutOfRangeMeansTheDefault() {
        assertEquals(22, JSSHController.portOrDefault(0));
        assertEquals(22, JSSHController.portOrDefault(-1));
        assertEquals(22, JSSHController.portOrDefault(70_000));
        assertEquals(2222, JSSHController.portOrDefault(2222));
    }

    @Test
    void statisticsCarryTheRuntimeFiguresAndTheOpenSessions() {
        JSSHController.register(info("s1", "web01"), null);
        JSSHController.register(info("s2", "db01"), null);

        VMInfo info = controller.statistics();
        assertEquals(Runtime.getRuntime().availableProcessors(), info.getCoreCount());
        assertTrue(info.getUsedMemory() > 0);
        assertTrue(info.getMaxMemory() >= info.getUsedMemory());
        assertNotNull(info.getTimeStamp());

        // Everything else is in the VMInfo's own properties
        NVGenericMap stats = info.getProperties();
        assertTrue((int) stats.getValue("thread_count") > 0);
        assertNotNull(stats.get("cpu_load"));
        assertNotNull(stats.get("cores_in_use"));
        assertNotNull(stats.get("uptime_millis"));

        NVGenericMap tasks = (NVGenericMap) stats.get("task-processor");
        assertNotNull(tasks.get("tasks_pending"));
        assertNotNull(tasks.get("workers_capacity"));
        assertNotNull(((NVGenericMap) stats.get("task-scheduler")).get("pending_tasks"));

        NVGenericMap ssh = (NVGenericMap) stats.get("ssh");
        assertEquals(2, (int) ssh.getValue("sessions_open"));
        assertEquals(0, (int) ssh.getValue("sessions_connected"), "these two have no connection");
        NVGenericMap sessions = (NVGenericMap) ssh.get("sessions");
        assertEquals(2, sessions.values().length);
        NVGenericMap s2 = (NVGenericMap) sessions.get("s2");
        assertEquals("db01", s2.getValue("host"));
        assertEquals(22, (int) s2.getValue("port"));
        assertEquals("root", s2.getValue("subject"));
        assertEquals("root@db01", s2.getValue("title"));
        assertFalse((boolean) s2.getValue("connected"));

        JSSHController.unregister("s1");
        JSSHController.unregister("s2");
        NVGenericMap empty = (NVGenericMap) controller.statistics().getProperties().get("ssh");
        assertEquals(0, (int) empty.getValue("sessions_open"));
        assertNotSame(info, controller.statistics(), "a fresh object on every call");
    }

    @Test
    void foundThroughServiceLoader() {
        List<SSHClientController> found = new ArrayList<>();
        ServiceLoader.load(SSHClientController.class).forEach(found::add);
        assertEquals(1, found.size());
        assertTrue(found.get(0) instanceof JSSHController);
        assertNotNull(JSSHMain.controller());
    }
}
