# Análise do mod e plano de evolução

Escrito olhando o código como ele está hoje: ~10.800 linhas em 40 arquivos, 87 testes de lógica pura,
32 chaves de configuração, uma profissão (Construtor), um bloco (Mesa do Construtor), quatro comandos.
O objetivo desta análise é um só: fazer a vila ter vida própria **ao lado** do jogador, sem inventar sistemas
que o Minecraft não tem.

---

> **Situação: aplicado.** Tudo do §5 (as quatro fases) está no código, com as mudanças que você pediu depois
> — relatório clicável na Mesa do Construtor, comércio por nível com a tarefa à vista, Mesa de Planejamento e
> Planta de Obra. O que ficou de fora de propósito está no §7, com o motivo. O documento continua aqui como
> registro da análise.

## 1. Onde o mod está

**O que já funciona bem**
- Construtores autônomos com planejamento de receitas, coleta, mineração e construção de casas vanilla por bioma.
- Mina compartilhada persistente, com rampa, corredores, suportes, tochas, baús, acabamento e desvio por água.
- Caminhos ligando as obras, replantio de árvores, cascalheira, substituição de materiais equivalentes.
- Cooperação com o Brain vanilla (sem Mixin): o construtor cede a vez para dormir, fugir, se esconder, raide.
- Tudo salvo no mundo e retomável; nada depende de o jogador estar por perto.

**O que está frágil**
- O código de jogo nunca foi testado automaticamente — só verificação de sintaxe e os testes de lógica pura.
- `BuilderController` tem 3.632 linhas. É onde está quase toda a complexidade e onde todo bug novo vai nascer.
- O jogador é espectador: não há troca, nem pedido de obra, nem retorno visível além da tag de depuração.

---

## 2. Os cinco riscos que mais atrapalham o jogador

### 2.1 O mod pode comer a construção do jogador — **risco alto**
`Natural.isNatural` só protege três coisas: a área das obras do próprio mod, troncos sem folhas por perto e
arenito que não está sob areia. **Pedregulho, terra, areia e pedra de uma construção de jogador, fora da zona da
vila, são coletáveis.** Uma torre de pedregulho ou uma ponte de terra viram matéria-prima.

Ação, em duas camadas:
1. **Heurística barata** (`Natural.looksBuilt`): antes de coletar, olhar 3 blocos em volta; se houver qualquer
   bloco *fabricado* (tábua, vidro, lã, tijolo, terracota, concreto, porta, baú, tocha, escada de mão, cerca,
   placa, trilho, cama, estação de trabalho), o bloco é parte de alguma construção — não coleta. Pega quase toda
   base de jogador, porque ninguém constrói só com pedregulho sem um único bloco fabricado por perto.
2. **Registro de blocos colocados pelo jogador**: o Fabric não tem evento de colocação, então seria um Mixin
   pequeno em `BlockItem#place` guardando as posições num `LongSet` por chunk, salvo no mundo. É a solução
   correta e definitiva; a heurística continua valendo para o que foi construído antes de instalar o mod.
3. Config `protectedRadius` em volta de camas de jogador e um comando `/villageexpansion proteger` para marcar
   uma área à mão.

### 2.2 Os materiais surgem e somem do nada — **risco alto para a imersão**
O estoque é um mapa virtual dentro do construtor (`BuilderRecord.stock`). O jogador não vê, não ajuda, não rouba.
Na prática os blocos aparecem do nada e isso tira o chão da fantasia.

Ação: **um baú de depósito ao lado da Mesa do Construtor**. O construtor guarda o excedente ali e retira o que
precisa; o jogador pode doar madeira para a obra andar mais rápido, ou pegar o que está sobrando (e sentir a
consequência disso). Um baú resolve três problemas de uma vez: visibilidade, participação e limite de estoque.
Complemento barato: segurar na mão o bloco que está colocando.

### 2.3 Nada acontece quando o jogador interage — **risco médio**
A Mesa do Construtor é só um POI: clicar nela não faz nada. A profissão Construtor está registrada **sem nenhuma
troca** (o conjunto de trades está vazio).

