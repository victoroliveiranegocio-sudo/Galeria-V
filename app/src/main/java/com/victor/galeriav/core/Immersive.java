package com.victor.galeriav.core;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import java.util.Collections;
import java.util.List;

/**
 * Tela cheia imersiva do app inteiro, nos dois modos de navegação do
 * POCO M6 Pro 4G (HyperOS): botões e gestos.
 *
 * As barras de status e de navegação ficam ocultas em todas as telas e
 * reaparecem temporariamente ao deslizar a partir da borda (comportamento
 * transitório do sistema), voltando a sumir sozinhas. O fundo e a mídia
 * desenham de ponta a ponta (edge-to-edge, inclusive sob o recorte da
 * câmera); já o conteúdo interativo recebe padding seguro calculado dos
 * insets — barras do sistema, recorte e área obrigatória de gestos — para
 * nunca ficar escondido atrás da barra de botões nem da área de gestos,
 * em nenhum dos dois modos.
 */
public final class Immersive {

    private Immersive() {
    }

    /**
     * Aplica (ou reaplica) o modo imersivo na janela da Activity.
     * Seguro chamar em onCreate, onResume e ao recuperar o foco: depois
     * de diálogos do sistema (permissão, seletor de arquivos) as barras
     * podem voltar, e reaplicar restaura a tela cheia sem piscar layout.
     */
    public static void apply(Activity activity) {
        try { applyInternal(activity); }
        catch (Throwable t) { CrashLog.record(t); }
    }

    private static void applyInternal(Activity activity) {
        if (activity == null) return;
        Window window = activity.getWindow();
        if (window == null) return;

        // Edge-to-edge: o conteúdo desenha atrás das barras.
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            // Sem véu de contraste automático sobre a barra de gestos:
            // o fundo do app já garante a legibilidade.
            window.setNavigationBarContrastEnforced(false);
            window.setStatusBarContrastEnforced(false);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(attrs);
        }

        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                // Deslizar da borda revela as barras só por um instante;
                // elas somem de novo sem o app precisar intervir. Vale
                // igual para navegação por botões e por gestos.
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.systemBars());
            }
        } else {
            // Android 9/10 (minSdk 26): imersivo "sticky" clássico, com
            // o mesmo revelar temporário ao deslizar da borda.
            View decor = window.getDecorView();
            decor.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    /**
     * Padding seguro a partir dos insets: barras do sistema (estáveis,
     * para reservar a área da barra de botões mesmo com ela oculta no
     * modo imersivo), recorte da câmera e gestos obrigatórios do sistema
     * (área do gesto de voltar/home no modo gestos). Cada lado pode ser
     * ligado/desligado: telas de mídia usam só nos overlays, para a foto
     * continuar de ponta a ponta.
     */
    public static void applySafePadding(View view, boolean left, boolean top,
                                        boolean right, boolean bottom) {
        if (view == null) return;
        view.setOnApplyWindowInsetsListener((v, insets) -> {
            // Tag Boolean.FALSE desliga o padding seguro (visualizador:
            // a mídia vai de ponta a ponta e só os overlays são seguros).
            if (Boolean.FALSE.equals(v.getTag())) {
                v.setPadding(0, 0, 0, 0);
                return insets;
            }
            int[] safe = safeInsets(insets);
            v.setPadding(left ? safe[0] : 0, top ? safe[1] : 0,
                    right ? safe[2] : 0, bottom ? safe[3] : 0);
            // Não consome: filhos e janelas flutuantes também recebem.
            return insets;
        });
        view.requestApplyInsets();
    }

    /**
     * Insets seguros [esquerda, topo, direita, baixo] em pixels.
     * Combina o maior valor entre barras atuais, barras estáveis (área
     * reservada mesmo com as barras ocultas), recorte e gestos
     * obrigatórios — assim o mesmo cálculo serve para o modo botões
     * (barra inferior alta) e para o modo gestos (área fina embaixo e
     * nas laterais), sem o conteúdo pular ao trocar de modo.
     */
    public static int[] safeInsets(WindowInsets insets) {
        int[] safe = new int[4];
        if (insets == null) return safe;
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets bars =
                    insets.getInsets(WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout());
            safe[0] = bars.left;
            safe[1] = bars.top;
            safe[2] = bars.right;
            safe[3] = bars.bottom;
            // Com as barras ocultas no imersivo, o inset atual pode vir
            // zerado; o "ignoring visibility" guarda a área reservada.
            android.graphics.Insets reserved = insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars()
                            | WindowInsets.Type.displayCutout());
            safe[0] = Math.max(safe[0], reserved.left);
            safe[1] = Math.max(safe[1], reserved.top);
            safe[2] = Math.max(safe[2], reserved.right);
            safe[3] = Math.max(safe[3], reserved.bottom);
        } else {
            safe[0] = Math.max(insets.getSystemWindowInsetLeft(),
                    insets.getStableInsetLeft());
            safe[1] = Math.max(insets.getSystemWindowInsetTop(),
                    insets.getStableInsetTop());
            safe[2] = Math.max(insets.getSystemWindowInsetRight(),
                    insets.getStableInsetRight());
            safe[3] = Math.max(insets.getSystemWindowInsetBottom(),
                    insets.getStableInsetBottom());
            if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                safe[0] = Math.max(safe[0], insets.getDisplayCutout().getSafeInsetLeft());
                safe[1] = Math.max(safe[1], insets.getDisplayCutout().getSafeInsetTop());
                safe[2] = Math.max(safe[2], insets.getDisplayCutout().getSafeInsetRight());
                safe[3] = Math.max(safe[3], insets.getDisplayCutout().getSafeInsetBottom());
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            // Teclado aberto (busca nos sites): conteúdo sobe junto,
            // nos dois modos de navegação.
            android.graphics.Insets ime =
                    insets.getInsets(WindowInsets.Type.ime());
            safe[3] = Math.max(safe[3], ime.bottom);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            // Área dos gestos obrigatórios (voltar das laterais, home de
            // baixo) no modo gestos do HyperOS.
            android.graphics.Insets gestures =
                    insets.getMandatorySystemGestureInsets();
            safe[0] = Math.max(safe[0], gestures.left);
            safe[1] = Math.max(safe[1], gestures.top);
            safe[2] = Math.max(safe[2], gestures.right);
            safe[3] = Math.max(safe[3], gestures.bottom);
        }
        return safe;
    }

    /**
     * Exclui a área de um controle pequeno (o botão único de três traços)
     * dos gestos do sistema, para o toque nele nunca virar gesto de
     * voltar/home no modo gestos. Áreas grandes (grades, visualizador,
     * navegador) NÃO são excluídas de propósito: o gesto de voltar das
     * bordas continua funcionando sobre elas, e o swipe interno do app
     * acontece fora da faixa estreita da borda.
     */
    public static void excludeFromSystemGestures(View view) {
        if (view == null || Build.VERSION.SDK_INT < 29) return;
        view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if (r > l && b > t) {
                List<Rect> rects = Collections.singletonList(
                        new Rect(0, 0, r - l, b - t));
                v.setSystemGestureExclusionRects(rects);
            }
        });
    }
}
