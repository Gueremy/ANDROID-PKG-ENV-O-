package cl.pkgbridge.app;

import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.junit.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

public class FtpUploadIntegrationTest {
    private FTPClient ftp;
    private String name;
    private byte[] content;

    @Before public void connect() throws Exception {
        String port = System.getenv("PKG_QA_FTP_PORT");
        Assume.assumeTrue("Requires isolated local FTP fixture", port != null);
        ftp = new FTPClient();
        ftp.setConnectTimeout(5000);
        ftp.setDefaultTimeout(5000);
        ftp.connect("127.0.0.1", Integer.parseInt(port));
        assertTrue(ftp.login("qa", "qa-fixture-only"));
        ftp.enterLocalPassiveMode();
        assertTrue(ftp.setFileType(FTP.BINARY_FILE_TYPE));
        name = UUID.randomUUID() + ".pkg";
        content = new byte[1024 * 1024 + 73];
        new java.util.Random(42).nextBytes(content);
    }
    @After public void close() throws Exception {
        if (ftp != null && ftp.isConnected()) {
            if (name != null) ftp.deleteFile(name);
            ftp.disconnect();
        }
    }
    private void assertNoPublishedOrTemporary() throws IOException {
        assertFalse(Arrays.stream(ftp.listNames()).anyMatch(x -> x.startsWith(name)));
    }
    @Test public void sendsExactBytesAndRenames() throws Exception {
        assertEquals(content.length, FtpUpload.send(ftp, new ByteArrayInputStream(content), name, content.length, () -> false, x -> {}));
        ByteArrayOutputStream received = new ByteArrayOutputStream();
        assertTrue(ftp.retrieveFile(name, received));
        assertArrayEquals(content, received.toByteArray());
        assertFalse(Arrays.stream(ftp.listNames()).anyMatch(x -> x.startsWith(name + ".subiendo-")));
    }
    @Test public void refusesShortTransferBeforeRename() throws Exception {
        try {
            FtpUpload.send(ftp, new ByteArrayInputStream(content), name, content.length + 100, () -> false, x -> {});
            fail("Expected size mismatch");
        } catch (IOException expected) { assertTrue(expected.getMessage().contains("Tamaño")); }
        assertNoPublishedOrTemporary();
    }
    @Test public void cancelsAndCleansTemporary() throws Exception {
        AtomicBoolean cancel = new AtomicBoolean(false);
        try {
            FtpUpload.send(ftp, new ByteArrayInputStream(content), name, content.length, cancel::get, x -> cancel.set(true));
            fail("Expected cancellation");
        } catch (IOException expected) { assertTrue(expected.getMessage().contains("cancelada")); }
        assertNoPublishedOrTemporary();
    }
    @Test public void handlesUnknownSize() throws Exception {
        assertEquals(content.length, FtpUpload.send(ftp, new ByteArrayInputStream(content), name, -1, () -> false, x -> {}));
        ByteArrayOutputStream received = new ByteArrayOutputStream();
        assertTrue(ftp.retrieveFile(name, received));
        assertArrayEquals(content, received.toByteArray());
    }
}