Ação:
- Clique na mesa: relatório da vila no chat (obras, fase atual, material faltando, profundidade da mina).
- Tabela de trocas no formato vanilla: iniciante compra 32 troncos ou 64 pedregulhos por esmeralda (você
  abastece a vila), aprendiz vende tochas e ferramentas de pedra, perito vende a Mesa do Construtor, mestre vende
  uma **Planta de Obra**.
- **Planta de Obra**: item de papel que, usado no chão, encomenda uma casa naquele ponto. É o jeito vanilla de dar
  ao jogador o poder de dizer "quero uma casa aqui" sem interface nova.

### 2.4 A vila não se conserta — **risco médio, ganho alto**
Um creeper abre um buraco na parede e a casa fica assim para sempre.

Ação: verificação periódica das obras concluídas comparando mundo × blueprint — a máquina já existe em
`resyncProgress`. Faltando blocos, a obra reabre como reparo e entra na fila na frente das construções novas.
É a forma mais barata e mais clara de mostrar que a vila continua viva.

### 2.5 Pedregulho do nada na mina — **risco baixo, mas é vazamento de modo criativo**
`MineHazards.plug` cria um pedregulho quando o estoque está vazio, para a mina não alagar. Preferir sempre o
estoque (já faz), e em último caso **recuar** a escavação em vez de materializar bloco: fechar o trecho e desviar.

---

## 3. A vila que vive sem o jogador

Tudo aqui é encaixe em mecânica que o jogo já tem — nada de sistema novo.

| Ideia | Por que combina | Esforço |
|---|---|---|
| **Jornada de trabalho**: ao anoitecer, encerrar o bloco atual e voltar para a vila; só seguir na mina com tochas | o construtor já cede a vez para dormir; falta a decisão de parar | baixo |
| **Chuva**: parar obra externa e se abrigar | aldeões já correm de trovoada | baixo |
| **Comida**: consumir pão de tempos em tempos; sem comida, trabalha mais devagar | fazendeiros já distribuem comida no vanilla | médio |
| **Sino ao concluir**: tocar o sino quando uma casa fica pronta, aldeões se reúnem | usa `MEET` e o som vanilla | baixo |
| **Rua antes da casa**: planejar o terreno das próximas casas ao longo dos caminhos, de frente para a rua | é assim que a vila gerada parece uma vila, e não casas espalhadas | médio |
| **Crescimento**: camas → reprodução → mais aldeões → mais casas | o laço já existe no vanilla; o mod só precisa não atrapalhar e priorizar camas | baixo |
| **Reparo pós-raide** | ver 2.4 | médio |
| **Aposentar a mina**: sem obra pendente, selar a boca com uma porta/cerca em vez de deixar um buraco aberto | detalhe de acabamento que muda a leitura do lugar | baixo |

---

## 4. Saúde técnica

1. **GameTests do Fabric** — a alavanca de qualidade mais importante. Hoje a metade do mod que usa o Minecraft
   só tem verificação de sintaxe, e quem descobre os bugs é você jogando. Primeiros testes: casa pequena erguida
   num mundo plano com estoque cheio; boca da mina criada com 22+ blocos de descida; caminho ligando duas obras;
   árvore derrubada inteira com muda plantada.
2. **Quebrar o `BuilderController`** em pacotes (`build`, `gather`, `mine`), deixando nele só a máquina de estados.
3. **Desempenho**: `data.projectsOf(...)` é chamado em laços quentes (`zoneRadius`, `nearBuilding` por coluna);
   vale um cache por tick. A varredura de recursos e a casca da mina também merecem orçamento por tick medido.
4. **Limpeza do save**: projetos abandonados, trechos de mina descartados e veios antigos nunca são removidos.
5. **Idioma**: as mensagens dos comandos estão fixas em português no código; mover para chaves de tradução e
   completar o `en_us` abre o mod para mais gente.
6. **Compatibilidade**: templates por datapack já funcionam; `BlockSwap` e `ToolRules` aceitam blocos e
   ferramentas de outros mods, mas isso nunca foi testado com um mod real instalado.
