# ThermoCam

App Android próprio para a câmera térmica USB (UVC, 14260:258), no lugar do THG Start.
Sem bibliotecas do fabricante e sem permissão de internet. A única gravação na câmera é a da calibração
automática, e só depois que você tocar no atalho dela.

- Versão atual: 1.3.0. O APK está nas [releases do GitHub](https://github.com/rodolfonobrega/thermocam/releases); o histórico do código fica no git.
- `app/` — código (Kotlin + Jetpack Compose)
- `analysis/` — engenharia reversa e validação da temperatura (`temperatura.md`)
- `app-teste/` — app de diagnóstico do início do projeto; desinstalado do celular (arquivos dele em `analysis/teste-app-dados-final/`)

## Como usar
O guia completo fica dentro do app, no botão **?** do alto. O essencial:

- Plugue a câmera e aceite as permissões. A mira vermelha é o ponto mais quente, a azul o mais frio, a branca o centro. Elas sempre mostram as temperaturas reais da imagem.
- A escala muda só as cores. **▲** ou **▼** na barra avisam que há temperatura acima ou abaixo dela.
- **Escala automática** inclui até pontos isolados. **Travada** congela os limites e o contraste, para comparar cenas.
- Para ignorar um objeto quente ou frio, use o atalho **Só área** e desenhe a região.
- **Fluxo de ar** (atalho Cenários): câmera fixa diante de um pano úmido, ventilador desligado durante os 3 s de referência, ligue quando aparecer o aviso. Mostra o resfriamento da superfície; não mede a velocidade nem a direção do vento.

## Compilar e instalar
    cd app
    . ../tools/env.sh
    gradle --no-daemon testDebugUnitTest assembleRelease
    adb install -r app/build/outputs/apk/release/app-release.apk

A versão "release" é assinada com a chave de depuração de quem compila (uso pessoal). No GitHub (Actions → CI → Run workflow), a chave vem do secret `KEYSTORE_B64` e o APK fica nos artefatos da execução.

## Pendências (dependem de você)
- Conferir a temperatura com água com gelo e água quente contra um termômetro (aba Mais > Abrir assistente de calibração).
- Alinhar a fusão apontando para um objeto com contornos, com luz no ambiente.
- Desplugar e replugar a câmera com o app aberto, e o primeiro pedido de permissão USB (não testados nesta versão).
- Fazer um panorama real (mover devagar numa cena com contornos) e dizer se as emendas incomodam.
- Tirar uma foto com "Guardar também a foto comum" ligado, segurando o celular, e conferir em ⋮ > Ver foto comum.
- Avaliar o gosto: paletas, realce, nitidez e super resolução em cenas reais.
- Validar com a câmera física: Fluxo de Ar, escala automática com ponto quente pequeno, trava de escala com o fundo mudando e as setas ▲/▼.

- A importação de fotos do app antigo foi retirada; o app traz só a calibração da câmera EA6311888.

## Novo na 1.3.0

- A imagem da câmera ocupa mais tela: os atalhos ficam recolhidos ao lado do disparador.
- 14 cenários com ícone e dica de medição.
- A escala é Automática ou Fixa; as escalas prontas viraram parte dos cenários.
- Nomes mais claros: Miras, Tempo, Obturador, Foto auto e a aba Destacar.
- O APK passa a ser gerado no GitHub ao criar uma tag `apk-*`, com uma chave nova: quem tem uma versão anterior precisa desinstalar antes.

## Novo na 1.2.0
Revisão de interface.

- Se a câmera se desconecta, a imagem escurece, um aviso diz que ela é antiga, e foto e relatório ficam bloqueados até reconectar.
- Há **Desfazer** ao apagar marcações pela aba Medir, zerar a correção do termômetro, limpar o gráfico, substituir um cenário e restaurar uma aba.
- Os atalhos abaixo da imagem e os cartões de máxima, centro e mínima têm nome.
- Segurar uma marcação agora a seleciona (antes apagava).
- Contorno mais visível em chaves, campos e filtros; menos tamanhos de letra, nenhum abaixo de 11.
- O alarme de uma marcação não aceita mais um valor que não é número como "sem alarme".
- A aba Mais abre e fecha por seções.
- Com o celular deitado, os atalhos ficam numa linha que rola de lado, e o disparador e as abas não saem mais da tela.
- Abertura mínima da escala passou de 3 °C para 5 °C, para a imagem não ficar confusa em cena quase toda na mesma temperatura. Quem já usava o app mantém o valor salvo: mude em Escala, ou toque em "Restaurar a escala ao padrão".
- "Salvar" grava na galeria e "Enviar" compartilha, em todas as telas.

## Novo na 1.1.1
- O app abre sempre em escala automática quando ficou travada (a manual continua salva).
- A escala travada não se perde ao voltar para o app nem com um quadro inválido da câmera.
- Na escala manual com Realce de detalhe, as cores não mudam mais conforme a cena.
- "Salvar ajustes atuais…" no menu Modos e Tempo cria cenários próprios; uma escala travada é salva como manual.
- Miras e cartões mostram sempre a máxima e a mínima reais (ou as da área, na análise por área). Saiu a opção "só dentro da escala" / "na imagem toda" e, com ela, o ajuste "Estabilidade das marcas".
- ▲ e ▼ na barra de escala avisam quando há temperatura fora dela, também nas fotos e vídeos exportados. Têm uma folga de 0,3 °C ou 2% da escala, para o ruído não fazê-los piscar.
- A escala automática inclui os picos isolados (Ignorar extremos em 0% por padrão).
- A escala travada conserva também a curva de contraste.

## Novo na 1.1.0
- Modo Fluxo de Ar: queda atual, maior resfriamento acumulado e taxa por segundo.

## Novo na 1.0.1
- A busca de máxima e mínima passou a usar a imagem inteira por padrão.

## Novo na 0.4
Calibração com imagem na tela; condensação e mofo; foto pelo botão de volume; nomes e anotações; relatório PDF; antes e depois; alarme por marcação e por diferença, com foto/vídeo automático; som que acompanha a temperatura; descobrir emissividade; foto comum junto; aquecimento em °C/min; "Meus modos"; vídeo radiométrico (`.tcv`); panorama.
Ficaram de fora de propósito os que exigem comandos do fabricante (faixa alta, obturador manual, ganho).

## Visto funcionar no celular / só testado no PC
- Visto: calibração (um ponto e zerar), alarme por marcação, alarme por diferença com foto, som (o sistema registrou a reprodução), relatório PDF com marcações e anotação, antes e depois (duas fotos paradas alinharam em 0, 0), ordem da biblioteca por data, vídeo radiométrico (gravar, tocar, buscar, planilha), volume, condensação/mofo, renomear marcação, °C/min, salvar e apagar modo, abertura do panorama e visor (com imagem sintética).
- Não conferido em uso real: panorama movendo a câmera, orientação da foto comum e "Ver foto comum" (com a câmera frontal a foto saiu com conteúdo, conferido só por estatística; a traseira saiu preta com o celular sobre a mesa), emissividade com fita de verdade, vídeo disparado por alarme, ponto 2 da calibração.

## Novo na 0.5
- (Removido na 1.1.1) Opção de mostrar máxima/mínima só dentro de uma escala fixa.
- Captura de recordes (aba Mais): foto de partida e a cada máxima/mínima nova pela variação mínima.
- Foto única quando a faixa da aba Faixa aparecer.
- Vídeo radiométrico: botões que levam ao instante mais quente e ao mais frio.
Visto no celular: opção de escala, foto de partida dos recordes, foto da faixa (uma vez), salto para a máxima do vídeo. Recorde novo por aquecimento real: só testado no PC.

## Novo na 1.0
- Atalho de calibração automática (liga/desliga o estalo do obturador). A câmera volta ligada ao ser
  plugada; o app reaplica a escolha a cada conexão. Antes do primeiro toque, não envia nada.
  Protocolo em `analysis/protocolo.md`.

## Novo na 0.6
- Atalhos abaixo da imagem: ＋ Ponto (toque num ponto o remove), ▭ Área, Miras (quente/frio/centro), Apagar.
- Escala: arrastar na barra escolhe a faixa; tocar na barra abre o ajuste fino; tocar num número digita; tocar no nome volta à automática.
Visto no celular: criar e remover ponto, apagar todas, mira do centro, arrastar na barra, ajuste fino, voltar à automática, medir numa foto salva e salvar cópia. Só instalado, sem teste: botão Área, escala lateral (arrastar), digitar número.
- O THG Start já não está instalado no celular (conferido em 2026-12-05); cópia dos APKs em `thg-start-apk/`.
