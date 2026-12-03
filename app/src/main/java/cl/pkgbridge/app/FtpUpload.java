package cl.pkgbridge.app;

import org.apache.commons.net.ftp.FTPClient;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Uploads to a unique temporary name and only publishes a completed transfer. */
final class FtpUpload {
    private FtpUpload() {}

    static long send(FTPClient ftp, InputStream input, String fileName, long expectedSize,
                     BooleanSupplier cancelled, LongConsumer progress) throws IOException {
        String temp = fileName + ".subiendo-" + UUID.randomUUID().toString().substring(0, 8);
        boolean pending = false;
        boolean completed = false;
        long sent = 0;
        try {
            checkCancelled(cancelled);
            OutputStream stream = ftp.storeFileStream(temp);
            if (stream == null) throw new IOException("Servidor rechazó la transferencia FTP");
            pending = true;
            try (OutputStream output = stream) {
                byte[] buffer = new byte[256 * 1024];
                int read;
                while (true) {
                    checkCancelled(cancelled);
                    read = input.read(buffer);
                    if (read == -1) break;
                    checkCancelled(cancelled);
                    output.write(buffer, 0, read);
                    sent += read;
                    progress.accept(sent);
                }
                checkCancelled(cancelled);
                output.flush();
            }
            boolean accepted = ftp.completePendingCommand();
            pending = false;
            if (!accepted) throw new IOException("El servidor no confirmó el envío completo");
            checkCancelled(cancelled);
            if (expectedSize >= 0 && sent != expectedSize) {
                throw new IOException("Tamaño incompleto o diferente: " + sent + " de " + expectedSize + " bytes. No se publicó el PKG.");
            }
            if (!ftp.rename(temp, fileName)) {
                throw new IOException("El servidor no permitió renombrar el archivo temporal.");
            }
            completed = true;
            return sent;
        } finally {
            if (!completed && ftp.isConnected()) {
                // Drain the transfer response before issuing DELE where possible.
                if (pending) {
                    try { ftp.completePendingCommand(); } catch (IOException ignored) { }
                }
                try { ftp.deleteFile(temp); } catch (IOException ignored) { }
            }
        }
    }

    private static void checkCancelled(BooleanSupplier cancelled) throws IOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
            throw new IOException("Transferencia cancelada");
        }
    }
}
