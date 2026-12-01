package io.xlogistx.jssh.sftp;

import io.xlogistx.gui.UIFontSize;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link SFTPPanel#matchTextSize}: a dialog opened from the SFTP panel takes
 * the text size of its owner window when that window carries its own size
 * (embedded JSSH), and is left alone otherwise. Headless: panels stand in for
 * the window and the dialog.
 */
public class SFTPPanelTextSizeTest {

    @BeforeAll
    static void headless() {
        System.setProperty("java.awt.headless", "true");
    }

    @Test
    void dialogFollowsAnOwnerWithItsOwnSizeOnly() throws Exception {
        AssertionError[] failure = new AssertionError[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                float base = UIFontSize.getBase();
                JPanel owner = new JPanel();
                owner.add(new JLabel("owner"));

                JLabel plain = new JLabel("dialog");
                JPanel plainDialog = new JPanel();
                plainDialog.add(plain);
                float before = plain.getFont().getSize2D();

                SFTPPanel.matchTextSize(owner, plainDialog);
                assertEquals(before, plain.getFont().getSize2D(), 0.01f,
                        "an owner at the application's size changes nothing");
                SFTPPanel.matchTextSize(null, plainDialog);
                assertEquals(before, plain.getFont().getSize2D(), 0.01f);

                UIFontSize.apply(owner, base + 4);
                try {
                    JLabel scaled = new JLabel("dialog");
                    JPanel scaledDialog = new JPanel();
                    scaledDialog.add(scaled);
                    SFTPPanel.matchTextSize(owner, scaledDialog);
                    assertEquals(before * (base + 4) / base, scaled.getFont().getSize2D(), 0.01f);
                    assertEquals(base, UIFontSize.get(), 0.01f, "the application's size is untouched");
                } finally {
                    UIFontSize.apply(owner, base);
                }
            } catch (AssertionError e) {
                failure[0] = e;
            }
        });
        if (failure[0] != null) {
            throw failure[0];
        }
    }
}
