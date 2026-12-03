package io.xlogistx.jssh.control;

import org.apache.sshd.sftp.client.SftpClient;
import org.apache.sshd.sftp.client.extensions.openssh.OpenSSHPosixRenameExtension;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes a file on the server over SFTP for {@link JSSHController}: upload
 * under a temporary name, set the permissions, then move it onto the target,
 * so a failed upload never leaves a half-written file at the real path.
 */
final class RemoteInstall {

    static final int MAX_PERMISSIONS = 07777;
    private static final int COPY_BUFFER_SIZE = 32 * 1024;

    private RemoteInstall() {
    }

    /**
     * Clean up a target path given by the host: trimmed, and a leading
     * {@code ~/} dropped (SFTP does not expand {@code ~}; a relative path
     * already starts at the home folder).
     *
     * @throws IllegalArgumentException if it does not name a file
     */
    static String normalizePath(String remotePath) {
        String path = remotePath != null ? remotePath.trim() : "";
        while (path.startsWith("~/")) {
            path = path.substring(2);
        }
        if (path.isEmpty() || path.equals("~") || path.endsWith("/")) {
            throw new IllegalArgumentException("The remote path must name a file: '" + remotePath + "'");
        }
        return path;
    }

    /**
     * The folders above {@code path}, outermost first: {@code a/b/c.sh} gives
     * {@code [a, a/b]}, {@code /opt/x/c.sh} gives {@code [/opt, /opt/x]}.
     */
    static List<String> parentDirs(String path) {
        List<String> dirs = new ArrayList<>();
        int from = path.startsWith("/") ? 1 : 0;
        int slash;
        while ((slash = path.indexOf('/', from)) >= 0) {
            if (slash > from) {
                dirs.add(path.substring(0, slash));
            }
            from = slash + 1;
        }
        return dirs;
    }

    /** Temporary name next to the target, so the final move stays on one file system. */
    static String tempPathFor(String path, long token) {
        return path + ".jssh-" + Long.toHexString(token) + ".tmp";
    }

    /** @throws IllegalArgumentException if {@code permissions} is not a POSIX mode (negative = leave alone) */
    static void checkPermissions(int permissions) {
        if (permissions > MAX_PERMISSIONS) {
            throw new IllegalArgumentException("Invalid permissions " + permissions
                    + " (expected an octal mode such as 0755, or a negative number to leave the default)");
        }
    }

    /** Line breaks of a text file for a Unix server: CRLF and lone CR become LF. */
    static String toUnixLineBreaks(String text) {
        if (text.indexOf('\r') < 0) {
            return text;
        }
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * Upload {@code content} to {@code path} (already normalized), replacing a
     * file that is there. Does not close {@code content}.
     *
     * @return the number of bytes written
     */
    static long install(SftpClient sftp, InputStream content, String path, int permissions) throws IOException {
        for (String dir : parentDirs(path)) {
            try {
                sftp.stat(dir);
            } catch (IOException missing) {
                sftp.mkdir(dir);
            }
        }

        String temp = tempPathFor(path, System.nanoTime());
        long written = 0;
        try {
            try (OutputStream out = sftp.write(temp)) {
                byte[] buf = new byte[COPY_BUFFER_SIZE];
                int n;
                while ((n = content.read(buf)) >= 0) {
                    out.write(buf, 0, n);
                    written += n;
                }
            }
            if (permissions >= 0) {
                sftp.setStat(temp, new SftpClient.Attributes().perms(permissions));
            }
            moveOver(sftp, temp, path);
        } catch (IOException | RuntimeException e) {
            try {
                sftp.remove(temp);
            } catch (IOException | RuntimeException ignored) {
                // nothing was created, or the connection is gone
            }
            throw e;
        }
        return written;
    }

    /**
     * Move {@code temp} onto {@code path}, replacing it. A plain SFTP rename
     * refuses an existing target, so prefer OpenSSH's replacing rename and
     * otherwise delete the old file first.
     */
    private static void moveOver(SftpClient sftp, String temp, String path) throws IOException {
        OpenSSHPosixRenameExtension posix = null;
        try {
            posix = sftp.getExtension(OpenSSHPosixRenameExtension.class);
        } catch (RuntimeException e) {
            // extension not available with this client/server
        }
        if (posix != null && posix.isSupported()) {
            posix.posixRename(temp, path);
            return;
        }
        try {
            sftp.rename(temp, path);
        } catch (IOException refused) {
            try {
                sftp.remove(path);
            } catch (IOException e) {
                throw refused;
            }
            sftp.rename(temp, path);
        }
    }
}
