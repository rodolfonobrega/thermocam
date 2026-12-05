# Auditoria estática de privacidade: THG Start 2.6.5 (`com.guardExpert.thgStartGoogle`, versionCode 133)

## Escopo e método

- Somente análise estática: saída do JADX, manifesto, recursos, `strings` do `libapp.so` (Flutter AOT, arm64), das libs `.so` arm64 e uma busca por Umeng nos `.dex`. Nada foi executado, nenhum host foi contatado, o telefone não foi tocado.
- `base.apk` SHA-256: `4c61d35bb4df61c68b39ad88748eb6b0a6059764a59faede21e267f6f8dfbd0f`.
- Caminhos de código são relativos a `analysis/jadx/sources/`; recursos, a `analysis/jadx/resources/`.
- Etiquetas: **[P]** provado pelo código/arquivo; **[I]** inferido (nomes, contexto, alcance não rastreado até o fim).
- Limites: o Dart compilado só permite ler strings; a maior parte do fluxo do lado Flutter (login, configurações) não foi reconstruída. Não há captura de tráfego, então nada aqui prova o que de fato trafegou no seu aparelho. Donos de domínios são **[I]**.
- O build analisado é o sabor `ThgStart`, `release`, `isOverseasVersion=true` (`com/hikvision/thermal/BuildConfig.java`). O código é compartilhado com HIKMICRO Viewer e outras marcas, e muita coisa fica desligada por sabor.

## Resumo

1. **Não encontrei SDK de analytics, anúncios, crash reporting remoto ou push inicializado.** [P] para a ausência das classes procuradas no código descompilado; ausência nunca é prova absoluta.
2. **O problema mais sério é de segurança: a validação de certificado TLS está desativada em vários clientes HTTP, inclusive para servidores na internet.** [P]
3. **Há funções que enviam dados ao ecossistema HIKMICRO/Hikvision** (versão de política, atualização de firmware com número de série, análise em nuvem de imagens, upload de logs, suporte online). Várias dependem de ação do usuário ou parecem ocultas neste sabor.
4. **O aviso de privacidade embutido para o THG Start diz que o app não coleta nenhuma informação pessoal** (`assets/ViewerPrivacy_EN_NEU.html`). [P] O código contém caminhos que enviam número de série da câmera e, se usados, imagens, logs, e-mail e país. A frase é mais ampla do que o código permite garantir.
5. Permissões bem mais amplas do que uma câmera térmica USB exige.

## 1. Permissões (`AndroidManifest.xml`)

O app também suporta câmeras Hikvision/HIKMICRO por Wi-Fi e Bluetooth, o que explica parte delas. Para uso **somente USB**, quase tudo abaixo é dispensável.

| Permissão | Uso observado | Avaliação para câmera USB |
|---|---|---|
| `CAMERA` | O Android exige para acessar dispositivo USB de vídeo; o app também tem modo de fusão com câmera visível (CameraX) | Justificável |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Nuvem, atualizações, dispositivos em rede | Dispensável para medir; usada para o restante |
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | [P] `p201q7/h0.java`: determina se o usuário está nos EUA (rede da operadora, senão GPS comparado a `assets/usa_boundary.json`, senão idioma/fuso), chamado em `MainActivity.onResume`; usa a localização só se a permissão já foi concedida. Também usada para busca BLE e leitura de SSID (`SearchBLEDeviceFragment`, `DeviceFragment`) | Excessiva |
| `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS` | [P] `OnlineReFragment` (pede RECORD_AUDIO), `com/hikvision/audio/AudioRecoder.java` | Só para áudio em vídeo/intercomunicação |
| `BLUETOOTH*`, `CHANGE_WIFI_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `CHANGE_NETWORK_STATE` | [P] busca BLE, varredura Wi-Fi, descoberta SADP/mDNS | Só para câmeras sem fio |
| `READ_PHONE_STATE` | Não encontrei uso no código do app (nem IMEI, IMSI ou número) | Excessiva |
| `SYSTEM_ALERT_WINDOW` | Biblioteca EasyFloat inicializa por provider; não rastreei janela flutuante em uso | Excessiva [I] |
| `DISABLE_KEYGUARD` | Não encontrei uso no código do app | Excessiva |
| `WRITE_/READ_EXTERNAL_STORAGE`, `READ_MEDIA_AUDIO`, `READ_MEDIA_VISUAL_USER_SELECTED`, `requestLegacyExternalStorage` | Salvar e listar fotos/vídeos | Parcialmente justificável |
| `FOREGROUND_SERVICE(_DATA_SYNC)`, `WAKE_LOCK`, `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `BROADCAST_STICKY` | Downloads e bibliotecas (WorkManager) | Baixo risco |
| `VIDEO_CAPTURE`, `AUDIO_CAPTURE`, `SYSTEM_OVERLAY_WINDOW` | Não são permissões concedíveis a apps comuns (ou não existem) | Ruído no manifesto [I] |

