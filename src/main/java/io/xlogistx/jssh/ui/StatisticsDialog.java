package io.xlogistx.jssh.ui;

import io.xlogistx.gui.StatisticsPanel;
import org.zoxweb.server.util.AppStatistics;
import org.zoxweb.shared.data.VMInfo;
import org.zoxweb.shared.util.GetNameDescriptionDisplay;
import org.zoxweb.shared.util.GetNameValue;
import org.zoxweb.shared.util.NVGenericMap;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Help &gt; Statistics: a read-only window with the application figures from
 * zoxweb-core's {@link AppStatistics} (plus JSSH's own SSH figures, see
 * {@link JSSHStatistics}) and the list of open SSH sessions, refreshed every
 * second while it is showing. Not modal, so it can stay open next to the
 * terminals. Nothing in it can be edited or acted on.
 * <p>
 * The window is gui-audio's generic {@link StatisticsPanel}, which draws the
 * generic part by itself from the {@link VMInfo}: memory, processor, the
 * Application and Background tasks lists. This class only adds what is
 * JSSH's own to that object's properties ({@link #add}): the SSH connections
 * figure and the table of sessions, named with {@link Label}.
 */
final class StatisticsDialog extends JDialog {

    /** The words of what JSSH adds to the window, found by the panel under each entry's name. */
    enum Label implements GetNameDescriptionDisplay {
        PAGE("jssh.statistics", "Statistics", "What JSSH is using right now."),
        PAGE_EMBEDDED("jssh.statistics.embedded", "Statistics", "Shared with the program JSSH runs in."),
        SSH("jssh.statistics.ssh", "SSH connections", "Sessions that are connected right now"),
        SESSIONS("jssh.statistics.sessions", "Open SSH connections", "The sessions open in JSSH; read-only"),
        SESSIONS_NONE("jssh.statistics.sessions.empty", "none", "No session is open"),
        COL_SESSION("session", "Session", "Column"),
        COL_HOST("host", "Host", "Column"),
        COL_PORT("port", "Port", "Column"),
        COL_USER("user", "User", "Column"),
        COL_STATE("state", "State", "Column"),
        COL_SHOWN("shown", "Shown in", "Column");

        private final String name, display, description;

        Label(String name, String display, String description) {
            this.name = name;
            this.display = display;
            this.description = description;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public String getDisplayName() {
            return display;
        }

        @Override
        public String getDescription() {
            return description;
        }
    }

    private static final Label[] COLUMNS = {Label.COL_SESSION, Label.COL_HOST, Label.COL_PORT, Label.COL_USER, Label.COL_STATE, Label.COL_SHOWN};

    private final Supplier<List<MainFrame.SessionTab>> tabbed;
    private final Supplier<List<MainFrame.SessionTab>> detached;

    /**
     * @param tabbed   the sessions docked as tabs, read on the EDT at every refresh
     * @param detached the sessions in their own windows, read the same way
     */
    StatisticsDialog(Frame owner, boolean embedded, Supplier<List<MainFrame.SessionTab>> tabbed,
                     Supplier<List<MainFrame.SessionTab>> detached) {
        super(owner, "JSSH Statistics", false);
        this.tabbed = tabbed;
        this.detached = detached;

        JButton close = new JButton("Close");
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(close);

        // the panel reads again every second while the window is on screen
        getContentPane().add(new StatisticsPanel(embedded ? Label.PAGE_EMBEDDED : Label.PAGE, this::read, Label.values()), BorderLayout.CENTER);
        getContentPane().add(buttons, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(close);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        setSize(980, 680);
        setLocationRelativeTo(owner);
    }

    /** The snapshot now, with this frame's SSH figure and sessions added. */
    private VMInfo read() {
        List<NVGenericMap> rows = new ArrayList<>();
        int connected = 0;
        for (MainFrame.SessionTab tab : tabbed.get()) {
            connected += row(rows, tab, "Tab");
        }
        for (MainFrame.SessionTab tab : detached.get()) {
            connected += row(rows, tab, "Window");
        }
        // One VMInfo carries every figure; the window is read back from it
        VMInfo info = AppStatistics.runtime();
        JSSHStatistics.addSessionCounts(info, rows.size(), connected);
        return add(info, rows);
    }

    /** Adds the session's line; @return 1 if the session is connected, else 0 */
    private static int row(List<NVGenericMap> rows, MainFrame.SessionTab tab, String where) {
        boolean up = tab.getConnection() != null && tab.getConnection().isConnected();
        rows.add(sessionRow(tab.getTitle(), tab.getHost(), tab.getPort(), tab.getUsername(), up, where));
        return up ? 1 : 0;
    }

    /** One line of the sessions table: a cell under each column's name. */
    static NVGenericMap sessionRow(String title, String host, int port, String user, boolean connected, String where) {
        NVGenericMap row = new NVGenericMap();
        row.add(Label.COL_SESSION.getName(), text(title));
        row.add(Label.COL_HOST.getName(), text(host));
        row.add(Label.COL_PORT.getName(), port > 0 ? String.valueOf(port) : "");
        row.add(Label.COL_USER.getName(), text(user));
        row.add(Label.COL_STATE.getName(), connected ? "Connected" : "Disconnected");
        row.add(Label.COL_SHOWN.getName(), text(where));
        return row;
    }

    /**
     * Adds JSSH's own to the snapshot's properties, for the panel to show after
     * the generic part: the SSH connections figure (read from the {@code ssh}
     * map of {@link JSSHStatistics#addSessionCounts}) and the sessions table,
     * {@code sessions} being the lines of {@link #sessionRow}. No Swing, no clock.
     *
     * @return {@code info}
     */
    static VMInfo add(VMInfo info, List<NVGenericMap> sessions) {
        GetNameValue<?> sshEntry = info.getProperties().get(JSSHStatistics.SSH);
        NVGenericMap ssh = sshEntry instanceof NVGenericMap ? (NVGenericMap) sshEntry : null;
        int open = ssh == null ? 0 : ssh.getValueAsInt(JSSHStatistics.SESSIONS_OPEN, 0);
        int connected = ssh == null ? 0 : ssh.getValueAsInt(JSSHStatistics.SESSIONS_CONNECTED, 0);
        info.getProperties().add(StatisticsPanel.tile(Label.SSH.getName(), String.valueOf(connected), open + " open", -1));

        List<String> columns = new ArrayList<>();
        for (Label c : COLUMNS) columns.add(c.getName());
        info.getProperties().add(StatisticsPanel.table(Label.SESSIONS.getName(), columns, sessions));
        return info;
    }

    private static String text(String value) {
        return value != null ? value : "";
    }
}
