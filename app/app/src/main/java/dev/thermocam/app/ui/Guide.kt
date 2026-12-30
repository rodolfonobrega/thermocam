package dev.thermocam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.core.PALETTES

private class Topic(val group: String, val title: String, val body: String)

private val TOPICS = listOf(
    Topic("Começo", "Primeiros passos", """
Plugue a câmera no celular e aceite as permissões (câmera e USB). A imagem aparece sozinha.

Nos primeiros 5 minutos a câmera ainda está esquentando e a leitura varia mais.

De vez em quando a imagem congela por um instante com um estalo: é o obturador interno recalibrando. É normal, e dá para desligar a calibração automática no atalho "Obturador" (botão Abrir atalhos, ao lado do disparador).

O Android pede a permissão de "câmera" porque a térmica USB é um dispositivo de vídeo."""),
    Topic("Começo", "A tela principal", """
No alto: o ponto verde indica ao vivo, azul congelado, laranja revendo uma captura. Ao lado ficam Biblioteca, Ajuda (?) e Ajustes.

Máxima, centro e mínima: os valores aparecem nas miras sobre a imagem; ligue ou desligue cada uma no atalho Miras. Com o celular deitado há também três cartões, e tocar num deles faz o mesmo. Ao analisar só uma área, máxima e mínima passam a ser as dela.

Na imagem: a mira vermelha é o ponto mais quente, a azul o mais frio, a branca o centro. Elas sempre mostram o extremo real, mesmo que esteja fora da escala de cores.

Barra de escala: mostra qual cor é qual temperatura; as barrinhas mostram quanto da cena está em cada temperatura. Toque em "escala automática" (ou "auto") para travar. Um ▲ no limite de cima avisa que há temperatura acima da escala; um ▼ no de baixo, que há temperatura abaixo. Esses pontos aparecem com a cor do fim da barra. Diferenças mínimas, do tamanho do ruído, não acendem a seta.

Botões: Congelar (pausa) para a imagem (juntando 4 quadros, com menos ruído); o círculo branco tira a foto; a câmera de vídeo grava (sem som).

Se a câmera se desconectar, a imagem escurece e um aviso diz que ela é antiga. Plugue de novo e toque em Reconectar.

Embaixo, as seis abas. Toque de novo na aba aberta para fechá-la."""),
    Topic("Começo", "Gestos", """
Dois dedos: zoom e arrastar. Toque duplo: volta ao tamanho normal.

Com a ferramenta Mover: arraste uma marcação para movê-la; segure o dedo sobre ela para selecionar. Para apagar, use a lixeira da barra que abre.

No modo Cortina da fusão: arraste sobre a imagem para mover a divisória."""),

    Topic("As abas", "Aba Imagem", """
Paleta: as cores usadas. Veja a lista em "Paletas de cores".

Inverter cores: troca o lado quente com o frio.

Cores em degraus: poucas faixas de cor no lugar do degradê.

Super resolução: amplia a imagem de 256×192. Veja o tópico próprio.

Contraste: Linear é fiel, para comparar e documentar. Equalizado revela diferenças pequenas. Realce de detalhe reforça contornos e é o melhor para enxergar.

Força do realce: 30 a 60%. Nitidez: 20 a 40%. Brilho e Gama: ajuste a gosto (gama acima de 1 clareia o que é frio).

Redução no tempo: "média" serve para quase tudo; "forte" para cena parada; "leve" ou desligada para movimento.

Alisar áreas uniformes tira granulado. Remover listras corrige linhas do sensor. Suavizar na tela desligado mostra os pixels em blocos.

Nada disso muda as temperaturas medidas."""),
    Topic("As abas", "Aba Escala", """
A escala diz de que temperatura a que temperatura vão as cores.

Posição: embaixo, à esquerda ou à direita.

Automática: acompanha a cena. Para procurar coisas.
Automática: os limites se ajustam sozinhos. Pode acompanhar a cena toda, só as áreas marcadas ou o centro (o alvo, com uma folga acima e abaixo).
Fixa: os limites ficam parados e a mesma cor passa a significar a mesma temperatura. Começa com os valores que estão na tela; mude nos controles, toque no número para digitar ou arraste a barra de cores. Um valor escolhido por você fica salvo; só a trava sem mudança volta para automática ao abrir o app.

A escala muda só as cores. As miras, os cartões, os alarmes, o gráfico e os recordes continuam com as temperaturas reais. Quando a máxima ou a mínima passa da escala, aparece ▲ ou ▼ na barra (no fluxo de ar, só o ▲).

Para ignorar um objeto quente ou frio e medir o resto, use "Analisar só na área" (ou a escala automática em Áreas marcadas) e desenhe a região: aí máxima e mínima são as de dentro dela.

Faixa mínima da escala: evita que uma parede uniforme vire ruído colorido (padrão: 5 °C). Se a imagem ficar confusa numa cena quase toda na mesma temperatura, suba para 8; para achar diferenças sutis, desça.
Ignorar extremos: em 0% (padrão), até um ponto isolado entra na escala automática, que se abre na hora e fecha aos poucos. Aumente para descartar uma porcentagem dos pixels de cada extremo."""),
    Topic("As abas", "Aba Destacar", """
Também chamada de isoterma: destaca só as temperaturas que interessam.

Acima de, Abaixo de, Entre, Fora de: escolha o tipo e ajuste os limites. "Sugerir pela cena atual" dá um ponto de partida.

Pintar de uma cor: a faixa fica colorida e o resto cinza.
Cores só na faixa: o resto fica cinza escuro.
Apagar o resto: o resto fica preto.

Exemplos: acima de 60 °C num quadro elétrico; abaixo do ponto de orvalho para achar condensação; entre 30 e 38 °C para pessoas e animais.

"Foto quando a faixa aparecer (uma vez)": ao vivo, tira uma única foto quando uma mancha de pelo menos 3×3 pixels entrar na faixa e ficar por 1 segundo, e desliga sozinho. Para avisos repetidos, use os alarmes.

No fim da aba fica "Condensação e mofo"; veja o tópico próprio."""),
    Topic("As abas", "Aba Medir", """
Escolha uma ferramenta e toque ou arraste na imagem.

Ponto: temperatura de um pixel.
Área, Elipse, Livre: máxima, mínima, média e diferença dentro da área.
Linha: máxima e um gráfico do perfil ao longo dela.

Com duas marcações, aparece a diferença entre elas.

Toque no nome (✎) para renomear, por exemplo "disjuntor 3". O sino define um alarme só daquela marcação. Ao vivo, depois de alguns segundos, aparece a variação em °C por minuto e, se houver limite e ela estiver indo na direção dele, em quanto tempo deve chegar.

Analisar só as áreas desenhadas: apaga o resto e usa todas as cores dentro delas.

Marcar anomalias pequenas: procura manchas mais quentes que o entorno. Δ mínimo de 0,8 a 1,5 °C para procurar aparelhos; 5 °C ou mais em elétrica."""),
    Topic("As abas", "Aba Fusão", """
O que é: junta a imagem térmica com a da câmera comum do celular. A térmica enxerga calor, não tinta: letras de um teclado frio são invisíveis para ela. A câmera comum mostra essas formas.

Detalhes: contornos finos da câmera comum por cima das cores térmicas.
Contornos: só as bordas, em branco.
Mistura: as duas imagens sobrepostas.
Cortina: térmica de um lado, foto do outro.

Lente do celular: se o celular tem mais de uma lente traseira, escolha qual usar (cada lente guarda o próprio alinhamento).

Alinhar automaticamente: as duas lentes ficam em lugares diferentes e têm zoom diferente, então de início as imagens não caem uma em cima da outra. O botão compara os contornos das duas e procura sozinho o giro, o zoom e o deslocamento que fazem eles coincidirem.

Como usar: aponte para algo que aparece nas duas (monitor ligado, caneca quente, sua mão), na distância em que vai usar, com luz, segure firme e toque no botão. Se não ficar bom, ajuste Zoom, Horizontal do sensor, Vertical do sensor, ou use Girar foto e Espelhar foto. As setas de alinhamento também movem a foto, e "Zerar alinhamento" volta ao começo.

Limites: precisa de luz; como as lentes ficam em lugares diferentes, o encaixe vale para uma distância. Ligue "Usar a câmera frontal" se a térmica apontar para o mesmo lado da selfie."""),
    Topic("As abas", "Aba Mais", """
Cenários (atalho Cenários ou aba Mais): Geral, Elétrica, Motores e rolamentos, Eletrônica, Placa solar, Carro, Isolamento e frestas, Umidade e infiltração, Piso e tubulação, Geladeira, Comida quente, Pessoas, Animais e Procurar aparelhos. A lista diz o que cada um faz e como tirar uma leitura confiável. Cada um ajusta de uma vez a imagem (paleta, contraste, escala, pontos quentes), o material (emissividade), a distância e os alarmes (ligados só quando o cenário pede). Não mexem na temperatura refletida, na umidade, na unidade, na fusão nem nas miras. Depois aparece o que mudou, com a opção de desfazer.

Cenários seus: "Salvar atual" na aba Mais (ou "Salvar os ajustes atuais como cenário" no fim da lista) guarda a sua combinação de paleta, imagem, escala, material e alarmes com um nome. Toque para aplicar; o ✕ na aba Mais apaga. A escala fixa é salva com os limites do momento.

Fluxo de ar (atalho Tempo): veja o tópico em "Usos".
Imagem no tempo: Reter máximas ou mínimas guarda o extremo de cada pixel; Diferença mostra o que mudou desde a referência. Mantenha a câmera parada. "Recomeçar agora" toma uma nova referência.

Orientação: gira ou espelha, conforme o lado em que você encaixa a câmera. "Desfazer espelho" volta ao normal.

Temperatura ao longo do tempo: gráfico de máxima, mínima, centro e marcações. Exportar planilha salva em Download/ThermoCam; Limpar gráfico apaga o histórico.

As seções da aba Mais abrem e fecham pelo título. Mais abaixo: descobrir a emissividade, assistente de calibração, vídeo radiométrico e panorama (cada um tem um tópico).

Ferramentas: relatório PDF; guardar também a foto comum; som que acompanha a temperatura (o apito fica mais agudo quando o centro está mais quente); foto automática a cada intervalo, definido em Ajustes; exportar todas as temperaturas, uma planilha com os 256×192 valores."""),

    Topic("Medir direito", "Emissividade (o 0,95)", """
É quanto a superfície emite calor, de 0 a 1. Fica em Ajustes, em Material da superfície (emissividade), onde há materiais prontos e um controle fino. É o ajuste que mais muda a leitura.

Pele 0,98 · fita isolante preta e pintura fosca 0,95 · água 0,96 · plástico e borracha 0,94 · tijolo e papel 0,93 · concreto e vidro 0,92 · placa de circuito 0,91 · madeira 0,90 · alumínio anodizado 0,77 · metal oxidado 0,70 · aço inox 0,30 · alumínio polido 0,05.

Na dúvida use 0,95. São valores aproximados: acabamento e sujeira mudam o resultado.

Metal brilhante engana muito. Cole um pedaço de fita isolante preta, espere esquentar junto e meça em cima dela com 0,95.

Vidro, tela de computador e plástico emitem bem (0,92 a 0,94), mas por serem lisos também refletem um pouco o que está em volta: meça de frente, sem se ver "refletido"."""),
    Topic("Medir direito", "Descobrir a emissividade", """
Para um material que não está na lista.

1. Cole fita isolante preta nele e espere os dois ficarem na mesma temperatura. O ideal é a peça estar pelo menos 15 °C mais quente ou mais fria que o ambiente.
2. Na aba Medir, marque primeiro a fita e depois o material ao lado.
3. Na aba Mais, veja a emissividade estimada e toque em Usar.

A conta usa a temperatura refletida informada em Ajustes. O resultado é uma estimativa. Metal muito polido continua difícil."""),
    Topic("Medir direito", "Os outros ajustes", """
Distância até o alvo: corrige o que o ar absorve. Aproximada basta; abaixo de 3 m quase não muda.

Temperatura refletida: a temperatura do que está em volta e se reflete no alvo. Dentro de casa, use a do cômodo. Importa muito com emissividade baixa.

Temperatura do ar: deixe automática.

Umidade: 60% serve quase sempre."""),
    Topic("Medir direito", "Cálculo automático", """
O cálculo da temperatura se atualiza sozinho: a cada quadro a câmera informa a própria temperatura interna, e a tabela de conversão é refeita quando ela muda. Mudanças de material, distância e ambiente valem na hora, inclusive em capturas abertas depois.

O que não é automático: a emissividade (o app não sabe de que material é o alvo), a temperatura refletida e a distância. Essas você informa.

O app não se atualiza pela internet: ele não tem essa permissão."""),
    Topic("Medir direito", "Calibrar com termômetro", """
O que é: uma correção para aproximar a leitura de um termômetro de confiança. É opcional.

Abra em Mais > Abrir assistente de calibração (ou em Ajustes). A imagem fica na tela o tempo todo, com um quadrado verde marcando onde a medida é feita.

1. Deixe a câmera ligada uns 5 minutos.
2. Escolha a referência: Água ou Fita isolante preta (o app usa a emissividade certa enquanto a tela está aberta).
3. Encha o quadrado verde com a referência. O melhor é um copo com água e gelo, bem mexido (0 °C).
4. Espere "Estável ✓" e toque em Capturar leitura. O número fica guardado, então pode largar a câmera.
5. Digite o valor do termômetro e toque em Aplicar ponto 1. Isso corrige o deslocamento.
6. Opcional: repita com algo pelo menos 10 °C diferente, como água morna a 50 °C (ponto 2). Isso corrige também a inclinação.

Zerar correção desfaz. Faça só com um termômetro melhor que a câmera; uma referência ruim piora a leitura."""),
    Topic("Medir direito", "Precisão e o que engana", """
A precisão desta classe de sensor é de cerca de ±2 °C. Diferenças entre dois pontos da mesma cena são bem mais confiáveis que o valor absoluto. Não serve para diagnóstico médico.

O alvo precisa cobrir pelo menos 3×3 pixels do sensor: chegue perto. Meça de frente.

Metal polido e espelho quase só refletem: o que aparece é o calor de outras coisas, inclusive o seu. Vidro e telas emitem bem, mas refletem um pouco, e a térmica não vê através deles. Sol direto cria falsos pontos quentes. Parede úmida aparece mais fria por causa da evaporação."""),

    Topic("Usos", "Fluxo de ar", """
Mostra onde uma superfície está esfriando, por exemplo com um ventilador.

1. Estique um pano úmido (ou outra superfície) e fixe a câmera diante dele.
2. Com o ventilador desligado, abra o atalho Tempo > Fluxo de ar.
3. Espere os 3 segundos de referência e ligue o ventilador quando aparecer o aviso.

Instantânea mostra a queda atual. Acumulada guarda a maior queda desde o começo. Dinâmica mostra a taxa de resfriamento por segundo.

Ajuste o limite do vermelho na aba Mais > Imagem no tempo. Se mover a câmera, recomece.

O mapa mostra o resfriamento da superfície, que também pode acontecer por evaporação sem vento. Não mede a velocidade nem a direção do ar."""),
    Topic("Usos", "Elétrica", """
Use o cenário Elétrica. Compare peças iguais sob a mesma carga: 4 a 15 °C acima de uma peça igual pede conserto programado; mais de 15 °C, conserto imediato. Não toque em nada energizado e chame um profissional."""),
    Topic("Usos", "Infiltração e isolamento", """
Use o cenário Isolamento e frestas ou Umidade e infiltração. Funciona melhor com diferença de temperatura entre dentro e fora. Manchas frias irregulares podem ser umidade; faixas retas costumam ser vigas ou falhas de isolamento. Confirme com um medidor de umidade."""),
    Topic("Usos", "Condensação e mofo", """
No fim da aba Destacar, informe a temperatura do ar e a umidade do cômodo, lidas num termômetro com medidor de umidade.

O app calcula abaixo de que temperatura uma superfície junta água (ponto de orvalho) e abaixo de qual há risco de mofo (umidade na superfície acima de 80%).

"Pintar condensação" ou "Pintar mofo" colore o que está abaixo do limite. O mofo precisa dessa condição por muitas horas; uma pintura isolada é um alerta, não um diagnóstico. "Esquecer o ar do cômodo" apaga os valores."""),
    Topic("Usos", "Rastreadores e câmeras escondidas", """
Use Procurar aparelhos num ambiente estável, longe do sol, e varra devagar. No carro, deixe-o desligado por algumas horas antes.

Limites: um rastreador a bateria que dorme quase todo o tempo praticamente não esquenta, e a térmica não enxerga através de lataria ou paredes. Achar nada não prova que não há nada. Se estiver com receio pela sua segurança, procure a polícia."""),
    Topic("Usos", "Teclas, textos e rastros de calor", """
Para ver letras e botões, use Fusão > Detalhes.

Depois de digitar, os dedos deixam calor nas teclas por alguns segundos. A aba Mais > Diferença mostra bem isso."""),

    Topic("Referência", "Paletas de cores", PALETTES.joinToString("\n\n") { "${it.name}: ${it.hint}" }),
    Topic("Referência", "Super resolução", """
O sensor tem 256×192 pixels.

Desligada: os pixels reais.
Suave e Nítida: só interpolam; não criam detalhe.
Vários quadros: combina quadros deslocados pelo tremor da mão e recupera algum detalhe real em cenas paradas. Gasta mais bateria e pode ficar mais granulada.

2x, 3x e 4x definem o tamanho (512×384 a 1024×768). Nenhuma opção melhora a precisão da temperatura: os números vêm sempre dos pixels reais."""),
    Topic("Referência", "Fotos, vídeos e biblioteca", """
Fotos vão para a Biblioteca e, se quiser, para a galeria (Pictures/ThermoCam). Os botões de volume também fotografam (dá para desligar em Ajustes). Vídeos MP4 ficam em Movies/ThermoCam. Planilhas e relatórios em Download/ThermoCam.

A Biblioteca guarda os dados brutos: abra uma captura para medir outros pontos, trocar paleta, escala ou emissividade. Com a foto aberta, a barra de baixo muda para ações diretas: Salvar (na galeria), Enviar, PDF, Foto comum (quando houver), Anotar e Fechar.

Na grade da Biblioteca, segure o dedo sobre qualquer imagem para selecionar várias: dá para salvar todas na galeria, ver Antes e depois de 2 fotos ou apagar em lote. Um ícone verde pequeno na data indica que a foto já foi salva na galeria. No menu ⋮ de cada captura também há "Salvar na galeria" e "Enviar imagem" a qualquer momento.

Foto comum junto: ligue em Mais > Guardar também a foto comum. A câmera do celular fica ligada enquanto a opção estiver ativa."""),
    Topic("Referência", "Atalhos na tela da câmera", """
Com o celular em pé, toque em Abrir atalhos, ao lado do disparador; deitado, eles ficam sempre à vista. São eles: Medir (abre Ponto, Área, Elipse, Livre e Linha; para sair, toque em Parar de medir), Só área (mostra máxima, mínima e escala só dentro da área desenhada; se não houver área ainda, já abre o desenho de área), Cores (troca rápida de cores e inverter cores), Miras (mais quente, mais frio e centro), Cenários (a lista de cenários prontos e os seus), Tempo (Normal, Reter máximas ou mínimas, Diferença e Fluxo de ar), Foto auto (captura automática ao vivo), Obturador (calibração automática ao vivo) e Apagar (ativa o modo de apagar ao tocar numa marcação, ou "Apagar todas"; se apagar sem querer, toque em Desfazer no aviso).

No canto superior direito da imagem há o botão de expandir para esconder os menus e deixar a imagem maior (com botão de foto flutuante embaixo). Ao terminar de desenhar uma área ou linha, ela já fica selecionada com uma barra rápida (leitura, gráfico do perfil, focar só na área, renomear, alarme e apagar). Ao criar 2 ou mais marcações, a diferença (Δ) aparece no canto da imagem — toque nela para alternar o par comparado. No topo, a pílula ε ajusta a emissividade na hora, e os modos ativos (Faixa, Fusão, Só nas áreas, etc.) aparecem como pílulas com ✕ para desligar em um toque.

Na barra da escala: arraste o dedo sobre um trecho para usar só aquela faixa de temperaturas; toque na barra para o ajuste fino; toque no número de um dos lados para digitar o valor. Toque no nome da escala para voltar à automática (ou, estando na automática, para travar).

Medir numa foto já tirada: abra a Biblioteca, toque na foto e use "Ponto" ou "Área". A foto guarda as temperaturas de todos os pixels. Os pontos novos valem enquanto ela está aberta; o botão de foto salva uma cópia com eles. A imagem que está na galeria do celular é só uma figura e não permite medir."""),
    Topic("Referência", "Captura automática", """
Foto automática a cada recorde (atalho Foto auto ou aba Mais): escolha Nova máxima, Nova mínima ou as duas, defina se acompanha a imagem inteira ou só as marcações, e toque em Começar captura de recordes. Sai uma foto de partida e depois uma a cada vez que o recorde for superado pela variação mínima escolhida. A leitura precisa se manter por 1 segundo, há 5 segundos no mínimo entre fotos e o limite é de 50. Mudar emissividade ou distância recomeça a contagem. Cada foto vai para a Biblioteca com o valor no nome. Para parar, toque no aviso sobre a imagem.

Faixa (aba Destacar): uma foto, uma vez, quando a temperatura escolhida aparecer.

As duas só funcionam com o app aberto e ao vivo, e começam desligadas quando você abre o app."""),
    Topic("Referência", "Relatório PDF", """
Mais > Relatório PDF do que está na tela, ou no menu ⋮ de uma foto na Biblioteca. Pede um nome e uma anotação e gera uma página com a imagem, as medidas, as marcações e os ajustes usados, em Download/ThermoCam.

Não é um laudo: a precisão continua sendo a da câmera."""),
    Topic("Referência", "Antes e depois", """
Na Biblioteca, toque em Antes e depois e escolha duas fotos. As duas aparecem com a mesma escala de cores, e a lista mostra como mudaram a máxima, a mínima e as marcações da foto mais antiga.

"O que mudou" pinta de vermelho o que esquentou e de azul o que esfriou. O app compensa um deslocamento entre as fotos, mas não giro nem mudança de distância: fotografe do mesmo lugar. Se avisar que não conseguiu alinhar, não confie nas diferenças ponto a ponto."""),
    Topic("Referência", "Vídeo radiométrico", """
Diferente do vídeo comum (MP4), guarda a temperatura de cada pixel. Grave em Mais > Vídeo radiométrico e escolha quantos quadros por segundo; 8 serve para quase tudo. Para parar, toque no aviso vermelho. Para sozinho em 10 minutos.

Abra pela Biblioteca: toque, arraste a barra, pause em qualquer ponto, marque áreas e troque paleta ou emissividade depois. "Cores fixas no vídeo todo" mantém a mesma escala do começo ao fim (vale quando a escala está em automática). Os botões "Máx" e "Mín" levam direto ao instante mais quente e ao mais frio do vídeo inteiro; as miras mostram onde. "Exportar planilha" gera máxima, mínima, centro e marcações ao longo do tempo.

O vídeo fica só dentro do app. Desinstalar o app apaga."""),
    Topic("Referência", "Panorama", """
Junta várias imagens para mostrar uma área maior, como uma parede inteira.

Mais > Começar panorama, segure firme um instante e mova devagar para o lado ou para cima e para baixo, sem girar o celular e sem andar. Toque em Concluir.

Precisa de contornos na cena: numa parede lisa e uniforme o app avisa que não reconheceu e não junta. Objetos perto e longe ao mesmo tempo podem deixar emendas.

Na Biblioteca, abra o panorama e toque em qualquer ponto para ler a temperatura."""),
    Topic("Referência", "Alarmes e unidades", """
Só funcionam com o app aberto e ao vivo.

Em Ajustes: aviso acima ou abaixo de um limite para a cena toda, e aviso por diferença entre as duas primeiras marcações. Na aba Medir, o sino de cada marcação define limites só dela.

"Quando um alarme disparar" pode só avisar, tirar uma foto ou gravar um vídeo MP4 pela duração escolhida, com pelo menos 30 s entre um disparo e outro.

Unidades: Celsius (°C), Fahrenheit (°F), Kelvin (K) e Rankine (°R)."""),
    Topic("Referência", "Problemas comuns", """
Sem imagem: desplugue e plugue de novo; toque em Conectar câmera; confira se outro aplicativo não está usando a câmera.

"Valores brutos" no lugar de °C: o app só traz a calibração da sua câmera (EA6311888); outra unidade não tem temperatura.

Imagem de lado ou espelhada: aba Mais > Orientação.

Tudo estranho depois de mexer: no fim das abas Imagem, Escala, Destacar e Fusão há "Restaurar ... ao padrão", que volta só aquela aba. Para tudo de uma vez: Ajustes > Restaurar ajustes padrão."""),
)

/** Ajuda completa. topic abre direto num assunto. */
@Composable
fun GuidePage(topic: String?, onBack: () -> Unit) = Page("Ajuda", onBack) {
    val start = TOPICS.indexOfFirst { it.title == topic }
    var open by remember { mutableStateOf(if (start >= 0) start else 0) }
    val list = rememberLazyListState(maxOf(start, 0))
    LazyColumn(state = list, contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 30.dp)) {
        items(TOPICS.size) { n ->
            val t = TOPICS[n]
            Column {
                if (n == 0 || TOPICS[n - 1].group != t.group) Title(t.group.uppercase())
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(Panel)
                    .clickable { open = if (open == n) -1 else n }.padding(14.dp)) {
                    Text(t.title, fontWeight = FontWeight.Bold, color = if (open == n) Accent else MaterialTheme.colorScheme.onSurface)
                    if (open == n) Text(t.body.trim(), fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}
