package io.xlogistx.jssh.ui;

import io.xlogistx.jssh.ssh.SSHConnection;
import org.apache.sshd.common.config.keys.KeyUtils;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.config.keys.PublicKeyEntryResolver;
import org.apache.sshd.common.keyprovider.KeyPairProvider;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PublicKey;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Login with a private key handed over as content (the way a host application
 * passes a key from its own store) against an SSH server running in this JVM
 * that accepts exactly one public key and no password.
 */
public class KeyContentLoginTest {

    @TempDir
    static Path tmp;

    private static SshServer server;
    private static byte[] plainKey;      // authorised, not encrypted
    private static byte[] encryptedKey;  // the same kind of key, authorised too, passphrase "open sesame"
    private static byte[] strangerKey;   // not authorised

    private static PublicKey publicHalf(Path privateFile) throws Exception {
        Path pub = privateFile.resolveSibling(privateFile.getFileName() + ".pub");
        String line = new String(Files.readAllBytes(pub), StandardCharsets.UTF_8).trim();
        return PublicKeyEntry.parsePublicKeyEntry(line).resolvePublicKey(null, null, PublicKeyEntryResolver.FAILING);
    }

    private static byte[] newKey(String name, char[] passphrase) throws Exception {
        Path file = tmp.resolve(name);
        KeyManagerDialog.generateKeyPairFiles(KeyPairProvider.SSH_ED25519, KeyManagerDialog.ED25519_KEY_BITS,
                file, name, passphrase);
        return Files.readAllBytes(file);
    }

    @BeforeAll
    static void start() throws Exception {
        plainKey = newKey("plain", null);
        encryptedKey = newKey("encrypted", "open sesame".toCharArray());
        strangerKey = newKey("stranger", null);
        PublicKey plainPublic = publicHalf(tmp.resolve("plain"));
        PublicKey encryptedPublic = publicHalf(tmp.resolve("encrypted"));

        server = SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");
        server.setPort(0);
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider(tmp.resolve("hostkey")));
        server.setPasswordAuthenticator((user, password, session) -> false);
        server.setPublickeyAuthenticator((user, key, session) -> "tester".equals(user)
                && (KeyUtils.compareKeys(key, plainPublic) || KeyUtils.compareKeys(key, encryptedPublic)));
        server.start();
    }

    @AfterAll
    static void stop() throws Exception {
        if (server != null) {
            server.stop(true);
        }
    }

    private static SSHConnection connected() throws IOException {
        SSHConnection conn = new SSHConnection();
        conn.setHostKeyVerifier((host, port, keyType, fingerprint, key) -> true);
        conn.connect("127.0.0.1", server.getPort(), 15_000);
        return conn;
    }

    @Test
    void anUnencryptedKeyLogsInWithOrWithoutAnEmptyPassphrase() throws Exception {
        SSHConnection conn = connected();
        try {
            assertTrue(conn.authenticatePublicKey("tester", plainKey, null, 15_000));
            assertTrue(conn.isConnected());
        } finally {
            conn.close();
        }
        conn = connected();
        try {
            assertTrue(conn.authenticatePublicKey("tester", plainKey, new char[0], 15_000));
        } finally {
            conn.close();
        }
    }

    @Test
    void anEncryptedKeyNeedsItsPassphrase() throws Exception {
        SSHConnection conn = connected();
        try {
            assertTrue(conn.authenticatePublicKey("tester", encryptedKey, "open sesame".toCharArray(), 15_000));
        } finally {
            conn.close();
        }
        SSHConnection noPass = connected();
        try {
            assertThrows(IOException.class, () -> noPass.authenticatePublicKey("tester", encryptedKey, null, 15_000));
        } finally {
            noPass.close();
        }
        SSHConnection wrongPass = connected();
        try {
            assertThrows(IOException.class,
                    () -> wrongPass.authenticatePublicKey("tester", encryptedKey, "wrong".toCharArray(), 15_000));
        } finally {
            wrongPass.close();
        }
    }

    @Test
    void aKeyTheServerDoesNotKnowIsRefused() throws Exception {
        SSHConnection conn = connected();
        try {
            assertThrows(IOException.class, () -> conn.authenticatePublicKey("tester", strangerKey, null, 15_000));
        } finally {
            conn.close();
        }
    }

    @Test
    void contentThatIsNotAKeyIsRefused() throws Exception {
        SSHConnection conn = connected();
        try {
            assertThrows(IOException.class, () -> conn.authenticatePublicKey("tester", new byte[0], null, 15_000));
            assertThrows(IOException.class, () -> conn.authenticatePublicKey("tester", (byte[]) null, null, 15_000));
            assertThrows(IOException.class, () -> conn.authenticatePublicKey("tester",
                    "this is not a key".getBytes(StandardCharsets.UTF_8), null, 15_000));
        } finally {
            conn.close();
        }
    }

    @Test
    void theSpecCopiesTheKeyAndWipesOnlyItsOwnCopy() {
        byte[] key = plainKey.clone();
        char[] pass = "open sesame".toCharArray();
        MainFrame.SessionSpec spec = MainFrame.SessionSpec.withKeyContent("web01", 22, "root", key, pass);
        assertTrue(spec.isKeyAuth());
        assertNull(spec.keyFile);
        assertNull(spec.password);
        assertNotSame(key, spec.keyData);
        assertArrayEquals(plainKey, spec.keyData);

        spec.wipe();
        assertArrayEquals(new byte[plainKey.length], spec.keyData, "the spec's copy is zeroed");
        assertArrayEquals(plainKey, key, "the caller's key is untouched");
        assertArrayEquals("open sesame".toCharArray(), pass, "the caller's passphrase is untouched");
    }

    @Test
    void aPasswordSpecIsNotKeyLogin() {
        MainFrame.SessionSpec spec = MainFrame.SessionSpec.withPassword("web01", 2222, "root", "pw".toCharArray());
        assertFalse(spec.isKeyAuth());
        assertNull(spec.keyData);
        assertEquals(2222, spec.port);
        assertArrayEquals("pw".toCharArray(), spec.password);
    }
}
