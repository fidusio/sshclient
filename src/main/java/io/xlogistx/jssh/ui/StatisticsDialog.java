package io.xlogistx.jssh.ui;

import org.zoxweb.server.util.AppStatistics;
import org.zoxweb.shared.data.VMInfo;
import org.zoxweb.shared.util.NVPair;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.List;
import java.util.function.Supplier;

/**
 * Help &gt; Statistics: a read-only window with the application figures from
 * zoxweb-core's {@link AppStatistics} (plus JSSH's own SSH lines, see
 * {@link JSSHStatistics}) and the list of open SSH sessions, refreshed every
 * second while it is showing. Not modal, so it can stay open next to the
 * terminals. Nothing in it can be edited or acted on.
 */
final class StatisticsDialog extends JDialog {

    private static final int REFRESH_MS = 1000;
    private static final String[] SESSION_COLUMNS = {"Session", "Host", "Port", "User", "State", "Shown in"};

    private final Supplier<List<MainFrame.SessionTab>> tabbed;
    private final Supplier<List<MainFrame.SessionTab>> detached;
    private final DefaultTableModel figures = readOnlyModel("Figure", "Value");
    private final DefaultTableModel sessions = readOnlyModel(SESSION_COLUMNS);
    private final Timer timer = new Timer(REFRESH_MS, e -> refresh());

    /**
     * @param tabbed   the sessions docked as tabs, read on the EDT at every refresh
     * @param detached the sessions in their own windows, read the same way
     */
    StatisticsDialog(Frame owner, boolean embedded, Supplier<List<MainFrame.SessionTab>> tabbed,
                     Supplier<List<MainFrame.SessionTab>> detached) {
        super(owner, "JSSH Statistics", false);
        this.tabbed = tabbed;
        this.detached = detached;

        JTable figureTable = table(figures);
        JTable sessionTable = table(sessions);

        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(new JLabel(embedded
                ? "Application (shared with the program JSSH runs in)"
                : "Application"), BorderLayout.NORTH);
        top.add(new JScrollPane(figureTable), BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(0, 4));
        bottom.add(new JLabel("Open SSH connections"), BorderLayout.NORTH);
        bottom.add(new JScrollPane(sessionTable), BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, bottom);
        split.setResizeWeight(0.6);
        split.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JButton close = new JButton("Close");
        close.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(close);

        getContentPane().add(split, BorderLayout.CENTER);
        getContentPane().add(buttons, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(close);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        refresh();
        setSize(620, 520);
        setLocationRelativeTo(owner);
    }

    private static DefaultTableModel readOnlyModel(String... columns) {
        return new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
    }

    private static JTable table(DefaultTableModel model) {
        JTable t = new JTable(model);
        t.setFillsViewportHeight(true);
        t.getTableHeader().setReorderingAllowed(false);
        t.setRowSelectionAllowed(false);
        t.setFocusable(false);
        return t;
    }

    // The timer only runs while the window exists on screen
    @Override
    public void addNotify() {
        super.addNotify();
        timer.start();
    }

    @Override
    public void removeNotify() {
        timer.stop();
        super.removeNotify();
    }

    private void refresh() {
        List<MainFrame.SessionTab> inTabs = tabbed.get();
        List<MainFrame.SessionTab> inWindows = detached.get();

        sessions.setRowCount(inTabs.size() + inWindows.size());
        int row = 0;
        int connected = 0;
        for (MainFrame.SessionTab tab : inTabs) {
            connected += fill(row++, tab, "Tab");
        }
        for (MainFrame.SessionTab tab : inWindows) {
            connected += fill(row++, tab, "Window");
        }

        // One VMInfo carries every figure; the table is read back from it
        VMInfo info = AppStatistics.runtime();
        JSSHStatistics.addSessionCounts(info, row, connected);
        NVPair[] rows = AppStatistics.rows(info).values();
        figures.setRowCount(rows.length);
        for (int i = 0; i < rows.length; i++) {
            set(figures, i, 0, rows[i].getName());
            set(figures, i, 1, rows[i].getValue());
        }
    }

    /** @return 1 if the session is connected, else 0 */
    private int fill(int row, MainFrame.SessionTab tab, String where) {
        boolean up = tab.getConnection() != null && tab.getConnection().isConnected();
        set(sessions, row, 0, tab.getTitle());
        set(sessions, row, 1, tab.getHost());
        set(sessions, row, 2, tab.getPort() > 0 ? String.valueOf(tab.getPort()) : "");
        set(sessions, row, 3, tab.getUsername());
        set(sessions, row, 4, up ? "Connected" : "Disconnected");
        set(sessions, row, 5, where);
        return up ? 1 : 0;
    }

    /** Only touch a cell whose text changed, so the table does not repaint for nothing. */
    private static void set(DefaultTableModel model, int row, int column, String value) {
        Object shown = value != null ? value : "";
        if (!shown.equals(model.getValueAt(row, column))) {
            model.setValueAt(shown, row, column);
        }
    }
}
