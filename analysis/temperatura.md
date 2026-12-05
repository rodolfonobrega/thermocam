# Cálculo de temperatura do app antigo (REA/Ghidra em libMTlib.so, 2026-12-05)

sha256 de libMTlib.so: a4b9bee6745d75de1a3bff279ca76325ac5e1f58e13f0946a0098d6b8edcdd5e
Endereços = Ghidra (nm + 0x100000). Validado contra o app antigo (ver "Validação"); NÃO validado contra um termômetro.

## Qual variante
INFERIDO: o caminho inteiro (`_INT`). O log mostra `IntegerCalculator::calculate` e parâmetros em ponto fixo;
libMicroTA importa as variantes float, `_INT` e `_OL`.

| Função | Endereço |
|---|---|
| MT_SetCalibParam_INT | 0x10e734 |
| MT_SetCoreParam_INT | 0x10e780 |
| MT_Process_INT | 0x108ae4 |
| MT_PreProcess_INT | 0x10fad4 |
| MT_CalcBaseGray_INT | 0x11ea5c |
| MT_CompensateOutOpt_INT | 0x11e754 |
| MT_pre_ranhe_BBtemp2Objtemp_INT | 0x11f41c |
| MT_BBtemp2Objtemp_INT | 0x11f518 |
| MT_ResponseEXPInv_INT | 0x11f624 |
| MT_Gray2Temp_INT | 0x11fc38 |
| MT_Objtemp2BBtemp_INT | 0x11ffa8 |
| MT_CalcRealRespnsCoeff_INT | 0x120488 |
| MT_SetBaseGray_INT | 0x120a7c |
| MT_SetADDL1Param_INT | 0x1207d8 |
| MT_SetADDL2Param_INT | 0x120a3c |

## Dados por quadro (linha 192, palavras de 16 bits; "md[i]")
Layout PROVADO em SetCoreParam_INT + SetADDL1Param_INT (ramo calib != 0xb2).
Valores de 14 bits; se o bit 13 estiver ligado o valor é negativo (0x2000 - (v & 0x3fff)).
valor_final = deslocamento + v * escala (par de int32 em calib+0x2b10; o arquivo copiado sobrescreve o 1 inicial; no arquivo desta câmera: escala=1, deslocamento=0).

Unidade de temperatura = 0,02 °C (0x42afe = 273150 mK, unidade*20). INFERIDO que vale para estes campos;
bate com o log: cavityTemp 1295 = 25,90 °C = iAmbientTempd3 212172/8192.

| md | campo (offset em MT) | teste-1 | em °C | papel |
|---|---|---|---|---|
| 0 | +0x104 | 1446 | 28,9 | não visto em uso |
| 1 | +0x10c | 1553 | 31,1 | temperatura da cavidade |
| 2 | +0x110 | 0 | | |
| 5 | +0xf4 (byte) | 1 | | índice de faixa |
| 6 | +0xf6 (byte) | 0 | | se 1, MT_Process_INT não calcula (provável obturador/NUC) |
| 7 | +0xf7 (byte) | 0 | | idem |
| 13 | +0xf5 (byte) | 0 | | índice de ganho/lente |
| 20 | +0x114 | 1506 | 30,1 | cavidade no último zero (obturador) |
| 27 | +0x108 | 0 | | referência de aquecimento (HEP) |

Linha 193: 0xCCDD, 0xAABB, ..., bloco de 0x4c bytes passado a SetADDL2Param_INT (que não o lê).

## Cadeia por pixel
1. `d = bruto - baseAtual`
2. Resposta (r1 em Q32, 1.0 = 2^32; r2): se r2 < 0x200, `g = d * (2^46 / r1) >> 14`;
   senão resolve a quadrática `r2*g² + r1*g = d` (ponto fixo, ver 0x11fc38).
3. Corpo negro (Planck/Sakuma-Hattori): `T[K] = B / ln(R / (g - O) + F)`; R,B,O,F em MT+0x88..0x94.
   Saída em Q8; 0x11126 = 273,15*256.
4. Limita a [tMin, tMax] da faixa (calib+0x50/+0x64 + md[13]*4).
5. Emissividade/atmosfera (temperaturas em K, tau = transmissão, e = emissividade, Ta = ambiente, Tr = refletida):
   `p0 = 0,030*Ta^4 - [(1 - tau)*Ta^4 + (tau - tau*e)*Tr^4]`
   `Tobj^4 = (0,97*Tbb^4 + p0) / (tau*e)`   (0xf85/4096 = 0,97; 0x7b/4096 = 0,030)
