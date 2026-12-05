package io.xlogistx.jssh.ui;

import org.junit.jupiter.api.Test;
import org.zoxweb.server.util.AppStatistics;
import org.zoxweb.shared.data.VMInfo;
import org.zoxweb.shared.util.NVGenericMap;
import org.zoxweb.shared.util.NVPair;
import org.zoxweb.shared.util.NVPairList;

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

        NVPairList rows = AppStatistics.rows(info);
        assertEquals("3", rows.getValue("SSH connections open"));
        assertEquals("2", rows.getValue("SSH connections connected"));
        for (String name : new String[]{"Memory in use", "Memory limit", "Processor cores",
                "Cores in use by the application", "Threads", "Running for", "Task workers",
                "Tasks waiting", "Scheduled tasks waiting"}) {
            assertNotNull(rows.get(name), name);
        }
        for (NVPair row : rows.values()) {
            assertNotNull(row.getValue(), row.getName());
            assertFalse(row.getValue().isEmpty(), row.getName());
            assertFalse(row.getName().toLowerCase().contains("sessions"), row.getName());
        }
    }
}
