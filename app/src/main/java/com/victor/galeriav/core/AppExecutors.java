package com.victor.galeriav.core;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Threads do app: um pool fixo de 4 para disco/banco/decode e o Handler
 * da thread principal para entregar resultados à UI.
 * Nada pesado roda na thread principal; quem chama agenda aqui.
 */
public final class AppExecutors {

    private static final ExecutorService IO = new SafeExecutor(Executors.newFixedThreadPool(4, new ThreadFactory() {
        private final AtomicInteger seq = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "galeriav-io-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    }));

    /** Executor que nunca deixa exceção de fundo derrubar o processo. */
    private static final class SafeExecutor extends AbstractExecutorService {
        private final ExecutorService delegate;
        SafeExecutor(ExecutorService delegate) { this.delegate = delegate; }
        @Override public void execute(Runnable command) {
            delegate.execute(() -> {
                try { command.run(); }
                catch (Throwable t) { CrashLog.record(t); }
            });
        }
        @Override public void shutdown() { delegate.shutdown(); }
        @Override public List<Runnable> shutdownNow() { return delegate.shutdownNow(); }
        @Override public boolean isShutdown() { return delegate.isShutdown(); }
        @Override public boolean isTerminated() { return delegate.isTerminated(); }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit)
                throws InterruptedException { return delegate.awaitTermination(timeout, unit); }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private AppExecutors() {
    }

    /** Pool de entrada/saída (arquivo, MediaStore, decode). Nunca bloqueie a UI nele. */
    public static ExecutorService io() {
        return IO;
    }

    /** Handler da thread principal. */
    public static Handler main() {
        return MAIN;
    }

    /** Enfileira a tarefa na thread principal. */
    public static void post(Runnable r) {
        if (r != null) {
            MAIN.post(() -> {
                try { r.run(); }
                catch (Throwable t) { CrashLog.record(t); }
            });
        }
    }
}
