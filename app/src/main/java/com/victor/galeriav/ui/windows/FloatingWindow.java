package com.victor.galeriav.ui.windows;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.victor.galeriav.core.Immersive;
import com.victor.galeriav.core.Ui;
import com.victor.galeriav.data.FontStore;
import com.victor.galeriav.data.Prefs;
import com.victor.galeriav.theme.ThemeEngine;

import java.util.ArrayList;
import java.util.WeakHashMap;

/**
 * Janela flutuante estilo DrawingV: véu translúcido sobre a tela, cartão
 * arredondado translúcido com sombra, entrada com fade + escala.
 * Toque fora do cartão (ou tecla voltar) fecha; janelas empilham, e
 * {@link #dismissTop(Activity)} fecha só a do topo.
 */
public final class FloatingWindow {

    private FloatingWindow() {
    }

    /** Pilha de janelas abertas por Activity (chave fraca: não vaza a tela). */
    private static final WeakHashMap<Activity, ArrayList<View>> PILHAS = new WeakHashMap<>();

    /** Mostra uma janela com título (pode ser null/vazio) e conteúdo livre. */
    public static void show(Activity activity, String title, View content) {
        if (activity == null || activity.isFinishing() || content == null) {
            return;
        }
        Context ctx = activity;
        Prefs prefs = Prefs.get(ctx);
        ThemeEngine.Colors colors = ThemeEngine.colors(prefs);
        Typeface font = FontStore.typeface(ctx, prefs.fontName());

        // Véu que cobre a tela inteira e captura o toque fora do cartão.
        FrameLayout veil = new FrameLayout(ctx);
        // Véu de ponta a ponta, cartão dentro da área segura dos
        // insets (botões e gestos), mesmo em tela cheia imersiva.
        Immersive.applySafePadding(veil, true, true, true, true);
        veil.setBackgroundColor(colors.veil);
        veil.setClickable(true);
        veil.setFocusable(true);
        veil.setFocusableInTouchMode(true);
        veil.setOnClickListener(v -> dismissView(activity, veil));
        veil.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                dismissView(activity, veil);
                return true;
            }
            return false;
        });

        // Cartão translúcido arredondado com borda sutil e sombra projetada.
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = Ui.rounded(colors.cardVeil, 24f, ctx);
        cardBg.setStroke(Ui.dp(ctx, 1f), ThemeEngine.withAlpha(colors.accent, 0.35f));
        card.setBackground(cardBg);
        card.setElevation(Ui.dp(ctx, 14f));
        card.setClickable(true); // consome o toque: não fecha ao tocar no cartão
        int pad = Ui.dp(ctx, 20f);
        card.setPadding(pad, Ui.dp(ctx, 16f), pad, Ui.dp(ctx, 16f));

        if (title != null && !title.trim().isEmpty()) {
            TextView titleView = Ui.text(ctx, title, 19f, prefs.fontColor());
            titleView.setTypeface(font, Typeface.BOLD);
            Ui.applyTextShadow(titleView, prefs.amoled());
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tp.bottomMargin = Ui.dp(ctx, 10f);
            card.addView(titleView, tp);
        }

        applyFont(content, font);
        // Conteúdo alto rola dentro do cartão; listas já rolam por si.
        View body = content;
        if (!(content instanceof ScrollView) && !(content instanceof AbsListView)) {
            ScrollView scroll = new ScrollView(ctx);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(content, new ScrollView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            body = scroll;
        }
        card.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int cardW = Math.min((int) (screenW * 0.88f), Ui.dp(ctx, 520f));
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                cardW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        veil.addView(card, cardParams);

        ViewGroup root = activity.findViewById(android.R.id.content);
        if (root == null) {
            return;
        }
        root.addView(veil, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stack(activity).add(veil);
        veil.requestFocus();

        // Entrada: véu em fade, cartão com fade + escala a partir de 0,92.
        veil.setAlpha(0f);
        veil.animate().alpha(1f).setDuration(180).start();
        card.setAlpha(0f);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start();
    }

    /** Confirmação com duas ações em texto (sem botões): cancelar / confirmar. */
    public static void confirm(Activity activity, String title, String msg,
                               String okLabel, Runnable onOk) {
        if (activity == null) {
            return;
        }
        Context ctx = activity;
        Prefs prefs = Prefs.get(ctx);
        ThemeEngine.Colors colors = ThemeEngine.colors(prefs);

        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView msgView = Ui.text(ctx, msg == null ? "" : msg, 15f,
                ThemeEngine.withAlpha(prefs.fontColor(), 0.88f));
        msgView.setLineSpacing(0f, 1.25f);
        content.addView(msgView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ap.topMargin = Ui.dp(ctx, 14f);
        content.addView(actions, ap);

        TextView cancel = actionText(ctx, prefs, "Cancelar",
                ThemeEngine.withAlpha(prefs.fontColor(), 0.75f), false);
        cancel.setOnClickListener(v -> dismissTop(activity));
        actions.addView(cancel);

        TextView ok = actionText(ctx, prefs,
                okLabel == null || okLabel.isEmpty() ? "Confirmar" : okLabel,
                colors.accent, true);
        ok.setOnClickListener(v -> {
            dismissTop(activity);
            if (onOk != null) {
                onOk.run();
            }
        });
        actions.addView(ok);

        show(activity, title, content);
    }

    /** Mensagem simples com uma ação "Entendi". */
    public static void message(Activity activity, String title, String msg) {
        if (activity == null) {
            return;
        }
        Context ctx = activity;
        Prefs prefs = Prefs.get(ctx);
        ThemeEngine.Colors colors = ThemeEngine.colors(prefs);

        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView msgView = Ui.text(ctx, msg == null ? "" : msg, 15f,
                ThemeEngine.withAlpha(prefs.fontColor(), 0.88f));
        msgView.setLineSpacing(0f, 1.25f);
        content.addView(msgView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ap.topMargin = Ui.dp(ctx, 14f);
        content.addView(actions, ap);

        TextView ok = actionText(ctx, prefs, "Entendi", colors.accent, true);
        ok.setOnClickListener(v -> dismissTop(activity));
        actions.addView(ok);

        show(activity, title, content);
    }

    /** Fecha a janela do topo da pilha, se houver alguma. */
    public static void dismissTop(Activity activity) {
        if (activity == null) {
            return;
        }
        ArrayList<View> stack = PILHAS.get(activity);
        if (stack == null) {
            return;
        }
        prune(stack);
        if (!stack.isEmpty()) {
            dismissView(activity, stack.get(stack.size() - 1));
        }
    }

    /** Há alguma janela flutuante aberta nesta Activity? */
    public static boolean hasOpen(Activity activity) {
        if (activity == null) {
            return false;
        }
        ArrayList<View> stack = PILHAS.get(activity);
        if (stack == null) {
            return false;
        }
        prune(stack);
        return !stack.isEmpty();
    }

    // ------------------------------------------------------------------
    // Internos
    // ------------------------------------------------------------------

    private static ArrayList<View> stack(Activity activity) {
        ArrayList<View> stack = PILHAS.get(activity);
        if (stack == null) {
            stack = new ArrayList<>();
            PILHAS.put(activity, stack);
        }
        prune(stack);
        return stack;
    }

    /** Remove da pilha janelas já retiradas da hierarquia. */
    private static void prune(ArrayList<View> stack) {
        for (int i = stack.size() - 1; i >= 0; i--) {
            if (stack.get(i).getParent() == null) {
                stack.remove(i);
            }
        }
    }

    private static void dismissView(Activity activity, View veil) {
        ArrayList<View> stack = PILHAS.get(activity);
        if (stack != null) {
            stack.remove(veil);
        }
        if (veil.getParent() == null) {
            return;
        }
        // Saída espelhada da entrada: fade + leve redução de escala.
        View card = veil instanceof ViewGroup && ((ViewGroup) veil).getChildCount() > 0
                ? ((ViewGroup) veil).getChildAt(0) : null;
        veil.animate().alpha(0f).setDuration(150).withEndAction(() -> {
            ViewGroup parent = (ViewGroup) veil.getParent();
            if (parent != null) {
                parent.removeView(veil);
            }
        }).start();
        if (card != null) {
            card.animate().scaleX(0.94f).scaleY(0.94f).setDuration(150).start();
        }
    }

    /** Ação em texto tocável (o app não usa botões), com área de toque confortável. */
    private static TextView actionText(Context ctx, Prefs prefs, String label,
                                       int color, boolean bold) {
        TextView tv = Ui.text(ctx, label, 15f, color);
        tv.setTypeface(FontStore.typeface(ctx, prefs.fontName()),
                bold ? Typeface.BOLD : Typeface.NORMAL);
        int padH = Ui.dp(ctx, 14f);
        int padV = Ui.dp(ctx, 10f);
        tv.setPadding(padH, padV, padH, padV);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    /** Aplica a fonte do usuário a todos os textos do conteúdo. */
    private static void applyFont(View view, Typeface font) {
        if (font == null) {
            return;
        }
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            int style = tv.getTypeface() != null ? tv.getTypeface().getStyle() : Typeface.NORMAL;
            tv.setTypeface(font, style);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyFont(group.getChildAt(i), font);
            }
        }
    }
}
