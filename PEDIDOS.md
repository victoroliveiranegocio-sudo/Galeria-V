# PEDIDOS — GaleriaV

## Lote 1 — 1.01 (entregue local, aguardando repositório no GitHub)

Pedido do Victor: app de galeria com interface no espírito do Pinterest,
arquitetura aprovada em camadas e amostras aprovadas (pastas panorama,
masonry AMOLED, feed, configurações). Inclui o lembrete dele: todos os
estilos de mostragem das pastas além do panorama, e panorama horizontal.

Entregue: estrutura raiz por camadas; tela única de pastas com capa
panorama (4 primeiras mídias, desfoque gaussiano com transparência) e
panorama horizontal; mostragens Pinterest/2x2/3x3/4x4/lista detalhada/
feed para pastas e mídias; formatos de miniatura; um único botão de três
traços; configurações por tópicos; temas por cor com harmonias e AMOLED;
fundo com desfoque e paralaxe ligável/desligável; fontes em lote sem
duplicar; lixeira de 30 dias ativável/desativável; visualizador com
transições; janelas flutuantes estilo DrawingV; ícone do mascote com
câmera; trava e CI no padrão da casa.

Pendência de infraestrutura: criar o repositório `Galeria-V` no GitHub do
Victor e selecioná-lo no app do Muse (a integração não tem permissão
para criar repositórios), para o push e o CI gerarem o APK/Release.
Opcional: cadastrar os secrets de assinatura `VICTORCRIA_*` no repo novo
para o APK sair assinado com a chave de release.

## Lote 2 — 1.02 (entregue local, aguardando acesso de escrita ao repositório)

Decisão do Victor: fazer localmente, importar o necessário do DrawingV
e salvar o código raiz; ele vê o repositório depois. Sem push neste lote.

Entregue: sites copiados e adaptados do DrawingV (salvar qualquer site,
navegador interno, leitura da tela registrando imagens na rolagem,
coletor com upgrade para melhor qualidade, bloqueador de anúncios);
download em lote/manual na melhor qualidade, três caminhos (segurar
numa imagem, pausar a leitura, ao final), destino em janela flutuante
(interna/SD via SAF ou Pictures/GaleriaV), fila com progresso, retomada
persistida e sem duplicar. Auditoria do lote 1 e lacunas fechadas:
consentimento de exclusão da lixeira e restauração na origem, formatos
Pinterest/Feed de verdade, harmonias com 3ª/4ª cor usadas, AMOLED
vencendo o fundo, botão único fora das configurações, cancelamento e
teto de células no masonry, fontes com dedupe por conteúdo, EXIF do
fundo, permissão de acesso parcial declarada.

Pendência: liberar escrita da integração no repositório `Galeria-V`
para push/CI/APK; validação visual no POCO.
