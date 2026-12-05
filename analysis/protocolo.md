# THG Start 2.6.5 — como o app fala com a câmera (análise estática, 2026-12-05)

## Câmera
- USB (UVC). VID 14260 (0x37B4), PID 258 (0x0102). Confirmado em `res/xml/device_filter.xml`, `USBWrapper` e no histórico `dumpsys usb` do celular.
- No histórico, o PID 262 aparece por ~1,6 s antes de reenumerar como 258 (visto 2 vezes em 22 conexões). Pedir permissão só para o 258.
- Modelo comercial e resolução do sensor: DESCONHECIDOS (confirmar com o hardware).

## Cadeia de chamadas
UvcAdapter -> com.guardexpert.microsensorsdk.MicroSensorUVC (findDevices/login/play, PlayFrameCB)
-> libSJNI -> libMicroDM -> libMicroDriver (+ libMicroTA, libMTlib, libifrnuc, ...)
- Java abre o USB com UsbManager e entrega o file descriptor ao código nativo (UVCLoginParam.iFd).
- JADX renomeia o pacote para `p036guardexpert`; o nome real é `com.guardexpert.microsensorsdk`.

## Quadro
- FrameData.struResultImage: imagem já colorida. struTempRange: faixa do quadro.
- FrameData$FrameAdditionalInfo.getRawData() -> RawDataInfo (resolução, bits por pixel, bytes).
- StreamContentFlag: Thermometry=1, Image=2, ambos=3.

## Radiometria
- Indícios (strings de libMicroDM): NUC e conversão para °C são feitos NO CELULAR
  (USB_GET_THERMOMETRY_CALIBRATION_FILE, USB_GET/SET_THERMOMETRY_BASIC_PARAM, MT_Create).
  Não confirmado com quadros reais.
- Super-resolução/HSF passa por autenticação RSA (CertAuthProcessor). Não vamos usar nem contornar.

## Cuidado
O SDK sabe gravar arquivo de calibração, reiniciar e atualizar firmware. Sondagem somente leitura.

## dumpsys usb do celular (2026-12-05, câmera desconectada no momento)
- Fabricante USB "GOYOJO", produto "Camera", classe do dispositivo 239/2/1 (composto com IAD), VID 14260 PID 258.
- Indício de UVC padrão; interfaces e formatos ainda não lidos. Saída completa em `dumpsys-usb.txt`.

## Câmera conectada: descritores e logs do app antigo (2026-12-05)
Fontes: `dumpsys-usb-conectada.txt`, `dados-camera/sensorsdk.log`, `dados-camera/linhas-unicas.txt`.

Observado:
- Interface 0 VideoControl (classe 14/1), endpoint interrupt 0x83. Interface 1 VideoStreaming (14/2), só o alt 0, endpoint BULK IN 0x81, 512 bytes.
- `USB_SET_VIDEO_PARAM`: format=103, 256x196, 25 fps. `USB_SET_THERMAL_STREAM_PARAM`: byVideoCodingType=3.
- Quadro: dwBufSize=100352 (= 256*196*2). Sensor raw=256x192; "unpacked"=256x344 (significado não esclarecido).
- AGC: rawMin=5027, rawMax=5374 (contagens brutas, não °C).
- O app lê `USB_GET_THERMOMETRY_CALIBRATION_FILE`, `USB_GET_THERMOMETRY_BASIC_PARAM` e `USB_GET_SYSTEM_ISP_BIN_FILE`; temperatura calculada no celular (`ITempCalculator`).
- MovementID FPGA_010512_CAMERAID_0953060001 (arquivo de firmware no app com esse código: "P20").

Inferido, falta confirmar com quadros próprios:
- 16 bits por pixel; 192 linhas de imagem bruta + 4 linhas de metadados.
- Comandos USB_GET/SET_* trafegam como controles UVC do fabricante (bytes ainda desconhecidos).
- O streaming bulk com probe/commit UVC pode ser feito pela API USB Host do Android.

## Protocolo dos comandos do fabricante (REA/Ghidra em libHCUSBSDK.so, 2026-12-05)
sha256 63207226b00aea3a1d450b1a1872225af1d8d6e8170787d62741dd7d610f04ee

Provado no pseudocódigo (CUsbDeviceVideoBase::SwitchCommand 0x4963f4, GetDataLen 0x495f10,
ConvertData<USB_CTRL_THERMAL_STREAM_PARAM> 0x4a7114):
- Comandos são controles de Extension Unit UVC.
- Troca de função: GET_LEN (0xA1/0x85) e SET_CUR (0x21/0x01) no seletor 5 (wValue 0x0500);
  dados = [seletor_alvo, subfunção, canal (padrão 1), SID (0)].