Não há permissão de contatos, SMS, registro de chamadas nem `QUERY_ALL_PACKAGES`.

## 2. Componentes exportados e providers

| Componente | Exportado | Observação |
|---|---|---|
| `com.hikvision.thermal.MainActivity` | sim | Launcher, `USB_DEVICE_ATTACHED` (filtro `res/xml/device_filter.xml`) e deep link `um.<appkey>` (`VIEW`/`BROWSABLE`). Não encontrei tratamento explícito dos dados desse link na busca em `MainActivity` |
| `com.hikvision.thermal.flutter.TransparencyPageActivity` | **sim, sem permissão e sem intent-filter** | [P] Estende `FlutterBoostActivity`. [I] Outro app pode abri-la e, pelos extras do FlutterBoost, escolher rota Flutter; não verifiquei o impacto |
| `PrivacyContentFragment` (é uma Activity) | `false` explícito | Tem intent-filter, mas não exportada |
| `androidx.work...SystemJobService`, `DiagnosticsReceiver`, `ProfileInstallReceiver` | sim | Protegidos por `BIND_JOB_SERVICE`/`DUMP`; padrão AndroidX |
| `PrivacyContentActivity`, `ActivateBusinessActivity`, `FlutterBoostActivity` | não (sem intent-filter) | |

Providers que rodam na inicialização, antes de qualquer tela:

- `com.hik.smartnetwork.SdkInitProvider` (initOrder 100): [P] chama `p149m3/b`, que prepara um `URLStreamHandlerFactory` HTTP. Não vi requisição nesse trecho.
- `com.lzf.easyfloat.EasyFloatInitializer` (janela flutuante).
- `androidx.startup`: `com.hik.library.LibraryProviderInitializer` (guarda o contexto), WorkManager, Emoji2, ProcessLifecycle, ProfileInstaller, Realm.
- `FileProvider` (não exportado): `res/xml/file_paths.xml` mapeia `external-path path="/"`, ou seja, **todo o armazenamento externo** pode ser concedido por URI. [P] Escopo amplo demais.

`allowBackup="false"` (positivo).

## 3. SDKs de terceiros

