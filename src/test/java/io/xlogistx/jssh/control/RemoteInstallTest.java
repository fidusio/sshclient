package io.xlogistx.jssh.control;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

/** The path, permission and text rules of {@link RemoteInstall} (no network). */
public class RemoteInstallTest {

    private static final char CR = (char) 13;
    private static final char LF = (char) 10;

    @Test
    void pathIsTrimmedAndHomeShortcutDropped() {
        assertEquals("scripts/check.sh", RemoteInstall.normalizePath("  scripts/check.sh "));
        assertEquals("scripts/check.sh", RemoteInstall.normalizePath("~/scripts/check.sh"));
        assertEquals("/opt/tools/check.sh", RemoteInstall.normalizePath("/opt/tools/check.sh"));
    }

    @Test
    void pathMustNameAFile() {
        assertThrows(IllegalArgumentException.class, () -> RemoteInstall.normalizePath(null));
        assertThrows(IllegalArgumentException.class, () -> RemoteInstall.normalizePath("   "));
        assertThrows(IllegalArgumentException.class, () -> RemoteInstall.normalizePath("~"));
        assertThrows(IllegalArgumentException.class, () -> RemoteInstall.normalizePath("~/"));
        assertThrows(IllegalArgumentException.class, () -> RemoteInstall.normalizePath("scripts/"));
    }

    @Test
    void parentFoldersOutermostFirst() {
        assertEquals(Collections.emptyList(), RemoteInstall.parentDirs("check.sh"));
        assertEquals(Collections.emptyList(), RemoteInstall.parentDirs("/check.sh"));
        assertEquals(Arrays.asList("a", "a/b"), RemoteInstall.parentDirs("a/b/check.sh"));
        assertEquals(Arrays.asList("/opt", "/opt/x"), RemoteInstall.parentDirs("/opt/x/check.sh"));
        assertEquals(Arrays.asList("a", "a//b"), RemoteInstall.parentDirs("a//b/check.sh"));
    }

    @Test
    void temporaryNameSitsNextToTheTarget() {
        String temp = RemoteInstall.tempPathFor("a/b/check.sh", 0xABCL);
        assertEquals("a/b/check.sh.jssh-abc.tmp", temp);
        assertEquals(RemoteInstall.parentDirs("a/b/check.sh"), RemoteInstall.parentDirs(temp));
    }

    @Test
    void permissionsMustBeAPosixModeOrNegative() {
        RemoteInstall.checkPermissions(0755);
        RemoteInstall.checkPermissions(0);
        RemoteInstall.checkPermissions(07777);
        RemoteInstall.checkPermissions(-1);
        assertThrows(IllegalArgumentException.class, () -> RemoteInstall.checkPermissions(010000));
        assertThrows(IllegalArgumentException.class, () -> RemoteInstall.checkPermissions(755_000));
    }

    @Test
    void textLineBreaksBecomeUnix() {
        assertEquals("a" + LF + "b" + LF + "c" + LF,
                RemoteInstall.toUnixLineBreaks("a" + CR + LF + "b" + CR + "c" + LF));
        String already = "a" + LF + "b";
        assertSame(already, RemoteInstall.toUnixLineBreaks(already));
    }
}
