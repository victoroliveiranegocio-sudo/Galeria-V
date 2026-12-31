package com.victor.galeriav.ui.viewer;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.victor.galeriav.core.Host;
import com.victor.galeriav.core.Immersive;
import com.victor.galeriav.core.Ui;
import com.victor.galeriav.data.FontStore;
import com.victor.galeriav.data.Prefs;
import com.victor.galeriav.data.TrashManager;
import com.victor.galeriav.domain.MediaItem;
import com.victor.galeriav.domain.TransitionStyle;
import com.victor.galeriav.media.ThumbLoader;
import com.victor.galeriav.theme.Glass;
import com.victor.galeriav.theme.ThemeEngine;
import com.victor.galeriav.ui.windows.FloatingWindow;
import com.victor.galeriav.ui.windows.MediaActions;

import java.util.ArrayList;
import java.util.List;

/**
 * Visualizador em tela cheia: arrastar/swipe troca de mídia com a transição
 * escolhida nas preferências, pinch faz zoom básico (arrastar move a imagem
 * ampliada, toque duplo alterna o zoom), toque mostra/oculta as informações
 * e toque longo abre opções (compartilhar, editar em outro app,
 * informações, excluir para a lixeira). Vídeo mostra miniatura grande
 * com selo de reprodução; tocar abre o player do sistema. O único
 * controle é o ícone de girar a tela no canto inferior esquerdo
 * (retrato/paisagem), sem brigar com o botão único de três traços,
 * que fica oculto aqui e mora no canto inferior direito.
 */
public final class ViewerScreen {

    private ViewerScreen() {
    }

    private static final class State {
        Host host;
        Context ctx;
        Prefs prefs;
        ThemeEngine.Colors colors;
        Typeface font;
        List<MediaItem> items = new ArrayList<>();
        int index;
        FrameLayout root;
        ImageView image;
        TextView playBadge;
        LinearLayout infoBar;
        TextView infoName;
        TextView infoDetail;
        TextView counter;
        TextView rotateButton;
        boolean infoVisible = true;
        boolean animating;
        int loadToken;
        int scope;
        // Zoom e arrasto
        float scale = 1f;
        float transX;
        float transY;
        float downX;
        float downY;
        float lastX;
        float lastY;
        boolean dragging;
        VelocityTracker velocity;
        ScaleGestureDetector scaleDetector;
        GestureDetector gestureDetector;
    }

