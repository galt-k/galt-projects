package com.galt.commerce.practice;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** M1. Context is a disposable view. Never use it as payment state. */
public final class ContextWindow implements AutoCloseable {
    public record Message(String id, String senderId, int tokens) {
        public Message {
            if (id == null || senderId == null || tokens < 0) {
                throw new IllegalArgumentException("Expected IDs and a nonnegative token count");
            }
        }
    }

    public record Page(List<Message> messages, String nextCursor) {}

    @FunctionalInterface
    public interface Source {
        /** A null cursor requests the first page. A null nextCursor ends the stream. */
        Page fetch(String cursor) throws IOException;
    }

    public final ExecutorService executor = Executors.newFixedThreadPool(50);
    private final ExecutorService virtualThreadExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @Override
    public void close() {
        virtualThreadExecutor.close();
        executor.close();
    }

    /**
     * Messages arrive oldest first. Keep the newest eligible message per sender.
     * Skip oversized messages. Fit the remaining window by evicting oldest first
     * after each insertion. Retry IO failures up to maxRetries per page.
     * Reject cursor cycles with IllegalStateException and negative limits with
     * IllegalArgumentException. Propagate the last IOException when retries run out.
     */
    public List<Message> load(Source source, int budget, int maxRetries) throws IOException {
        var pages = new PageReader(source, maxRetries);
        var window = new Window(budget);
        Page page;
        do {
            page = pages.next();
            window.add(page);
        } while (page.nextCursor() != null);
        return window.snapshot();
    }

    private static final class PageReader {
        private final Source source;
        private final int maxRetries;
        private final Set<String> visited = new HashSet<>();
        private String cursor;

        PageReader(Source source, int maxRetries) {
            if (maxRetries < 0) throw new IllegalArgumentException("Negative retry limit");
            this.source = Objects.requireNonNull(source);
            this.maxRetries = maxRetries;
        }

        Page next() throws IOException {
            // Only advancing to a new page checks the cursor. Retries stay within this loop.
            if (cursor != null && !visited.add(cursor)) {
                throw new IllegalStateException("Cursor cycle detected");
            }
            for (int retries = 0; ; retries++) {
                try {
                    Page page = source.fetch(cursor);
                    cursor = page.nextCursor();
                    return page;
                } catch (IOException failure) {
                    if (retries == maxRetries || Thread.currentThread().isInterrupted()) throw failure;
                }
            }
        }
    }

    private static final class Window {
        private final LinkedHashMap<String, Message> bySender = new LinkedHashMap<>();
        private final int budget;
        private long totalTokens;

        Window(int budget) {
            if (budget < 0) throw new IllegalArgumentException("Negative token budget");
            this.budget = budget;
        }

        void add(Page page) {
            for (Message message : page.messages()) {
                // An oversized replacement must leave the existing sender's entry intact.
                if (message.tokens() > budget) continue;
                Message previous = bySender.putLast(message.senderId(), message);
                if (previous != null) totalTokens -= previous.tokens();
                totalTokens += message.tokens();
                while (totalTokens > budget) {
                    totalTokens -= bySender.pollFirstEntry().getValue().tokens();
                }
            }
        }

        List<Message> snapshot() {
            return List.copyOf(bySender.values());
        }
    }

    /** Dispatch each fetch to a platform thread and wait for its result. */
    public List<Message> loadWithJoin(Source source, int budget, int maxRetries) throws IOException {
        return load(cursor -> {
            try {
                return CompletableFuture.supplyAsync(() -> {
                    try {
                        return source.fetch(cursor);
                    } catch (IOException e) {
                        throw new CompletionException(e);
                    }
                }, executor).join();
            } catch (CompletionException e) {
                throw propagate(e.getCause() == null ? e : e.getCause());
            }
        }, budget, maxRetries);
    }

    /** Run the entire load on one virtual thread. */
    public CompletableFuture<List<Message>> loadWithVirtualThread(Source source, int budget, int maxRetries) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return load(source, budget, maxRetries);
            } catch (IOException e) {
                throw new CompletionException(e);
            }
        }, virtualThreadExecutor);
    }

    private sealed interface FetchResult permits Success, Failure {}
    private record Success(Page page) implements FetchResult {}
    private record Failure(Throwable cause) implements FetchResult {}

    /** Fetch on a virtual thread while the caller applies the window in page order. */
    public List<Message> loadWithPipeline(Source source, int budget, int maxRetries) throws IOException {
        var pages = new PageReader(source, maxRetries);
        var window = new Window(budget);
        var queue = new ArrayBlockingQueue<FetchResult>(1);
        var stopped = new AtomicBoolean();
        var producer = virtualThreadExecutor.submit(() -> {
            try {
                Page page;
                do {
                    page = pages.next();
                    if (stopped.get()) break;
                    queue.put(new Success(page));
                } while (page.nextCursor() != null);
            } catch (IOException | RuntimeException | Error | InterruptedException failure) {
                if (!stopped.get()) {
                    // A source may have restored the interrupt flag. Deliver the failure before exiting.
                    Thread.interrupted();
                    queue.put(new Failure(failure));
                }
            }
            return null;
        });

        try {
            while (true) {
                switch (queue.take()) {
                    case Failure failure -> throw propagate(failure.cause());
                    case Success success -> {
                        window.add(success.page());
                        if (success.page().nextCursor() == null) return window.snapshot();
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            var interrupted = new InterruptedIOException("Interrupted waiting for a page");
            interrupted.initCause(e);
            throw interrupted;
        } finally {
            // A failed or interrupted consumer must not leave a producer waiting on a full queue.
            stopped.set(true);
            producer.cancel(true);
        }
    }

    private static IOException propagate(Throwable failure) {
        if (failure instanceof IOException io) return io;
        if (failure instanceof RuntimeException runtime) throw runtime;
        if (failure instanceof Error error) throw error;
        return new IOException(failure);
    }
}