- Depois o acesso é no seletor alvo (wValue = seletor<<8).
- SwitchCommand pula a troca se a mesma função já está selecionada.
- Payload de USB_CTRL_THERMAL_STREAM_PARAM: 1 byte (byEnable).

Observado nos logs (SdkLog_*.log):
- wIndex 0x0A00 (unidade 10, interface 0).
- Controle do stream térmico: seletor 3, subfunção 20; byEnable=1.
- USB_SET_VIDEO_PARAM: formato 103, 256x196, 25 fps; o vídeo usa libuvc padrão
  (uvc_get_stream_ctrl_format_size, uvc_stream_open_ctrl_ex, uvc_stream_start_ex).

Falta:
- Ler os descritores (GUID da XU, índices de formato/quadro) no app de teste.
- Payload e seletor de USB_SET_THERMAL_STREAM_PARAM (byVideoCodingType=3).
- Se esses comandos são mesmo necessários para sair o quadro bruto.
- Leitura do arquivo de calibração e cálculo de temperatura (libMicroDM / libMTlib).

## Teste 1 com o app próprio (2026-12-05) — FUNCIONOU sem comando do fabricante
Dados em `teste-1/` (log, descritores, 5 quadros, quadro.png, analisar.py).
- UVC 1.10; XU id=10 guid=41769ea204dee3478b2bf4341aff003b. Formato 1 (YUY2, 16 bpp), quadro 3 = 256x196 @25.
- Probe/commit padrão: maxPayload=4690, maxQuadro=209920; quadros de 100352 bytes, 30/30, sem timeout.
- Linhas 0-191: 16 bits LE, imagem limpa; brutos 5163..5535; ruído temporal médio ~5 contagens entre dois quadros.
- Linha 193 começa com marcador 0xCCDD/0xAABB (valores 52445, 43707) seguido de 192, 0, 256, 0, 192.
- Linha 192, índice 202 incrementa a cada quadro (contador).
- O botão 3 (comando XU) não foi necessário.
- A conferir: deriva ao longo do tempo e obturador/NUC depois de plugar a câmera a frio.

## Calibração automática (autoshutter): análise estática, 2026-12-05 (nada enviado à câmera)
Fontes: libMicroDM (sha256 8c6ee83a…), libHCUSBSDK (63207226…), SdkLog_20261201_133716789 e _20261205_010240316.
Endereços no padrão Ghidra.

Provado no código:
- `UVCDeviceControllor::cmdSetAutoCalib` (MicroDM 0x2a53c4): se o tipo de stream não é 4 nem 5, lê o bloco
  USB_IMAGE_ENHANCEMENT_EX (comando 2080), altera o byte 0x7c da estrutura (ligado=2, desligado=1) e grava
  o bloco inteiro (comando 2081). A leitura do estado (chamada em 0x2a1d34) interpreta byte==2 como ligado.
- `ConvertData<USB_IMAGE_ENHANCEMENT_EX>` (HCUSBSDK 0x4a2888) e `ParseRecvData` (0x49ca40): no fio são
  226 bytes (0xE2); byte 0 = canal; estrutura 0x7c = byte 0x4E (78) do fio.

Observado nos logs do app antigo:
- `HoldCommand` antes do GET 2080: seletor 2, subfunção 5, canal 1, SID 0.
- GET 2080 seguido de SET 2081 em 01:03:50 e 01:03:53 (05/12) e 13:41:19 (01/12). O conteúdo não é
  registrado: não prova que essas gravações foram o botão de calibração.

Também no código:
- Em 0x2a2afc e 0x2a2c10 o SDK lê o byte 0x7c, desliga a autocalibração se estava em 2, executa outros
  comandos de correção (0x27, 0x2c) e religa. Três leitores concordam no deslocamento e no valor.

Inferido:
- A câmera estala sozinha com o nosso app, que não envia comandos do fabricante para isso: o obturador é
  comandado dentro dela.
- O stream desta câmera (StreamProcess9App no log) não é do tipo 4/5, logo o ajuste é na própria câmera.

Sequência prevista (XU 10, wIndex 0x0A00):
1. GET_LEN seletor 5; SET_CUR seletor 5 = [2, 5, 1, 0] cortado/preenchido até esse tamanho. O log mostra
   `GET_LEN[2]`, então o que sai no fio é [2, 5]. Isto é uma escrita mesmo quando só se quer ler.
2. GET_LEN seletor 2: abortar se não for exatamente 226. GET_CUR seletor 2. Guardar cópia. Byte 78 deve ser 1 ou 2;
   senão abortar. (O deslocamento de leitura que `ParseRecvData` tira do objeto de protocolo, +0xc, não foi
   verificado; estas duas travas protegem contra uma resposta com prefixo.)