| SDK / biblioteca | Evidência | Situação |
|---|---|---|
| Umeng (analytics, Alibaba) | Esquema `um.<24 hex>` no manifesto; `hik/common/yyrj/businesscommon/a.java` chama por reflexão `...buriedpoint.UMManager` só se o sabor for `baseLine` | **Não presente**: a classe não existe no código e não há `umeng` nos dex. Resíduo de outro sabor |
| Firebase | `com/google/firebase/` só tem classes de exceção | Sem Analytics/Crashlytics/FCM |
| Google Play Services Location | `p201q7/h0.java` | Usado (detecção EUA) |
| Google Maps + maps-utils | `com/google/android/gms/maps`, `PolyUtil` em `h0.java` | Usado para geometria; não há chave `geo.API_KEY` no manifesto |
| Google auth/signin (GMS base) | Constantes de escopo `googleapis.com/auth/*` | Não vi o app chamar Google Sign-In |
| Play In-App Updates / Play Core | `H5/C1011c2.java` (`AppUpdateManagerFactory`) | Atualizador pela Play Store |
| auth0 | `com/auth0/android/jwt` | Só decodificador JWT |
| Tencent Mars xlog | `p125k3/a.java`, `libmarsxlog.so` | Log **local**; sem envio automático encontrado |
| Tencent MMKV, Realm, Room | `com/tencent/mmkv`, `io/realm` | Armazenamento local |
| FlutterBoost, InAppWebView, webview_flutter, url_launcher, dio, device_info_plus, shared_preferences | manifesto, `libapp.so` | Infraestrutura. `device_info_plus` permite ler dados do aparelho; não determinei o que o Dart envia |
| liulishuo FileDownloader, JNA, EasyFloat, zhangteng permission, ZXing, Glide, Lottie | `com/...` | Utilitários |
| SDKs Hikvision (HCNetSDK, SADP, USB SDK, análise de imagem) | `lib/*.so`, `com/hikvision/*` | `HCNetSDK.NET_DVR_Init()` roda no `init` completo, após aceite |
| Meta/Facebook Pixel, AutoNavi (amap), Alibaba OSS | Só em `OnlineSupportActivity.java:106`: lista de prefixos cujos erros de carregamento a WebView de suporte ignora | **[I]** a página de suporte carrega esses recursos, inclusive `connect.facebook.net/.../fbevents.js`. Não há SDK do Facebook no app |
| HeroDash (chat de terceiro) | `OnlineSupportActivity.java:1248` | Ver seção 5 |

Anúncios, push (FCM, JPush, GeTui), AppsFlyer, Adjust, Sentry, Bugly: não encontrados.

## 4. Inicialização e consentimento

[P] Antes disso, e independentemente do aceite, `AppApplication.i()` inicializa o FlutterBoost, ou seja, **o motor Flutter/Dart sobe em `Application.onCreate`**. O comportamento de rede do Dart nesse momento não foi determinado. Nas demais chamadas incondicionais de `onCreate` (`X5/h`, `M7/e`, `C2116d`, `y7/e`, `V5/b`, FlutterBoost `i6/c`), uma busca por URLs e clientes HTTP nesses arquivos não achou nada; não segui as chamadas transitivas.

[P] `AppApplication.l()` testa a preferência `privacy_policy_agree`:

- **sem aceite** (`a.k()`): configura o downloader, pastas e copia arquivos de guia. Não vi rede nesse ramo (parte Java/Kotlin).
- **com aceite** (`a.o()`): MMKV, `HCNetSDK` init, xlog e o restante. A chamada Umeng só ocorreria no sabor `baseLine`.

`AppApplication.m()` apenas carrega tokens já salvos.

A consulta de versão da política (`GET /datacenter/api/v1/policies/current-version`, `A5/m0.java`) é disparada por um callback registrado em `MainActivity` e chamado por `DeviceFragment` sob uma flag de estado (`B.j0()`). **Não ficou estabelecido** se ela pode ocorrer antes do aceite.

## 5. O que é enviado, para onde e quando

