package com.victor.galeriav.domain;

/**
 * Esquema de harmonia de cores a partir da cor base do tema.
 * Os deslocamentos são em graus no círculo de matiz (HSV), sempre com a
 * cor base primeiro (0°). Java puro, sem android.*.
 */
public enum Harmony {
    ANALOGA("Análoga", new float[]{0f, 30f, -30f}),
    // Complementar tem só duas cores de matiz (base + oposta); o terceiro
    // acento da interface é um tom claro da complementar, derivado no
    // ThemeEngine — nada de repetir 180° fingindo uma terceira cor.
    COMPLEMENTAR("Complementar", new float[]{0f, 180f}),
    MONOCROMATICA("Monocromática", new float[]{0f, 0f, 0f}),
    TRIADE("Tríade", new float[]{0f, 120f, 240f}),
    QUADRUPLA("Quádrupla", new float[]{0f, 90f, 180f, 270f}),
    DIVIDIDA("Complementar dividida", new float[]{0f, 150f, 210f});

    private final String label;
    private final float[] offsets;

    Harmony(String label, float[] offsets) {
        this.label = label;
        this.offsets = offsets;
    }

    public String label() {
        return label;
    }

    /** Deslocamentos de matiz em graus (cópia, para ninguém alterar o enum). */
    public float[] offsets() {
        return offsets.clone();
    }

    /** Lê pelo nome persistido; valor ausente ou inválido volta para o padrão dado. */
    public static Harmony fromName(String name, Harmony padrao) {
        if (name != null) {
            try {
                return valueOf(name.trim());
            } catch (IllegalArgumentException ignored) {
                // cai para o padrão abaixo
            }
        }
        return padrao != null ? padrao : ANALOGA;
    }
}