3. Para mudar: mesmo bloco com apenas o byte 78 trocado; SET_CUR seletor 2; reler e comparar.

Não se sabe: se o ajuste persiste ao desconectar; comando da calibração manual (comando 10 do MicroDriver,
`triggerManualCalibration` 0x219608) ainda não analisado.

### Tentativa de leitura na câmera (2026-12-05, app de teste, nada gravado)

**Observado.** Sem stream de vídeo aberto, XU 10 (wIndex 0x0A00), só pedidos GET:
- GET_LEN com wLength 4 nos seletores 1 a 8: sempre 2 bytes `00 02` (512 LE), inclusive em 7 e 8.
- GET_INFO: seletores 1,2,3,5 = `03`; 4 e 6 = `01`; 7 e 8 = `00` (sem suporte).
- Botão 4 abortou na trava (tamanho do seletor 5 fora de 2..4). Nenhum SET foi enviado.

**Contradiz o previsto acima.** O registro do app antigo mostra `GET_LEN[2]` na troca de função;
a câmera agora responde 512. A previsão "no fio vai [2,5]" fica SEM confirmação. Diferença não
explicada (o app antigo sempre perguntava durante o uso; não testado com stream aberto).

**Ler o bloco não é um GET puro** (análise estática). CommonDeviceConfig (0x412428) chama
ReadDataWithCond (0x494abc) -> estratégia UVC (Uvc10::ReadDataStrategy 0x479bf0):
1. transferência de SAÍDA (bmRequestType 0x21) com um pedido curto, no mesmo seletor do bloco;
2. depois a entrada (0xA1/0x81) com a resposta, até 512 bytes. Os dados começariam após 3 bytes
   (inferência: o salto de 3 só aparece no caminho em pedaços; no caminho simples nada mostra eco).
wIndex é preenchido em DoControlDataSync (0x47d0fc).
**(SUPERADO pela captura real abaixo; não implementar)** **Marcador leitura/gravação** (DoUvcCommonExcuteImpl<2080>, 0x3b281c): leitura monta o pedido
`[03, 00, x]` com bRequest 0x81; gravação monta `[03, 88, ...]` com bRequest 0x01.
CommonDeviceConfig decide pelo segundo byte (0 = ler, outro = gravar). Qualquer código futuro de
leitura deve recusar o envio se o byte 1 não for 0x00 ou o bRequest não for 0x81.
NÃO confirmado: o byte x (canal 01 ou subfunção 05), se a saída vai mesmo com bRequest 0x81
(é o que os bytes copiados dão, estranho para uma saída), e se a câmera usa Uvc10 ou Uvc20.
Portanto o passo 2 do roteiro acima (GET direto de 226 bytes) está incompleto.

**Correção:** o botão 3 do app de teste não tem registro de ter enviado a troca de função
(nenhuma linha `wIndex=0a00` em teste-1 nem em teste-app-dados-final).

**Replug (2026-12-05).** Câmera desplugada e plugada de novo, ThermoCam fechado, só o botão 5:
mesmas respostas (GET_LEN `00 02` nos seletores 1 a 8, mesmos GET_INFO). Não era estado
acumulado do streaming. A causa da diferença para o `GET_LEN[2]` do app antigo segue
desconhecida. Parado aqui: nenhum SET enviado à câmera.

## Calibração automática: CAPTURA REAL do app antigo (2026-12-05) — substitui o previsto acima

Cópia do app antigo com um registrador no lugar da libusb1.0.so (`captura-usb/shim.c`), internet
bloqueada, desinstalada depois. Registro: `analysis/dados-camera/captura-thg-usb.log`/`.json`
(392 transferências de controle, sequência sem buracos; fora do git).
O usuário desligou e religou o ícone; o estado final é o inicial (ligado).

Todas em wIndex 0x0A00 (XU 10):

| passo | bmRequestType/bRequest | wValue | tamanho | dados |
|---|---|---|---|---|
| troca de função | 21 01 | 0500 | 2 (GET_LEN do seletor 5 = 2) | `02 05` |
| tamanho | A1 85 (wLength 4) | 0200 | resposta 2 bytes | `4F 00` = 79 |
| ler bloco | A1 81 | 0200 | 79 | byte 0 = 01 (canal), byte 78 = estado |
| gravar | 21 01 | 0200 | 79 | o mesmo bloco, só o byte 78 trocado |

Byte 78: `02` = autocalibração LIGADA, `01` = DESLIGADA. Desligar: leu 02, gravou 01.
Religar: leu 01, gravou 02. Nos dois casos o app relê o tamanho antes de gravar.

**Erros das seções anteriores:** o bloco tem 79 bytes (não 226); ler é um GET_CUR comum depois da
troca de função (NÃO há "pedido" de saída no seletor do bloco nesta câmera).

