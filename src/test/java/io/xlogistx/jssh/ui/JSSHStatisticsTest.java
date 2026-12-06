package io.xlogistx.jssh.ui;

import org.junit.jupiter.api.Test;
import org.zoxweb.server.util.AppStatistics;
import org.zoxweb.shared.data.VMInfo;
import org.zoxweb.shared.util.GetNameValue;
import io.xlogistx.gui.StatisticsPanel;
import org.zoxweb.shared.util.NVGenericMap;
import org.zoxweb.shared.util.NVGenericMapList;
import org.zoxweb.shared.util.NamedValue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What JSSH adds to zoxweb-core's application statistics: the SSH session
 * figures, in the VMInfo's properties, and their labels (no window). The
 * generic figures and formats are tested in zoxweb-core (AppStatisticsTest).
 */
public class JSSHStatisticsTest {

    @Test
    void theSessionFiguresGoIntoTheVMInfoProperties() {
        VMInfo info = new VMInfo();
        NVGenericMap ssh = JSSHStatistics.addSessionCounts(info, 3, 2);

        assertSame(ssh, info.getProperties().get(JSSHStatistics.SSH));
        assertEquals(3, (int) ssh.getValue(JSSHStatistics.SESSIONS_OPEN));
        assertEquals(2, (int) ssh.getValue(JSSHStatistics.SESSIONS_CONNECTED));
    }

    @Test
    void theWindowShowsTheApplicationFiguresAndTheSshLinesWithTheirLabels() {
        VMInfo info = AppStatistics.runtime();
        // The session list the controller adds must not become a line
        JSSHStatistics.addSessionCounts(info, 3, 2).add(new NVGenericMap("sessions"));

        List<GetNameValue<String>> rows = AppStatistics.rows(info);
        Map<String, String> byLabel = new HashMap<>();
        for (GetNameValue<String> row : rows) {
            byLabel.put(row.getName(), row.getValue());
        }
        assertEquals("3", byLabel.get("SSH connections open"));
        assertEquals("2", byLabel.get("SSH connections connected"));
        for (String name : new String[]{"Memory in use", "Memory limit", "Processor cores",
                "Cores in use by the application", "Threads", "Running for", "Task workers",
                "Tasks waiting", "Scheduled tasks waiting"}) {
            assertNotNull(byLabel.get(name), name);
        }
        for (GetNameValue<String> row : rows) {
            assertNotNull(row.getValue(), row.getName());
            assertFalse(row.getValue().isEmpty(), row.getName());
            assertFalse(row.getName().toLowerCase().contains("sessions"), row.getName());
        }
    }

    @Test
    void jsshAddsItsFigureAndItsSessionsAfterTheGenericPart() {
        VMInfo info = AppStatistics.runtime();
        info.setCoreCount(8);
        info.setUsedMemory(512L * 1024 * 1024);
        info.setMaxMemory(2048L * 1024 * 1024);
        JSSHStatistics.addSessionCounts(info, 2, 1);
        List<NVGenericMap> sessions = new java.util.ArrayList<>();
        sessions.add(StatisticsDialog.sessionRow("root@10.0.0.5", "10.0.0.5", 22, "root", true, "Tab"));
        sessions.add(StatisticsDialog.sessionRow("admin@10.0.0.6", "10.0.0.6", 0, null, false, "Window"));
        java.util.Set<String> labels = new java.util.HashSet<>();
        for (StatisticsDialog.Label l : StatisticsDialog.Label.values()) labels.add(l.getName());

        // what the panel shows: its own generic part, then JSSH's figure, the lists, JSSH's table
        NVGenericMap data = StatisticsPanel.reading(StatisticsDialog.add(info, sessions), labels);
        assertEquals(java.util.Arrays.asList(StatisticsPanel.MEMORY, StatisticsPanel.PROCESSOR, StatisticsDialog.Label.SSH.getName(),
                        StatisticsPanel.APPLICATION, StatisticsPanel.TASKS, StatisticsDialog.Label.SESSIONS.getName()),
                java.util.Arrays.asList(data.getAllNames()));
        NamedValue<String> memory = data.getNV(StatisticsPanel.MEMORY);
        assertEquals("512.0 MB", memory.getValue());
        NamedValue<String> ssh = data.getNV(StatisticsDialog.Label.SSH.getName());
        assertEquals("1", ssh.getValue(), "connected");
        assertEquals("2 open", ssh.getProperties().getValue(StatisticsPanel.NOTE));

        NVGenericMap application = data.getNV(StatisticsPanel.APPLICATION);
        assertNotNull(application.get("Memory in use"));
        assertNull(application.get("SSH connections open"), "the SSH figures are the big figure, not lines");
        for (String name : application.getAllNames()) assertFalse(name.toLowerCase().contains("jssh"), name);

        NamedValue<NVGenericMapList> table = data.getNV(StatisticsDialog.Label.SESSIONS.getName());
        assertEquals(java.util.Arrays.asList("session", "host", "port", "user", "state", "shown"),
                table.getProperties().getValue(StatisticsPanel.COLUMNS));
        List<NVGenericMap> rows = table.getValue().getValue();
        assertEquals(2, rows.size());
        assertEquals("22", rows.get(0).getValue("port"));
        assertEquals("Connected", rows.get(0).getValue("state"));
        assertEquals("", rows.get(1).getValue("port"), "no port known");
        assertEquals("", rows.get(1).getValue("user"));
        assertEquals("Disconnected", rows.get(1).getValue("state"));
        assertEquals("Window", rows.get(1).getValue("shown"));

        // everything JSSH added has its words
        assertTrue(labels.containsAll(table.getProperties().<List<String>>getValue(StatisticsPanel.COLUMNS)));
        assertTrue(labels.contains(table.getName() + StatisticsPanel.EMPTY));
    }
}