    public static View create(Host host, List<MediaItem> list, int index) {
        State s = new State();
        s.host = host;
        s.ctx = host.activity();
        s.prefs = Prefs.get(s.ctx);
        s.colors = ThemeEngine.colors(s.prefs);
        s.font = FontStore.typeface(s.ctx, s.prefs.fontName());
        if (list != null) {
            s.items = new ArrayList<>(list);
        }
        s.index = s.items.isEmpty() ? 0
                : Math.max(0, Math.min(index, s.items.size() - 1));

        s.scope = ThumbLoader.newScope();
        s.root = new FrameLayout(s.ctx);
        final int scope = s.scope;
        s.root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                ThumbLoader.cancelScope(scope);
            }
        });
        // Tela cheia sobre preto (puro no AMOLED, tom do tema nos demais).
        s.root.setBackgroundColor(s.prefs.amoled() ? Color.BLACK
                : ThemeEngine.mix(Color.BLACK, s.colors.bg, 0.35f));

        s.image = new ImageView(s.ctx);
        s.image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        s.image.setCameraDistance(Ui.dp(s.ctx, 1200f));
        s.root.addView(s.image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Selo de reprodução central para vídeos, no accent4.
        s.playBadge = text(s, "▶", 30f, Color.WHITE, true);
        s.playBadge.setGravity(Gravity.CENTER);
        Ui.applyTextShadow(s.playBadge, s.prefs.amoled());
        s.playBadge.setBackground(Glass.circle(s.ctx, s.colors, 0.75f));
        Glass.elevate(s.playBadge, s.ctx, 8f);
        int badge = Ui.dp(s.ctx, 80f);
        s.root.addView(s.playBadge, new FrameLayout.LayoutParams(badge, badge, Gravity.CENTER));

        // Contador no topo, no accent3 da harmonia.
        s.counter = text(s, "", 13f, s.colors.accent3, true);
        Ui.applyTextShadow(s.counter, s.prefs.amoled());
        s.counter.setBackground(Glass.drawable(s.ctx, s.colors, 999f, 0.6f));
        Glass.elevate(s.counter, s.ctx, 6f);
        int cp = Ui.dp(s.ctx, 10f);
        s.counter.setPadding(cp, Ui.dp(s.ctx, 4f), cp, Ui.dp(s.ctx, 4f));
        FrameLayout.LayoutParams counterParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        counterParams.topMargin = Ui.dp(s.ctx, 14f);
        s.root.addView(s.counter, counterParams);

        // Barra de informações inferior (toque mostra/oculta).
        s.infoBar = new LinearLayout(s.ctx);
        s.infoBar.setOrientation(LinearLayout.VERTICAL);
        s.infoBar.setBackground(Glass.drawable(s.ctx, s.colors, Glass.CARD_RADIUS_DP, 0.7f));
        Glass.elevate(s.infoBar, s.ctx, 10f);
        int pad = Ui.dp(s.ctx, 16f);
        s.infoBar.setPadding(pad, Ui.dp(s.ctx, 12f), pad, Ui.dp(s.ctx, 14f));
        s.infoName = text(s, "", 16f, s.prefs.fontColor(), true);
        s.infoName.setMaxLines(1);
        s.infoName.setEllipsize(TextUtils.TruncateAt.END);
        Ui.applyTextShadow(s.infoName, s.prefs.amoled());
        s.infoBar.addView(s.infoName);
        s.infoDetail = text(s, "", 13f,
                ThemeEngine.withAlpha(s.prefs.fontColor(), 0.85f), false);
        s.infoDetail.setLineSpacing(0f, 1.25f);
        Ui.applyTextShadow(s.infoDetail, s.prefs.amoled());
        s.infoBar.addView(s.infoDetail);
        s.root.addView(s.infoBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        // Ícone de girar a tela no canto inferior esquerdo, sobre a
        // barra de informações (que ganha respiro à esquerda para o
        // texto não ficar atrás dele), numa bolha de vidro Liquid
        // Glass como o botão de três traços.
        s.rotateButton = text(s, "↻", 22f, Color.WHITE, true);
        s.rotateButton.setGravity(Gravity.CENTER);
        s.rotateButton.setContentDescription("Girar a tela");
        Ui.applyTextShadow(s.rotateButton, s.prefs.amoled());
        s.rotateButton.setBackground(Glass.circle(s.ctx, s.colors, 0.6f));
        Glass.elevate(s.rotateButton, s.ctx, 10f);
        int rotateSize = Ui.dp(s.ctx, 54f);
        FrameLayout.LayoutParams rotateParams = new FrameLayout.LayoutParams(
                rotateSize, rotateSize, Gravity.BOTTOM | Gravity.START);
        rotateParams.leftMargin = Ui.dp(s.ctx, 14f);
        rotateParams.bottomMargin = Ui.dp(s.ctx, 14f);
        s.root.addView(s.rotateButton, rotateParams);
        // Toque nunca vira gesto de voltar/home no modo gestos.
        Immersive.excludeFromSystemGestures(s.rotateButton);
        s.rotateButton.setOnClickListener(v -> {
            v.animate().rotationBy(90f).setDuration(340)
                    .setInterpolator(Glass.spring()).start();
            s.host.toggleViewerOrientation();
        });

        // Foto de ponta a ponta; contador e barra de informações
        // respeitam a área segura (barra de botões e gestos do POCO).
        final int counterBase = Ui.dp(s.ctx, 14f);
        final int infoBase = Ui.dp(s.ctx, 14f);
        s.root.setOnApplyWindowInsetsListener((v, insets) -> {
            int[] safe = Immersive.safeInsets(insets);
            FrameLayout.LayoutParams cp2 =
                    (FrameLayout.LayoutParams) s.counter.getLayoutParams();
            cp2.topMargin = counterBase + safe[1];
            s.counter.setLayoutParams(cp2);
            // Respiro à esquerda para o ícone de girar a tela.
            s.infoBar.setPadding(pad + safe[0] + Ui.dp(s.ctx, 56f),
                    Ui.dp(s.ctx, 12f),
                    pad + safe[2], infoBase + safe[3]);
            FrameLayout.LayoutParams rp =
                    (FrameLayout.LayoutParams) s.rotateButton.getLayoutParams();
            rp.leftMargin = Ui.dp(s.ctx, 14f) + safe[0];
            rp.bottomMargin = Ui.dp(s.ctx, 14f) + safe[3];
            s.rotateButton.setLayoutParams(rp);
            return insets;
        });
        s.root.requestApplyInsets();

        setupGestures(s);
        if (s.items.isEmpty()) {
            s.infoName.setText("Nenhuma mídia para mostrar.");
            s.playBadge.setVisibility(View.GONE);
        } else {
            showCurrent(s);
        }
        return s.root;
    }

    // ------------------------------------------------------------------
    // Exibição da mídia atual
    // ------------------------------------------------------------------

    private static MediaItem current(State s) {
        return s.items.isEmpty() ? null : s.items.get(s.index);
    }

    private static void showCurrent(State s) {
        MediaItem item = current(s);
        if (item == null) {
            return;
        }
        resetZoom(s);
        s.counter.setText((s.index + 1) + " / " + s.items.size());
        s.infoName.setText(item.name);
        s.infoDetail.setText(detailText(item));
        s.playBadge.setVisibility(item.isVideo() ? View.VISIBLE : View.GONE);

        int screenW = s.ctx.getResources().getDisplayMetrics().widthPixels;
        int screenH = s.ctx.getResources().getDisplayMetrics().heightPixels;
        final int token = ++s.loadToken;
        s.image.setImageDrawable(null);
        // Bitmap amostrado no tamanho da tela, sem recorte (proporção real).
        ThumbLoader.loadBitmap(s.ctx, item.uri, screenW, screenH, bitmap -> {
            if (token == s.loadToken && bitmap != null) {
                s.image.setImageBitmap(bitmap);
            }
        }, s.scope);
        preloadNeighbors(s, screenW, screenH);
    }

    /** Pré-carrega vizinhas para o swipe responder sem espera. */
    private static void preloadNeighbors(State s, int w, int h) {
        for (int d = -1; d <= 1; d += 2) {
            int i = s.index + d;
            if (i >= 0 && i < s.items.size()) {
                ThumbLoader.loadBitmap(s.ctx, s.items.get(i).uri, w, h, bitmap -> {
                }, s.scope);
            }
        }
    }

    private static String detailText(MediaItem item) {
        StringBuilder sb = new StringBuilder();
        sb.append(item.sizeLabel()).append("  •  ").append(item.dateLabel());
        if (!item.dimsLabel().isEmpty()) {
            sb.append("  •  ").append(item.dimsLabel());
        }
        sb.append("  •  ").append(item.format());
        if (item.ratioLabel() != null && !item.ratioLabel().isEmpty()) {
            sb.append("  •  ").append(item.ratioLabel());
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Navegação com a transição das preferências
    // ------------------------------------------------------------------

    private static void goTo(State s, int newIndex) {
        if (s.animating || newIndex < 0 || newIndex >= s.items.size()
                || newIndex == s.index) {
            animateBack(s);
            return;
        }
        final int direction = newIndex > s.index ? 1 : -1;
        TransitionStyle style = s.prefs.transition();
        if (style == TransitionStyle.NONE) {
            s.index = newIndex;
            showCurrent(s);
            return;
        }
        s.animating = true;
        int width = s.root.getWidth() > 0 ? s.root.getWidth()
                : s.ctx.getResources().getDisplayMetrics().widthPixels;
        long outMs = 160;
        long inMs = 300;

        // Fase de saída da mídia atual.
        switch (style) {
            case FADE:
                s.image.animate().alpha(0f).setDuration(outMs)
                        .withEndAction(() -> enterPhase(s, newIndex, direction, style, width, inMs))
                        .start();
                break;
            case SLIDE:
                s.image.animate().translationX(-direction * width * 0.45f).alpha(0.25f)
                        .setDuration(outMs)
                        .withEndAction(() -> enterPhase(s, newIndex, direction, style, width, inMs))
                        .start();
                break;
            case ZOOM:
                s.image.animate().scaleX(0.82f).scaleY(0.82f).alpha(0f).setDuration(outMs)
                        .withEndAction(() -> enterPhase(s, newIndex, direction, style, width, inMs))
                        .start();
                break;
            case FLIP:
                s.image.animate().rotationY(-direction * 88f).alpha(0.3f).setDuration(outMs)
                        .withEndAction(() -> enterPhase(s, newIndex, direction, style, width, inMs))
                        .start();
                break;
            default:
                s.index = newIndex;
                s.animating = false;
                showCurrent(s);
                break;
        }
    }

    /** Troca a mídia e anima a entrada conforme o estilo. */
    private static void enterPhase(State s, int newIndex, int direction,
                                   TransitionStyle style, int width, long inMs) {
        s.index = newIndex;
        showCurrent(s); // também zera zoom/translação
        switch (style) {
            case FADE:
                s.image.setAlpha(0f);
                s.image.animate().alpha(1f).setDuration(inMs)
                        .setInterpolator(Glass.spring())
                        .withEndAction(() -> s.animating = false).start();
                break;
            case SLIDE:
                s.image.setTranslationX(direction * width * 0.45f);
                s.image.setAlpha(0.25f);
                s.image.animate().translationX(0f).alpha(1f).setDuration(inMs)
                        .setInterpolator(Glass.spring())
                        .withEndAction(() -> s.animating = false).start();
                break;
            case ZOOM:
                s.image.setScaleX(1.18f);
                s.image.setScaleY(1.18f);
                s.image.setAlpha(0f);
                s.image.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(inMs)
                        .setInterpolator(Glass.spring())
                        .withEndAction(() -> s.animating = false).start();
                break;
            case FLIP:
                s.image.setRotationY(direction * 88f);
                s.image.setAlpha(0.3f);
                s.image.animate().rotationY(0f).alpha(1f).setDuration(inMs)
                        .setInterpolator(Glass.spring())
                        .withEndAction(() -> s.animating = false).start();
                break;
            default:
                s.animating = false;
                break;
        }
    }

    /** Volta a imagem ao lugar (swipe curto ou fim da lista). */
    private static void animateBack(State s) {
        if (s.scale > 1.01f) {
            return;
        }
        s.image.animate().translationX(0f).translationY(0f).alpha(1f)
                .setDuration(260).setInterpolator(Glass.spring()).start();
        s.transX = 0f;
        s.transY = 0f;
    }

    // ------------------------------------------------------------------
    // Gestos: swipe, pinch zoom, arrastar ampliado, toque, toque longo
    // ------------------------------------------------------------------

    private static void setupGestures(State s) {
        s.scaleDetector = new ScaleGestureDetector(s.ctx,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        float newScale = clamp(s.scale * detector.getScaleFactor(), 1f, 4f);
                        s.scale = newScale;
                        if (s.scale <= 1.01f) {
                            s.transX = 0f;
                            s.transY = 0f;
                        }
                        applyTransform(s);
                        return true;
                    }
                });

        s.gestureDetector = new GestureDetector(s.ctx,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onSingleTapConfirmed(MotionEvent e) {
                        MediaItem item = current(s);
                        if (item != null && item.isVideo() && s.scale <= 1.01f) {
                            openVideoPlayer(s, item);
                        } else {
                            toggleInfo(s);
                        }
                        return true;
                    }

                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        MediaItem item = current(s);
                        if (item != null && !item.isVideo()) {
                            float target = s.scale > 1.01f ? 1f : 2.5f;
                            s.scale = target;
                            if (target == 1f) {
                                s.transX = 0f;
                                s.transY = 0f;
                            }
                            s.image.animate().scaleX(target).scaleY(target)
                                    .translationX(s.transX).translationY(s.transY)
                                    .setDuration(220).start();
                        }
                        return true;
                    }

                    @Override
                    public void onLongPress(MotionEvent e) {
                        MediaItem item = current(s);
                        if (item != null) {
                            showOptions(s, item);
                        }
                    }
                });

        s.root.setOnTouchListener((view, event) -> {
            s.scaleDetector.onTouchEvent(event);
            s.gestureDetector.onTouchEvent(event);
            if (s.animating) {
                return true;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    s.downX = event.getX();
                    s.downY = event.getY();
                    s.lastX = event.getX();
                    s.lastY = event.getY();
                    s.dragging = false;
                    if (s.velocity != null) {
                        s.velocity.recycle();
                    }
                    s.velocity = VelocityTracker.obtain();
                    s.velocity.addMovement(event);
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    // Segundo dedo: cancela o arrasto e deixa o pinch agir.
                    s.dragging = false;
                    break;
                case MotionEvent.ACTION_POINTER_UP: {
                    // Um dedo saiu do pinch: reancora no dedo que ficou,
                    // para a imagem não dar salto no próximo movimento.
                    int remaining = event.getActionIndex() == 0 ? 1 : 0;
                    if (remaining < event.getPointerCount()) {
                        s.downX = event.getX(remaining);
                        s.downY = event.getY(remaining);
                        s.lastX = s.downX;
                        s.lastY = s.downY;
                    }
                    s.dragging = false;
                    break;
                }
                case MotionEvent.ACTION_MOVE:
                    if (s.velocity != null) {
                        s.velocity.addMovement(event);
                    }
                    if (event.getPointerCount() == 1 && !s.scaleDetector.isInProgress()) {
                        float dx = event.getX() - s.lastX;
                        float dy = event.getY() - s.lastY;
                        float totalX = event.getX() - s.downX;
                        float totalY = event.getY() - s.downY;
                        if (s.scale > 1.01f) {
                            // Ampliado: arrastar move a imagem.
                            s.transX = clampPan(s, s.transX + dx, true);
                            s.transY = clampPan(s, s.transY + dy, false);
                            applyTransform(s);
                            s.dragging = true;
                        } else if (Math.abs(totalX) > Ui.dp(s.ctx, 12f)
                                && Math.abs(totalX) > Math.abs(totalY)) {
                            // Sem zoom: a imagem acompanha o dedo no swipe.
                            s.dragging = true;
                            s.transX = totalX;
                            s.image.setTranslationX(totalX);
                            float fade = 1f - Math.min(0.35f,
                                    Math.abs(totalX) / Math.max(1, s.root.getWidth()) * 0.5f);
                            s.image.setAlpha(fade);
                        }
                    }
                    s.lastX = event.getX();
                    s.lastY = event.getY();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (s.dragging && s.scale <= 1.01f
                            && event.getActionMasked() == MotionEvent.ACTION_UP) {
                        float totalX = event.getX() - s.downX;
                        float velocityX = 0f;
                        if (s.velocity != null) {
                            s.velocity.computeCurrentVelocity(1000);
                            velocityX = s.velocity.getXVelocity();
                        }
                        float threshold = Ui.dp(s.ctx, 72f);
                        if (totalX < -threshold || velocityX < -900f) {
                            goTo(s, s.index + 1);
                        } else if (totalX > threshold || velocityX > 900f) {
                            goTo(s, s.index - 1);
                        } else {
                            animateBack(s);
                        }
                    }
                    s.dragging = false;
                    if (s.velocity != null) {
                        s.velocity.recycle();
                        s.velocity = null;
                    }
                    break;
                default:
                    break;
            }
            return true;
        });
    }

    private static void applyTransform(State s) {
        s.image.setScaleX(s.scale);
        s.image.setScaleY(s.scale);
        s.image.setTranslationX(s.transX);
        s.image.setTranslationY(s.transY);
    }

    /** Limita o deslocamento da imagem ampliada para não fugir da tela. */
    private static float clampPan(State s, float value, boolean horizontal) {
        int size = horizontal ? s.root.getWidth() : s.root.getHeight();
        if (size <= 0) {
            return value;
        }
        float max = size * (s.scale - 1f) / 2f;
        return clamp(value, -max, max);
    }

    private static void resetZoom(State s) {
        s.scale = 1f;
        s.transX = 0f;
        s.transY = 0f;
        s.image.animate().cancel();
        s.image.setScaleX(1f);
        s.image.setScaleY(1f);
        s.image.setTranslationX(0f);
        s.image.setTranslationY(0f);
        s.image.setRotationY(0f);
        s.image.setAlpha(1f);
    }

    private static void toggleInfo(State s) {
        s.infoVisible = !s.infoVisible;
        float target = s.infoVisible ? 1f : 0f;
        s.infoBar.animate().alpha(target).setDuration(200).start();
        s.counter.animate().alpha(target).setDuration(200).start();
        s.infoBar.setVisibility(View.VISIBLE);
        s.counter.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------------
    // Vídeo, opções e exclusão
    // ------------------------------------------------------------------

    private static void openVideoPlayer(State s, MediaItem item) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        String type = item.mime != null && !item.mime.isEmpty() ? item.mime : "video/*";
        intent.setDataAndType(Uri.parse(item.uri), type);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            s.host.activity().startActivity(intent);
        } catch (ActivityNotFoundException e) {
            s.host.toast("Nenhum player de vídeo encontrado no aparelho.");
        }
    }

    private static void showOptions(State s, MediaItem item) {
        LinearLayout content = new LinearLayout(s.ctx);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView share = optionRow(s, "Compartilhar", s.prefs.fontColor());
        share.setOnClickListener(v -> {
            FloatingWindow.dismissTop(s.host.activity());
            MediaActions.share(s.host, item);
        });
        content.addView(share);

        if (!item.isVideo()) {
            TextView edit = optionRow(s, "Editar em outro app", s.prefs.fontColor());
            edit.setOnClickListener(v -> {
                FloatingWindow.dismissTop(s.host.activity());
                MediaActions.edit(s.host, item);
            });
            content.addView(edit);
        }

        TextView info = optionRow(s, "Informações", s.prefs.fontColor());
        info.setOnClickListener(v -> {
            FloatingWindow.dismissTop(s.host.activity());
            showInfo(s, item);
        });
        content.addView(info);

        if (item.isVideo()) {
            TextView play = optionRow(s, "Assistir ao vídeo", s.prefs.fontColor());
            play.setOnClickListener(v -> {
                FloatingWindow.dismissTop(s.host.activity());
                openVideoPlayer(s, item);
            });
            content.addView(play);
        }

        String deleteLabel = s.prefs.trashEnabled() ? "Mover para a lixeira" : "Excluir";
        TextView delete = optionRow(s, deleteLabel, 0xFFFF6B6B);
        delete.setOnClickListener(v -> {
            FloatingWindow.dismissTop(s.host.activity());
            confirmDelete(s, item);
        });
        content.addView(delete);

        FloatingWindow.show(s.host.activity(), item.name, content);
    }

    private static TextView optionRow(State s, String label, int color) {
        TextView tv = text(s, label, 15.5f, color, false);
        int padV = Ui.dp(s.ctx, 12f);
        tv.setPadding(Ui.dp(s.ctx, 4f), padV, Ui.dp(s.ctx, 4f), padV);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private static void showInfo(State s, MediaItem item) {
        LinearLayout content = new LinearLayout(s.ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        addInfoLine(s, content, "Nome", item.name);
        addInfoLine(s, content, "Tipo", item.format()
                + (item.mime != null && !item.mime.isEmpty() ? " (" + item.mime + ")" : ""));
        addInfoLine(s, content, "Tamanho", item.sizeLabel());
        addInfoLine(s, content, "Data", item.dateLabel());
        if (!item.dimsLabel().isEmpty()) {
            addInfoLine(s, content, "Dimensões", item.dimsLabel());
        }
        if (item.ratioLabel() != null && !item.ratioLabel().isEmpty()) {
            addInfoLine(s, content, "Proporção", item.ratioLabel());
        }
        if (item.folderName != null && !item.folderName.isEmpty()) {
            addInfoLine(s, content, "Pasta", item.folderName);
        }
        if (item.path != null && !item.path.isEmpty()) {
            addInfoLine(s, content, "Caminho", item.path);
        }
        FloatingWindow.show(s.host.activity(), "Informações", content);
    }

    private static void addInfoLine(State s, LinearLayout parent, String label, String value) {
        TextView line = text(s, label + ":  " + (value == null ? "" : value), 14.5f,
                ThemeEngine.withAlpha(s.prefs.fontColor(), 0.9f), false);
        Ui.applyTextShadow(line, s.prefs.amoled());
        line.setPadding(0, Ui.dp(s.ctx, 3f), 0, Ui.dp(s.ctx, 3f));
        parent.addView(line);
    }

    private static void confirmDelete(State s, MediaItem item) {
        boolean trash = s.prefs.trashEnabled();
        String msg = trash
                ? "\"" + item.name + "\" vai para a lixeira e pode ser restaurado "
                        + "em até 30 dias."
                : "\"" + item.name + "\" será excluído definitivamente. "
                        + "A lixeira está desativada nas configurações.";
        FloatingWindow.confirm(s.host.activity(),
                trash ? "Mover para a lixeira" : "Excluir definitivamente",
                msg, trash ? "Mover" : "Excluir",
                () -> delete(s, item, trash));
    }

    private static void delete(State s, MediaItem item, boolean trash) {
        // Com consentimento do sistema quando a mídia é de outro app.
        if (trash) {
            TrashManager.trashWithConsent(s.host.activity(), s.root, item, ok -> {
                if (Boolean.TRUE.equals(ok)) {
                    afterDelete(s, item);
                    s.host.toast("Movido para a lixeira.");
                } else {
                    s.host.toast("Não foi possível mover para a lixeira.");
                }
            });
        } else {
            TrashManager.deletePermanentlyWithConsent(
                    s.host.activity(), s.root, item, ok -> {
                        if (Boolean.TRUE.equals(ok)) {
                            afterDelete(s, item);
                            s.host.toast("Excluído.");
                        } else {
                            s.host.toast("Não foi possível excluir.");
                        }
                    });
        }
    }

    private static void afterDelete(State s, MediaItem item) {
        s.items.remove(item);
        if (s.items.isEmpty()) {
            s.host.back();
            return;
        }
        if (s.index >= s.items.size()) {
            s.index = s.items.size() - 1;
        }
        showCurrent(s);
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    private static TextView text(State s, String value, float sp, int color, boolean bold) {
        TextView tv = Ui.text(s.ctx, value == null ? "" : value, sp, color);
        tv.setTypeface(s.font, bold ? Typeface.BOLD : Typeface.NORMAL);
        return tv;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