| Fluxo | Destino | Dados | Gatilho / alcance no THG Start |
|---|---|---|---|
| Política de privacidade e funções | `global-datacenter.hikmicrotech.com` `/datacenter/api/v1/policies/*`, `trial-functions` | código do app, tipo de política; token Bearer se houver | [P] código; momento ver seção 4 |
| Dispositivo | `.../devices/find-by-sn`, `devices/unbinding-user` (`V6/a.java`) | **número de série da câmera** | [P] chamada existe; gatilho não rastreado |
| Firmware | `i.ezvizlife.com/v3/packages[/v2]/{firmwareCode}/{serialNo}` (`p115j5/c.java`); `.../device-upgrade-content-prompts` | **código de firmware e número de série**, idioma | [P] URL montada assim; [I] ao verificar atualização de um dispositivo conectado |
| Análise em nuvem (IA) | `itnl-api.hikmicrotech.com` `api/viewer/v1/analysis/*`; upload em URL pré-assinada | **imagem térmica RAW, JPEG e imagem da câmera visível** (`CloudAutoAnalysisViewModel`, `CloudAnalysisViewModel`), token | [P] código de upload. A aba "Cloud Analysis" só é visível no sabor `google` fora dos EUA (`MainActivity.java:3055,3122`), portanto **oculta no THG Start**. Há outros pontos de navegação (álbum) cuja disponibilidade não descartei. Não encontrei chamador externo do método de análise automática |
| Programa de melhoria (UEIP) | `api/viewer/v1/privacy/consent` (tipos `AI`, `EXPERIENCE`) | consentimento; o texto em `assets/UserExperienceImprovementProgram.html` fala em dados do produto e uso | [P] ligado à tela de cota da nuvem; a liberação de cota depende da caixa de adesão |
| Upload de log (ferramenta interna) | `/datacenter/api/v1/app-logs/viewer` (`com/example/pm_applog_businesscmp`). Host: `L2/g.a()` depende de `L2.c.f6175b`, que é vazio e não achei atribuição; pelo código cairia em **`tdatacenter.hikmicrotech.com`** (teste) [I] | arquivo de log, número de série, descrição, tipo de problema | [P] iniciado por formulário (`AppLogUploadFragment`), alcançado por menu oculto de configurações; textos de tipo em chinês sugerem ferramenta interna [I] |
| Diagnóstico / envio de log | `my.hikmicrotech.com/api/loghub/v1/log-upload/*` e PUT em URL S3 pré-assinada (`defpackage/a.java`, chamado por `U5/W.java`) | arquivo de log (que pode conter a senha da seção 7.4 [I]) | [P] parte da página Flutter `DiagnoseLogFeedBackPage`: quando ela entrega o conteúdo, **se logado** o arquivo é enviado; **sem login**, abre um app de e-mail endereçado ao suporte. Depende de ação do usuário [I] |
| Suporte online, usuário logado | `guest.herodash.ai/chatWeb` | país, **e-mail** (também como nome), **séries, modelos e firmwares** dos dispositivos, na **query string da URL** | [P] `OnlineSupportActivity.P0()`. Aberto a partir das páginas Flutter de configurações/ajuda. A aba nativa Configurações é ocultada, mas a tela inicial abre `setting` e `HelpAndFeedBack` (`DeviceFragment.java:2122,2202`), então é **provavelmente alcançável** [I] |
| Suporte online, sem login | `online-service.hikmicrotech.com` | parâmetros fixos | idem, provavelmente alcançável [I] |
| Registro de dispositivo / garantia | página Flutter `HMDeviceRegisterEntryPage` (`ui/settings/a.java`) | recebe número de série, apelido, versões de firmware | [P] dados passados ao Dart; destino não determinado |
| Login / conta | `global-auth.hikmicrotech.com/auth/oauth2/*`, `my.hikmicrotech.com/info`, retorno `hikviewer://oauth` (`libapp.so`, `X6/b.java`) | OAuth (código, refresh token) | [P] strings e renovação de token; disponibilidade da tela no THG Start não determinada |
| Teste de conectividade | `www.google.com` (`p201q7/J.java`; `baidu.com` só em `baseLine`) | nenhum além do IP | usado pelo cliente da nuvem |
| Câmeras na rede local | `http://<ip>/ISAPI/...`, SADP/mDNS | credenciais e comandos da câmera | [P] HTTP sem cifra na LAN (`LoginRepository.java`) |

Identificadores: não encontrei leitura de IMEI, IMSI, número de telefone, `ANDROID_ID` ou Advertising ID no Java/Kotlin do app. MAC aparece em objetos de dispositivos descobertos (câmeras). A localização não aparece sendo enviada: o resultado da detecção EUA é salvo localmente (`flutter.userIsInUS`). [P] para o trecho lido.

## 6. Hosts e donos prováveis (donos são [I], pelo nome)

