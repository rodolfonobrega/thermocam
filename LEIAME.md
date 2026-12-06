# ThermoCam

App Android próprio para a câmera térmica USB (UVC, 14260:258), no lugar do THG Start.
Sem bibliotecas do fabricante e sem permissão de internet. A única gravação na câmera é a da calibração
automática, e só depois que você tocar no atalho dela.

- `ThermoCam-1.0.apk` — versão atual (versões e backups anteriores apagados em 2026-12-05, a pedido; o histórico do código agora fica no git local, a partir da tag `v0.6`)
- `app/` — código (Kotlin + Jetpack Compose)
- `analysis/` — engenharia reversa e validação da temperatura (`temperatura.md`)
- `app-teste/` — app de diagnóstico do início do projeto; desinstalado do celular (arquivos dele em `analysis/teste-app-dados-final/`)

## Compilar e instalar
    cd app
    . ../tools/env.sh
    gradle --no-daemon testDebugUnitTest assembleRelease
    adb install -r app/build/outputs/apk/release/app-release.apk

A versão "release" é assinada com a chave de depuração deste PC (uso pessoal).

## Pendências (dependem de você)
- Conferir a temperatura com água com gelo e água quente contra um termômetro (aba Mais > Abrir assistente de calibração).
- Alinhar a fusão apontando para um objeto com contornos, com luz no ambiente.
- Desplugar e replugar a câmera com o app aberto, e o primeiro pedido de permissão USB (não testados nesta versão).
- Fazer um panorama real (mover devagar numa cena com contornos) e dizer se as emendas incomodam.
- Tirar uma foto com "Guardar também a foto comum" ligado, segurando o celular, e conferir em ⋮ > Ver foto comum.
- Avaliar o gosto: paletas, realce, nitidez e super resolução em cenas reais.

- A importação de fotos do app antigo foi retirada; o app traz só a calibração da câmera EA6311888.

## Novo na 0.4
Calibração com imagem na tela; condensação e mofo; foto pelo botão de volume; nomes e anotações; relatório PDF; antes e depois; alarme por marcação e por diferença, com foto/vídeo automático; som que acompanha a temperatura; descobrir emissividade; foto comum junto; aquecimento em °C/min; "Meus modos"; vídeo radiométrico (`.tcv`); panorama.
Ficaram de fora de propósito os que exigem comandos do fabricante (faixa alta, obturador manual, ganho).

## Visto funcionar no celular / só testado no PC
- Visto: calibração (um ponto e zerar), alarme por marcação, alarme por diferença com foto, som (o sistema registrou a reprodução), relatório PDF com marcações e anotação, antes e depois (duas fotos paradas alinharam em 0, 0), ordem da biblioteca por data, vídeo radiométrico (gravar, tocar, buscar, planilha), volume, condensação/mofo, renomear marcação, °C/min, salvar e apagar modo, abertura do panorama e visor (com imagem sintética).
- Não conferido em uso real: panorama movendo a câmera, orientação da foto comum e "Ver foto comum" (com a câmera frontal a foto saiu com conteúdo, conferido só por estatística; a traseira saiu preta com o celular sobre a mesa), emissividade com fita de verdade, vídeo disparado por alarme, ponto 2 da calibração.

## Novo na 0.5
- Com escala travada, manual ou em volta do centro: máxima/mínima mostradas só dentro da escala (padrão) ou da imagem inteira (aba Escala). Alarmes, gráfico e recordes continuam na imagem inteira.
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
