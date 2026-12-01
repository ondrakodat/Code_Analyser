package io.github.ondrakodat.codevisualiser.repository;

import java.time.Duration;

import org.eclipse.jgit.lib.ProgressMonitor;

import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.IMPORT_LIMIT_EXCEEDED;
import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.IMPORT_TIMED_OUT;

final class ImportBudget implements ProgressMonitor {

    static final Duration RUN_TIMEOUT = Duration.ofSeconds(30);
    static final int SOCKET_TIMEOUT_MILLIS = 5_000;
    static final long MAX_TRANSFER_BYTES = 16 * 1024 * 1024;
    static final int MAX_PACK_OBJECTS = 25_000;
    static final long MAX_OBJECT_BYTES = 4 * 1024 * 1024;

    private final long deadline = System.nanoTime() + RUN_TIMEOUT.toNanos();
    private long remainingBytes = MAX_TRANSFER_BYTES;

    void requireTime() {
        if (isCancelled()) {
            throw new RepositoryImportException(IMPORT_TIMED_OUT);
        }
    }

    int readLimit(int requested) {
        requireTime();
        return (int) Math.min(requested, remainingBytes + 1);
    }

    void addTransferredBytes(int bytes) {
        requireTime();
        remainingBytes -= Math.max(bytes, 0);
        if (remainingBytes < 0) {
            throw new RepositoryImportException(IMPORT_LIMIT_EXCEEDED);
        }
    }

    @Override
    public boolean isCancelled() {
        return System.nanoTime() - deadline >= 0 || Thread.currentThread().isInterrupted();
    }

    @Override
    public void start(int totalTasks) {
    }

    @Override
    public void beginTask(String title, int totalWork) {
    }

    @Override
    public void update(int completed) {
    }

    @Override
    public void endTask() {
    }

    @Override
    public void showDuration(boolean enabled) {
    }
}