| Hosts | Dono provável | Papel |
|---|---|---|
| `global-datacenter`, `itnl-api`, `global-auth`, `my`, `online-service`, `www`, `pinfo`, `enpinfo`, `guide` `.hikmicrotech.com`; `appstore.hikvision.com`, `pinfo.hikvision.com` | HIKMICRO / Hikvision | produção, ajuda, políticas |
| `tdatacenter`, `dev-datacenter`, `t3itnl-api`, `t3auth`, `t3my` `.hikmicrotech.com`; `test12.ys7.com`, `izhdevuptest.ys7.com` | idem | teste/desenvolvimento embutidos; o cliente principal usa produção (`p043d5/a.java`), mas pode ser alternado para `tdatacenter` por `R6.c.j()` (`PrivacyContentFragment.java:1002`, flag desligada por padrão); o módulo de log interno cai em teste (ver seção 5) |
| `i.ezvizlife.com`, `i.ys7.com`, `download2.ys7.com` | EZVIZ (grupo Hikvision) | firmware |
| `www.thermalstart.com` | [I] marca do THG Start | download, restauração de fábrica |
| `www.accumems.com`, `www.hsftools.com` | [I] outras marcas do mesmo código | páginas dos sabores `GM2` e `YN` |
| `guest.herodash.ai` | terceiro (HeroDash) | chat |
| `wyweb-hz.oss-cn-hangzhou.aliyuncs.com` | Alibaba Cloud (bucket chinês) | recurso da página de suporte |
| `webapi.amap.com`; `connect.facebook.net` | AutoNavi (Alibaba); Meta | recursos da página de suporte |
| `www.facebook.com/HIKMICRO-...`, `beian.miit.gov.cn`, `www.baidu.com`, `www.google.com` | | links e teste de rede |
| `www.88075998.com` (`libHCOTAPDCM.so`) | desconhecido | string em lib nativa; uso não determinado |
| `cdn.llsapp.com`, `www.andykhan.com`, namespaces XML | bibliotecas | exemplos/metadados, sem relevância |

## 7. Segurança de transporte

### 7.1 Validação TLS desativada [P] (crítico)

`checkServerTrusted` que aceita qualquer cadeia e, em quase todos os casos, `HostnameVerifier` que sempre retorna `true`:

| Código | O que valida | Usado em |
|---|---|---|
| `Y6/h.java` + `Y6/g.java` | **nada** (corpo vazio; hostname sempre aceito) | datacenter (políticas, dispositivos, com token Bearer), **API de nuvem com token** (`CloudAnalyzerNetHelper`), **upload das imagens** (`CloudAnalyzerNetRepository`), pedido de URL de envio de log (`defpackage/a.java`; o PUT em si usa cliente padrão, mas a URL vem do canal sem validação) |
| `J2/d.java` + `J2/c.java` | só se o certificado não expirou; hostname sempre aceito; ainda **registra o corpo** das requisições | upload de log da ferramenta interna |
| `p201q7/a0.java` + `p045d7/c.java` | métodos de verificação retornam sempre `true` | login em câmeras na LAN; `g()` é usado na **consulta de atualização de firmware** (`UpgradeCheckRepository`), onde o hostname ainda é conferido, mas um certificado autoassinado passa |
| `p151m5/i.java` + `g.java`, `p259v5/k.java` + `j.java` | idem | conexões autenticadas a dispositivos [I] |

Consequência: quem controlar a rede (Wi-Fi público, roteador malicioso) pode se passar pelos servidores, ler tokens e dados enviados e alterar respostas. O refresh do token (`X6/b.java`) e a consulta de pacotes em `p115j5/c.java` usam cliente padrão, com validação. Não avaliei se o firmware baixado tem assinatura verificada pela câmera.

As WebViews de suporte e de educação do usuário **cancelam** em erro SSL (correto).

### 7.2 Texto claro

