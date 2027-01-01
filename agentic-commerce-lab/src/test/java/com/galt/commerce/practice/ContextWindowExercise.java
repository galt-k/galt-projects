package com.galt.commerce.practice;

import com.galt.commerce.practice.ContextWindow.Message;
import com.galt.commerce.practice.ContextWindow.Page;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Run explicitly with mvn -Dtest=ContextWindowExercise test. */
@Timeout(5)
class ContextWindowExercise {
    enum Mode {
        DIRECT, JOIN, VIRTUAL, PIPELINE;

        List<Message> load(ContextWindow window, ContextWindow.Source source, int budget, int retries)
                throws IOException {
            return switch (this) {
                case DIRECT -> window.load(source, budget, retries);
                case JOIN -> window.loadWithJoin(source, budget, retries);
                case PIPELINE -> window.loadWithPipeline(source, budget, retries);
                case VIRTUAL -> {
                    try {
                        yield window.loadWithVirtualThread(source, budget, retries).join();
                    } catch (CompletionException failure) {
                        if (failure.getCause() instanceof IOException io) throw io;
                        if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
                        throw failure;
                    }
                }
            };
        }
    }

    @AfterEach
    void closeWindow() {
        window.close();
    }

    final ContextWindow window = new ContextWindow();
    final Message a = new Message("a", "buyer", 4);
    final Message b = new Message("b", "store", 3);
    final Message c = new Message("c", "assistant", 2);

    @ParameterizedTest
    @EnumSource(Mode.class)
    void pagesAndRetriesHaveSeparateLifecycles(Mode mode) throws IOException {
        List<String> calls = new ArrayList<>();
        var result = mode.load(window, cursor -> {
            calls.add(cursor);
            if (calls.size() == 1 || calls.size() == 3) throw new IOException("temporary");
            return cursor == null ? new Page(List.of(a), "next") : new Page(List.of(b, c), null);
        }, 5, 1);
        assertEquals(java.util.Arrays.asList(null, null, "next", "next"), calls);
        assertEquals(List.of(b, c), result);
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void cursorCycleStopsBeforeRefetch(Mode mode) {
        AtomicInteger calls = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> mode.load(window, cursor -> {
            assertTrue(calls.incrementAndGet() <= 3);
            return new Page(List.of(), "one".equals(cursor) ? "two" : "one");
        }, 5, 0));
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void replacesAtTailAndSkipsOversizedMessages(Mode mode) throws IOException {
        var newer = new Message("d", "buyer", 1);
        var large = new Message("e", "store", 11);
        assertEquals(List.of(b, c, newer), mode.load(window,
                cursor -> new Page(List.of(a, b, c, newer, large), null), 10, 0));
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void evictedSenderCanReturn(Mode mode) throws IOException {
        assertEquals(List.of(a), mode.load(window,
                cursor -> new Page(List.of(a, b, c, a), null), 5, 0));
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void attemptsAreBounded(Mode mode) {
        AtomicInteger calls = new AtomicInteger();
        assertThrows(IOException.class, () -> mode.load(window, cursor -> {
            assertTrue(calls.incrementAndGet() <= 3);
            throw new IOException("unavailable");
        }, 10, 2));
        assertEquals(3, calls.get());
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void validatesLimitsAndHandlesEmptyInput(Mode mode) throws IOException {
        assertEquals(List.of(), mode.load(window, cursor -> new Page(List.of(), null), 0, 0));
        assertThrows(IllegalArgumentException.class, () -> mode.load(window, cursor -> fail(), -1, 0));
        assertThrows(IllegalArgumentException.class, () -> mode.load(window, cursor -> fail(), 0, -1));
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void zeroBudgetRetainsOnlyZeroCostMessages(Mode mode) throws IOException {
        var free = new Message("free", "buyer", 0);
        assertEquals(List.of(free), mode.load(window, cursor -> new Page(List.of(free, a, b), null), 0, 0));
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void tokenTotalCannotOverflowBeforeEviction(Mode mode) throws IOException {
        var huge = new Message("huge", "third", Integer.MAX_VALUE);
        assertEquals(List.of(huge), mode.load(window,
                cursor -> new Page(List.of(a, b, huge), null), Integer.MAX_VALUE, 0));
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void replacementAcrossPagesMovesSenderToTailBeforeEviction(Mode mode) throws IOException {
        var newer = new Message("newer", "buyer", 4);
        assertEquals(List.of(newer, c), mode.load(window, cursor -> cursor == null
                ? new Page(List.of(a, b), "next")
                : new Page(List.of(newer, c), null), 7, 0));
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void lateFailurePreservesFinalException(Mode mode) {
        var last = new IOException("last attempt");
        var calls = new AtomicInteger();
        assertSame(last, assertThrows(IOException.class, () -> mode.load(window, cursor -> {
            if (cursor == null) return new Page(List.of(a), "next");
            if (calls.incrementAndGet() == 1) throw new IOException("try again");
            throw last;
        }, 5, 1)));
        assertEquals(2, calls.get());
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void uncheckedFailureIsNeverRetried(Mode mode) {
        var failure = new IllegalArgumentException("invalid page");
        var calls = new AtomicInteger();
        assertSame(failure, assertThrows(IllegalArgumentException.class, () -> mode.load(window, cursor -> {
            calls.incrementAndGet();
            throw failure;
        }, 5, 3)));
        assertEquals(1, calls.get());
    }

    @Test
    void interruptedProducerStillNotifiesConsumer() {
        var failure = new IOException("source interrupted");
        assertSame(failure, assertThrows(IOException.class, () -> window.loadWithPipeline(cursor -> {
            Thread.currentThread().interrupt();
            throw failure;
        }, 5, 0)));
    }
}