**O 512 explicado só em parte.** Logo depois da sessão do app antigo, sem desplugar, o app de teste
recebeu os tamanhos certos (sel. 2 = 79, 4 = 4, 5 = 2). Antes, tudo respondia `00 02`. Algo na
abertura do app antigo, que não passou pelo registrador (a primeira transferência já veio certa),
coloca a câmera nesse estado. Fora do registrador ficaram: `libusb-1.0.so` (usada por
libusbCam_host), chamadas Java de UsbDeviceConnection e operações libusb que não são
control_transfer (set_configuration, set_interface_alt_setting, reset_device).
Atenção: o GET_LEN depende da última troca de função, que a câmera guarda entre apps; o 79 no
app de teste veio da última troca do app antigo. Um 79 só vale logo após o nosso `02 05`. O que é, e se dura após replugar: NÃO sabemos.
GET_INFO nesta câmera parece devolver sobra do pedido anterior; não usar.

### Nosso código leu e gravou (2026-12-05, app de teste, autorizado pelo usuário)

Sem replugar desde a sessão do app antigo. `02 05` no seletor 5, GET_LEN 2 = 79, bloco lido
idêntico ao lido pelo app antigo. Gravado com byte 78 = 01; releitura bate byte a byte.
Cópia do original: `analysis/dados-camera/autocalib/original-antes-do-teste.bin`.
**Efeito confirmado pelo usuário:** os estalos pararam. Estado atual na câmera: DESLIGADA.

**Replug com a calibração desligada** (observação do usuário): estalos ao plugar e depois param,
ou seja, o ajuste parece persistir. Não conferido por leitura: após o replug o botão 5 mostra de
novo `00 02` em todos os seletores (estado 512). O destravamento continua desconhecido.

### Destravamento do estado 512: análise estática (2026-12-05), sem resposta ainda

- O Java do app antigo não envia transferências de controle (só `getFileDescriptor`/`close`).
- `uvc_open` da libuvc do fabricante não envia controle; o único reset do HCUSBSDK fica no caminho
  CUsbDriverLibusb, e esta câmera usa o caminho libuvc.
- Há uma segunda pilha USB que o registrador não cobriu: `lib_thermal_module.so` (via JNA,
  F1UsbModuleHelper), `libusbCam_host.so`, `libhikdsp.so`, `libdadsp.so`, todas sobre
  `libusb-1.0.so` (funções hal_usbcam_host_init, soft_reset, pass_through_write). Suspeita
  principal; NÃO demonstrado que roda para esta câmera.
- Na captura, a transferência #0 já veio com tamanho certo: o destravamento é anterior a ela.
- Próximo passo possível: segunda captura cobrindo as duas libusb, com marcador de carga,
  biblioteca chamadora e ganchos em claim/alt setting/configuração/reset/clear_halt/strings/submit.
  Botão 5 antes e depois para amarrar a causa. Depende de novo OK do usuário.

### Segunda captura (2026-12-05): o "destravamento" é a leitura da versão do protocolo

Capturada logo após replug, com o botão 5 confirmando 512 nos seletores 1–8. Registrador nas duas
libusb (`captura-usb/shim2.c`). `libusb-1.0.so` nunca foi carregada; antes do primeiro controle só
houve detach + claim da interface 0 (libuvc). Não há reset, alt setting nem interrupt.

| # | pedido | resposta |
|---|---|---|
| 0 | GET_LEN sel4 | 512 |
| 1 | GET_CUR sel4, wLength 512 | 4 bytes "2.0\0" |
| 2 | GET_LEN sel5 | **2** |
| 3 | SET_CUR sel5 `01 04` | ok; daí em diante os tamanhos vêm certos |

Correções ao que está acima:
- Não havia comando escondido. Na primeira captura a câmera já estava fora do estado 512 quando o
  registro começou (motivo não apurado), e a conclusão "destravou antes do #0" vinha disso.
- A suspeita da segunda pilha USB está descartada para esta câmera.
- **O ajuste da calibração NÃO persiste ao replugar:** nesta captura o app antigo leu byte 78 = 02
  (ligada), sem ter gravado no seletor 2, depois de termos deixado 01. O app terá de reaplicar a cada
  conexão.
- Inferência a confirmar no app de teste: o GET_CUR do seletor 4 é o que basta.

### Confirmado no app de teste (2026-12-05)

Após replug (botão 5: 512 nos seletores 1–8), o botão 4 destravou e leu: GET_LEN sel4 = 512,
GET_CUR sel4 (512) → "2.0\0", GET_LEN sel5 = **2**, troca de função `02 05`, bloco de 79 bytes com
byte 78 = 02. O botão 6 gravou 01 e a releitura bateu. Sequência completa feita só com nosso código.
