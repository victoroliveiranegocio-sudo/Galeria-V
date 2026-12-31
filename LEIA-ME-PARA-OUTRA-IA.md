# LEIA-ME PARA OUTRA IA — GaleriaV

App de galeria do Victor (Java/Android, sem Gradle, sem AndroidX, só
framework API 34, minSdk 26). Pacote `com.victor.galeriav`. Nome
provisório GaleriaV. Prioridades: otimização, estabilidade, raiz por
camadas. Validação visual final só no POCO do Victor.

## Regras da casa

- Trava verde antes de qualquer entrega: `bash tools/verificar.sh`.
- Versão em `tools/versao.txt` (`<versionCode> <versionName>`); bump a
  cada lote. Lote 2 = `3 1.02`. Lote 3 = `4 1.03`. Lote 4 = `5 1.04`. Lote 5 = `6 1.05`.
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

## Lote 4 — 1.04: editar em outro app, compartilhar e girar a tela

Pedido do Victor, ao finalizar o lote anterior:

- **Editar em outro app** na janela flutuante do clique e segurar
  (pasta e visualizador, só imagem): na primeira vez o seletor de apps
  que editam imagem aparece em janela flutuante e a escolha, feita com
  um toque, fica salva; nas próximas abre direto no app escolhido.
  Tópico novo **App de edição** nas configurações para trocar o app ou
  voltar a perguntar. App desinstalado/desativado ou que não aceita o
  tipo limpa a escolha e o seletor volta. URI content:// com permissão
  temporária de leitura e escrita (ClipData + concessão ao pacote),
  nunca caminho cru.
- **Compartilhar** na mesma janela: seletor do Android para qualquer
  app que aceite compartilhamento, com URI e tipo corretos — imagem ou
  vídeo.
- **Girar a tela** no visualizador: ícone no canto inferior esquerdo,
  dentro da área segura e excluído dos gestos do sistema, alternando
  retrato/paisagem (sensor nos dois lados) sem recriar a tela; ao sair
  do visualizador a orientação volta ao normal, sem prender o app na
  horizontal. Não briga com o botão único de três traços (canto
  inferior direito, oculto no visualizador) nem com botões/gestos.
- Visibilidade de pacotes no manifesto (`<queries>` EDIT/SEND
  image/* e SEND video/*) para enxergar editores e destinos.
- Só o POCO confirma: seletor com os editores reais dele, edição
  salvando por cima, compartilhamento para os apps dele, e o giro
  retrato/paisagem nos dois modos de navegação.

## Lote 5 — 1.05: visual Pinterest + iOS (Liquid Glass)

Amostras aprovadas pelo Victor (masonry + vidro, pastas panorama de
vidro, janela flutuante de vidro com girar no canto inferior
esquerdo) aplicadas ao app inteiro, sem regredir funções:

- Estrutura Pinterest mantida: masonry de miniaturas justas com
  alturas variadas, pastas panorama/horizontal e demais mostragens,
  tela única e botão único de três traços.
- Vidro translúcido tingido pelo tema, brilho especular suave vindo
  do topo, borda luminosa fina, cantos bem arredondados e sombras
  difusas: janelas flutuantes, botão de três traços (bolha de
  vidro), ícone de girar, contador e barra do visualizador, cartões
  de pastas (aro de vidro sobre a capa), superfícies de
  configurações e de sites, barra e chip do navegador.
- Frosted de verdade nas janelas flutuantes: retrato da tela
  reduzido a 1/8 e borrado uma única vez na abertura, guardado como
  fundo do cartão. Superfícies que rolam usam vidro translúcido sem
  blur por quadro, para a rolagem não travar no POCO (performance é
  prioridade). Sem captura possível, cai para o vidro translúcido.
- Animações elásticas (spring): entrada das janelas, troca de tela,
  entrada de mídia no visualizador, páginas de configurações e o
  giro do ícone de girar. Tela cheia imersiva, botões e gestos do
  POCO M6 Pro 4G preservados.
- Temas por cor/harmonias tingem o vidro; no AMOLED, vidro escuro
  sobre preto puro, sem tingimento.
- Só o POCO confirma: sensação do vidro sobre as fotos dele,
  fluidez das grades com o aro especular, abertura das janelas
  frosted e as animações elásticas nos dois modos de navegação.

## Lote 6 — 1.06: correção de abertura + ícone do mascote

- Crash ao abrir no POCO: inicialização endurecida (fallbacks, trabalho
  de fundo após o primeiro frame e protegido, getters de prefs seguros,
  fonte fora da thread principal, tetos de memória/fila, registro local
  do último erro em Configurações > Sobre).
- Ícone refeito: mascote com câmera sem deformar, proporções originais,
  dentro da zona segura adaptativa, fundo teal de vidro.
