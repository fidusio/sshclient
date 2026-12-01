package io.xlogistx.jssh.ui;

import io.xlogistx.gui.FontSizeWidget;
import io.xlogistx.gui.UIFontSize;
import io.xlogistx.jssh.config.AppSettings;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * The control text size of JSSH's own windows (menus, buttons, labels, fields;
 * not the terminal zoom). One instance per {@link MainFrame}; everything that
 * changes the size goes through it.
 *
 * <ul>
 * <li><b>Application-wide</b> (standalone JSSH): the size is the whole
 * application's, set through {@link UIFontSize#apply(float)}.</li>
 * <li><b>Scoped</b> (JSSH launched from another application): the size applies
 * only to the windows {@linkplain #register registered} here, through
 * {@link UIFontSize#apply(Component, float)}. The host's controls never
 * change, and the host changing its own size does not change JSSH. All JSSH
 * windows share the one size.</li>
 * </ul>
 *
 * Scoped scaling only reaches components that exist when it runs, so a window
 * is registered once it is built and {@linkplain #refresh refreshed} after
 * controls are added to it. Dialogs Swing builds itself (message boxes, file
 * choosers) are not covered and keep the host's size. The size is remembered
 * in {@link AppSettings} in both modes. Use on the EDT.
 */
final class JSSHFontSize {

    private final boolean scoped;
    private final AppSettings settings;
    // Scoped mode: JSSH's open windows and their size controls. Weak, so a
    // window that is simply disposed does not have to unregister.
    private final Set<Component> roots = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<FontSizeWidget> widgets = Collections.newSetFromMap(new WeakHashMap<>());
    private float size;
    private boolean applying;
    private Consumer<Float> globalListener;

    /**
     * Restores the remembered size. Application-wide, that happens here, before
     * any control exists (new components pick it up from the look and feel);
     * scoped, each window gets it when it is registered.
     *
     * @param scoped   true to size only JSSH's own windows
     * @param settings where the size is remembered, never null
     */
    JSSHFontSize(boolean scoped, AppSettings settings) {
        this.scoped = scoped;
        this.settings = settings;
        float saved = settings.getUIFontSize(-1f);
        if (scoped) {
            size = saved > 0 ? UIFontSize.clamp(saved) : UIFontSize.getBase();
        } else {
            if (saved > 0 && Math.abs(saved - UIFontSize.get()) > 0.01f) {
                UIFontSize.apply(saved);
            }
            globalListener = this::remember;
            UIFontSize.addListener(globalListener);
        }
    }

    boolean isScoped() {
        return scoped;
    }

    /** @return the size in force for JSSH's windows, in points */
    float get() {
        return scoped ? size : UIFontSize.get();
    }

    /** Sets the size of JSSH's windows (clamped to the allowed range) and remembers it. */
    void set(float newSize) {
        if (!scoped) {
            UIFontSize.apply(newSize);   // the listener remembers it
            return;
        }
        size = UIFontSize.clamp(newSize);
        applying = true;
        try {
            for (Component root : new ArrayList<>(roots)) {
                UIFontSize.apply(root, size);
            }
            // setScope re-reads the size of the widget's window into its
            // spinner without applying anything
            for (FontSizeWidget w : new ArrayList<>(widgets)) {
                w.setScope(w.getScope());
            }
        } finally {
            applying = false;
        }
        remember(size);
    }

    void larger() {
        set(get() + UIFontSize.STEP);
    }

    void smaller() {
        set(get() - UIFontSize.STEP);
    }

    void reset() {
        set(UIFontSize.getBase());
    }

    /**
     * Adds one of JSSH's windows (or any component tree) and brings it to the
     * current size. Does nothing application-wide: the look and feel already
     * sizes every window.
     */
    void register(Component root) {
        if (!scoped || root == null) {
            return;
        }
        roots.add(root);
        refresh(root);
    }

    /**
     * Brings a registered tree to the current size again after controls were
     * added to it (a new tab, a panel shown for the first time).
     */
    void refresh(Component root) {
        if (!scoped || root == null) {
            return;
        }
        // At the base size an untouched tree already has the right fonts
        if (isAtBase() && Math.abs(UIFontSize.get(root) - UIFontSize.get()) < 0.01f) {
            return;
        }
        UIFontSize.apply(root, size);
    }

    /**
     * {@link #register} for a dialog whose size comes from {@code pack()}:
     * packs it again when its controls were resized. Call before showing it.
     */
    void registerPacked(Window dialog) {
        if (!scoped || dialog == null) {
            return;
        }
        boolean resized = !isAtBase();
        register(dialog);
        if (resized) {
            Component owner = dialog.getOwner();
            dialog.pack();
            dialog.setLocationRelativeTo(owner);
        }
    }

    void unregister(Component root) {
        roots.remove(root);
    }

    /**
     * A size control for a window's tool bar or status bar. Application-wide it
     * drives the application; scoped it is pointed at {@code window}, and a
     * change made in it is carried to every other JSSH window.
     */
    FontSizeWidget newWidget(Component window) {
        if (!scoped) {
            return new FontSizeWidget();
        }
        FontSizeWidget widget = new FontSizeWidget(window);
        widgets.add(widget);
        widget.getSpinner().addChangeListener(e -> {
            if (!applying) {
                set(((Number) widget.getSpinner().getValue()).floatValue());
            }
        });
        return widget;
    }

    /** Stops following the application's size and forgets the windows. */
    void dispose() {
        if (globalListener != null) {
            UIFontSize.removeListener(globalListener);
            globalListener = null;
        }
        roots.clear();
        widgets.clear();
    }

    private boolean isAtBase() {
        return Math.abs(size - UIFontSize.getBase()) < 0.01f;
    }

    private void remember(float value) {
        settings.setUIFontSize(value);
        settings.save();
    }
}
