package org.tillerino.ppaddict.util;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Serializes container starts across all threads and JVMs on the same machine.
 *
 * <p>Rootless docker can run into port conflicts when starting several containers at once, which is what we do in
 * parallel tests.
 */
public final class SerializedContainerStarts {
    private static final Path LOCK_FILE = Path.of(System.getProperty("java.io.tmpdir"), "ppaddict-testcontainers.lock");

    private SerializedContainerStarts() {}

    public static void start(Runnable start) {
        synchronized (SerializedContainerStarts.class) {
            try (FileChannel channel =
                            FileChannel.open(LOCK_FILE, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                    FileLock _ = channel.lock()) {
                start.run();
            } catch (IOException e) {
                throw new UncheckedIOException("Unable to acquire container start lock " + LOCK_FILE, e);
            }
        }
    }
}
