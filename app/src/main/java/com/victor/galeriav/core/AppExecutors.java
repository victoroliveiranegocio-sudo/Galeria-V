package com.victor.galeriav.core;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Threads do app: um pool fixo de 4 para disco/banco/decode e o Handler
 * da thread principal para entregar resultados à UI.
 * Nada pesado roda na thread principal; quem chama agenda aqui.
 */
public final class AppExecutors {

    private static final ExecutorService IO = Executors.newFixedThreadPool(4, new ThreadFactory() {
        private final AtomicInteger seq = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "galeriav-io-" + seq.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    });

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
            MAIN.post(r);
        }
    }
}
