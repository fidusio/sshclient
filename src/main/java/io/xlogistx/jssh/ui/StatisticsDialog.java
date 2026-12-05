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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Help &gt; Statistics: a read-only window with the application figures from
 * zoxweb-core's {@link AppStatistics} (plus JSSH's own SSH figures, see
 * {@link JSSHStatistics}) and the list of open SSH sessions, refreshed every
 * second while it is showing. Not modal, so it can stay open next to the
 * terminals. Nothing in it can be edited or acted on.
 * <p>
 * The window is gui-audio's generic {@link StatisticsPanel}: this class only
 * builds the reading it shows ({@link #reading}), one {@link NVGenericMap} of
 * three tiles (memory, processor, SSH connections), two blocks (the
 * application, the background tasks) and the table of sessions, and names
 * them with {@link Label}.
 */
final class StatisticsDialog extends JDialog {

    /** The words of the window, found by the panel under each entry's name. */
    enum Label implements GetNameDescriptionDisplay {
        PAGE("jssh.statistics", "Statistics", "What JSSH is using right now. Read every second."),
        PAGE_EMBEDDED("jssh.statistics.embedded", "Statistics", "Shared with the program JSSH runs in. Read every second."),
        MEMORY("jssh.statistics.memory", "Memory in use", "Memory the application holds, against the most it may take"),
        PROCESSOR("jssh.statistics.processor", "Processor", "How much of this machine's processor the application is using"),
        SSH("jssh.statistics.ssh", "SSH connections", "Sessions that are connected right now"),
        APPLICATION("jssh.statistics.application", "Application", "Memory, processor and threads of the whole program"),
        TASKS("jssh.statistics.tasks", "Background tasks", "The queues the application runs its background work on"),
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
    private static final String TASK_PROCESSOR = "task-processor", TASK_SCHEDULER = "task-scheduler";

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

    /** One reading of this frame: the application figures now, and its sessions. */
    private NVGenericMap read() {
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
        return reading(info, rows);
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
     * What the window shows, worked out from one snapshot: {@code info} is
     * {@link AppStatistics#runtime()} with JSSH's {@code ssh} map added, and
     * {@code sessions} the lines of {@link #sessionRow}. No Swing, no clock.
     */
    static NVGenericMap reading(VMInfo info, List<NVGenericMap> sessions) {
        NVGenericMap data = new NVGenericMap(Label.PAGE.getName());

        long used = info.getUsedMemory(), max = info.getMaxMemory();
        boolean limited = max > 0 && max != Long.MAX_VALUE;
        data.add(StatisticsPanel.tile(Label.MEMORY.getName(), AppStatistics.formatBytes(used),
                limited ? "of " + AppStatistics.formatBytes(max) + " allowed" : "no limit set",
                limited ? Math.max(0, Math.min(1, (double) used / max)) : -1));

        Object raw = info.getProperties().getValue(AppStatistics.CPU_LOAD);
        double load = raw instanceof Number ? ((Number) raw).doubleValue() : -1;
        int cores = info.getCoreCount();
        if (load < 0 || Double.isNaN(load)) {
            data.add(StatisticsPanel.tile(Label.PROCESSOR.getName(), "Not available", cores + " cores", -1));
        } else {
            load = Math.min(1, load);
            data.add(StatisticsPanel.tile(Label.PROCESSOR.getName(), Math.round(load * 100) + "%",
                    String.format(Locale.ROOT, "%.1f of %d cores", load * cores, cores), load));
        }

        GetNameValue<?> sshEntry = info.getProperties().get(JSSHStatistics.SSH);
        NVGenericMap ssh = sshEntry instanceof NVGenericMap ? (NVGenericMap) sshEntry : null;
        int open = ssh == null ? 0 : ssh.getValueAsInt(JSSHStatistics.SESSIONS_OPEN, 0);
        int connected = ssh == null ? 0 : ssh.getValueAsInt(JSSHStatistics.SESSIONS_CONNECTED, 0);
        data.add(StatisticsPanel.tile(Label.SSH.getName(), String.valueOf(connected), open + " open", -1));

        // the application block is every line that belongs to no nested map, so a
        // figure added to the snapshot later shows without a change here
        NVGenericMap tasks = new NVGenericMap(Label.TASKS.getName());
        Set<String> nested = new HashSet<>();
        for (GetNameValue<?> p : info.getProperties().values()) {
            if (!(p instanceof NVGenericMap)) continue;
            NVGenericMap m = (NVGenericMap) p;
            boolean task = TASK_PROCESSOR.equals(m.getName()) || TASK_SCHEDULER.equals(m.getName());
            for (GetNameValue<String> r : AppStatistics.rowsOf(m)) {
                nested.add(r.getName());
                if (task) tasks.add(r);
            }
        }
        NVGenericMap application = new NVGenericMap(Label.APPLICATION.getName());
        for (GetNameValue<String> r : AppStatistics.rows(info)) {
            if (!nested.contains(r.getName())) application.add(r);
        }
        data.add(application);
        data.add(tasks);

        List<String> columns = new ArrayList<>();
        for (Label c : COLUMNS) columns.add(c.getName());
        data.add(StatisticsPanel.table(Label.SESSIONS.getName(), columns, sessions));
        return data;
    }

    private static String text(String value) {
        return value != null ? value : "";
    }
}
