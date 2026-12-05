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