7. **Versões**: hoje só 1.21.1. Se quiser mais versões, decidir cedo entre branches ou um pré-processador.

---

## 5. Ordem sugerida

**Fase 1 — confiança** (o jogador precisa saber que o mod não vai estragar o mundo dele)
Proteção de construções do jogador (2.1), reparo de obras (2.4), fim do pedregulho do nada (2.5).

**Fase 2 — o jogador na vila**
Baú de depósito (2.2), relatório na Mesa do Construtor, trocas da profissão, Planta de Obra (2.3).

**Fase 3 — vida própria**
Jornada de trabalho, chuva, sino ao concluir, casas de frente para a rua, aposentar a mina.

**Fase 4 — fundação técnica**
GameTests, quebra do controlador, cache e orçamento por tick, limpeza do save, traduções.

Se for para escolher **uma** coisa: a proteção das construções do jogador. É o que separa um mod que o jogador
deixa rodando no mundo principal de um que ele só testa num mundo de teste.

---

## 6. O que eu recomendo **não** fazer

Para o mod continuar com cara de Minecraft:

- Nenhuma interface cheia de telas e abas. O relatório no chat e o baú bastam.
- Nada de HUD, barra de progresso na tela, marcador de objetivo ou diário de missões.
- Nenhum minério, dimensão, máquina ou bloco "mágico" novo.
- Nada de construção instantânea, nem material vindo do nada (o teletransporte já é só último recurso).
- Nada de aldeão falando em balão de texto ou dando missão.
- Sem números de "nível da vila" ou pontuação. A vila cresce porque tem cama, comida e gente — como no jogo.

## 7. O que foi feito e o que ficou de fora

### Feito nesta rodada
| Item do plano | Onde ficou |
|---|---|
| 2.1 Não comer construção do jogador | `world/PlacedBlocks`, `ai/BuiltProtection`, `ai/Natural.isNatural` |
| 2.2 Materiais visíveis / excedente | `ai/Depot` (baú da vila, só guarda sem obra pendente) |
| 2.3 Interação: relatório, comércio, encomenda | `report/Report`, `client/ReportScreen`, `ModTrades`, `block/PlanningTable`, `item/BlueprintItem` |
| 2.4 A vila se conserta | `BuilderController.queueRepair` (a cada 1200 ticks) |
| 2.5 Pedregulho do nada | só `stone` natural é fonte; `cobblestone` nunca é |
| 3. Vida própria | `offHours()` (noite/tempestade cedem ao Brain), sino ao terminar, 3 construtores por mesa |
| 4. Desempenho | cache de `projectsOf` por vila em `BuilderSavedData` |
| 4. Limpeza do save | `pruneAbandoned()` a cada 24000 ticks em `BuilderManager.onWorldTick` |
| 4. Lang | 51 chaves em `pt_br` e `en_us`, conferidas contra o código (nenhuma faltando, nenhuma sobrando) |

### Deixado de fora, com motivo
- **Fome e comida para o construtor** — exigiria plantio, colheita e um ciclo de fome próprio; é um sistema
  inteiro, não um ajuste, e o maior risco de "tirar os pés do chão" (construtor morrendo de fome no save de
  alguém que voltou depois de um mês). Fica para uma rodada dedicada.
- **Casas viradas para a rua** — o vanilla também não faz isso de forma confiável, e a lógica de orientação
  brigaria com a validação de terreno que hoje funciona. Risco de regressão alto, ganho visual pequeno.
- **Fabric GameTests** — valem muito, mas precisam de um mundo de teste no CI (tempo de build de minutos para
  dezenas de minutos). A verificação atual (javac + 94 testes puros) pega o que dá para pegar sem o jogo.
- **Quebrar o `BuilderController` em classes menores** — ele tem ~3700 linhas e merece a divisão, mas fazer isso
  na mesma rodada das funcionalidades novas misturaria duas causas de bug diferentes. É a primeira coisa a fazer
  numa rodada só de arrumação.
- **Mensagens dos comandos em chaves de tradução** — as mensagens de `/villageexpansion` continuam em texto fixo;
  são de depuração, não aparecem no jogo normal.
