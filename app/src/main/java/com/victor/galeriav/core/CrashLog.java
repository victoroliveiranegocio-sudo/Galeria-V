package com.victor.galeriav.core;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Registro local do último erro (diagnóstico no próprio aparelho).
 * Grava só data, thread e stack trace em arquivo privado do app —
 * nada é enviado para fora. Exibido em Configurações > Sobre para o
 * usuário poder mostrar o que aconteceu se algo falhar.
 */
public final class CrashLog {

    private static final String FILE = "ultimo-erro.txt";
    private static volatile Context app;
    private static volatile boolean installed;

    private CrashLog() {
    }

    /** Instala o capturador global (uma vez) e guarda o contexto. */
    public static void install(Context context) {
        try {
            if (context != null) {
                app = context.getApplicationContext() != null
                        ? context.getApplicationContext() : context;
            }
            if (installed) return;
            installed = true;
            final Thread.UncaughtExceptionHandler previous =
                    Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
                record(thread, error);
                if (previous != null) previous.uncaughtException(thread, error);
            });
        } catch (Throwable ignored) {
            // Diagnóstico nunca pode derrubar o app.
        }
    }

    /** Registra um erro tratado (fallback) sem derrubar o app. */
    public static void record(Throwable error) {
        record(Thread.currentThread(), error);
    }

    private static void record(Thread thread, Throwable error) {
        try {
            Context ctx = app;
            if (ctx == null || error == null) return;
            StringWriter sw = new StringWriter();
            error.printStackTrace(new PrintWriter(sw));
            String text = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.ROOT)
                    .format(new Date())
                    + " · thread " + (thread != null ? thread.getName() : "?")
                    + "\n" + sw.toString();
            if (text.length() > 6000) text = text.substring(0, 6000);
            File out = new File(ctx.getFilesDir(), FILE);
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(text.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }

    /** Último erro registrado, ou null se nenhum. */
    public static String last(Context context) {
        try {
            Context ctx = context != null ? context : app;
            if (ctx == null) return null;
            File f = new File(ctx.getFilesDir(), FILE);
            if (!f.isFile() || f.length() == 0 || f.length() > 65536) return null;
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