- [P] `usesCleartextTraffic="true"` e `res/xml/network_security_config.xml` com `base-config cleartextTrafficPermitted="true"`: HTTP liberado para **qualquer** domínio. `device_upgrade_network_security_config.xml` é igual.
- [P] URLs HTTP fixas: `download2.ys7.com/.../digicap.dav` (`HikThermalDeviceConfigActivity.java:26`, campo com nome de teste) e `izhdevuptest.ys7.com/.../digicap.dav` (`p091h5/a.java:81`). Uso em produção não demonstrado.

### 7.3 WebView

[P] `setAllowUniversalAccessFromFileURLs(true)` em `WebViewFragment.java`, `PrivacyContentFragment.java` e `DocumentHelpFragment.java`. `PrivacyContentFragment` expõe a ponte JavaScript `hikmicroViewer`, inclusive ao carregar páginas remotas de contato. [I] Combinado com 7.2, amplia o risco de conteúdo injetado.

### 7.4 Senhas em log

[P] `p045d7/c.java:50` e `:79` gravam **usuário e senha em texto puro** da câmera de rede, no nível de erro do xlog, com flush, inclusive em release. O diretório de logs fica no cache externo do app. Em outros pontos a senha é guardada cifrada (AES-GCM com Android Keystore, `p201q7/C2604y.java`), o que o log anula. Se esse log for enviado pela página de diagnóstico ou por e-mail, a senha vai junto [I].

## 8. Segredos embutidos (valores omitidos)

| Item | Local | Observação |
|---|---|---|
| Token do chat HeroDash | `com/hikvision/thermal/ui/settings/OnlineSupportActivity.java:1248` | token fixo na URL |
| `client_id` OAuth (UUID) | `X6/b.java:25` e `libapp.so` | identificador de cliente público; não é segredo por si |
| Senha de log fixa do sabor `GM2` | `p008a7/i.java:51` | os demais sabores obtêm a senha de `libOLMT`/`libolmt-lib` (`OlmtLib.getLogPwd*`); não extraí |
| Appkey no esquema `um.` | `AndroidManifest.xml` | resíduo Umeng [I] |
| Arquivo `Viewer_20360403_20260402_202648.cert` (606 bytes) | `assets/`, lido em `MainActivity.java:2065` | certificado/licença da super-resolução; sem marcador `PRIVATE KEY` |

Não encontrei chaves privadas PEM nem chaves de API do Google no manifesto. A busca por segredos não foi exaustiva (libs nativas e Dart podem conter valores ofuscados).

## 9. Recomendações para você

1. Para uso só com a câmera USB: **negue localização, microfone, telefone, Bluetooth/dispositivos próximos e "sobrepor a outros apps"**; conceda câmera (e acesso USB). Algumas funções deixarão de operar. Não testei o comportamento.
2. **Bloqueie a internet do app** com um firewall local (NetGuard, RethinkDNS) ou nas configurações do sistema, se houver. É a mitigação mais eficaz contra os itens 5 e 7. Atualizações de firmware precisarão de liberação temporária, de preferência em rede confiável.
3. Não faça login, não use análise em nuvem, suporte online nem upload de log em redes não confiáveis.
4. Não reutilize em câmeras de rede uma senha usada em outro lugar.
5. Para confirmar o que trafega de fato, o próximo passo seria uma captura de tráfego (análise dinâmica), fora do escopo desta auditoria.

## 10. O que ficou em aberto

- Se a consulta de política ocorre antes do aceite.
- Quais telas Flutter (conta, diagnóstico, registro) são de fato alcançáveis no THG Start; as abas nativas Configurações, Educação e Nuvem são ocultadas por código neste sabor (`AppApplication.java:270` define o sabor `ThgStart`; `MainActivity.java:3035-3055`).
- O que o Dart faz na rede desde a inicialização, antes do aceite.
- Conteúdo das requisições feitas pelo Dart.
- Comportamento das bibliotecas nativas em rede (a busca por URLs nas `.so` arm64 não revelou endpoints de telemetria, mas hosts podem ser montados em tempo de execução).
