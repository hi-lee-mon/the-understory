package com.understory.measurement;

import com.understory.TheUnderstory;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** append-only JSONL writer。server threadを止めず、停止時にはqueueをdrainする。 */
final class MeasurementWriter {
    private static final int QUEUE_CAPACITY = 4096;

    private final ArrayBlockingQueue<Task> queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "understory-measurement-writer");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<Path, BufferedWriter> writers = new HashMap<>();
    private final AtomicLong droppedCount = new AtomicLong();
    private final AtomicLong writeFailureCount = new AtomicLong();
    private volatile int maxQueueLength;
    private volatile boolean accepting = true;

    MeasurementWriter() {
        executor.execute(this::run);
    }

    synchronized void write(Path path, String line) {
        enqueue(new WriteTask(path, line));
    }

    synchronized void close(Path path) {
        enqueue(new CloseTask(path));
    }

    boolean awaitQuiescence(long timeoutMillis) {
        CountDownLatch latch = new CountDownLatch(1);
        synchronized (this) {
            enqueue(new BarrierTask(latch));
        }
        try {
            return latch.await(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    void shutdownAndDrain() {
        synchronized (this) {
            accepting = false;
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(2, TimeUnit.SECONDS)) {
                executor.shutdownNow();
                droppedCount.addAndGet(queue.size());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
    }

    long droppedCount() {
        return droppedCount.get();
    }

    long writeFailureCount() {
        return writeFailureCount.get();
    }

    int maxQueueLength() {
        return maxQueueLength;
    }

    private void enqueue(Task task) {
        if (!accepting && !(task instanceof BarrierTask)) {
            droppedCount.incrementAndGet();
            return;
        }
        int size = queue.size() + 1;
        maxQueueLength = Math.max(maxQueueLength, size);
        if (!queue.offer(task)) {
            droppedCount.incrementAndGet();
            TheUnderstory.LOGGER.warn("measurement writer queue is full; dropping one JSONL row");
        }
    }

    private void run() {
        while (!executor.isShutdown() || !queue.isEmpty()) {
            Task task;
            try {
                task = queue.poll(100, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (task == null) {
                continue;
            }
            try {
                task.execute(this);
            } catch (Exception e) {
                writeFailureCount.incrementAndGet();
                TheUnderstory.LOGGER.warn("measurement writer task failed", e);
            }
        }
        closeAll();
    }

    private BufferedWriter writerFor(Path path) throws IOException {
        BufferedWriter writer = writers.get(path);
        if (writer != null) {
            return writer;
        }
        Files.createDirectories(path.getParent());
        writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        writers.put(path, writer);
        return writer;
    }

    private void closeAll() {
        for (BufferedWriter writer : writers.values()) {
            try {
                writer.close();
            } catch (IOException ignored) {
                writeFailureCount.incrementAndGet();
            }
        }
        writers.clear();
    }

    private interface Task {
        void execute(MeasurementWriter owner) throws IOException;
    }

    private static final class WriteTask implements Task {
        private final Path path;
        private final String line;

        private WriteTask(Path path, String line) {
            this.path = path;
            this.line = line;
        }

        @Override
        public void execute(MeasurementWriter owner) throws IOException {
            BufferedWriter writer = owner.writerFor(path);
            writer.write(line);
            writer.newLine();
            writer.flush();
        }
    }

    private static final class CloseTask implements Task {
        private final Path path;

        private CloseTask(Path path) {
            this.path = path;
        }

        @Override
        public void execute(MeasurementWriter owner) throws IOException {
            BufferedWriter writer = owner.writers.remove(path);
            if (writer != null) {
                writer.close();
            }
        }
    }

    private static final class BarrierTask implements Task {
        private final CountDownLatch latch;

        private BarrierTask(CountDownLatch latch) {
            this.latch = latch;
        }

        @Override
        public void execute(MeasurementWriter owner) {
            latch.countDown();
        }
    }
}
