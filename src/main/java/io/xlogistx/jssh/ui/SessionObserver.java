package io.xlogistx.jssh.ui;

/**
 * Told by an embedded {@link MainFrame} about its sessions, wherever they are
 * shown (tab, detached window, cloned window). Every call is made on the Swing
 * event thread. Used by the controller that lets a host application drive
 * JSSH; a standalone frame has no observer.
 */
public interface SessionObserver {

    /** A connected session was added to a JSSH window. */
    void sessionOpened(MainFrame.SessionTab tab);

    /**
     * The session ended: its tab or window was closed, or its connection
     * dropped. Reported once per session.
     */
    void sessionClosed(MainFrame.SessionTab tab);

    /**
     * The session the user is now looking at (selected tab of the activated
     * main window, or the activated detached window).
     *
     * @param tab the session, or {@code null} if the main window has no tab
     */
    void sessionCurrent(MainFrame.SessionTab tab);
}
