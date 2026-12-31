# GaleriaV

App de galeria do Victor, interface no espírito do Pinterest: grade masonry,
miniaturas justas, pastas com capa panorama. Nome provisório (troca fácil:
`android:label` no manifesto e textos do Sobre).

**Versão 1.02 — lote 2 (sites + download, código local)**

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
