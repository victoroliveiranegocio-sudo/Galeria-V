# GaleriaV

App de galeria do Victor, interface no espírito do Pinterest: grade masonry,
miniaturas justas, pastas com capa panorama. Nome provisório (troca fácil:
`android:label` no manifesto e textos do Sobre).

**Versão 1.03 — lote 3 (tela cheia, botões e gestos no POCO M6 Pro 4G)**

- Tela única inicial de pastas (memória interna e cartão SD), capa panorama
  com as 4 primeiras mídias mescladas por desfoque gaussiano com
  transparência real, e panorama horizontal.
- Mostragens das pastas e das mídias: Pinterest, 2x2, 3x3, 4x4, lista
  detalhada, feed estilo Instagram, panorama e panorama horizontal.
- Formatos de miniatura: quadrada, circular, squircle, cantos
  arredondados, Pinterest e feed.
- Um único botão: três traços no canto inferior direito, abrindo as
  configurações em lista por tópicos.
- Temas por cor com harmonias (análoga, complementar, monocromática,
  tríade, quádrupla, dividida), AMOLED preto, texto com sombra gaussiana.
- Imagem de fundo para o app inteiro, desfoque configurável e paralaxe
  por movimento do celular ligável/desligável.
- Fontes instaladas em lote de uma pasta, sem duplicar; cor da fonte.
- Lixeira de 30 dias ativável/desativável, com restaurar e esvaziar.
- Visualizador com transições configuráveis.
- Ícone: mascote segurando uma câmera fotográfica.

- Sites salvos de qualquer tipo (redes sociais, Pinterest, Google
  Imagens, +18), navegador interno com leitura da tela registrando
  imagens na rolagem, adaptados do DrawingV.
- Download em lote ou manual sempre na melhor qualidade disponível,
  direto na pasta escolhida em janela flutuante: segurar numa imagem,
  pausar a leitura ou ao final, com seleção manual ou em lote. Fila
  com progresso, retomada e sem duplicar o já baixado.

Código raiz salvo localmente; o repositório `Galeria-V` existe no
GitHub, mas a integração ainda não tem escrita nele — push e CI
aguardam Victor liberar o acesso.

## Build

Sem Gradle, no padrão da casa: `bash tools/verificar.sh` (trava) e
`bash tools/build-ci.sh` (APK). No GitHub Actions, cada push na `main`
gera APK e Release. Assinatura de release pelos secrets
`VICTORCRIA_KEYSTORE_BASE64`, `VICTORCRIA_KEYSTORE_PASSWORD`,
`VICTORCRIA_KEY_ALIAS` e `VICTORCRIA_KEY_PASSWORD`; sem eles, o CI assina
debug (instala, mas não atualiza por cima de uma release assinada).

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
