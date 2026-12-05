package io.xlogistx.jssh.ui;

import org.zoxweb.server.util.AppStatistics;
import org.zoxweb.shared.data.VMInfo;
import org.zoxweb.shared.util.NVGenericMap;
import org.zoxweb.shared.util.NVInt;

/**
 * What JSSH adds to the application statistics. The statistics themselves are
 * zoxweb-core's: {@link AppStatistics#runtime()} gives a {@link VMInfo} with
 * every figure in its fields and properties, and
 * {@link AppStatistics#rows(VMInfo)} turns it into the lines a person reads.
 * JSSH only puts its SSH session figures into that same object's properties,
 * as the nested map {@link #SSH}.
 */
public final class JSSHStatistics {

    /** Property: a nested map with the SSH session figures. */
    public static final String SSH = "ssh";
    /** In {@link #SSH}: sessions open in JSSH. */
    public static final String SESSIONS_OPEN = "sessions_open";
    /** In {@link #SSH}: how many of them have a live connection. */
    public static final String SESSIONS_CONNECTED = "sessions_connected";

    static {
        AppStatistics.setLabel(SSH + "." + SESSIONS_OPEN, "SSH connections open");
        AppStatistics.setLabel(SSH + "." + SESSIONS_CONNECTED, "SSH connections connected");
    }

    private JSSHStatistics() {
    }

    /**
     * Add the SSH session figures to {@code info}'s properties and return the
     * nested map they are in, so the caller can add more to it (the controller
     * adds the session list).
     */
    public static NVGenericMap addSessionCounts(VMInfo info, int open, int connected) {
        NVGenericMap ssh = new NVGenericMap(SSH);
        ssh.add(new NVInt(SESSIONS_OPEN, open));
        ssh.add(new NVInt(SESSIONS_CONNECTED, connected));
        info.getProperties().add(ssh);
        return ssh;
    }
}