6. Correção opcional de distância: `Tobj = k*Tobj + b`.

Saída em °C*64 (erro = -0x4449). Para quadros inteiros, montar uma tabela bruto->°C quando base/cavidade mudarem.

## R, B, O, F (CalcRealRespnsCoeff_INT)
- Do arquivo de calibração (índices uint32, g = ganho md[13], f = faixa md[5], s = MT+1):
  Tcal = c[s*0x19 + g*5 + f + 0x9b]; B = c[g*0x55 + f*0x11 + 0x196]; F = c[... + 0x198];
  O e R derivam de c[g*0x55+f*0x11+0x195], [+0x197] e c[s*0xe1+g*0x2d+f*9+0x33e/0x33f],
  corrigidos pela transmissão óptica (MT+0x68 / calib+0x2b18).
- r1, r2: polinômio de 2º grau em (cavidade - Tcal), só para tipo de calibração (c[2]) 0x50..0x57 ou 0xc0;
  senão r1 = 1.0 e r2 = 0.

## baseAtual (CalcBaseGray_INT)
`base = baseCalib - desvioCavidade - desvioHEP - desvioZero + desvioÓptico`
- desvioCavidade: coeficientes do calib vezes (cavidade - Tcal), convertidos pela resposta (r1, r2).
- desvioHEP: aquecimento (cavidade - md[27]) menos o da calibração, polinômio de 2º grau.
- desvioZero: coef (calib) * (cavidade - md[20]), limitado a ±600.
- desvioÓptico: CompensateOutOpt_INT, mistura (Planck, T^4) entre calibração e temperatura/transmissão atuais.
- O modo em MT+0x200 escolhe quais termos entram. NÃO verificado qual é o desta câmera.

## Parâmetros que o app antigo usava (log)
emissividade 7454/8192 = 0,91; distância 7372/8192 = 0,90 m; refletida 204800/8192 = 25 °C;
temp. da óptica 20 °C; transmissão 1,0; umidade 60 %.

## ACHADO: calibração e gabarito dentro da foto do app antigo
`dados-camera/captura-exemplo.raw` é um JPEG com blocos "NDMP" (estrutura tipo TIFF) em APP2/APP3.
Extrator: `foto-antiga/extrair.py <foto> <pasta>`.
- APP2 #2, tag 0x0207: arquivo de calibração completo, 14336 bytes (`foto-antiga/calibracao-EA6311888.bin`).
  versão 0x404, tamanho 0x3800, tipo 0x53, "P20(IOS)", contém o serial EA6311888; escala=1, deslocamento=0.
- APP3 #5: quadro bruto 256x192 (tag 0) e linhas de metadados (tag 1).
  md: 0=1462, 1=1554, 5=1, 13=0, 20=1505, 25=1487, 27=0.
- APP3 #2 (JSON): parâmetros e resultados calculados pelo app antigo:

| ponto | bruto | °C (d3/8192) |
|---|---|---|
| máximo (144,134) | 5546 | 36,90 |
| centro (128,96) | 5504 | 35,50 |
| mínimo (34,80) | 5150 | 21,80 |

Ambiente 246251/8192 = 30,06 (= cavidade 31,08 - 1); emissividade 0,91; distância 0,9 m; refletida 25;
óptica 20 °C, transmissão 1,0; umidade 60.

## Validação (2026-12-05)
Cadeia portada em `radiometria/temperatura_ref.py` (referência) e em `app/.../core/Radiometry.kt`.
Nove pontos (máx, centro, mín) de três fotos do app antigo (`foto-antiga/`, `fotos-gabarito/`):
erro máximo 0,193 °C, médio +0,127 °C. O app antigo arredonda para 0,1 °C; truncando o nosso
valor sobram diferenças de 0,00 ou 0,10 °C. Isso confirma a variante `_INT`.
Temperatura do ar automática = cavidade - 1 °C é aproximação (observado -1,02 a -1,08);
variar o ambiente em 2 °C muda o resultado em só 0,008 °C.
Ramos não portados (outros tipos de calibração) lançam `Unsupported` e o app mostra valores brutos.
O app avisa se a câmera trocar de faixa (md[5] != 1) ou ganho (md[13] != 0): não há gabarito para isso.

## O que falta
Validar com água com gelo e água quente medidas com termômetro (Ajustes > Ajuste fino com referência).

Nenhum comando do fabricante foi enviado à câmera para obter a calibração.
