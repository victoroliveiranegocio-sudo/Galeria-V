package com.victor.galeriav.domain;

/** Formato/recorte das miniaturas. Java puro, sem android.*. */
public enum ThumbShape {
    SQUARE("Quadrada"),
    CIRCLE("Circular"),
    SQUIRCLE("Squircle"),
    ROUNDED("Arredondada"),
    PINTEREST("Pinterest"),
    FEED("Feed");

    private final String label;

    ThumbShape(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Lê pelo nome persistido; valor ausente ou inválido volta para o padrão dado. */
    public static ThumbShape fromName(String name, ThumbShape padrao) {
        if (name != null) {
            try {
                return valueOf(name.trim());
            } catch (IllegalArgumentException ignored) {
                // cai para o padrão abaixo
            }
        }
        return padrao != null ? padrao : SQUARE;
    }
}
