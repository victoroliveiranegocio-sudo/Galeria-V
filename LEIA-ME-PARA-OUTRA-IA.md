# LEIA-ME PARA OUTRA IA — GaleriaV

App de galeria do Victor (Java/Android, sem Gradle, sem AndroidX, só
framework API 34, minSdk 26). Pacote `com.victor.galeriav`. Nome
provisório GaleriaV. Prioridades: otimização, estabilidade, raiz por
camadas. Validação visual final só no POCO do Victor.

## Regras da casa

- Trava verde antes de qualquer entrega: `bash tools/verificar.sh`.
- Versão em `tools/versao.txt` (`<versionCode> <versionName>`); bump a
  cada lote. Lote 2 = `3 1.02`. Lote 3 = `4 1.03`.
- APK pelo CI (`.github/workflows/build-apk.yml`); compilação local só
  com SDK Android 34 (`tools/build-ci.sh`).
- Ícones launcher e botão de três traços são binários: viajam em
  `tools/icones-launcher.tar.gz.b64` e são restaurados pela trava/build.
  Não commite os PNGs (estão no `.gitignore`).
- Um único botão visível no app: três traços no canto inferior direito,
  PNG transparente sem borda/tile/moldura. Não adicione outros botões;
  ações por toque, toque longo e janelas flutuantes.
- Miniaturas sempre justas (espaçamento máximo 2dp) em qualquer estilo.
- Nenhuma operação de arquivo/banco/decode na thread principal.
- `domain/` é Java puro, sem `android.*`. Telas não acessam arquivo ou
  banco direto: passam por `data/`, `media/`, `theme/`.

## Estrutura

Ver `ARQUITETURA.md`. Resumo: `core`, `data`, `domain`, `media`,
`theme`, `ui` (home, folder, viewer, settings, sites, windows) e
`download` (fila, melhor qualidade, registro anti-duplicação).

## Estado

- Lote 1 (1.01): raiz em camadas, pastas/mídias em todos os estilos de
  mostragem (Pinterest, 2x2, 3x3, 4x4, lista, feed, panorama e panorama
  horizontal), formatos de miniatura, temas por cor com harmonias,
  AMOLED, fundo com desfoque e paralaxe, fontes em lote, lixeira de 30
  dias, visualizador com transições, janelas flutuantes, ícone do
  mascote com câmera.
- Lote 2 (1.02): sites e download em lote/manual na melhor qualidade,
  copiados e adaptados do DrawingV; lacunas da auditoria do lote 1
  fechadas. Código local, sem push: repositório `Galeria-V` existe mas
  a integração não tem escrita nele; Victor libera depois.

## Lote 3 — 1.03: tela cheia, botões e gestos (POCO M6 Pro 4G)

Pedido do Victor: todo o app em tela cheia, funcionando com botões e por
gesto no POCO M6 Pro 4G (HyperOS).

- Imersivo em todas as telas (pastas, pasta, visualizador,
  configurações, sites/navegador e janelas flutuantes): barras de status
  e navegação ocultas, revelando temporariamente ao deslizar da borda e
  sumindo de novo sozinhas (`BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`;
  Android 9/10 usa imersivo sticky). Reaplicado ao trocar de tela, ao
  retomar e ao recuperar o foco (diálogos do sistema).
- Edge-to-edge com barras transparentes e desenho sob o recorte da
  câmera: fundo e mídia de ponta a ponta.
- Insets seguros combinando barras atuais e reservadas, recorte, gestos
  obrigatórios e teclado: conteúdo interativo e o botão único de três
  traços nunca ficam atrás da barra de botões nem da área de gestos, nos
  dois modos de navegação. No visualizador a foto vai de ponta a ponta
  e só contador/barra de informações respeitam a área segura; nas
  janelas flutuantes o véu cobre tudo e o cartão fica na área segura.
- Voltar único: botão voltar, gesto de voltar das bordas e callback
  preditivo (Android 13+) caem no mesmo caminho — fecha a janela
  flutuante do topo, volta de configurações/pasta/visualizador e sai na
  raiz. O botão de três traços é excluído dos gestos do sistema para o
  toque nunca virar gesto; grades, visualizador e navegador NÃO são
  excluídos, então o gesto de voltar das bordas continua funcionando
  sobre eles e o swipe interno acontece fora da faixa da borda.
- Só o POCO confirma: revelar/sumir das barras nos dois modos, área
  segura sobre a barra de botões e sobre a área de gestos, gesto de
  voltar sem conflito com swipe do visualizador/rolagem/leitura de
  sites, e o botão de três traços tocável nos dois modos.
