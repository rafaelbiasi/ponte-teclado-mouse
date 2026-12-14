# Especificação Funcional: Ponte de Teclado e Mouse

## 1. Visão geral

A aplicação permite usar **um único teclado e um único mouse** em dois computadores na mesma mesa:

- o **computador local**, onde a aplicação é executada e ao qual o teclado e o mouse estão ligados;
- o **computador remoto**, controlado por meio do adaptador, como um notebook ou outro desktop.

O objetivo é a produtividade: uma alternativa ao Synergy que usa um dispositivo físico e dispensa o botão de alternância de um KVM comum.

Para passar de um ao outro, basta **empurrar o ponteiro pela borda do monitor**, como se o computador remoto fosse mais um monitor. A saída pode ser por qualquer monitor, e a chegada é sempre no principal do outro computador. O usuário escolhe em que lado ele fica: esquerda (padrão), direita, acima ou abaixo.

**A aplicação é instalada no computador local. No computador remoto, a instalação é opcional** (seção 4.18). Um adaptador físico (CH9329) fica ligado aos dois computadores: recebe comandos do computador local por uma porta serial e é reconhecido pelo computador remoto como teclado e mouse USB. Com a aplicação também no computador remoto, os dois lados conversam por um canal de dados do próprio adaptador, pelo mesmo cabo.

```
 Teclado e mouse ──► Computador local ──(serial)──► Adaptador ──(USB)──► Computador remoto
                       (aplicação)    ◄──── canal de dados ────►    (aplicação, opcional)
```

### 1.1 Princípios

Em caso de conflito entre requisitos, vale a ordem abaixo.

1. **O usuário nunca perde o controle do computador local.** Diante de qualquer problema, teclado e mouse voltam imediatamente para ele.
2. **Nada fica preso no computador remoto.** Toda saída do computador remoto solta todas as teclas e botões.
3. **Entradas separadas.** O que é digitado ou clicado para o computador remoto não produz efeito no computador local, e vice-versa. As exceções são a sincronização do RF-107, copiar e colar texto, nos sentidos que o usuário permitir no computador local (RF-134), e o envio de arquivos que o usuário pedir, nos sentidos que ele permitir no computador local (RF-158).
4. **Fluidez.** O ponteiro remoto acompanha a mão sem atraso acumulado.
5. **Transparência.** O usuário sempre consegue ver quem está no controle e por quê.

Com o programa do computador remoto (seção 4.18), valem também, depois desses: ele é **opcional**, e sem ele tudo funciona como antes; o canal **nunca atrapalha** o controle, e nenhum movimento espera por uma resposta do computador remoto; **perder o canal não é falha**, e a aplicação volta às regras sem ele, sem interromper o controle; o canal **transporta dados, nunca comandos**, e nada recebido é executado.

### 1.2 Escopo

| Incluído | Não incluído |
|---|---|
| Teclado, inclusive teclas multimídia e sincronização de Num, Caps e Scroll Lock | Transmissão de vídeo ou áudio |
| Movimento, botões e rodas do mouse | Imagens na área de transferência e pastas compartilhadas |
| Um computador remoto, com um ou mais monitores, em qualquer lado | Mais de um computador remoto |
| Um ou mais monitores locais | Toque e caneta usados diretamente no computador local |
| | Controle do computador remoto por entradas geradas por programas, inclusive acesso remoto ao computador local e teclado virtual (RF-50) |
| Configuração do adaptador | |
| Programa opcional no computador remoto com Windows: monitores, configurações e posição real do ponteiro | Programa do computador remoto em outros sistemas, como o Linux |
| Copiar e colar texto entre os computadores, opcional, com o programa do computador remoto | |
| Envio de arquivos pequenos entre os computadores, opcional, com o programa do computador remoto (RF-158) | |
| Trava do ponteiro no computador atual (RF-166) e movimento automático do ponteiro do computador remoto (RF-167) | |

### 1.3 Premissas

- O computador local usa Windows de 64 bits.
- Os dois computadores são do usuário ou usados com a autorização do responsável.
- O layout de teclado é definido no computador remoto. A aplicação transmite a **tecla física**, não o caractere.
- Para usar o computador remoto com uma janela de administrador em primeiro plano, a aplicação também é executada como administrador (RF-108).

### 1.4 Convenção

O símbolo **⚙** indica um valor configurável. O valor citado no texto é sempre o **padrão**. Os limites estão na [seção 5](#5-configurações).

## 2. Glossário

| Termo | Significado |
|---|---|
| **Computador remoto** | Computador controlado por meio do adaptador. Não confundir com o **acesso remoto**, em que o usuário acessa o computador local a distância e que não controla o computador remoto (RF-50) |
| **Lado do computador remoto** | Posição do computador remoto em relação aos monitores locais |
| **Portal** | Borda de um monitor local, no lado do computador remoto, por onde o ponteiro passa |
| **Borda de retorno** | Borda do monitor do computador remoto voltada para o computador local; com vários monitores, ver RF-98 |
| **Portais armados** | A travessia pela borda está habilitada |
| **Portal pronto** | O ponteiro já se afastou da borda o suficiente para que a próxima aproximação conte como travessia |
| **Brilho na borda** | Realce discreto na borda dos dois computadores, que indica por onde o ponteiro vai passar (RF-150) |
| **Monitor de origem** | Monitor local de onde o ponteiro saiu |
| **Monitor principal** | Monitor definido como principal no Windows do computador local |
| **Posição virtual** | Posição do ponteiro no computador remoto, calculada pela aplicação |
| **Monitor principal** | Monitor definido como principal no sistema do computador remoto, o único em que o adaptador posiciona o ponteiro com exatidão |
| **Posição estimada** | Posição virtual nos demais monitores, calculada pela soma dos deslocamentos enviados |
| **Retorno pendente** | O usuário pediu para voltar, mas ainda segura alguma tecla ou botão |
| **Estado neutro** | Nenhuma tecla e nenhum botão pressionados no computador remoto |
| **Fonte de deslocamento** | Dispositivo que informa quanto se moveu, como um mouse comum |
| **Fonte de posição** | Dispositivo que informa onde o ponteiro está, em vez de quanto se moveu |
| **Programa do computador remoto** | Esta mesma aplicação, executada no computador remoto no papel de computador remoto (seção 4.18) |
| **Canal** | Comunicação de dados entre as duas execuções da aplicação, pelo HID personalizado do adaptador |
| **Posição real** | Posição do ponteiro informada pelo programa do computador remoto |

## 3. Estados

| Estado | Quem recebe teclado e mouse | Descrição |
|---|---|---|
| **Desconectado** | Computador local | Sem comunicação com o adaptador |
| **Local** | Computador local | Adaptador conectado; portais armados ou desarmados |
| **Remoto** | Computador remoto | Teclado e mouse direcionados ao computador remoto |
| **Falha** | Computador local | Ocorreu um problema; o motivo e as tentativas de reconexão ficam visíveis |

```mermaid
stateDiagram-v2
    [*] --> Desconectado
    Desconectado --> Local: conexão validada
    Desconectado --> Falha: conexão malsucedida
    Local --> Remoto: travessia do portal ou atalho
    Remoto --> Local: borda de retorno ou atalho
    Remoto --> Local: emergência, liberação, bloqueio ou mudança de monitores
    Local --> Desconectado: desconectar ou suspender
    Remoto --> Desconectado: desconectar ou suspender
    Local --> Falha: problema detectado
    Remoto --> Falha: problema detectado
    Falha --> Desconectado: desconectar
    Falha --> Local: reconexão automática ou manual
```

## 4. Requisitos funcionais

### 4.1 Conexão

- **RF-01.** O usuário informa três parâmetros:

  | Parâmetro | Padrão ⚙ | Valores |
  |---|---|---|
  | Porta | COM3 | Combo de seleção com as portas disponíveis |
  | Velocidade | 115200 | 1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200 ou outro valor positivo digitado |
  | Endereço do adaptador | 0 | 0 a 254 |

- **RF-02.** Ao iniciar, a aplicação conecta sozinha ⚙. Ela usa os parâmetros da última conexão bem-sucedida ou, na primeira execução, os valores padrão.
- **RF-03.** Abrir a porta não basta para considerar a conexão estabelecida. É preciso que, nesta ordem:
  1. o adaptador responda;
  2. o adaptador informe que o computador remoto o reconheceu pelo USB;
  3. o adaptador confirme o estado neutro do teclado e do mouse, com o ponteiro no ponto do monitor principal mais próximo do meio da borda de retorno.
- **RF-04.** Cada tentativa de conexão dura no máximo 5 segundos ⚙ e pode ser cancelada pelo usuário.
- **RF-05.** Ao conectar com sucesso, os portais são armados automaticamente.
- **RF-06.** Com a conexão ativa, a saúde do adaptador e do USB do computador remoto é verificada a cada 250 ms ⚙.
- **RF-07.** Ao desconectar, o controle volta ao computador local, os portais são desarmados, o computador remoto recebe o estado neutro e a porta é liberada. Uma falha nesse momento não provoca reconexão.
- **RF-08.** Os parâmetros de conexão só podem ser alterados sem conexão ativa ou em andamento. A exceção é a reconexão automática (RF-13): durante ela, também podem ser alterados, e conectar ou localizar substitui as tentativas. Um valor inválido é recusado com uma mensagem.

### 4.2 Localização automática do adaptador

- **RF-09.** Se o adaptador não responder com os parâmetros atuais, a aplicação o procura nas demais portas ⚙. O usuário também pode iniciar a busca pelo botão **Localizar**.
- **RF-10.** Em cada porta, a busca usa o endereço configurado e tenta primeiro a velocidade configurada, depois as demais velocidades da lista.
- **RF-11.** A busca envia apenas consultas de situação, ignora portas em uso e respeita a lista de portas excluídas ⚙, para não interferir em outros equipamentos. Também na conexão, um equipamento que não responde só recebe a consulta de situação.
- **RF-12.** A busca mostra o progresso e pode ser cancelada, também durante a consulta a uma porta. Uma porta que leva mais de 3 segundos para abrir ou para uma consulta, como uma porta Bluetooth sem aparelho ligado, é deixada de lado, com um aviso no registro, e a busca segue para a próxima. Se encontrar um adaptador, conecta e memoriza os parâmetros. Se encontrar mais de um, o usuário escolhe; sem escolha, não há conexão.

### 4.3 Reconexão automática

- **RF-13.** Após uma falha de comunicação, inclusive na conexão inicial, a aplicação tenta reconectar a cada 5 segundos ⚙, até conseguir ou até o usuário desconectar. A reconexão pode ser desativada ⚙. A exceção é o RF-109.
- **RF-14.** Durante as tentativas, o controle permanece no computador local. A reconexão nunca transfere o controle ao computador remoto.
- **RF-15.** Ao reconectar após uma falha, os portais voltam à situação anterior a ela. Se o usuário os havia desarmado, continuam desarmados. Se ainda não houve conexão, vale o RF-05.
- **RF-16.** Nas tentativas automáticas, a busca do RF-09 só é repetida quando a lista de portas do computador muda.
- **RF-109.** Enquanto nenhum adaptador tiver respondido neste computador, a porta configurada pode ser de outro equipamento. Por isso, a aplicação não repete as tentativas sozinha. Ela tenta de novo quando a lista de portas muda, quando é reaberta ou quando o usuário pede.
- **RF-17.** Falhas na captura de teclado e mouse não são recuperadas automaticamente. O usuário inicia uma nova conexão, sem reiniciar a aplicação.

### 4.4 Velocidade do adaptador

- **RF-18.** O usuário pode consultar e alterar a velocidade gravada no adaptador, escolhendo um dos valores da lista do RF-01. A operação exige conexão saudável, controle local e confirmação.
- **RF-19.** A alteração modifica somente a velocidade e preserva as demais configurações do adaptador. Em seguida, a aplicação reinicia o adaptador, reconecta na nova velocidade e memoriza o novo valor.
- **RF-20.** Se a nova velocidade não funcionar, a aplicação tenta a anterior, depois faz a busca do RF-09, e informa o resultado.
- **RF-21.** Se o adaptador voltar sozinho a outra velocidade, por exemplo após ser religado, a aplicação avisa o usuário ao reencontrá-lo.

### 4.5 Posição do computador remoto

- **RF-22.** O usuário define o lado do computador remoto em um **editor visual**, semelhante ao do Synergy. O editor mostra os monitores locais em sua disposição real, e o usuário arrasta o computador remoto para um dos lados. O computador remoto aparece com todos os monitores em uso, os informados pelo programa do computador remoto (RF-124) ou os configurados, na disposição deles e com o número do editor dos monitores (RF-96). As escolhas de saída e de chegada aparecem e podem ser feitas ali (RF-156).

  | Lado do computador remoto ⚙ | Portal local | O ponteiro surge no monitor principal do computador remoto | Retorno ao empurrar para |
  |---|---|---|---|
  | **Esquerda** (padrão) | Borda esquerda | Borda direita | A direita |
  | Direita | Borda direita | Borda esquerda | A esquerda |
  | Acima | Borda superior | Borda inferior | Baixo |
  | Abaixo | Borda inferior | Borda superior | Cima |

- **RF-23.** O usuário escolhe quais bordas do lado selecionado funcionam como portal ⚙:
  - **todas** (padrão), inclusive as que fazem divisa com outro monitor local;
  - **somente externas**, sem outro monitor local do outro lado.
- **RF-24.** O usuário também escolhe os **monitores locais de saída**, cujas bordas levam ao computador remoto ⚙. O padrão é todos, inclusive os que forem conectados depois.
- **RF-25.** O editor destaca os trechos de borda que funcionarão como portal.
- **RF-26.** Os monitores do computador remoto são configuráveis ⚙. O padrão é um único monitor de **1920 × 1080** pixels. O uso de vários monitores está na seção 4.17.
- **RF-155.** O usuário também escolhe em quais monitores do computador remoto o ponteiro chega ⚙. O padrão é todos, inclusive os que forem conectados depois. Cada monitor é identificado pelo número do editor dos monitores (RF-96), que, com os monitores informados pelo programa do computador remoto, segue a ordem informada por ele (RF-124). Com uma seleção:
  - na ida, o ponteiro surge na borda dos monitores de chegada voltada para o computador local, nos trechos sem outro monitor de chegada adiante, mesmo que haja adiante um monitor que não seja de chegada. A posição proporcional do RF-34 é medida ao longo da extensão desses monitores; em um vão entre eles, vale o ponto mais próximo de um deles;
  - a volta continua possível por qualquer monitor com borda de retorno (RF-59), com a posição proporcional medida na mesma extensão, para que ir e voltar sem mover o ponteiro ao longo da borda retorne ao ponto de saída. Fora dessa extensão, vale a extremidade mais próxima;
  - um número sem monitor correspondente é desconsiderado e, se nenhum dos escolhidos existir, valem todos, para que a ida nunca fique impossível;
  - o editor do RF-22 destaca os monitores e os trechos de chegada (RF-156), e o brilho no computador remoto (RF-150) acende só nesses trechos, se o programa do computador remoto souber fazê-lo (RF-112); com um programa anterior, acende a borda de retorno inteira.

  Com todos os monitores, a chegada é a da borda de retorno, como no RF-34.
- **RF-156.** No editor do RF-22, as escolhas de saída (RF-24) e de chegada (RF-155) ficam à vista e podem ser feitas ali:
  - os monitores locais fora da saída e os remotos fora da chegada aparecem esmaecidos, com a borda tracejada; os trechos de portal aparecem em laranja e os de chegada, em verde, com uma legenda;
  - o computador remoto fica de frente para a saída: o centro dos trechos de chegada se alinha ao centro dos trechos de portal. Sem trecho de portal ou de chegada, ele fica centralizado no lado escolhido;
  - uma faixa translúcida liga cada trecho de portal aos trechos de chegada, na proporção em que o ponteiro chega (RF-34 e RF-155): o começo de cada trecho leva ao começo da chegada, e o fim, ao fim;
  - um clique, sem arrastar, em um monitor local o inclui ou retira dos de saída, e em um monitor remoto, dos de chegada, e as caixas das duas escolhas acompanham. Com Todos marcado, a escolha passa a ser a dos monitores atuais, menos o clicado. Arrastar o computador remoto continua mudando o lado;
  - os dois quadros do editor ocupam o espaço com o conteúdo, centralizado; durante um arraste, a escala fica parada, para o desenho não fugir do ponteiro.

### 4.6 Armar e desarmar os portais

- **RF-27.** O usuário arma e desarma os portais pelo botão **Armar portais** (ou **Desarmar portais**) da janela principal e pelo menu do ícone da bandeja (RF-89). Eles só podem ser armados no estado Local, com conexão saudável. Caso contrário, a aplicação informa o que falta.
- **RF-28.** Removido: o mapeamento não é mais confirmado pelo usuário. Com a conexão saudável, ele é considerado correto.
- **RF-29.** Os portais são desarmados por ação do usuário, emergência, botão "Liberar controle", mudança de monitores ⚙, desconexão ou falha. Depois disso, só voltam a ser armados pelo usuário, por uma nova conexão (RF-05), pela reconexão (RF-15) ou pelo retorno da sessão (RF-67).

### 4.7 Ida para o computador remoto

- **RF-30.** Os 8 pixels ⚙ de cada extremidade do portal são excluídos, para preservar o uso dos cantos do monitor.
- **RF-31.** O portal fica pronto quando o ponteiro está a pelo menos **32 pixels** ⚙ da borda, ou à metade da extensão do monitor, se ela for menor. Isso vale após armar, após cada retorno, após uma mudança de monitores e após alterar o lado do computador remoto.
- **RF-32.** A travessia ocorre quando todas estas condições são atendidas:
  - os portais estão armados e o portal está pronto;
  - o ponteiro está encostado no portal, fora das extremidades;
  - o último movimento foi em direção ao computador remoto;
  - nenhuma tecla ou botão está pressionado, inclusive os que já estavam antes de a aplicação iniciar.
- **RF-33.** Se houver algo pressionado, a travessia não acontece e a aplicação pede que o usuário solte tudo. Depois de soltar, basta mover novamente em direção ao computador remoto.
- **RF-34.** Na travessia:
  1. o monitor atual passa a ser o de origem;
  2. o computador remoto recebe o estado neutro;
  3. o ponteiro remoto surge na borda de retorno (RF-98), no monitor voltado para o portal, ou nos monitores de chegada escolhidos (RF-155), em posição proporcional à de saída no monitor de origem, medida ao longo da borda de retorno inteira (altura, se o computador remoto está ao lado; posição horizontal, se está acima ou abaixo). É a mesma referência da volta (RF-59): ir e voltar sem mover o ponteiro ao longo da borda retorna ao ponto de saída no monitor principal. Sem a posição real, a chegada fora do monitor principal é estimada (RF-99 e RF-100). O que o movimento passou da borda continua a partir desse ponto, 1 pixel por pixel, para que a passagem seja contínua;
  4. teclado e mouse deixam de agir no computador local;
  5. o ponteiro local é ocultado e fica parado a 12 pixels ⚙ do portal.

### 4.8 Uso do computador remoto: mouse

- **RF-35.** Cada unidade de deslocamento do mouse move o ponteiro remoto em 1 pixel, multiplicado pela sensibilidade (1,0 ⚙), sem a aceleração do computador local. Frações são acumuladas. O ponteiro não ultrapassa os limites dos monitores do computador remoto. Com a posição real, valem a velocidade e a aceleração do computador remoto (RF-127).
- **RF-36.** O ponteiro local não acompanha o movimento, para não acionar dicas, realces ou a barra de tarefas.
- **RF-37.** Os botões esquerdo, direito e central são transmitidos, inclusive mantidos pressionados para arrastar.
- **RF-38.** A roda vertical é transmitida em passos inteiros. Frações são acumuladas até completar um passo. A quantidade de passos (1 por passo físico ⚙) e o sentido (normal ⚙) são configuráveis.
- **RF-39.** O adaptador não tem botões laterais nem roda horizontal (Anexo A.3). Por isso, essas entradas são convertidas em uma ação equivalente ⚙:

  | Entrada | Ação equivalente (padrão) | Alternativa |
  |---|---|---|
  | Botões laterais | Teclas multimídia Voltar e Avançar | Ignorar |
  | Roda horizontal | Shift + roda vertical | Ignorar |

- **RF-40.** Após uma ação equivalente, as teclas que o usuário mantém pressionadas continuam pressionadas no computador remoto. Mesmo ignorada, a entrada não age no computador local. Um botão lateral pressionado conta como "algo pressionado".
- **RF-41.** Se houver movimentos acumulados para envio, somente a posição mais recente de uma sequência contínua precisa ser enviada. Deslocamentos relativos acumulados podem ser somados, mas não descartados. Passos seguidos da roda no mesmo sentido também podem ser somados. Cliques, roda e teclas **nunca** são descartados nem trocam de ordem em relação aos movimentos. Quando o ponteiro se move por deslocamentos e já há mais de 16 mensagens relativas aguardando envio, cada uma com até o deslocamento máximo por mensagem (seção 5.6), os novos movimentos do mouse são desconsiderados até a fila diminuir: a velocidade do ponteiro fica limitada, em vez de o atraso crescer (RQ-03).

### 4.9 Uso do computador remoto: teclado

- **RF-42.** São transmitidas as seguintes teclas:

  | Grupo | Teclas |
  |---|---|
  | Principais | Letras, números, pontuação, Enter, Esc, Backspace, Tab, Espaço |
  | Função | F1 a F12 |
  | Modificadoras | Ctrl, Shift, Alt e Windows, distinguindo esquerda e direita (inclui AltGr) |
  | Navegação | Setas, Insert, Delete, Home, End, Page Up, Page Down |
  | Travas e sistema | Caps Lock, Num Lock, Scroll Lock, Print Screen, Pause, Menu |
  | Teclado numérico | Números, operadores, separador decimal e Enter |
  | Teclado brasileiro (ABNT2) | Tecla "/ ?", tecla extra ao lado do Shift esquerdo e ponto do teclado numérico |
  | Multimídia | Volume, mudo, reproduzir/pausar, parar, faixa anterior e próxima |
  | Navegador e programas | Voltar, avançar, atualizar, parar, pesquisar, favoritos, página inicial, e-mail, reprodutor, calculadora e meu computador |

- **RF-43.** Pressionar e soltar são transmitidos separadamente, de modo que atalhos e teclas mantidas funcionem normalmente.
- **RF-44.** A repetição de uma tecla mantida é feita pelo computador remoto. A repetição local não é transmitida.
- **RF-45.** São aceitas até **6 teclas comuns simultâneas**, além das modificadoras e multimídia, por limite do adaptador. As excedentes são ignoradas, com aviso.
- **RF-46.** Uma tecla sem correspondência não é enviada nem age no computador local. A ocorrência é exibida e registrada, com a identificação da tecla.
- **RF-47.** As teclas multimídia podem ser destinadas ao computador remoto (padrão ⚙) ou mantidas no computador local. Se o adaptador as recusar, a aplicação avisa e segue funcionando, sem entrar em Falha.
- **RF-48.** Combinações reservadas pelo Windows, como Ctrl+Alt+Del, continuam pertencendo ao computador local. Para enviá-la ao computador remoto, existe o comando do RF-63.
- **RF-49.** A situação de Caps Lock, Num Lock e Scroll Lock **do computador remoto** é exibida e atualizada a cada verificação do RF-06 ou quando o adaptador informar uma mudança (Anexo A.4).
- **RF-107.** Num Lock, Caps Lock e Scroll Lock são sincronizados entre os dois computadores ⚙. Na ida, o computador remoto assume a situação do computador local. Durante o controle do computador remoto, cada mudança ocorrida nele é repetida no computador local, de modo que as luzes do teclado valem para os dois. Além disso:
  - uma mudança feita no teclado do próprio computador remoto também é repetida;
  - com o controle local, o computador remoto não é alterado e se ajusta na próxima ida;
  - uma trava que o computador remoto não aceita não altera a do computador local.

### 4.10 Entradas geradas por programas

Só o teclado e o mouse do computador local controlam o computador remoto. Assim, um programa malicioso no computador local não chega ao computador remoto pela aplicação.

- **RF-50.** Teclas, botões, roda e movimentos gerados por programas, marcados pelo Windows como injetados, nunca são enviados ao computador remoto e não acionam portais nem atalhos. Isso inclui o teclado virtual, remapeadores de teclas como o AutoHotkey e programas de acesso remoto ao computador local. Com o controle no computador local, eles agem nele normalmente. Com o computador remoto no controle, são descartados, para não agir no computador local sem o usuário ver; as solturas de teclas e botões sempre passam, para que nada pressionado antes fique preso no computador local. Os movimentos sem dispositivo de origem informado pelo Windows também contam como gerados por programas. Pela Área de Trabalho Remota, o resultado depende de como o Windows entrega as entradas da sessão e não é garantido.
- **RF-51.** Movimentos que a própria aplicação provoca no ponteiro local nunca são interpretados como movimentos do usuário. Da mesma forma, um movimento do mouse que já estava em trânsito no momento da volta não desfaz o reposicionamento do RF-59.
- **RF-52.** Fontes de posição são suportadas. Como o ponteiro informado pode encostar no limite do monitor, há três modos de movimento ⚙:

  | Modo | Comportamento |
  |---|---|
  | **Automático** (padrão) | Usa Deslocamento se a fonte acompanhar o reposicionamento do ponteiro; caso contrário, usa Proporcional |
  | **Deslocamento** | Usa a diferença entre posições sucessivas e recoloca o ponteiro oculto no centro do monitor de origem, para que nunca falte espaço |
  | **Proporcional** | A área do monitor de origem representa o conjunto dos monitores do computador remoto, sem aplicar a sensibilidade |

- **RF-53.** No modo Proporcional:
  - logo após a travessia, o ponteiro remoto passa a corresponder à posição informada pela fonte;
  - o retorno ocorre ao encostar na borda de retorno, desde que o ponteiro tenha se afastado dela pelo menos 32 pixels ⚙ desde a ida;
  - se a fonte não aceitar o reposicionamento, o ponteiro local reaparece onde ela indicar.
- **RF-54.** Em qualquer modo, todos os monitores do computador remoto devem ser alcançáveis e o retorno deve ser possível.
- **RF-55.** Se a fonte informar um caractere em vez de uma tecla, a aplicação envia as teclas que o produzem no layout do computador local. Se não houver correspondência, vale o RF-46. Só programas informam caracteres, então este requisito fica sem efeito enquanto valer o RF-50.
- **RF-56.** Toque e caneta usados diretamente no computador local agem somente nele. Não são enviados, não acionam portais e não causam falha.

### 4.11 Volta ao computador local

- **RF-57.** O usuário volta empurrando o ponteiro para além da borda de retorno. Como na ida (RF-31), a borda de retorno só funciona depois de o ponteiro se afastar dela pelo menos 32 pixels ⚙ desde a ida, limitados à metade da extensão dos monitores do computador remoto: um tremor ou um movimento que passa do ponto logo depois da travessia não devolve o controle. Fora do monitor principal, aplica-se também o RF-101.
- **RF-58.** Se houver tecla ou botão pressionado, o retorno fica pendente e a aplicação avisa. Isso permite arrastar até a borda sem perder o controle. Nesse caso:
  - ao soltar tudo, o retorno acontece imediatamente;
  - ao afastar o ponteiro da borda antes disso, o retorno é cancelado.
- **RF-59.** No retorno:
  1. o computador remoto recebe o estado neutro;
  2. teclado e mouse voltam a agir no computador local;
  3. o ponteiro local reaparece sempre no monitor principal, a 12 pixels ⚙ da borda do lado do computador remoto, ou mais adiante, com o que o movimento passou da borda de retorno, descontado o empurrão adicional do RF-101, em posição proporcional à do ponteiro ao longo da borda de retorno inteira, ou da extensão dos monitores de chegada escolhidos (RF-155), a mesma referência da ida (RF-34). A saída pode ocorrer por qualquer monitor do computador remoto;
  4. os portais continuam armados, sujeitos ao afastamento do RF-31.
- **RF-60.** A soltura que conclui um retorno pendente pertence ao computador remoto e não age no computador local.
- **RF-61.** O retorno não depende do monitor de origem. Se ele não existir mais, o ponteiro reaparece normalmente no monitor principal.

### 4.12 Atalhos, emergência e liberação

- **RF-62.** Removido: o atalho de alternar o controle deu lugar ao de travar o ponteiro (RF-166), com a mesma combinação. A ida e a volta são pela borda.
- **RF-166.** **Travar o mouse no computador atual** (Ctrl + Alt + Shift + F11 ⚙, ou nenhum) trava o ponteiro no computador em que ele está, e o mesmo atalho o destrava:
  - com o controle local, os portais não levam ao computador remoto, mesmo armados e prontos; eles continuam armados;
  - com o controle do computador remoto, a borda de retorno não devolve o controle, inclusive com a posição real (RF-128), e um retorno pendente (RF-58) é cancelado;
  - travado, não há brilho na borda (seção 4.19), pois nenhuma travessia aconteceria;
  - o estado mostra "ponteiro travado", na janela principal e no ícone da bandeja, e o registro informa cada trava e destrava;
  - a emergência e **Liberar controle** sempre devolvem o controle e tiram a trava (seção 1.1). Toda volta ao computador local, como por falha, desconexão ou mudança de sessão, também a tira: a trava no computador remoto não passa ao local. A trava no computador local continua depois de uma reconexão;
  - a trava não é gravada: a aplicação sempre abre destravada.
  - quem tinha mudado o atalho de alternar fica com a mesma combinação no de travar.
- **RF-63.** **Enviar Ctrl+Alt+Del ao computador remoto** (Ctrl + Alt + Shift + F10 ⚙, ou botão) funciona com o controle em qualquer dos computadores e exige conexão saudável. O computador remoto recebe exatamente essa combinação. Depois dela, as teclas que o usuário ainda segura voltam a valer, se o computador remoto estiver no controle.
- **RF-64.** **Emergência** (Ctrl + Alt + Shift + F12 ⚙) devolve o controle imediatamente, mesmo com outras teclas pressionadas. Fora do controle do computador remoto, a combinação não tem significado especial.
- **RF-65.** Para todos os atalhos:
  - valem as modificadoras de qualquer lado;
  - a tecla final, com suas repetições e soltura, não chega a nenhum dos computadores;
  - cada atalho combina ao menos uma modificadora e uma tecla, sem repetir outro atalho nem usar uma combinação reservada pelo Windows;
  - o de emergência pode ser trocado, mas não desativado.
- **RF-66.** O botão **Liberar controle** tem o mesmo efeito da emergência e está sempre disponível. Ambos levam o computador remoto ao estado neutro, mostram o ponteiro local, no monitor principal, e desarmam os portais. A conexão é mantida.
- **RF-165.** Cada orientação para soltar teclas e botões, na travessia (RF-33), no retorno pendente (RF-58) e no reposicionamento (RF-104), fica na janela principal enquanto o que ela pede ainda espera. Ela some quando isso acontece ou é cancelado, quando o controle muda de computador, na falha e ao desconectar; o fim de uma não tira as outras. Com mais de uma à espera, aparece a mais recente; quando ela some, volta a anterior.

### 4.13 Sessão do Windows e energia

- **RF-67.** Ao bloquear a sessão, trocar de usuário, ou iniciar ou encerrar um acesso por Área de Trabalho Remota, o controle volta ao computador local e os portais ficam suspensos. Quando a sessão volta a ficar disponível, os monitores são identificados novamente e os portais retornam à situação anterior ⚙, mesmo que os monitores tenham mudado.
- **RF-68.** Ao suspender ou hibernar, o controle volta ao computador local, o computador remoto recebe o estado neutro e a porta é liberada. Ao retomar, aplicam-se as regras de reconexão (RF-13 a RF-16).
- **RF-69.** Após qualquer um desses eventos, a aplicação verifica novamente quais teclas e botões estão de fato pressionados.

### 4.14 Monitores locais

- **RF-70.** A aplicação identifica todos os monitores, com posição e tamanho em pixels reais, independentemente da escala configurada em cada um.
- **RF-71.** Cada monitor é tratado individualmente, o que admite tamanhos, alinhamentos e escalas diferentes.
- **RF-72.** Se os monitores mudarem (conexão, remoção, resolução ou posição), o controle volta ao computador local, os portais são desarmados ⚙ e a lista é atualizada. A exceção é a mudança causada pela troca de sessão (RF-67).

### 4.15 Falhas

- **RF-73.** São consideradas falhas:

  | Situação | Limite |
  |---|---|
  | Adaptador sem resposta a um comando | 500 ms ⚙ |
  | Resposta inválida ou recusa de comando, exceto de teclas multimídia | Imediato |
  | Computador remoto deixou de reconhecer o adaptador | Detectado na verificação periódica |
  | Comandos acumulados sem envio | Mais de 128 ⚙ |
  | Captura de teclado e mouse sem reagir durante o controle do computador remoto | 1,5 segundo ⚙ |
  | Ganchos de teclado e mouse sem receber eventos enquanto o mouse se move, durante o controle do computador remoto | Mais de 50 movimentos e 0,5 s sem eventos |
  | Erro inesperado no tratamento das entradas | Imediato |

  Bytes recebidos do adaptador que não formam uma mensagem válida, como os restos de uma mensagem cortada (Anexo A.4), são descartados e não são falha; vale o tempo sem resposta. Dados do canal também nunca são falha (RF-121).

- **RF-74.** Em qualquer falha, **primeiro** o controle é devolvido e o ponteiro local é exibido, sem esperar pelo adaptador. Só depois a aplicação desarma os portais, registra o motivo e tenta levar o computador remoto ao estado neutro.
- **RF-108.** O Windows não permite reter as entradas destinadas a uma janela de administrador, a menos que a aplicação também seja executada como administrador. Se uma janela assim ficar em primeiro plano durante o controle do computador remoto, o controle volta ao computador local, com um aviso. Isso não é uma falha: a conexão é mantida, e os portais continuam como estavam.
- **RF-75.** Comandos ainda não enviados no momento da falha são descartados, nunca reproduzidos depois.
- **RF-76.** Na soltura após uma falha ou ao desconectar, teclado e botões são tratados separadamente: se um não for confirmado, a aplicação ainda tenta soltar os demais. Se a soltura de teclas ou botões no computador remoto não puder ser confirmada, isso é registrado.
- **RF-77.** Se a captura de teclado e mouse não puder ser iniciada em até 10 segundos ⚙, a aplicação informa o motivo e encerra.

### 4.16 Início e encerramento

- **RF-78.** Só pode haver uma execução por computador. Uma segunda tentativa traz a janela existente para a frente. Se ela pertencer a outro usuário, apenas informa o motivo. Em ambos os casos, a nova execução encerra.
- **RF-79.** A aplicação pode iniciar junto com o Windows (desligado ⚙), com a mesma pasta de configurações, e iniciar minimizada na bandeja (desligado ⚙).
- **RF-80.** Ao encerrar, inclusive pelo fim da sessão do sistema, a aplicação, nesta ordem:
  1. devolve o controle e mostra o ponteiro local;
  2. leva o computador remoto ao estado neutro, aguardando no máximo 3 segundos ⚙;
  3. libera a porta e encerra.
- **RF-81.** Um adaptador que não responde não impede o encerramento.
- **RF-82.** Se a aplicação for encerrada à força durante o controle do computador remoto, o ponteiro local reaparece em até 5 segundos, sem ação do usuário, e há uma tentativa de levar o computador remoto ao estado neutro. Como última garantia, ambos são restaurados na execução seguinte.
- **RF-148.** A aplicação é portátil, e é possível apagar tudo o que ela gravou no computador e encerrá-la, como se nunca tivesse sido executada: pelo botão **Apagar dados e encerrar**, na janela **Configurações** no papel de computador local e na janela do papel de computador remoto, depois de uma confirmação que informa o que será apagado e a pasta. A partir do pedido, nenhuma configuração é gravada. O encerramento segue o RF-80 e, em seguida, são apagados:
  - na pasta de configurações, as configurações, a identidade do canal e o pareamento, com as cópias guardadas (RF-143), o registro em arquivo (RF-147) e a marca de conexão em uso (RF-82); arquivos de outros nomes são mantidos;
  - a própria pasta, se ficar vazia;
  - o início com o Windows (RF-79), em qualquer papel;
  - depois do fim do processo, por um processo auxiliar, as bibliotecas que o JNA e o FlatLaf extraem na pasta temporária do usuário, presas enquanto a aplicação roda, e as pastas delas, se ficarem vazias. O auxiliar também apaga de novo os arquivos da pasta de configurações, caso algum tenha sido gravado no encerramento.

  O arquivo da aplicação não é apagado. Como a marca de conexão em uso também é apagada, se o computador remoto não puder ser levado ao estado neutro no encerramento, não há a tentativa seguinte do RF-82.
- **RF-149.** A interface, as mensagens, o registro e as notificações estão em português do Brasil, inglês dos Estados Unidos e espanhol do México. O padrão ⚙ é seguir o idioma do Windows: português de qualquer país usa o do Brasil, espanhol de qualquer país usa o do México, e qualquer outro idioma usa o inglês. O idioma é escolhido ao abrir a aplicação, antes da primeira janela, e vale até ela ser reaberta: ao trocá-lo, na janela **Configurações** no papel de computador local ou na janela do papel de computador remoto, a aplicação oferece reabrir. Os botões das caixas de diálogo e os números, como o separador decimal, acompanham o idioma; ao ler um número digitado, vírgula e ponto valem como separador decimal. O arquivo de configurações não muda com o idioma, e um texto que falte em uma tradução nunca interrompe a aplicação.

### 4.17 Monitores do computador remoto

- **RF-95.** O computador remoto pode ter de 1 a 16 monitores ⚙. Cada um tem resolução e posição próprias, e um deles é o principal.
- **RF-96.** No editor visual do RF-22, o usuário adiciona, remove e organiza os monitores, reproduzindo a disposição definida no sistema do computador remoto. Os monitores não se sobrepõem, e cada um encosta em pelo menos outro, formando um único conjunto.
- **RF-97.** **Todos os monitores são alcançáveis no uso normal.** O ponteiro passa de um ao outro pelas bordas em comum, inclusive ao arrastar com um botão pressionado. Clique, roda e teclado funcionam em todos.
- **RF-98.** Os monitores formam uma única superfície:
  - o ponteiro não entra em áreas sem monitor;
  - a borda de retorno é formada pelos trechos voltados para o computador local que não têm outro monitor do computador remoto adiante;
  - na ida, a chegada é no monitor voltado para o portal (RF-34), ou nos monitores de chegada escolhidos (RF-155); na volta, a saída pode ser por qualquer monitor que tenha borda de retorno (RF-59). As duas usam a mesma posição proporcional ao longo da borda de retorno inteira, ou da extensão dos monitores de chegada.
- **RF-99.** No monitor principal, a posição é exata. Nos demais, é estimada, por limite do adaptador (Anexo A.8). Ao voltar ao monitor principal sem botão pressionado, a posição é corrigida automaticamente. Nenhuma ação nos demais monitores, inclusive clicar, usar a roda ou soltar tudo, pode puxar o ponteiro para o principal.
- **RF-100.** Para levar o ponteiro diretamente a outro monitor, como na conferência da calibração (RF-102) e no reposicionamento (RF-104), a aplicação parte de um ponto conhecido do monitor principal e segue até o destino.
- **RF-101.** Fora do monitor principal, o retorno exige empurrar mais 50 pixels ⚙ além da borda de retorno, para compensar o erro da estimativa.
- **RF-102.** Um assistente calibra cada monitor. A aplicação leva o ponteiro a uma borda e o desloca em direção à oposta, refazendo o movimento a cada ajuste. O usuário procura o menor deslocamento com que ele encosta na borda oposta, e a relação obtida é memorizada ⚙. Ao final, o assistente percorre os monitores para conferência: o ponteiro vai ao centro de cada monitor, um por segundo, terminando no principal. O assistente exige conexão saudável e controle local. Enquanto ele está aberto, os portais não funcionam, mesmo armados, para que o ponteiro local não leve o controle durante os ajustes.
- **RF-103.** Ao configurar mais de um monitor, a aplicação orienta o usuário a desligar, no Windows do computador remoto, as opções "Aumentar a precisão do ponteiro" e "Facilitar o movimento do cursor entre telas". Se preferir mantê-las ligadas, o usuário pode limitar o deslocamento de cada mensagem ⚙, o que reduz o erro e também a velocidade máxima do ponteiro.
- **RF-104.** **Reposicionar ponteiro** (Ctrl + Alt + Shift + F9 ⚙) leva o ponteiro remoto ao centro do monitor principal, assim que os botões do mouse estiverem soltos. Serve para recuperar a posição se alguém usar o mouse ou o touchpad do próprio computador remoto ou se um monitor for removido.
- **RF-105.** Se o sistema do computador remoto aplicar o posicionamento exato ao conjunto dos monitores, o usuário pode informar isso ⚙. Nesse caso, a estimativa, a calibração e o empurrão adicional não são usados.
- **RF-106.** Com um único monitor, nada nesta seção altera o comportamento, exceto o atalho do RF-104.

### 4.18 Programa do computador remoto

Opcional. Esta seção só vale com a aplicação também em execução no computador remoto, com Windows. Sem ela, nada muda. O protocolo do canal está no Anexo B.

**Papel e conexão**

- **RF-110.** O mesmo `.jar` funciona nos dois computadores. O papel, **computador local** (padrão ⚙) ou **computador remoto**, é escolhido nas configurações ou pela linha de comando (`--papel=local` ou `--papel=remoto`), é memorizado e vale ao reabrir a aplicação. Ao mudar o papel nas configurações, a aplicação oferece reabrir.
- **RF-111.** No papel de computador remoto, a aplicação não captura teclado e mouse, não usa portas seriais e roda como usuário comum. Ela fica na bandeja, e fechar a janela não a encerra. A janela mostra se encontrou o adaptador, se há conexão com o computador local e se o teclado e o mouse dele estão em uso ali, os monitores informados e o registro. Ela mostra copiar e colar e o envio de arquivos, com as barras de progresso, **Enviar cópia**, **Cancelar cópia**, **Enviar arquivo** e **Cancelar arquivo** (RF-134, RF-136, RF-158 e RF-163), e a pasta dos arquivos recebidos neste computador (RF-160), e permite confirmar o pareamento (RF-142), voltar ao papel de computador local, escolher o idioma (RF-149), encerrar e apagar os dados da aplicação (RF-148).
- **RF-154.** As configurações do uso conjunto dos dois computadores ficam somente no computador local, que as informa ao computador remoto pelo canal, ao conectar e a cada mudança: copiar e colar (RF-134), os sentidos do envio de arquivos (RF-158), o limite acima do qual o envio pede confirmação, igual para o texto copiado e os arquivos (RF-136 e RF-159), e o brilho na borda (RF-152). A janela do computador remoto mantém só o que diz respeito a ele mesmo: o papel, o idioma, o tema (RF-157), a pasta dos arquivos recebidos (RF-160), o pareamento, encerrar e apagar os dados. Uma configuração nova que valha para os dois computadores segue a mesma regra.
- **RF-140.** No computador remoto, a aplicação usa o canal do adaptador com exclusividade: enquanto ela o usa, nenhum outro programa lê o que chega nem envia por ele. Se outro programa já o estiver usando, a aplicação não se conecta e informa que o canal está em uso.
- **RF-112.** Os dois lados se reconhecem sozinhos, em qualquer ordem de início e após reinícios de qualquer um deles, e trocam a versão do protocolo e os recursos que suportam. Um recurso só é usado se os dois lados o suportarem.
- **RF-113.** Versões incompatíveis desativam o canal, com um aviso nos dois lados. Teclado e mouse continuam funcionando.
- **RF-114.** A ausência do programa é percebida em até 3 segundos ⚙. Durante o uso da posição real, vale o limite do RF-129.
- **RF-115.** A janela principal mostra a situação do programa do computador remoto: desligado, sem conexão, ausente, aguardando, pareamento, pareamento recusado, conectado (com sistema, quantidade de monitores, sessão bloqueada e se a posição real está disponível), incompatível, recusado pelo adaptador ou desativado por dados com marca inválida (RF-145). O uso do programa pode ser desligado ⚙.

**Segurança do canal**

- **RF-141.** Tudo o que o canal transporta é cifrado e autenticado (criptografia autenticada): ninguém que observe o cabo, o adaptador ou a interface HID lê o conteúdo, e um dado alterado, forjado, repetido ou fora de ordem é recusado e contado (RF-121), sem derrubar a conexão. As chaves são novas a cada conexão. Só a apresentação e as confirmações da troca de chaves seguem abertas; forjá-las pode apenas interromper o canal, nunca alterar ou inserir dados.
- **RF-142.** Na primeira conexão entre dois computadores, ou quando um deles se apresenta com outra identidade, os dois mostram o mesmo código de 6 dígitos, e o usuário confirma, em cada um, que o código é igual. O canal só é usado depois das duas confirmações. Uma recusa, ou fechar a pergunta, mantém o canal sem uso até o programa de um dos lados ser reiniciado. Quando um lado já estava pareado com outra identidade, a pergunta avisa disso. O computador remoto se compromete com as suas chaves antes de ver as do computador local, para que ninguém no meio escolha chaves que repitam o código.
- **RF-143.** Cada computador tem uma identidade própria, criada na primeira execução e guardada na pasta de configurações, protegida pelo Windows para o usuário. Ela guarda também a identidade do computador pareado. Se o arquivo não puder ser lido, ele é mantido com outro nome, sem ser apagado, e uma identidade nova é criada, com um aviso que informa esse nome; o pareamento é pedido de novo. Se nem isso for possível, o arquivo não é alterado, e a identidade nova vale só para aquela execução. Apagar o arquivo também refaz o pareamento.
- **RF-144.** As mensagens são comprimidas antes da cifra, quando isso as reduz. A descompressão para no tamanho máximo da mensagem, para que dados preparados não ocupem a memória.
- **RF-145.** As posições e as confirmações levam uma marca de autenticidade de 4 bytes, para caber nos blocos de 16 bytes do RF-119; as demais mensagens levam a marca completa, de 16 bytes. Depois de 1.000 marcas inválidas em uma conexão, o canal recomeça com chaves novas, com um aviso no registro. Na terceira vez, o canal fica desativado, também com um aviso: no computador local, até a próxima conexão ao adaptador; no computador remoto, até o programa ser reaberto. Teclado e mouse continuam funcionando. Assim, a chance de uma posição forjada ser aceita fica abaixo de 1 em 1 milhão em todo esse período, e uma posição nunca transfere o controle (RF-131).

**Canal**

- **RF-116.** Cada mensagem tem tipo e verificação. As que não podem se perder, como monitores e configurações, são numeradas, confirmadas e reenviadas, e as repetidas são ignoradas. Durante o controle do computador remoto, o reenvio é mais rápido, pois com os dois sentidos em uso o adaptador perde blocos (Anexo A.9) e o posicionamento na chegada tem prazo (RF-130).
- **RF-117.** Posições não são reenviadas. Vale sempre a mais recente.
- **RF-118.** Ordem de prioridade: teclado e mouse; confirmações e apresentação do canal; posição; demais mensagens; o ponto do brilho na borda (RF-152), que muda a cada movimento do mouse e, à frente das demais mensagens, não as deixaria passar; o texto copiado (RF-135); e, por último, os arquivos (RF-162). As confirmações do texto copiado e dos arquivos se alternam com as demais mensagens, para que dados chegando sem parar não impeçam um lado de enviar as suas, como a resposta a um arquivo. Com comandos de teclado e mouse na fila, o canal usa o adaptador no máximo a cada 50 ms.
- **RF-119.** Durante o controle do computador remoto, os blocos do canal têm até 16 bytes ⚙. Blocos maiores só são usados com o controle local. Um bloco maior enviado antes do controle e ainda sem confirmação é reenviado como está, se preciso, pois a sequência é reenviada em ordem, e esperar o fim do controle pararia tudo o que vem depois dele, como o posicionamento na chegada (RF-130). O restante da mensagem segue em blocos pequenos.
- **RF-120.** O limite vale nos dois sentidos, pois os dados vindos do computador remoto também atrasam o mouse. O computador local informa ao computador remoto quando o controle está com ele e o limite em vigor.
- **RF-121.** Dados corrompidos ou inesperados no canal são descartados e contados, com um aviso no registro. Não são falha do adaptador e não devolvem o controle. Se o adaptador recusar o envio de dados, o canal deixa de ser usado até a próxima conexão, sem falha.
- **RF-139.** Os textos informados pelo computador remoto, como o nome do sistema e dos monitores, são mostrados como texto simples. Deles são retirados os caracteres de controle, os de formatação, como os que invertem a direção do texto, e o `<`, para que nunca sejam interpretados como HTML, que poderia buscar imagens na rede ou em pastas compartilhadas.
- **RF-122.** A posição real exige a velocidade de 115200. Em velocidades menores, a aplicação avisa e indica a mudança de velocidade (RF-18); monitores e configurações continuam sendo usados.

**Monitores e configurações do computador remoto**

- **RF-123.** O programa do computador remoto informa, ao conectar e a cada mudança, verificadas a cada segundo:
  - quantidade, resolução, posição e escala dos monitores, e qual é o principal, em pixels reais;
  - identificação de cada monitor, para reconhecer o monitor ligado a uma placa de captura;
  - velocidade e aceleração do ponteiro, a opção "Facilitar o movimento do cursor entre telas" e se o posicionamento exato abrange o conjunto dos monitores (RF-105), o que no Windows não ocorre;
  - sistema, e se a sessão está bloqueada.
- **RF-124.** Com o programa conectado, os monitores informados substituem os configurados, sem apagá-los, e eles voltam a valer quando o programa se perde. Se os monitores informados não formarem um conjunto válido (RF-96), valem os configurados, com um aviso.
- **RF-125.** Com os monitores informados em uso, ficam ocultos e deixam de ser usados: o editor dos monitores, que passa a mostrá-los somente para leitura, o botão **Calibrar monitores**, o alcance do posicionamento exato, o empurrão adicional e as orientações do RF-103. Lado do computador remoto, portais, monitores locais de saída e monitores remotos de chegada (RF-155) continuam manuais.
- **RF-126.** Se os monitores mudarem durante o controle do computador remoto, o controle é mantido, e o ponteiro passa a seguir a nova disposição.

**Posição real do ponteiro**

- **RF-127.** Com a posição real disponível, o movimento usa somente mensagens relativas, em todos os monitores, inclusive para botões e roda. Cada movimento é enviado na hora, e a posição recebida apenas corrige a estimativa. Valem a velocidade e a aceleração do ponteiro do computador remoto; opcionalmente ⚙, cada unidade move 1 pixel, como no RF-35. Na ida, o programa coloca o ponteiro no ponto de chegada do RF-34 (RF-130). Com uma fonte de posição no modo Proporcional (RF-52 e RF-53), a posição real não é usada.
- **RF-128.** O retorno ocorre quando o ponteiro está **de fato** na borda de retorno e o usuário continua empurrando, sem o empurrão adicional do RF-101. Funciona igual em todos os monitores, mesmo que alguém use o mouse ou o touchpad do próprio computador remoto. Continuam valendo o RF-58 e o afastamento do RF-57.
- **RF-129.** Se as posições deixarem de chegar por 300 ms ⚙ durante o controle, ou se a sessão do computador remoto estiver bloqueada, a aplicação volta às regras da seção 4.17, sem interromper o controle, e registra a mudança. A posição real volta a ser usada quando as posições voltam, sem botões pressionados.
- **RF-130.** O programa do computador remoto coloca o ponteiro em um ponto exato de qualquer monitor. Isso é usado na chegada e ao reposicionar (RF-104). O ponto pedido é um dado: ele é limitado aos monitores existentes, e as posições anteriores ao pedido são desconsideradas por até 300 ms ⚙. O pedido vai pelo canal, e o teclado e o mouse, pelo adaptador, que pode entregá-los antes: até o computador remoto confirmar o posicionamento, pelo mesmo prazo, o que iria ao computador remoto fica guardado e depois segue na ordem, para não agir a partir do ponto antigo. Devolver o controle não espera: o que estava guardado segue antes do estado neutro.
- **RF-131.** Nenhuma posição recebida transfere o controle, em nenhum sentido. Ela só é usada durante o controle do computador remoto.

**Copiar e colar**

- **RF-134.** Copiar e colar texto entre os dois computadores vem desligado ⚙ e é permitido em cada sentido, nas configurações do computador local (RF-154): do computador local para o remoto e do computador remoto para o local. O computador local informa ao remoto o que permite, ao conectar e a cada mudança. O computador remoto o segue, enviando só o que o computador local recebe e recebendo só o que ele envia, e confirma o que passou a valer; antes de ser informado, não envia nem recebe. Só é enviado o que for copiado com isso em vigor, e o conteúdo só é lido quando poderia ser enviado. Com um programa do computador remoto anterior, que tem a própria escolha, um texto só vai de um computador ao outro se o primeiro permitir enviar e o segundo permitir receber. A escolha única gravada por uma versão anterior passa aos dois sentidos.
- **RF-135.** A primeira versão trata texto. Ele é enviado em segundo plano, abaixo de todas as demais mensagens do canal (RF-118), sem atrasar teclado, mouse ou posicionamento. Durante o controle do computador remoto, valem os blocos do RF-119, no máximo um a cada 20 ms, nos dois sentidos. O texto chega exatamente igual, inclusive acentos, emojis e quebras de linha.
- **RF-136.** Acima de 256 KB ⚙ depois da compressão (RF-144), o texto só é enviado se o usuário pedir, pelo botão **Enviar cópia**, e confirmar o aviso de que o envio será lento (RF-159). O limite é o mesmo dos arquivos (RF-159), definido no computador local, e vale também para o que for copiado no computador remoto, que o recebe com as permissões (RF-154); com um programa do computador local anterior, o computador remoto usa o próprio limite. Enquanto espera o pedido, a janela mostra o tamanho comprimido e o tempo estimado, como no RF-159. Durante o envio, a janela mostra o progresso, também numa barra (RF-163), e **Cancelar cópia** o interrompe; o outro computador descarta o que já recebeu. Acima de 4 MB (4.096 KB, antes da compressão), o texto não é enviado. Uma nova cópia, local ou recebida, substitui a que estava em envio ou esperando o pedido.
- **RF-137.** Conteúdo marcado pelo programa de origem como confidencial, como o de gerenciadores de senhas, não é enviado. No Windows, essa marca é a presença dos formatos `ExcludeClipboardContentFromMonitorProcessing` ou `Clipboard Viewer Ignore`, ou `CanIncludeInClipboardHistory` ou `CanUploadToCloudClipboard` com valor zero.
- **RF-138.** Um texto recebido não é devolvido ao computador de origem. O registro informa o tamanho de cada texto enviado ou recebido, nunca o conteúdo.

**Envio de arquivos**

- **RF-158.** Enviar arquivos vem desligado ⚙, com cada sentido ligado à parte, como em copiar e colar: do computador local para o remoto e do computador remoto para o local. Os dois sentidos ficam só no computador local, que os informa ao computador remoto, ao conectar e a cada mudança (RF-154); o computador remoto segue essa escolha e não tem uma própria. Ele guarda a última escolha recebida até receber outra, para que uma queda do canal não interrompa o que está a caminho (RF-161). O envio é sempre iniciado pelo usuário, que escolhe o arquivo pelo botão **Enviar arquivo**, e só começa no sentido permitido. O computador local também confere a própria escolha antes de enviar e de aceitar um arquivo. Vai um arquivo por vez, de até 64 MB. Desligar um sentido interrompe o que estiver em andamento nele. A aplicação continua sem usar a rede (RQ-04), e o registro mostra o nome e o tamanho de cada arquivo, nunca o conteúdo.
- **RF-159.** Um só limite ⚙, de 256 KB depois da compressão, vale para os arquivos e para copiar e colar (RF-136). Ele é definido no computador local, que o informa ao computador remoto. Acima dele, antes de começar, a aplicação avisa que o envio será lento e pode levar vários minutos, mostra o tamanho e o tempo estimado, com o mouse parado, a cerca de 7 KB/s (Anexo A.9), e com o mouse em uso, de 5 a 9 vezes mais, e só envia se o usuário confirmar. O limite avisa, mas não impede o envio. Abaixo dele, o envio começa na hora, e o registro mostra o tamanho e o tempo estimado. A escolha anterior do limite de copiar e colar é mantida, exceto o antigo padrão de 64 KB, que passa a 256 KB.
- **RF-160.** Os arquivos chegam a uma única pasta ⚙, por padrão a pasta Downloads do usuário. A pasta é de cada computador: no computador remoto, ela é escolhida na janela dele. Do nome recebido sobra só um nome simples: sem pastas, unidades ou caminhos de rede, sem `..`, sem os caracteres proibidos no Windows, como `:` e `\`, nem os de controle e de formatação, sem pontos e espaços nas pontas e sem nomes de dispositivos, como `CON`; assim, nada é gravado fora da pasta. Um arquivo existente nunca é substituído: o recebido ganha um número, como `foto (1).png`. Nada recebido é aberto ou executado.
- **RF-161.** O arquivo vai em partes de 16 KB, comprimidas e cifradas como o texto copiado (RF-141 e RF-144), com o SHA-256 do conteúdo. Enquanto chega, fica num arquivo temporário da pasta, sem o nome final (`~ponte-<identificação>.parcial`), e só ganha o nome final depois de o conteúdo conferir; se não conferir, é apagado, e quem enviou é avisado. Depois de uma queda do cabo ou do canal, ou de o programa de quem recebe ser reaberto, a transferência continua de onde parou quando o canal volta, sem pedido do usuário. **Cancelar arquivo**, em qualquer um dos computadores, interrompe a transferência, e quem recebe apaga o arquivo temporário.
- **RF-162.** Copiar e colar e os arquivos usam sequências próprias do canal, abaixo de teclado, mouse e todas as demais mensagens (RF-118), com os blocos e o intervalo do RF-135 durante o controle. Só uma transmite por vez, e a área de transferência tem prioridade: um texto copiado durante o envio de um arquivo deixa o arquivo em pausa até o texto chegar, e então o arquivo continua sozinho. Há no máximo um texto e um arquivo em transferência; uma nova cópia cancela e substitui a que estava em envio (RF-136).
- **RF-163.** A janela principal e a do computador remoto mostram, na área **Transferências**, copiar e colar e arquivos separados, cada um com a situação, uma barra de progresso e o próprio botão de cancelar: **Cancelar cópia** e **Cancelar arquivo**.

**Teste do canal**

- **RF-132.** `--teste-canal[=segundos]`, executado nos dois computadores com a Ponte fechada no computador local, troca mensagens numeradas de 8 e 63 bytes nos dois sentidos, por 20 segundos, e mostra no console as recebidas, faltantes, repetidas e inválidas. No computador local, usa só a consulta de situação e o envio de dados: nenhuma tecla, nenhum movimento e nenhuma gravação no adaptador. `--porta=` e `--velocidade=` substituem os valores memorizados.

### 4.19 Brilho na borda

- **RF-150.** Quando o ponteiro chega a menos de 64 pixels ⚙ da borda por onde passaria ao outro computador, um brilho acende na borda dos dois computadores. Ele é mais forte no ponto de passagem e fica mais intenso à medida que o ponteiro se aproxima, para mostrar com antecedência onde o ponteiro vai surgir:
  - **com o controle local**, os portais armados e o portal pronto (RF-31), diante de um trecho de portal (RF-23 e RF-30): no computador local, brilham os trechos de portal do monitor em que o ponteiro está, mais fortes na altura dele; no computador remoto, brilha a borda de retorno (RF-98), ou só os trechos de chegada, com monitores de chegada escolhidos (RF-155), mais forte no ponto em que o ponteiro vai surgir (RF-34 e RF-127);
  - **com o controle remoto**, depois que o ponteiro se afasta da borda de retorno pelo menos o afastamento do RF-31 desde a ida: no computador remoto, brilha a borda de retorno, mais forte na altura do ponteiro; no computador local, brilha a borda do monitor principal do lado do computador remoto, mais forte no ponto em que o ponteiro vai reaparecer (RF-59);
  - o brilho apaga quando o ponteiro se afasta, na travessia, no retorno, quando os portais são desarmados e em qualquer falha ou mudança de sessão. Ele só indica, não muda as regras de travessia e retorno: com uma tecla ou um botão pressionado, ele aparece mesmo sem travessia (RF-33 e RF-58).
- **RF-151.** O brilho é discreto e fica acima de todas as janelas, sem receber cliques, movimentos, rolagem ou foco: tudo passa para a janela de baixo, inclusive junto à borda. Ele não aparece na barra de tarefas e não depende da janela da aplicação. Mostrá-lo nunca faz a captura esperar (RQ-02). Se o Windows não permitir mostrá-lo, um aviso vai ao registro uma vez, e o resto da aplicação continua funcionando.
- **RF-152.** O brilho pode ser desligado ⚙. A cor (azul, `#3AA0FF` ⚙) é a mesma nos dois computadores ⚙ ou, se o usuário desligar essa escolha, o computador remoto tem a sua (também azul, `#3AA0FF` ⚙), e a janela de configurações desabilita a dele enquanto valer a mesma cor. As cores, a concentração em volta do ponteiro (75% ⚙), a espessura a partir da borda (12 pixels ⚙) e a distância são definidas no computador local, que as informa ao computador remoto. A espessura e o raio da concentração valem para a escala de 100% do Windows; em cada monitor, nos dois computadores, são multiplicados pela escala dele, para que o brilho tenha o mesmo tamanho visível em monitores de escalas diferentes. No computador remoto, o brilho exige o programa do computador remoto e o canal (seção 4.18); sem eles, só o computador local brilha. O ponto de passagem vai pelo canal sem confirmação (Anexo B): enquanto o brilho está aceso, o computador local o repete a cada 100 ms, e o computador remoto apaga o brilho sozinho se ficar 0,5 s sem notícias. A aparência vai com confirmação, à frente do ponto (RF-118): uma mudança chega ao computador remoto mesmo com o ponteiro em movimento, e o brilho aceso muda na hora. Durante o controle do computador remoto, com a posição real disponível (RF-122) e o programa do computador remoto compatível, o brilho da borda de retorno é calculado pelo próprio computador remoto, a partir do seu ponteiro e dos seus monitores: o computador local só informa, com confirmação, quando o brilho pode acender e a distância, e o ponto deixa de ocupar o canal a cada movimento (CA-46). Com um programa do computador remoto anterior, o ponto continua indo pelo canal.

### 4.20 Movimento automático

Mantém o computador remoto ativo, como contra a proteção de tela, a suspensão ou a situação de ausente de programas de mensagem, movendo o ponteiro dele de tempos em tempos. Funciona sem o programa do computador remoto: o movimento vai pelo adaptador, como o do mouse.

- **RF-167.** O movimento é um dos predefinidos ⚙ ou o personalizado ⚙:
  - predefinidos: mínimo (1 pixel para o lado e de volta), pequeno quadrado, pequeno círculo, zigue-zague, vai e vem (uma reta de 40 pixels, ida e volta pelo mesmo caminho) e aleatório pequeno, médio e grande, que passam por 5 pontos sorteados a cada movimento, até 15, 80 e 300 pixels do ponto de partida, e voltam a ele;
  - personalizado: passos sucessivos `x,y` em pixels do computador remoto, com x positivo para a direita e y positivo para baixo, separados por ponto e vírgula, como `20,0; 0,20; -20,0`. A ajuda do item explica o formato, com exemplos;
  - **Desenhar...** abre uma folha do tamanho do conjunto dos monitores do computador remoto, os informados pelo programa dele ou os da aba Monitores e portais, com os monitores desenhados nela e uma grade. Um pixel da folha é um pixel do computador remoto, em qualquer zoom: ela pode ser aproximada e afastada (botões ou Ctrl + roda do mouse) e ajustada à janela. O usuário escolhe uma forma de cada vez, livre, reta, retângulo, quadrado, círculo, elipse, triângulo, losango ou estrela, e arrasta sobre a folha; cada desenho substitui o anterior. O texto do movimento fica abaixo da folha, acompanha o desenho e pode ser editado ali, com o desenho acompanhando o texto; um texto inválido é explicado e não pode ser usado;
  - o movimento é relativo: parte de onde o ponteiro remoto estiver, e não do ponto da folha em que foi desenhado;
  - até 128 passos, de até 10.000 pixels em cada eixo. O traço livre é simplificado para caber nesse limite;
  - cada verificação, a cada 100 ms, envia no máximo 50 pixels em cada eixo: um passo maior é feito aos poucos, para que o movimento seja visto e possa ser interrompido (RF-168);
  - todo movimento termina onde começou: a aplicação fecha o caminho personalizado com um último passo até o ponto de partida. Os predefinidos começam afastando-se da borda de retorno, onde o ponteiro remoto fica depois da volta. Se a borda das telas cortar algum passo, o que faltou é compensado no fim, para que o ponteiro não vá se deslocando. Valem as mensagens do RF-99: no monitor principal, a posição é exata, e o ponteiro volta exatamente ao ponto de partida.
- **RF-168.** O movimento acontece a cada intervalo ⚙, fixo (60 s ⚙) ou sorteado a cada vez entre um mínimo e um máximo (30 e 120 s ⚙), contado a partir do começo do movimento anterior:
  - com o controle local, a cada intervalo, mesmo com os portais desarmados, travados (RF-166) ou suspensos pela sessão do Windows (RF-67), já que o usuário pode estar longe do computador;
  - com o controle do computador remoto, só depois de um intervalo inteiro sem uso do teclado e do mouse nele: cada tecla, botão, roda ou movimento, inclusive um movimento descartado pela fila (RF-41) ou de uma fonte de posição (seção 4.17), e a própria ida, recomeçam a contagem e param na hora o movimento em curso, onde ele estiver. Nenhum outro passo vai depois disso: o usuário assume o ponteiro, sem esperar o fim do movimento;
  - com o controle local, o mouse do usuário move só o ponteiro local, e o movimento automático só o remoto: um não interfere no outro. A ida ao computador remoto para o movimento em curso. O uso do mouse do próprio computador remoto, por alguém junto a ele, não é percebido;
  - ele espera, sem se perder, enquanto não há conexão saudável, durante a calibração e a conferência dela (RF-102), durante um posicionamento ou reposicionamento (RF-104 e RF-130), com tecla ou botão pressionado no computador remoto e com movimentos do mouse acumulados para envio (RF-103); passada a hora, acontece assim que puder;
  - ele nunca leva nem devolve o controle e não passa pelas regras do mouse: não aciona portais, a borda de retorno nem o brilho;
  - mudar as configurações recomeça a contagem com o novo intervalo.
- **RF-169.** O movimento automático é ligado e desligado pelo botão **Iniciar movimento automático** (ou **Parar movimento automático**) da janela principal, sempre disponível, e pelo menu do ícone da bandeja. Ele pode ser ligado ao iniciar a aplicação ⚙. Ligado sem conexão, espera por ela. A área **Situação** mostra se está desligado, ligado e aguardando a conexão ou ligado e quantos segundos faltam para o próximo movimento. O registro informa quando é ligado, com o intervalo, e desligado, mas não cada movimento. Desligar interrompe o movimento em curso. Ele é do computador local: a janela do computador remoto não o mostra (RF-154).

## 5. Configurações

- **RF-83.** As configurações são mantidas entre execuções. Se não puderem ser lidas, a aplicação usa os padrões e avisa.
- **RF-84.** As alterações valem imediatamente, sem reiniciar a aplicação. As de conexão valem na próxima conexão. As de posição e resolução só são aplicadas com o controle local.
- **RF-85.** Ao lado de cada configuração, um ícone de interrogação mostra, ao passar o mouse sobre ele, uma ajuda sobre o item e, se houver, seus limites. O padrão não é mostrado: o botão **Padrão** do item o restaura, e **Cancelar** descarta as alterações. Valores inválidos são recusados com explicação.
- **RF-86.** É possível restaurar o padrão de um item ou de todos.
- **RF-164.** As configurações que dificilmente mudam são **avançadas**: as marcadas na coluna "Avançada" das tabelas desta seção e todas as da seção 5.6. A janela **Configurações** só as mostra com **Mostrar opções avançadas**, no rodapé, marcado; na primeira vez, ele vem desmarcado. A escolha é da janela, e não um item dela: vale ao ser feita, mesmo que as alterações sejam canceladas, e é lembrada ao reabrir a janela e a aplicação. À vista, cada item avançado tem uma faixa fina na cor de destaque do tema, na margem esquerda, e a ajuda dele informa que é uma opção avançada. Escondidas, as avançadas continuam valendo, e a aba que fica sem itens à vista some. Com elas escondidas, o rodapé informa quantas estão fora do padrão, como em "Mostrar opções avançadas (alteradas: 3)". **Restaurar todos os padrões** vale também para as escondidas. Ao salvar, um valor recusado ou uma incompatibilidade entre valores (RF-85) leva à aba e ao item, e mostra as avançadas se o item for uma delas: nada recusado fica escondido. O atalho de emergência nunca é avançado (seção 1.1).

### 5.1 Conexão

| Configuração | Padrão | Valores | Avançada |
|---|---|---|---|
| Porta | COM3 | Portas disponíveis | Não |
| Velocidade | 115200 | Lista do RF-01 ou outro valor positivo | Sim |
| Endereço do adaptador | 0 | 0 a 254 | Sim |
| Conectar ao iniciar | Ligado | Ligado, desligado | Não |
| Localizar o adaptador automaticamente | Ligado | Ligado, desligado | Não |
| Portas excluídas da busca | Nenhuma | Lista de portas | Sim |
| Reconectar automaticamente | Ligado | Ligado, desligado | Não |
| Intervalo entre reconexões | 5 s | 1 a 300 s | Sim |

### 5.2 Monitores e portais

| Configuração | Padrão | Valores | Avançada |
|---|---|---|---|
| Monitores do computador remoto | Um, principal, de 1920 × 1080 | 1 a 16 monitores, cada um de 320 × 200 a 15360 × 8640, com posição livre | Não |
| Alcance do posicionamento exato | Monitor principal | Monitor principal, conjunto dos monitores | Sim |
| Empurrão adicional para voltar, fora do monitor principal | 50 px | 0 a 1.000 px | Sim |
| Lado do computador remoto | Esquerda | Esquerda, direita, acima, abaixo | Não |
| Bordas que funcionam como portal | Todas | Todas, somente externas | Não |
| Monitores locais de saída | Todos | Todos ou seleção | Não |
| Monitores remotos de chegada | Todos | Todos ou seleção, pelo número do monitor (RF-155) | Não |
| Desarmar portais quando os monitores mudarem | Ligado | Ligado, desligado | Sim |
| Restaurar portais quando a sessão voltar | Ligado | Ligado, desligado | Sim |
| Extremidades excluídas do portal | 8 px | 0 a 200 px | Sim |
| Afastamento para o portal ficar pronto | 32 px | 2 a 500 px | Sim |
| Distância do ponteiro à borda no retorno | 12 px | 1 a 499 px | Sim |
| Brilho na borda ao se aproximar dela | Ligado | Ligado, desligado | Não |
| Cor do brilho no computador local | `#3AA0FF` (azul) | Qualquer cor, no formato `#RRGGBB` | Não |
| Mesma cor do brilho nos dois computadores | Ligado | Ligado, desligado | Não |
| Cor do brilho no computador remoto, sem a mesma cor nos dois | `#3AA0FF` (azul) | Qualquer cor, no formato `#RRGGBB` | Não |
| Concentração do brilho em volta do ponteiro | 75% | 0% (difuso: toda a borda acesa) a 100% (só em volta do ponteiro) | Sim |
| Espessura do brilho, a partir da borda | 12 px, a 100% de escala (RF-152) | 2 a 200 px | Sim |
| Distância da borda para acender o brilho | 64 px | 8 a 1.000 px | Sim |

A distância de retorno deve ser menor que o afastamento. Todas as distâncias devem ser compatíveis com o menor monitor local de saída.

### 5.3 Mouse, teclado e atalhos

| Configuração | Padrão | Valores | Avançada |
|---|---|---|---|
| Sensibilidade do ponteiro remoto | 1,0 | 0,1 a 10,0 | Não |
| Passos da roda por passo físico | 1 | 1 a 10 | Sim |
| Sentido da roda | Normal | Normal, invertido | Não |
| Botões laterais | Ação equivalente | Ação equivalente, ignorar | Sim |
| Roda horizontal | Ação equivalente | Ação equivalente, ignorar | Sim |
| Movimento de fontes de posição | Automático | Automático, deslocamento, proporcional | Sim |
| Destino das teclas multimídia | Computador remoto | Computador remoto, computador local | Sim |
| Sincronizar Num, Caps e Scroll Lock | Ligado | Ligado, desligado | Não |
| Atalho de emergência | Ctrl + Alt + Shift + F12 | Combinação válida (RF-65) | Não |
| Atalho para travar o mouse no computador atual | Ctrl + Alt + Shift + F11 | Combinação válida ou nenhum (RF-166) | Não |
| Atalho para enviar Ctrl+Alt+Del | Ctrl + Alt + Shift + F10 | Combinação válida ou nenhum | Não |
| Atalho para reposicionar o ponteiro | Ctrl + Alt + Shift + F9 | Combinação válida ou nenhum | Não |

### 5.4 Movimento automático

| Configuração | Padrão | Valores | Avançada |
|---|---|---|---|
| Ligar ao iniciar a aplicação | Desligado | Ligado, desligado (RF-169) | Não |
| Movimento | Pequeno quadrado | Mínimo (1 pixel), pequeno quadrado, pequeno círculo, zigue-zague, vai e vem, aleatório pequeno, aleatório médio, aleatório grande, personalizado (RF-167) | Não |
| Movimento personalizado | `6,-6; 6,6; -6,6; -6,-6` (um losango) | 1 a 128 passos `x,y`, de até 10.000 px em cada eixo (RF-167) | Não |
| Intervalo | Fixo | Fixo, aleatório (RF-168) | Não |
| Intervalo fixo | 60 s | 5 a 3.600 s | Não |
| Intervalo mínimo | 30 s | 5 a 3.600 s | Não |
| Intervalo máximo | 120 s | 5 a 3.600 s | Não |

Com o intervalo aleatório, o mínimo não pode ser maior que o máximo. A janela de configurações só habilita o movimento personalizado com ele escolhido, e só os intervalos do tipo escolhido.

### 5.5 Aplicação

| Configuração | Padrão | Valores | Avançada |
|---|---|---|---|
| Iniciar com o Windows | Desligado | Ligado, desligado | Não |
| Iniciar minimizada na bandeja | Desligado | Ligado, desligado | Não |
| Ao minimizar | Ir para a bandeja | Bandeja, barra de tarefas | Não |
| Ao fechar a janela | Encerrar | Encerrar, manter na bandeja | Não |
| Notificações do Windows | Somente falhas | Nenhuma, somente falhas, todas | Não |
| Atualizações da janela por segundo | 10 | 1 a 60 | Sim |
| Tamanho do registro | 24.000 caracteres | 1.000 a 1.000.000 | Sim |
| Gravar o registro em arquivo | Desligado | Ligado, desligado (RF-147) | Sim |
| Tamanho de cada arquivo do registro | 1.024 KB | 16 a 102.400 KB | Sim |
| Arquivos anteriores do registro mantidos | 3 | 0 a 10 | Sim |
| Papel deste computador (vale ao reabrir) | Computador local | Computador local, computador remoto | Não |
| Idioma (vale ao reabrir) | Automático (idioma do sistema) | Automático, English (US), Español (México), Português (Brasil) (RF-149) | Não |
| Tema | Automático (claro ou escuro, conforme o Windows) | Automático, claro, escuro, Solarized claro, Solarized escuro, alto contraste, suave (baixo contraste), sépia, OLED (preto absoluto), monocromático, Synthwave (retrô), Cyberpunk, Terminal (verde retrô), Nord, Dracula, Gruvbox (RF-157) | Não |

### 5.6 Avançadas

Todas são avançadas (RF-164). Os pixels por unidade, definidos pela calibração, ficam no editor dos monitores, na aba **Monitores e portais**, sempre à vista.

| Configuração | Padrão | Valores |
|---|---|---|
| Duração máxima da tentativa de conexão | 5 s | 1 a 30 s |
| Espera pela resposta do adaptador | 500 ms | 100 a 2.000 ms |
| Intervalo da verificação de saúde | 250 ms | 100 a 5.000 ms |
| Máximo de comandos acumulados | 128 | 16 a 1.024 |
| Tempo sem reação da captura | 1,5 s | 0,5 a 5 s |
| Espera pelo início da captura | 10 s | 1 a 60 s |
| Espera pelo adaptador ao encerrar | 3 s | 0 a 10 s |
| Pixels por unidade de deslocamento, em cada monitor do computador remoto | 1,0 | 0,1 a 10,0 (definido pela calibração) |
| Deslocamento máximo por mensagem | 127 unidades | 1 a 127 |
| Envio dos botões do mouse | Automático | Automático, absoluto, relativo (Anexo A.8) |

### 5.7 Programa do computador remoto

| Configuração | Padrão | Valores | Avançada |
|---|---|---|---|
| Usar o programa do computador remoto, se houver | Ligado | Ligado, desligado | Não |
| Velocidade do ponteiro com a posição real | Do computador remoto | Do computador remoto, 1 pixel por unidade | Sim |
| Tempo para perceber a ausência do programa | 3 s | 1 a 30 s | Sim |
| Tempo sem a posição real até usar a estimada | 300 ms | 100 a 3.000 ms | Sim |
| Tamanho máximo dos blocos durante o controle | 16 bytes | 16 a 63 bytes | Sim |
| Copiar e colar do computador local para o remoto | Desligado | Ligado, desligado (RF-134) | Não |
| Copiar e colar do computador remoto para o local | Desligado | Ligado, desligado (RF-134) | Não |
| Avisar e pedir confirmação acima de (comprimido; cópia e arquivos) | 256 KB | 1 a 4.096 KB (RF-159) | Não |
| Enviar arquivos do computador local para o remoto | Desligado | Ligado, desligado (RF-158) | Não |
| Enviar arquivos do computador remoto para o local | Desligado | Ligado, desligado (RF-158) | Não |
| Pasta dos arquivos recebidos | Pasta Downloads do usuário | Qualquer pasta, pelo caminho completo (RF-160) | Não |

No computador remoto, a pasta dos arquivos recebidos fica na janela dele, pois é de cada computador (RF-160). Os dois sentidos são escolhidos só no computador local (RF-158).

### 5.8 O que não é configurável

Para preservar os princípios da seção 1.1, não podem ser alterados: a existência do atalho de emergência, a devolução do controle em caso de falha, o envio do estado neutro e a exigência de soltar teclas e botões para trocar de computador, salvo emergência, liberação ou interrupção.

## 6. Interface

A janela principal é atualizada cerca de 10 vezes por segundo ⚙.

| Área | Conteúdo |
|---|---|
| **Cabeçalho** | O estado em destaque, com o ícone do RF-88, a situação dos portais e a trava do ponteiro (RF-166), a última mensagem e o lembrete do atalho de emergência em vigor; os botões **Armar portais**, que passa a **Desarmar portais** com os portais armados (RF-27), e **Liberar controle** |
| **Conexão** | Porta, velocidade, endereço, **Conectar**, **Desconectar** e **Localizar** |
| **Situação** | Monitor de origem, monitor atual do computador remoto, posição virtual (exata, estimada ou real), comandos confirmados, comandos pendentes, luzes do teclado do computador remoto, situação do programa do computador remoto (RF-115) e do movimento automático (RF-169) |
| **Monitores** | Ao lado da situação: identificação, posição e tamanho de cada monitor local |
| **Transferências** | Copiar e colar (RF-134) e arquivos (RF-158), cada um com a situação, uma barra de progresso e o cancelamento: **Enviar cópia** e **Cancelar cópia** (RF-136), **Enviar arquivo** e **Cancelar arquivo** (RF-163) |
| **Ações** | **Enviar Ctrl+Alt+Del**, **Reposicionar ponteiro**, **Iniciar movimento automático** (RF-169), **Calibrar monitores**, **Velocidade do adaptador** e **Configurações** |
| **Registro** | Eventos com horário, do mais antigo ao mais recente, rolando automaticamente |

A janela **Configurações** reúne os itens da seção 5, com as abas à esquerda, uma para cada parte da seção, sempre em uma coluna: a janela não fica mais baixa que a lista delas. Reúne também o editor visual do RF-22, a escolha **Mostrar opções avançadas** (RF-164) e o botão **Apagar dados e encerrar** (RF-148).

**Disponibilidade dos controles**

| Controle | Disponível quando |
|---|---|
| Conectar, Localizar e parâmetros | Não há conexão ativa nem em andamento, exceto a reconexão automática (RF-08) |
| Armar portais e Desarmar portais | Conexão saudável |
| Desconectar | Há conexão ativa, em andamento, em reconexão ou em falha ainda não encerrada |
| Liberar controle | Sempre |
| Iniciar movimento automático e Parar movimento automático | Sempre (RF-169) |
| Enviar Ctrl+Alt+Del e Reposicionar ponteiro | Conexão saudável |
| Velocidade do adaptador | Conexão saudável e controle local |
| Calibrar monitores | Conexão saudável e controle local |
| Enviar cópia | Há um texto copiado esperando o pedido de envio (RF-136) |
| Cancelar cópia | Há um texto em envio ou esperando o pedido |
| Enviar arquivo | O sentido deste computador para o outro está ligado no computador local, e nenhum arquivo está em transferência (RF-158) |
| Cancelar arquivo | Há um arquivo em envio ou em recebimento (RF-161) |

- **RF-87.** O botão da área de segurança e o estado mostrado refletem sempre a situação real dos portais, inclusive quando ela muda sem ação do usuário.
- **RF-88.** Um ícone na bandeja do sistema distingue, por cor e forma, os quatro estados e a situação dos portais.
- **RF-89.** O menu do ícone permite abrir a janela, conectar ou desconectar, armar ou desarmar os portais, liberar o controle, enviar Ctrl+Alt+Del, iniciar ou parar o movimento automático (RF-169) e encerrar. Armar, desarmar e enviar Ctrl+Alt+Del exigem conexão saudável.
- **RF-90.** O registro tem tamanho limitado ⚙ e descarta as entradas mais antigas.
- **RF-91.** O registro inclui conexões, buscas, trocas de controle, emergências, falhas, calibrações, mudanças de monitores e eventos de sessão. Ele **não** inclui o conteúdo digitado.
- **RF-153.** Em cada troca de controle pelo portal, o registro informa o monitor, o ponto de saída e o de chegada, em pixels de cada computador. Na volta, informa também o motivo (pela borda) e se o ponto de saída do computador remoto é a posição real (RF-127) ou a estimada. Serve para conferir se ida e volta correspondem (RF-34 e RF-59).
- **RF-147.** Opcionalmente ⚙, o registro também é gravado em `registro.txt`, na pasta de configurações, com data e hora em cada linha e uma linha em branco entre as execuções. Ao passar do tamanho ⚙, o arquivo passa a `registro.1.txt`, os anteriores avançam (`registro.2.txt`, ...) e os além do número mantido ⚙ são apagados. A gravação acontece em segundo plano e nunca faz a captura esperar (RQ-02): se o disco não acompanhar, as linhas em excesso são descartadas, e o arquivo informa quantas. Se a gravação falhar, um aviso aparece uma vez, e ela fica suspensa até as configurações serem salvas de novo ou a aplicação ser reaberta. Como o registro na memória, o arquivo nunca contém o conteúdo digitado nem o copiado (RF-91, RF-138). No papel de computador remoto, as configurações do arquivo valem ao abrir a aplicação.
- **RF-157.** As janelas seguem o tema escolhido ⚙ (seção 5.5). **Automático** usa o tema claro ou o escuro, conforme o modo dos aplicativos no Windows, e o alto contraste, se estiver ligado no Windows; o Windows é consultado ao abrir a aplicação e ao salvar as configurações. O tema vale em todas as janelas e caixas de diálogo da aplicação, inclusive na barra de título, e muda na hora, sem reabrir: na janela **Configurações**, o tema escolhido já aparece, e fechá-la sem salvar volta ao gravado. No papel de computador remoto, o tema é escolhido na própria janela, como o idioma, e vale só para aquele computador (RF-154). O ícone da bandeja (RF-88) e o brilho na borda (seção 4.19) não mudam com o tema. Em todo tema, o texto tem contraste de pelo menos 4,5:1 com o fundo (7:1 no alto contraste), e a cor de cada estado, de pelo menos 3:1.
- **RF-146.** A versão da aplicação aparece no título da janela principal e da janela do computador remoto. O registro começa por ela, acompanhada do commit de origem, quando conhecido, e da indicação de alterações ainda não commitadas no momento do build; a mensagem de versão incompatível do canal também a informa. `--versao` mostra a mesma informação no console e encerra, sem abrir a aplicação.

## 7. Diagnóstico

A janela principal não tem mais testes do adaptador: a calibração (RF-102) e o registro cobrem a conferência do ponteiro no computador remoto.

- **RF-92.** Removido, com os testes do diagnóstico.
- **RF-93.** Removido, com os testes do diagnóstico.
- **RF-94.** Removido, com os testes do diagnóstico.
- **RF-133.** Ao voltar ao computador local, o registro informa a fluidez do período no computador remoto: quantos intervalos entre movimentos enviados ao adaptador foram medidos, o valor abaixo do qual ficam 99% deles e o maior. Só contam os intervalos com o mouse em uso contínuo, e não as pausas. Com menos de 100 intervalos, nada é informado. Serve para conferir o RQ-03 e o CA-46.

## 8. Requisitos de qualidade

- **RQ-01. Segurança de uso:** a devolução do controle nunca depende do adaptador, da porta ou da janela.
- **RQ-02. Responsividade:** a captura de teclado e mouse nunca espera pelo adaptador, e o uso do computador local não fica lento com a aplicação aberta.
- **RQ-03. Fluidez:** o atraso do ponteiro remoto não cresce durante movimentos longos, mesmo na velocidade de 9600.
- **RQ-04. Privacidade:** a aplicação não armazena o que é digitado e não usa a rede. O conteúdo copiado e o dos arquivos enviados nunca vão para o registro. A Área de Trabalho Remota e programas semelhantes são externos a ela.
- **RQ-05. Testabilidade:** as regras de travessia, retorno, teclado, sessão e falha podem ser verificadas sem adaptador nem computador remoto, nos quatro lados.
- **RQ-06. Configurabilidade:** nenhum valor da seção 5 é fixo. Sem alterações do usuário, valem os padrões.
- **RQ-07. Idioma:** interface e mensagens em português do Brasil, inglês dos Estados Unidos e espanhol do México, conforme o RF-149, com os mesmos textos nos três.

## 9. Critérios de aceitação

Salvo indicação, valem as configurações padrão.

| # | Dado | Quando | Então |
|---|---|---|---|
| CA-01 | Primeira execução, adaptador ligado aos dois computadores, em COM3 | A aplicação é aberta | Conecta e arma os portais sem intervenção |
| CA-02 | Adaptador ligado só ao computador local | O usuário conecta | Falha informando que o computador remoto não reconheceu o adaptador; conecta sozinha quando o cabo USB é ligado |
| CA-03 | Portal pronto | O ponteiro cruza a borda esquerda à meia altura | Surge na borda direita do computador remoto, à meia altura |
| CA-04 | Portal pronto | O ponteiro é levado ao canto superior esquerdo | Não há travessia |
| CA-05 | Botão esquerdo pressionado | O ponteiro é arrastado até a borda esquerda | Não há travessia e surge um aviso |
| CA-06 | Controle no computador remoto | O usuário digita, clica e usa a roda | Só o computador remoto reage |
| CA-07 | Controle no computador remoto, teclado ABNT2 nos dois lados | O usuário digita "ação / ? \ \|" | O texto aparece corretamente |
| CA-08 | Arrastando um item no computador remoto | O ponteiro passa da borda direita e o botão é solto | O item é solto no computador remoto e o controle volta |
| CA-09 | Retorno pendente | O ponteiro se move para a esquerda | O retorno é cancelado e o arraste continua |
| CA-10 | Retorno recém-concluído | O mouse se move à esquerda sem ter se afastado 32 pixels | Não há nova travessia |
| CA-11 | Controle no computador remoto | O atalho de emergência é pressionado | O controle volta, os portais são desarmados e nada fica preso no computador remoto |
| CA-12 | Controle no computador remoto, com uma tecla pressionada | O cabo serial é removido | Controle e ponteiro local voltam em até 1 segundo, com o motivo visível |
| CA-13 | Situação do CA-12 | O cabo é religado, mesmo em outra porta | A aplicação reconecta sozinha, rearma os portais e mantém o controle local |
| CA-14 | Controle no computador remoto | Um monitor local é desconectado | O controle volta e os portais são desarmados |
| CA-15 | Controle no computador remoto, a 9600 | O mouse é movido em círculos por 30 segundos e para | O ponteiro remoto para junto, sem atraso perceptível |
| CA-16 | Controle no computador remoto | A aplicação é encerrada | O ponteiro local está visível e nada fica preso no computador remoto |
| CA-17 | Dois monitores de alturas diferentes | O usuário vai ao computador remoto por qualquer um deles e volta | Retorna ao monitor principal, em altura proporcional |
| CA-18 | Computador remoto configurado à direita, acima ou abaixo | O usuário atravessa e volta | O comportamento segue a tabela do RF-22 |
| CA-19 | Dois monitores lado a lado, opção "somente externas" | O ponteiro passa de um monitor local ao outro | Não há travessia para o computador remoto |
| CA-20 | Removido, com os testes do diagnóstico | | |
| CA-21 | Portais armados | O usuário entra por Área de Trabalho Remota | Os portais continuam armados, sem intervenção |
| CA-22 | Controle no computador remoto | Um programa do computador local, como o teclado virtual ou um de acesso remoto, gera teclas, cliques e movimentos | Nada chega ao computador remoto, nenhum atalho ou portal é acionado e nada age no computador local |
| CA-23 | Removido, com o atalho de alternar (RF-62) | | |
| CA-24 | Computador remoto na tela de bloqueio | O atalho de Ctrl+Alt+Del é usado | Só o computador remoto reage |
| CA-25 | Adaptador a 9600 | O usuário altera a velocidade para 57600 | A aplicação reconecta a 57600 e usa esse valor ao ser reaberta |
| CA-26 | Controle no computador remoto | Teclas de volume e botões laterais são usados | O volume e a navegação mudam somente no computador remoto |
| CA-27 | Controle no computador remoto | O computador local é suspenso e retomado | O controle está local, e a aplicação reconecta sozinha |
| CA-28 | Controle no computador remoto | O processo da aplicação é finalizado à força | O ponteiro local reaparece em até 5 segundos |
| CA-29 | Aplicação na bandeja | O usuário a abre novamente | A janela existente aparece, sem uma segunda execução |
| CA-30 | Configurações alteradas | A aplicação é reaberta | As alterações são mantidas e podem ser restauradas ao padrão |
| CA-31 | Computador remoto com dois monitores empilhados, calibrados | O ponteiro desce além do monitor principal | Passa ao segundo monitor, onde clique, roda e teclado funcionam |
| CA-32 | Situação do CA-31 | O usuário arrasta uma janela de um monitor ao outro e de volta | A janela acompanha o ponteiro sem ser solta no caminho |
| CA-33 | Situação do CA-31, com as opções do RF-103 desligadas | O usuário vai ao segundo monitor e volta, dez vezes | A correção visível ao voltar não passa de 20 pixels |
| CA-34 | Computador remoto à esquerda, com o monitor secundário à direita do principal | O ponteiro cruza o portal e depois volta | Surge na borda direita do secundário, voltada para o computador local, e retorna por ela |
| CA-35 | Ponteiro na segundo monitor, deslocado pelo mouse ou touchpad do próprio computador remoto | O atalho de reposicionar é usado | O ponteiro vai ao centro do monitor principal e volta a ser acompanhado corretamente |
| CA-36 | Computador remoto com três monitores de resoluções diferentes | A calibração é concluída | O ponteiro passa pelos três monitores |
| CA-37 | Controle no computador remoto, mouse em movimento contínuo | O ponteiro entra em uma altura e sai em outra | Reaparece na altura de saída, não na de entrada |
| CA-38 | Dois monitores locais e computador remoto com dois monitores empilhados | O usuário sai pelo monitor secundário e volta pelo monitor secundário remoto | Chega ao monitor do computador remoto na posição proporcional ao longo da borda de retorno e, na volta, ao monitor principal, na mesma referência |
| CA-39 | Controle no computador remoto | Num, Caps ou Scroll Lock é pressionado | A trava muda nos dois computadores, e a conexão é mantida |
| CA-40 | Caps Lock ligado só no computador local | O ponteiro passa ao computador remoto | O Caps Lock é ligado no computador remoto |
| CA-41 | Controle no computador remoto, aplicação sem privilégio de administrador | Uma janela de administrador fica em primeiro plano | O controle volta, com um aviso, e a conexão é mantida |
| CA-42 | Primeiro uso, sem adaptador, com outro equipamento serial em COM3 | A aplicação fica aberta | A porta não é aberta repetidamente; ao ligar o adaptador, a aplicação conecta sozinha |
| CA-43 | Computador remoto sem o programa | A aplicação é usada | Tudo funciona como antes da seção 4.18 |
| CA-44 | Controle no computador remoto, programa conectado | O programa do computador remoto é encerrado à força | O controle continua, com a posição estimada |
| CA-45 | Canal com perdas e dados corrompidos simulados | Dados são trocados por 10 minutos | Tudo chega íntegro e em ordem, e a conexão é mantida |
| CA-46 | Controle no computador remoto, a 115200, com o canal em uso | O mouse é movido sem parar | 99% dos intervalos entre movimentos ficam abaixo de 10 ms, conforme o registro (RF-133) |
| CA-47 | Computador remoto com dois monitores, nada configurado | O programa do computador remoto conecta | Os dois monitores aparecem corretamente |
| CA-48 | Situação do CA-47 | Um dos monitores é removido e reconectado | Os monitores são atualizados, sem intervenção |
| CA-49 | Dois monitores, aceleração do ponteiro ligada, posição real em uso | O usuário vai ao segundo monitor e volta ao computador local, dez vezes | O retorno sempre ocorre na borda real, sem empurrão extra |
| CA-50 | Controle no computador remoto, posição real em uso | O mouse ou touchpad do próprio computador remoto move o ponteiro, e o usuário segue com o mouse local | O ponteiro continua de onde estava, sem salto |
| CA-51 | Ponteiro na segundo monitor, posição real em uso | O computador remoto é bloqueado | Teclado e mouse continuam funcionando |
| CA-52 | Dois monitores, posição real em uso | Uma janela é arrastada de um ao outro e de volta | Não é solta no caminho |
| CA-53 | Copiar e colar permitido nos dois sentidos, no computador local | Um texto com acentos e emojis é copiado em um e colado no outro | O texto é idêntico, nos dois sentidos |
| CA-54 | Copiar e colar permitido só do computador local para o remoto | Um texto é copiado no computador remoto | Nada é enviado, e o conteúdo nem é lido |
| CA-55 | Copiar e colar permitido nos dois sentidos | Um texto de 300 KB, pouco compressível, é copiado | Só é enviado com **Enviar cópia** e a confirmação do aviso, com progresso, e **Cancelar cópia** o interrompe sem nada chegar ao outro computador |
| CA-56 | Copiar e colar permitido nos dois sentidos | Uma senha é copiada de um gerenciador de senhas | Nada é enviado, e o registro informa o motivo |
| CA-57 | Controle no computador local | Um programa gera teclas e cliques, ou segura uma tecla enquanto o usuário atravessa o portal | Agem só no computador local, sem acionar atalhos nem portais, e nada fica preso |
| CA-58 | Programa do computador remoto informando `<html><img src=...>` como nome do sistema | A janela principal mostra a situação do canal | O texto aparece sem o `<`, como texto simples, e nada é buscado na rede |
| CA-59 | Programa do computador remoto conectado | Outro programa do computador remoto tenta ler ou enviar pelo canal | É recusado. Com o outro programa aberto antes, a aplicação informa que o canal está em uso |
| CA-60 | Computadores nunca pareados | O programa do computador remoto é aberto | Os dois mostram o mesmo código; o canal só é usado depois da confirmação nos dois, e as conexões seguintes não perguntam de novo |
| CA-61 | Computadores pareados | O arquivo da identidade do computador remoto é apagado e o programa reaberto | O computador local avisa que a identidade mudou e pede um novo pareamento |
| CA-62 | Canal conectado | Um dado é alterado no caminho, com a verificação refeita | A mensagem é recusada e contada, e a conexão é mantida |
| CA-63 | Copiar e colar permitido nos dois sentidos | Um texto de 4 MB é copiado | A janela mostra o tamanho comprimido e o tempo estimado; com **Enviar cópia**, o texto chega idêntico |
| CA-64 | Computadores pareados | O arquivo da identidade fica ilegível e a aplicação é reaberta | O arquivo é mantido como `canal.chave.invalida`, o aviso informa esse nome, e o pareamento é pedido de novo |
| CA-65 | `kvm.jar` gerado por `./mvnw package` em um repositório Git | A aplicação é aberta, ou executada com `--versao` | O título mostra a versão; o registro e o console mostram a versão e o commit |
| CA-66 | Canal conectado | Blocos com marca de autenticidade inválida chegam sem parar | O canal recomeça com chaves novas duas vezes e, na terceira, fica desativado, com um aviso; teclado e mouse continuam funcionando |
| CA-67 | Gravar o registro em arquivo ligado, com 16 KB por arquivo e 2 anteriores | A aplicação é usada até gerar muitos eventos e depois encerrada à força | `registro.txt`, `registro.1.txt` e `registro.2.txt` existem, nenhum passa de 16 KB, e o arquivo atual tem os eventos até pouco antes do encerramento |
| CA-68 | Aplicação usada nos dois papéis, com pareamento, registro em arquivo e início com o Windows ligados | **Apagar dados e encerrar** é confirmado | A aplicação encerra, e não restam a pasta de configurações, a entrada de início com o Windows nem as bibliotecas do JNA e do FlatLaf na pasta temporária; ao abrir de novo, ela começa como na primeira execução e pede o pareamento |
| CA-69 | Windows em inglês e aplicação nunca executada | A aplicação é aberta, Idioma é trocado para Português (Brasil) e ela é reaberta pela oferta | Na primeira abertura, janelas, mensagens e registro estão em inglês; depois de reabrir, em português, com as demais configurações mantidas |
| CA-70 | Portais armados, computador remoto à esquerda, com o programa do computador remoto | O ponteiro se aproxima da borda esquerda à meia altura, sem cruzar, e depois se afasta | Um brilho azul discreto acende na borda esquerda do computador local e na borda direita do computador remoto, mais forte à meia altura e mais intenso quanto mais perto; ao se afastar, apaga nos dois |
| CA-71 | Brilho aceso sobre uma janela, inclusive uma em tela cheia que não seja exclusiva | O usuário clica, arrasta e rola junto à borda | A janela de baixo recebe tudo, e o brilho não ganha foco nem aparece na barra de tarefas |
| CA-72 | Controle no computador remoto, com o programa do computador remoto | O ponteiro se afasta da borda de retorno e volta a se aproximar dela | Brilham a borda de retorno do computador remoto, na altura do ponteiro, e a borda esquerda do monitor principal local, no ponto onde o ponteiro vai reaparecer |
| CA-73 | Cor do brilho trocada para vermelho no computador local | O ponteiro se aproxima do portal | O brilho aparece em vermelho nos dois computadores |
| CA-74 | Computador remoto à esquerda, com dois monitores empilhados, com e sem o programa do computador remoto | O ponteiro sai do monitor principal perto do topo, à meia altura e perto da base, e em cada caso se afasta da borda de retorno e volta, sem subir nem descer | Volta à altura de saída, e o registro mostra os pontos de saída e de chegada nos dois sentidos |
| CA-75 | Controle recém-passado ao computador remoto | O ponteiro volta à borda de retorno sem antes se afastar 32 pixels dela, e depois se afasta e volta | Na primeira vez, o controle continua no computador remoto; na segunda, retorna ao computador local |
| CA-76 | Portais armados | O ponteiro é lançado rapidamente contra o portal | No computador remoto, ele surge já afastado da borda, como se o monitor continuasse; o mesmo vale na volta |
| CA-77 | Com o programa do computador remoto, que estava com o ponteiro em outro ponto | O ponteiro cruza o portal e clica logo em seguida | O clique acontece no ponto de chegada, e nenhum movimento do início se perde |
| CA-78 | Cor, concentração e espessura do brilho trocadas no computador local | O ponteiro se aproxima do portal sem parar e depois volta do computador remoto | Desde a primeira aproximação, o brilho aparece igual nos dois computadores, também na volta |
| CA-79 | Monitor local a 100% e monitor principal do computador remoto a 125% | O ponteiro se aproxima do portal | O brilho tem a mesma espessura e a mesma concentração visíveis nos dois computadores |
| CA-80 | Programa do computador remoto conectado, copiar e colar desligado | No computador local, só "do computador remoto para o local" é ligado | A janela do computador remoto, sem escolha própria, mostra "Ativa: só envia", e um texto copiado nele chega ao computador local |
| CA-81 | Copiar e colar permitido nos dois sentidos, com o limite para enviar sem confirmação em 1 KB no computador local | Um texto de 2 KB é copiado no computador remoto | Só é enviado com **Enviar cópia**, na janela do computador remoto |
| CA-82 | Uma porta Bluetooth sem aparelho ligado, na qual a escrita nunca termina, antes do adaptador na lista | O usuário clica em **Localizar** | A porta é deixada de lado em até 3 segundos, com um aviso no registro, e o adaptador é encontrado; **Desconectar** durante a consulta a essa porta encerra a busca na hora |
| CA-83 | Computador remoto à esquerda, com dois monitores empilhados, e só o de baixo como monitor de chegada | O ponteiro se aproxima do portal à meia altura, cruza e volta sem subir nem descer | O brilho no computador remoto aparece só no monitor de baixo; o ponteiro surge à meia altura dele e volta à meia altura do monitor principal |
| CA-84 | Programa do computador remoto conectado, com três monitores | A janela **Configurações** é aberta | O editor da posição mostra os três monitores, numerados como no editor dos monitores, e destaca a borda por onde o ponteiro chega |
| CA-85 | Dois monitores locais empilhados e computador remoto à direita, com dois monitores empilhados, todos escolhidos na saída e na chegada | Na janela **Configurações**, o usuário clica no monitor local de baixo e no remoto de cima | Os dois ficam esmaecidos e desmarcados nas escolhas; o monitor remoto de baixo passa a ficar de frente para o local de cima, ligado a ele por uma faixa |
| CA-86 | Tema Automático, com o Windows no modo escuro | O usuário abre as configurações, escolhe Sépia e cancela; depois escolhe Alto contraste e salva | As janelas abrem no tema escuro; Sépia aparece na hora e some ao cancelar; o alto contraste vale em todas as janelas, sem reabrir, e continua ao reabrir a aplicação |
| CA-87 | Envio de arquivos permitido nos dois sentidos, com um arquivo de 500 KB em transferência | O cabo é removido e religado | A transferência continua, e o arquivo chega idêntico; só no fim ele ganha o nome final |
| CA-88 | Recebimento permitido, com `nota.txt` já na pasta | Chega um arquivo com o nome `..\nota.txt` | Ele fica dentro da pasta, como `nota (1).txt`, sem substituir nada |
| CA-89 | Um arquivo em envio, com copiar e colar permitido | Um texto é copiado | O arquivo fica em pausa enquanto o texto é enviado e depois continua sozinho; o mouse continua fluido |
| CA-90 | Envio de arquivos permitido nos dois sentidos | O usuário escolhe uma foto de 1 MB | A aplicação avisa que o envio será lento, com o tamanho e o tempo estimado, e só envia depois da confirmação |
| CA-91 | Programa do computador remoto conectado, cor do brilho vermelha no computador local | Sem a mesma cor nos dois, o usuário escolhe verde para o computador remoto; o ponteiro se aproxima do portal, cruza e se aproxima da borda de retorno; depois, a mesma cor é ligada de novo | O brilho fica vermelho no computador local e verde no remoto, também na volta; com a mesma cor, a cor do computador remoto fica desabilitada na janela, e o brilho fica vermelho nos dois |
| CA-92 | Aplicação nunca executada | O usuário abre **Configurações**, marca **Mostrar opções avançadas**, muda "Afastamento para o portal ficar pronto" para 40 px, desmarca a escolha, salva e abre a janela de novo; depois, a aplicação é reaberta | Marcada, os itens avançados aparecem com a faixa na margem esquerda, e a ajuda deles diz que são avançados; desmarcada, a aba **Avançadas** e os itens avançados das outras abas somem, e o rodapé mostra "Mostrar opções avançadas (alteradas: 1)"; a janela e a aplicação reabrem com a escolha desmarcada, e o afastamento de 40 px continua valendo |
| CA-93 | Opções avançadas à vista | O usuário muda "Distância do ponteiro à borda no retorno" para 40 px, desmarca **Mostrar opções avançadas** e salva | A gravação é recusada com a explicação; as avançadas voltam a aparecer, e a janela mostra a aba **Monitores e portais**, no item que resolve a incompatibilidade |
| CA-94 | Controle local, portais armados | O usuário trava o ponteiro pelo atalho e empurra o ponteiro pelo portal; depois destrava e repete | Travado, não há travessia nem brilho, e o estado mostra "ponteiro travado"; destravado, a travessia acontece |
| CA-95 | Controle no computador remoto, afastado da borda de retorno | O usuário trava o ponteiro, empurra-o contra a borda de retorno; depois destrava e repete | Travado, o controle continua no computador remoto; destravado, ele volta ao computador local |
| CA-96 | Ponteiro travado no computador remoto | O atalho de emergência é usado | O controle volta ao computador local, e o ponteiro fica destravado |
| CA-97 | Controle local, movimento automático ligado com o intervalo fixo de 60 s | O usuário espera um minuto, olhando o computador remoto | O ponteiro remoto faz o pequeno quadrado e volta ao ponto de partida; a Situação conta os segundos até o próximo |
| CA-98 | Controle no computador remoto, movimento automático ligado | O usuário mexe o mouse a cada 30 s por dois minutos e depois para | Nada se move sozinho enquanto ele usa o computador remoto; um intervalo depois de parar, o movimento acontece |
| CA-99 | Controle no computador remoto, ponteiro encostado na borda de retorno, movimento automático ligado | O usuário espera vários intervalos sem tocar em nada | O ponteiro se move e volta, mas o controle continua no computador remoto |
| CA-100 | Controle no computador remoto, movimento automático ligado com o aleatório grande | O usuário espera o movimento começar e mexe o mouse no meio dele | O ponteiro para na hora e passa a seguir o mouse; nada mais se move sozinho até um intervalo inteiro sem uso |
| CA-101 | Janela de configurações, movimento personalizado | O usuário abre **Desenhar...**, aproxima com Ctrl + roda do mouse, desenha uma estrela, muda um número no texto e usa o movimento | A folha mostra os monitores do computador remoto; o texto acompanha a estrela, o desenho acompanha a mudança no texto, e o campo da configuração recebe o texto |

## 10. Riscos a validar primeiro

Estes pontos dependem de equipamentos ou programas externos. Recomenda-se um protótipo de cada um antes da construção completa.

| # | Risco | Como validar |
|---|---|---|
| 1 | Precisão do ponteiro fora do monitor principal do computador remoto | CA-31 e, depois, CA-33 |
| 2 | Arrastar entre monitores do computador remoto | CA-32, com as formas de envio de botões do Anexo A.8 |
| 3 | Entradas geradas por programas | CA-22 e CA-57, com o teclado virtual e um programa de acesso remoto |
| 4 | Teclas multimídia no adaptador | CA-26 e tabela do Anexo A.6 |
| 5 | Canal de dados do adaptador no computador remoto | Teste do canal (RF-132), antes dos CA-43 a CA-52. **Validado** em 09/12/2026, a 115200 (Anexo C) |
| 6 | Canal cifrado no equipamento: as mensagens ganham 19 bytes, e o pedido de posicionamento na chegada passa de 1 para 3 blocos durante o controle | CA-46, CA-49 e CA-60 a CA-63 |
| 7 | Travamento do sentido serial → USB, visto uma vez (Anexo A.9, defeito 2) | Repetir a mudança de velocidade em outra controladora USB. Na dúvida, desligar as duas pontas do cabo após a mudança |

---

## Anexo A: Contrato do adaptador CH9329

Esta é a única parte técnica do documento. Ela descreve o equipamento externo, não a construção da aplicação. Valores em hexadecimal, salvo indicação.

### A.1 Comunicação

Serial com 8 bits de dados, sem paridade, 1 bit de parada e sem controle de fluxo. Cada comando aguarda sua resposta antes do envio do próximo.

A 9600, cada atualização de posição, com sua resposta, ocupa cerca de 21 ms. Isso limita o ponteiro a aproximadamente 48 atualizações por segundo e justifica o RF-41.

A velocidade de 115200 não é suportada quando o adaptador é alimentado com 3,3 V.

### A.2 Formato das mensagens

| Campo | Tamanho | Conteúdo |
|---|---|---|
| Cabeçalho | 2 bytes | `57 AB` |
| Endereço | 1 byte | `00` a `FE` |
| Comando | 1 byte | Ver A.3 |
| Comprimento | 1 byte | Quantidade de bytes de dados, até 64 (decimal) |
| Dados | Variável | Conforme o comando |
| Verificação | 1 byte | Byte menos significativo da soma de todos os anteriores |

### A.3 Comandos

| Comando | Função | Dados enviados |
|---|---|---|
| `01` | Consultar situação | Nenhum |
| `02` | Teclado | 8 bytes: modificadoras, `00` e até 6 teclas |
| `03` | Teclas multimídia | 4 bytes: `02` e 3 bytes de teclas (ver A.6) |
| `04` | Mouse em posição absoluta | 7 bytes: `02`, botões, X (2 bytes), Y (2 bytes), roda |
| `05` | Mouse em deslocamento relativo | 5 bytes: `01`, botões, deslocamento X, deslocamento Y, roda |
| `08` | Ler configuração | Nenhum |
| `09` | Gravar configuração | 50 bytes (decimal, ver A.7) |
| `0F` | Reiniciar o adaptador | Nenhum |
| `06` | Enviar dados pelo canal (seção 4.18) | Até 63 bytes (decimal). Resposta `86` com `00` |

- **Estado completo:** cada mensagem de teclado, multimídia ou mouse informa tudo o que está pressionado naquele momento em seu grupo. Dados de teclas zerados soltam todas.
- **Modificadoras** (bits 0 a 7): Ctrl, Shift, Alt e Windows esquerdos; depois Ctrl, Shift, Alt e Windows direitos.
- **Botões** (bits 0 a 2): esquerdo, direito, central. Não há botões laterais nem roda horizontal documentados, o que justifica as ações equivalentes do RF-39.
- **Posição absoluta:** escala de 0 a 4095 (decimal) em cada eixo, com o byte menos significativo primeiro. Cálculo: `pixel × 4096 ÷ dimensão do monitor`, arredondado para baixo e limitado a 4095. Em monitores com mais de 4096 pixels em um eixo, nem todo pixel é endereçável.
- **Roda e deslocamentos:** de −127 a 127 (decimal), com sinal. Roda positiva rola para cima; Y positivo move para baixo.

### A.4 Respostas

- **Normal:** código do comando somado a `80`. Para teclado, multimídia, mouse, gravação e reinício, traz 1 byte, em que `00` significa sucesso.
- **Erro:** código do comando somado a `C0`, com 1 byte de motivo.
- **Consulta de situação:** 8 bytes. O 1º é a versão. O 2º indica se o computador remoto reconheceu o adaptador (`01` = sim). O 3º traz as luzes do teclado (bits 0 a 2: Num, Caps e Scroll Lock).
- **Leitura de configuração:** 50 bytes (decimal, ver A.7).
- **Dados do canal:** o que o programa do computador remoto envia chega em quadros `87`, sem pedido e sem resposta, inclusive entre um comando e sua resposta.
- **Mensagem sem cabeçalho:** com o mouse em uso, o adaptador pode perder os bytes `57 AB` de um quadro `87`. O que vier até o próximo quadro válido é descartado (RF-73).
- **Situação espontânea:** quando Num, Caps ou Scroll Lock muda no computador remoto, o adaptador envia a situação (`81`) sem que ela seja pedida. Ela não é resposta ao comando em andamento nem indica falha (observado no equipamento; não consta no manual).

| Motivo | Significado |
|---|---|
| `E1` | Tempo esgotado entre bytes |
| `E2` | Cabeçalho incorreto |
| `E3` | Comando incorreto |
| `E4` | Verificação incorreta |
| `E5` | Parâmetro incorreto |
| `E6` | Execução falhou |

### A.5 Códigos das teclas

As teclas usam os códigos padronizados do documento público *USB HID Usage Tables*, página *Keyboard/Keypad*, conforme a **posição física** da tecla. Casos específicos do teclado ABNT2:

| Tecla | Código |
|---|---|
| "/ ?" | `87` |
| Ponto do teclado numérico | `85` |
| Tecla extra ao lado do Shift esquerdo ("\\ \|") | `64` |

### A.6 Teclas multimídia

> Tabela conferida no manual de protocolo serial do fabricante. **A validar** no equipamento (CA-26).

| Bit | 1º byte | 2º byte | 3º byte |
|---|---|---|---|
| 0 | Aumentar volume | E-mail | Reprodutor |
| 1 | Diminuir volume | Pesquisar | Explorador |
| 2 | Mudo | Favoritos | Calculadora |
| 3 | Reproduzir/pausar | Página inicial | Protetor de tela |
| 4 | Próxima faixa | Voltar | Meu computador |
| 5 | Faixa anterior | Avançar | Minimizar |
| 6 | Parar reprodução | Parar navegação | Gravar |
| 7 | Ejetar | Atualizar | Retroceder |

### A.7 Configuração do adaptador

Posições em decimal, contadas a partir de 1:

| Posição | Conteúdo |
|---|---|
| 1 | Modo de funcionamento |
| 2 | Modo de comunicação |
| 3 | Endereço |
| 4 a 7 | Velocidade, com o byte **mais** significativo primeiro (9600 = `00 00 25 80`) |
| 8 a 50 | Demais parâmetros |

- Para mudar a velocidade, a configuração é lida, somente as posições 4 a 7 são alteradas e o conjunto é gravado.
- A mudança vale após o reinício (`0F`) ou o religamento. Até lá, o chip segue na velocidade anterior, embora a leitura já mostre a nova. Depois de religado, o adaptador em uso manteve 115200.
- O manual aceita, na gravação, modos de funcionamento de `00` a `03`, mas o equipamento em uso informa `80` na leitura. Mesmo assim, ele aceitou a gravação com `80` e passou de 9600 para 115200 (08/12/2026).
- Adaptadores novos costumam vir a 9600. O primeiro uso os encontra pela busca (RF-09). Há relatos de adaptadores que retornam a 9600 depois de religados, o que justifica o RF-21.

### A.8 Vários monitores no computador remoto

| Tipo de mensagem | Alcance em um computador remoto com Windows | Precisão |
|---|---|---|
| Posição absoluta (`04`) | Somente o monitor principal | Exata |
| Deslocamento relativo (`05`) | Todos os monitores | Sujeita à velocidade e à aceleração do ponteiro no computador remoto |

O limite da posição absoluta é do próprio Windows. Superá-lo exigiria um driver próprio no computador remoto, o que contraria a seção 1. Por isso, os dois tipos são combinados:

1. **No monitor principal:** posição absoluta.
2. **Ao cruzar para outro monitor:** uma posição absoluta junto à borda em comum, seguida de deslocamentos relativos.
3. **Nos demais monitores:** somente mensagens relativas, inclusive para botões, roda e soltura. Qualquer mensagem absoluta levaria o ponteiro de volta ao principal.
4. **Ao voltar à principal:** posição absoluta, que elimina o erro acumulado.

**Deslocamentos**

- Com a velocidade do ponteiro no valor central e a aceleração desligada, espera-se 1 pixel por unidade.
- Com a aceleração ligada, a relação varia. Em uma medição publicada, pedidos de 10, 50, 100 e 200 unidades moveram 10, 88, 248 e 495 pixels. Deslocamentos pequenos por mensagem são mais previsíveis.
- A opção "Facilitar o movimento do cursor entre telas" pode alterar a posição no outro eixo durante a passagem.

**Botões**

- O computador remoto pode tratar os dois tipos de mensagem como mouses distintos. Um botão deve ser pressionado e solto pelo mesmo tipo, e o estado neutro deve soltar os botões nos tipos que foram usados.
- No envio **automático**, os botões usam mensagens absolutas com um único monitor e relativas com mais de um.
- No envio relativo, todo o movimento com botão pressionado também é relativo, mesmo no monitor principal. A posição é corrigida depois da soltura, no movimento seguinte.
- Com mais de um monitor e alcance restrito ao principal, a opção **absoluto** não permite arrastar entre monitores. A aplicação avisa o usuário.

### A.9 Canal de dados

Medido com um único adaptador e as duas pontas no mesmo computador, com Windows, salvo indicação. O que a aplicação transmite por ele está no Anexo B.

| Sentido | Envio | Recebimento |
|---|---|---|
| Serial → USB | Comando `06` com N bytes. Resposta `86` com `00` | Relatório HID de 64 bytes: N, dados e zeros |
| USB → serial | Relatório HID de 64 bytes: N, dados e zeros | Quadro `87` com N bytes, sem pedido e sem resposta |

- No Windows, os relatórios têm 65 bytes, com o identificador `00` no início, e o acesso usa o driver HID padrão do sistema.
- Dispositivo: VID `1A86`, PID `E129`, interface `MI_03`, página de uso `FFA0`, uso `01`. Segundo o manual, o PID muda conforme o modo.
- **N de até 63** (decimal). O chip não valida esse valor: com 79, ele enviou restos da própria memória.

**Desempenho**

| Medida | 9600 | 115200 |
|---|---|---|
| Serial → USB, 63 bytes | 778 B/s, 72 ms | 7.394 B/s, 7 ms |
| USB → serial, 63 bytes | 828 B/s, 76 ms | 6.259 B/s, 10 ms |
| USB → serial, 63 bytes, sem esperar | 861 B/s | 8.676 B/s |
| Dois sentidos juntos, em cada um | 758 B/s | 6.130 B/s |
| 8 bytes, serial → USB e USB → serial | 15 e 18 ms | 2 e 5 ms |
| Mouse relativo | 50/s (calculado) | 315/s |
| Mouse absoluto | 48/s | 296/s |
| Teclado | 45/s (calculado) | 291/s |

Mouse no ritmo máximo junto com o canal, a 115200:

| Dados | Movimentos por segundo | Intervalo, 99% até | Canal |
|---|---|---|---|
| Nenhum | 315 | 3,4 ms | – |
| Recebendo 8 B sem parar | 238 | 5,8 ms | 2.875 B/s |
| Recebendo 63 B sem parar | 127 | 8,9 ms | 7.980 B/s |
| Enviando 16 B a cada 5 movimentos | 249 | 7,6 ms | 797 B/s |
| Enviando 63 B a cada 10 movimentos | 248 | 11,7 ms | 1.561 B/s |
| 63 B nos dois sentidos, com teclas e cliques | 98 | 47,9 ms | 591 B/s enviando, 7.957 B/s recebendo |

Nenhum dos 12.600 eventos de mouse e 500 de teclado dos testes combinados se perdeu. A 115200, com o mouse parado, um texto chega a cerca de 6 KB/s, e com o mouse em uso o envio ao computador remoto fica de 5 a 9 vezes mais lento (RF-136). As estimativas de tempo da aplicação usam 7 KB/s, a vazão medida no sentido serial → USB (RF-159). A vazão de um arquivo, com a aplicação, está na tabela abaixo.

**Vazão de um arquivo na aplicação**

Medida em 12/12/2026, a 115200, com os testes em laço (Anexo C.8): um arquivo de 128 KB pouco compressível em cada sentido, com o controle local e o mouse parado. As rodadas de reenvio são as do sentido local → remoto, cada uma depois de 200 ms sem confirmação.

| Forma de envio | Local → remoto | Remoto → local |
|---|---|---|
| Anterior: um bloco por vez, com a espera do laço (cerca de 2,6 ms) depois de cada resposta; 4 fragmentos sem confirmação; uma confirmação por fragmento | 4,6 KB/s | 4,0 KB/s |
| Dois blocos a caminho, sem esperar a resposta, e 8 fragmentos | 1,4 KB/s, com 360 rodadas de reenvio | 7,0 KB/s |
| Um bloco por vez, logo depois da resposta, e 8 fragmentos | 4,3 KB/s, com 40 rodadas | 6,8 KB/s |
| O mesmo, com as confirmações acumuladas (Anexo B), **em uso** | 5,5 a 6,0 KB/s, com 8 rodadas | 7,3 KB/s |
| Dois blocos a caminho, com as confirmações acumuladas | 5,5 KB/s, com 42 rodadas | 7,4 KB/s |

Com dois blocos a caminho, cada bloco leva cerca de 5,6 ms, perto do tempo no fio, mas o adaptador perde cinco vezes mais blocos (item 4 abaixo), e o reenvio anula o ganho. Com um arquivo a caminho durante o controle, 99% dos intervalos entre movimentos ficaram em 10,1 ms, contra 10,6 ms na forma anterior.

**Defeitos observados**

1. **Mensagem sem cabeçalho.** No sentido USB → serial, com o mouse em uso, 4 de 6.014 mensagens de 8 bytes se perderam. Nas três gravadas em detalhe, faltavam os bytes `57 AB`, logo após a confirmação de um movimento, e o quadro terminava com 2 bytes do anterior. Não ocorreu em 5.366 mensagens de 63 bytes, o que não garante que não possa ocorrer. Justifica o RF-116, o RF-121 e o descarte descrito no A.4.
2. **Travamento do sentido serial → USB.** Ocorreu uma vez, depois de mudar para 115200 e reiniciar o chip por comando (`0F`). O chip confirmava os envios, mas nada chegava ao USB. Após religar o cabo, 7.400 de 7.400 mensagens passaram. A causa não foi determinada; a suspeita é a controladora USB usada no teste ou o próprio reinício por comando, que a aplicação também usa no RF-19 (seção 10, risco 7).

3. **Perda de blocos com os dois sentidos em uso.** Medido em 12/12/2026, a 115200, com os testes em laço (Anexo C.8). Sozinho, o sentido serial → USB não perdeu nenhum de 2.000 blocos, de 16 e 63 bytes, com e sem pausa. Com o computador remoto enviando um bloco de 16 bytes a cada 8 ms, como as posições durante o controle, perderam-se de 10% a 29% dos blocos serial → USB e até 15% dos USB → serial; a cada 30 ms, de 0,5% a 10% e até 17%. O adaptador confirma o envio (`86`) do bloco perdido. A sequência confiável (RF-116) os recupera, com o atraso do reenvio: 40 ms durante o controle e 200 ms fora dele. As confirmações de cada fragmento também ocupam o sentido USB → serial: acumulá-las fora do controle (Anexo B) reduziu as rodadas de reenvio de um arquivo de 40 para 8.
4. **Perda de blocos enviados sem esperar a resposta.** Medido em 12/12/2026, a 115200, com os testes em laço. Com um bloco do canal (`06`) enviado antes da resposta do anterior, o adaptador responde `86` aos dois, mas perde cerca de cinco vezes mais blocos serial → USB do que com um bloco por vez. Por isso, a aplicação só envia um bloco depois da resposta do anterior, logo em seguida, sem outra espera.

**Ainda não testado:** outros adaptadores, Linux, teclas multimídia a 115200 e uso por horas.

## Anexo B: Canal com o programa do computador remoto

Formato próprio da aplicação, versão `02`, carregado nos dados do comando `06` e dos quadros `87` (Anexo A). No computador remoto, cada bloco é um relatório HID de 64 bytes (65 no Windows, com o identificador `00` no início) com o tamanho N no primeiro byte, na interface `MI_03` do adaptador (VID `1A86`, página de uso `FFA0`). Valores em hexadecimal, salvo indicação; números de mais de um byte com o mais significativo primeiro.

### B.1 Bloco

| Campo | Tamanho | Conteúdo |
|---|---|---|
| Marca | 1 byte | `4B` |
| Tipo e indicações | 1 byte | Tipo nos 4 bits altos: `1` apresentação, `3` dados, `4` confirmação aberta, `5` dados de menor prioridade, `6` confirmação aberta deles, `7` posição, `8` confirmação com marca, `9` confirmação com marca dos de menor prioridade, `A` dados dos arquivos, `B` confirmação com marca deles. O `2`, avulsa aberta da versão `01`, não é mais aceito. Nos dados: bit 0, último fragmento; bit 1, mensagem cancelada. Na posição: bit 0, posição disponível; bit 1, brilho na borda no lugar da posição |
| Corpo | Variável | Conforme o tipo |
| Verificação | 2 bytes | CRC-16 CCITT (polinômio `1021`, início `FFFF`) dos campos anteriores |

- **Apresentação**, a cada 0,5 s, aberta: versão (`02`), papel (`01` local, `02` remoto), sessão própria (4 bytes, aleatória a cada execução), última sessão recebida da outra ponta (4 bytes) e recursos (bit 0 monitores, bit 1 posição, bit 2 área de transferência, bit 3 brilho na borda, bit 4 brilho de retorno calculado pelo computador remoto, bit 5 limite de copiar e colar informado pelo computador local, bit 6 monitores de chegada, bit 7 envio de arquivos). As pontas se reconhecem quando cada uma devolve a sessão da outra, e então começa a troca de chaves (B.3); uma sessão nova da outra ponta reinicia o canal.
- **Dados**: número do fragmento (1 byte) e parte de uma mensagem. Até 8 fragmentos sem confirmação; sem confirmação em 200 ms, ou em 40 ms durante o controle (RF-116), o envio recomeça do primeiro não confirmado.
- **Confirmação**: número do próximo fragmento esperado. Fora do controle, a dos dados de menor prioridade e a dos arquivos são acumuladas: vão a cada 4 fragmentos recebidos em ordem, no fim de uma mensagem ou 30 ms depois do primeiro fragmento ainda não confirmado, pois cada confirmação ocupa o outro sentido do adaptador (Anexo A.9, item 3). Durante o controle, e sempre na sequência dos dados, vão a cada fragmento. Aberta (`4` e `6`) só durante a troca de chaves; depois, com marca (`8` e `9`), e as abertas são recusadas.
- **Dados de menor prioridade** (`5` e `6`): igual aos dados, em uma sequência própria, que só usa o canal quando nada mais tem a enviar (RF-135). Um fragmento com o bit 1 cancela a mensagem em andamento: a outra ponta descarta o que já recebeu dela.
- **Arquivos** (`A` e `B`): igual aos dados de menor prioridade, em outra sequência, que só usa o canal quando a deles não tem nada a enviar nem a confirmar (RF-162). A sequência só é usada com a conexão estabelecida, e a confirmação vai sempre com marca.
- **Posição** (`7`): número de envio (1 byte), a posição cifrada em 7 bytes (X e Y com 3 bytes cada e o último pedido atendido) e a marca de 4 bytes, sem reenvio: 16 bytes no total. Com o bit 1, o mesmo bloco leva o ponto do brilho na borda (B.2, `09`): X e Y com 3 bytes cada e a intensidade.
- **Com marca curta** (`7`, `8`, `9` e `B`): o número de envio tem só os 8 bits mais baixos; a ponta completa o número a partir do último aceito. Conteúdo cifrado com ChaCha20 e marca de HMAC-SHA256 cortada em 4 bytes, que cobre também a marca do bloco, o tipo, as indicações e o número (RF-145).

### B.2 Mensagens

| Tipo | Mensagem | Sentido | Envio | Conteúdo |
|---|---|---|---|---|
| `01` | Controle | Local → remoto | Confiável | Controle em uso, posições desejadas e tamanho máximo dos blocos |
| `02` | Posicionar | Local → remoto | Confiável | Identificador do pedido, X e Y |
| `03` | Monitores | Remoto → local | Confiável | Até 16 monitores: posição, tamanho, escala, principal, nome e identificação |
| `04` | Configurações | Remoto → local | Confiável | Sistema, velocidade do ponteiro (1 a 20), aceleração, "Facilitar o movimento do cursor entre telas", sessão bloqueada, posicionamento exato no conjunto dos monitores (RF-105) |
| `05` | Posição | Remoto → local | Bloco `7` | X, Y, último pedido de posicionamento atendido e se a posição está disponível |
| `06` | Área de transferência: permissões | Nos dois | Confiável | Se este computador permite enviar e receber. O computador local informa o que permite; o computador remoto, o que passou a valer: o contrário do que o local permite, já que envia o que ele recebe e recebe o que ele envia. Um programa do computador remoto anterior informa a própria escolha (RF-134 e RF-154). Do computador local, se os dois lados suportarem (RF-112), segue em 2 bytes o limite para enviar sem confirmação, de 1 a 4.096 KB (RF-136) |
| `07` | Área de transferência: texto | Nos dois | Menor prioridade | Texto em UTF-8 válido, até 4 MB (RF-135 e RF-136) |
| `08` | Brilho: borda e cor | Local → remoto | Confiável | Borda do computador remoto voltada para o computador local (`00` esquerda, `01` direita, `02` acima, `03` abaixo), cor em 3 bytes, concentração, de 0 a 100, e espessura, de 2 a 200 pixels (RF-150 e RF-152). Se os dois lados suportarem os monitores de chegada (RF-112), seguem 2 bytes com eles, um bit por monitor, na ordem da mensagem `03`, de 1 a `FFFF`; sem eles, todos (RF-155) |
| `09` | Brilho: ponto | Local → remoto | Bloco `7`, com o bit 1 | X, Y e intensidade, de 1 a 255; 0 apaga (RF-150) |
| `0B` | Arquivos: permissões | Nos dois | Confiável | Se este computador envia e recebe arquivos. O computador local informa os sentidos que permite: envia o que vai para o remoto e recebe o que vem dele, seguidos em 2 bytes do limite de confirmação, de 1 a 4.096 KB (RF-159). O computador remoto informa o que passou a valer, o contrário: envia o que o local recebe e recebe o que o local envia (RF-158) |
| `0C` | Arquivo: oferta | De quem envia | Confiável | Identificação da transferência (8 bytes, aleatória), tamanho (4 bytes, até 64 MB), SHA-256 do conteúdo (32 bytes) e nome em UTF-8 válido, até 255 bytes, sem caracteres de controle e de formatação e sem `<` (RF-139). Repetida a cada conexão até o fim, para continuar de onde parou (RF-161) |
| `0D` | Arquivo: resposta | De quem recebe | Confiável | Identificação, situação (`00` aceito, `01` recebido e conferido, `02` recebimento não permitido, `03` grande demais, `04` outra transferência em andamento, `05` não gravado ou não conferido, `06` cancelado) e, se aceito, a partir de que byte enviar (4 bytes) |
| `0E` | Arquivo: parte | De quem envia | Arquivos | Identificação, posição no arquivo (4 bytes) e de 1 a 16.384 bytes do conteúdo (RF-161) |
| `0F` | Arquivo: cancelamento | De quem envia | Confiável | Identificação. Quem recebe apaga o arquivo temporário |
| `0A` | Brilho de retorno | Local → remoto | Confiável | Durante o controle, distância do brilho em 2 bytes, de 1 a 1.000 pixels: o computador remoto acende o brilho da borda de retorno a partir do próprio ponteiro; 0 deixa de acender (RF-152) |

Mensagens de até 4.096 bytes (decimal), exceto o texto (`07`), de até 4 MB (4.194.304 bytes), e a parte de arquivo (`0E`), de até 16.416 bytes, antes da compressão. As mensagens `0B` a `0F` só são usadas se os dois lados suportarem o envio de arquivos (RF-112). Valores fora dos limites e textos longos tornam a mensagem inválida, e ela é descartada (RF-121). Dos textos, exceto o da área de transferência, são retirados os caracteres de controle e de formatação e o `<` (RF-139). Durante o controle, a posição é enviada a cada mudança, no máximo a cada 8 ms, e ao menos a cada 100 ms; fora dele, só as mudanças, no máximo a cada 100 ms. O ponto do brilho vai a cada mudança e é repetido a cada 100 ms enquanto o brilho está aceso; o pedido para apagar vai quatro vezes. As mensagens `08` e `09` só são usadas se os dois lados suportarem o brilho (RF-112), e a `0A`, se suportarem o brilho de retorno calculado pelo computador remoto. Enquanto ela vale, o ponto do brilho não é enviado, e o computador remoto desconsidera os pontos recebidos; ela deixa de valer com o fim do controle, a perda do canal ou o valor 0.

### B.3 Troca de chaves e cifra

Cada ponta tem uma identidade X25519 (RF-143) e cria um par temporário a cada conexão. A troca vai pela sequência dos dados, ainda sem cifra:

1. O computador remoto envia `43` (`C`) e o SHA-256 da sua identidade e da sua chave temporária: o compromisso.
2. O computador local, ao receber o compromisso, envia `4B` (`K`), a sua identidade e a sua chave temporária (32 bytes cada).
3. O computador remoto responde com `4B`, a sua identidade e a sua chave temporária. O computador local confere o compromisso.
4. As duas pontas fazem três acordos X25519: entre as temporárias e entre cada temporária e a identidade do outro lado. Com eles, e com as sessões, identidades e chaves temporárias das duas pontas, o HKDF-SHA256 dá uma chave de cifra e uma de marca por sentido e o código de 6 dígitos (RF-142).
5. Cada ponta, quando confia na identidade da outra, pareada antes ou confirmada pelo usuário, envia a confirmação cifrada. A conexão começa ao receber a da outra ponta.

Depois disso, cada mensagem da sequência dos dados, da de menor prioridade e da dos arquivos vai como número de envio (2 bytes, os 16 bits mais baixos), seguido do conteúdo cifrado com ChaCha20-Poly1305 e da marca de 16 bytes. O conteúdo é um byte de tipo (`00` confirmação da troca, `01` mensagem, `02` mensagem comprimida com Deflate) e a mensagem do B.2. O nonce reúne a sequência e o número de envio, que nunca se repete com a mesma chave; um número menor ou igual ao último aceito é recusado.

## Anexo C: Validação com o computador remoto

Roteiros e resultados da validação da seção 4.18 no equipamento: o adaptador ligado aos dois computadores, com Windows, e o mesmo `kvm.jar` nos dois. Os resultados abaixo foram obtidos com a versão `01` do canal, sem cifra; a versão `02` (RF-141 a RF-145) ainda não foi validada no equipamento (seção 10, risco 6). Com ela, a primeira conexão pede o pareamento nos dois computadores (RF-142).

### C.1 Teste do canal (RF-132)

1. No Gerenciador de Dispositivos do computador remoto, confirmar um dispositivo com `VID_1A86&PID_E129&MI_03`.
2. Fechar a Ponte no computador local.
3. Executar `java -jar kvm.jar --teste-canal` nos dois computadores; no computador remoto, uma vez antes com `--papel=remoto`.
4. Trocar mensagens nos dois sentidos, na velocidade em uso. Iniciar primeiro no computador remoto.

**Resultado** em 09/12/2026, a 115200, por 20 s, com o mouse parado. O teste foi iniciado cerca de 3 s antes no computador local.

| Sentido | Resultado |
|---|---|
| Computador local → remoto | 200 mensagens confirmadas pelo adaptador. 169 devolvidas pelo computador remoto: as 31 restantes foram enviadas antes de o teste começar nele |
| Computador remoto → local | 180 recebidas, nenhuma faltando e nenhuma repetida. As últimas chegaram depois do fim da escuta no computador local |
| Integridade | Nenhuma mensagem inválida e nenhum byte descartado pelo leitor |

- O canal funciona nos dois sentidos com o computador remoto, com mensagens de 8 e 63 bytes.
- 9600 não foi testado com o computador remoto, e o teste não é necessário: a velocidade só afeta o trecho serial, já medido a 9600 no Anexo A.9, e o computador remoto usa o USB do mesmo modo nas duas. Mudar a velocidade só para testar exigiria a gravação e o reinício do adaptador, ligados ao defeito 2 do Anexo A.9.

### C.2 Papel de computador remoto e canal (CA-43 a CA-46)

Preparação: o adaptador a 115200 e, no computador remoto, a aplicação aberta uma vez com `--papel=remoto`. O papel fica memorizado.

| Critério | Como fazer | Esperado |
|---|---|---|
| CA-43 | Com o programa do computador remoto fechado, usar a Ponte normalmente: ir e voltar pelo portal, digitar, clicar, rolar, travar e destravar o ponteiro | Tudo como antes. Em Situação, o programa remoto aparece como ausente |
| Reconhecimento (RF-112) | Abrir o programa do computador remoto com a Ponte já aberta; depois, o contrário; depois, reabrir cada lado com o outro em execução | Em até 3 s, a Situação mostra "Conectado", com sistema e monitores, nas duas janelas |
| CA-44 | Com o controle no computador remoto e o programa conectado, encerrar o `java`/`javaw` do computador remoto pelo Gerenciador de Tarefas, sem parar de mover o mouse | O controle continua. Em até 3 s, o registro informa que o programa deixou de responder. Ao reabri-lo, ele volta a conectar |
| CA-45 | Coberto pela simulação com perdas e corrupção (`EndpointTest`). No equipamento, basta observar o uso dos demais critérios | Nenhum aviso de dados inválidos, e a conexão mantida |
| CA-46 | Com o programa conectado, mover o mouse sem parar no computador remoto por cerca de 30 s, de preferência um mouse de 1000 Hz, e voltar. Repetir com o programa fechado, para comparar | A linha "Movimentos enviados" do registro (RF-133) mostra 99% até menos de 10 ms |

**Resultado** em 09/12/2026, a 115200: CA-43 a CA-46 atendidos, segundo o usuário. Os valores medidos (RF-133) não foram registrados.

### C.3 Monitores do computador remoto (CA-47 e CA-48)

**Resultado** em 09/12/2026: CA-47 e CA-48 atendidos, segundo o usuário.

### C.4 Posição real (CA-49 a CA-52)

**Resultado** em 09/12/2026, a 115200, com dois monitores no computador remoto: chegada no monitor voltado para o portal (RF-127), CA-49 a CA-52 e reposicionamento atendidos, segundo o usuário.

### C.5 Copiar e colar (CA-53 a CA-56, CA-80 e CA-81)

Preparação: o programa do computador remoto conectado. No computador local, em **Configurações → Programa remoto**, ligar "Copiar e colar do computador local para o remoto" e "Copiar e colar do computador remoto para o local". O computador remoto segue essa escolha e não tem a sua (RF-154). A linha "Área de transferência" mostra, nas duas janelas, os sentidos em vigor.

| Critério | Como fazer | Esperado |
|---|---|---|
| CA-53 | Com os dois sentidos ligados, copiar no Bloco de Notas de um computador um texto com acentos, emojis e várias linhas, e colar no outro. Repetir no sentido contrário | Texto idêntico. O registro mostra só o tamanho |
| CA-54 | Deixar ligado só "do computador local para o remoto" e copiar um texto no computador remoto | Nada chega. A Situação mostra "Ativa: só envia" no computador local e "Ativa: só recebe" no remoto |
| CA-80 | Deixar ligado só "do computador remoto para o local" e copiar um texto no computador remoto | O texto chega. A janela do computador remoto mostra "Ativa: só envia" e não oferece escolha |
| CA-81 | No computador local, mudar "Avisar e pedir confirmação acima de" para 1 KB e copiar no computador remoto um texto de cerca de 2 KB | A janela do computador remoto pede **Enviar cópia**, e o texto só chega depois dele |
| CA-55 | Copiar um texto de cerca de 200 KB | Só é enviado com **Enviar cópia**. A Situação mostra o progresso, e **Cancelar cópia** interrompe o envio sem nada chegar |
| CA-56 | Copiar uma senha de um gerenciador de senhas, como o KeePass ou o 1Password | Nada é enviado, e o registro informa que o conteúdo é confidencial |
| Fluidez (RF-135) | Copiar um texto de cerca de 50 KB e passar logo ao computador remoto, movendo o mouse sem parar | O ponteiro não perde fluidez: a linha "Movimentos enviados" continua abaixo de 10 ms |

**Resultado** em 10/12/2026: CA-53 a CA-56 e a fluidez com texto em envio atendidos, segundo o usuário. A gravação na área de transferência foi conferida nos dois computadores. Esses resultados são anteriores à escolha dos sentidos somente no computador local (RF-154), que ainda não foi validada no equipamento, assim como o CA-80 e o CA-81.

### C.6 Brilho na borda (CA-70 a CA-73, CA-78, CA-79 e CA-91)

Preparação: o programa do computador remoto conectado, em qualquer velocidade. Conferir também com o computador remoto em outro lado e com vários monitores.

| Critério | Como fazer | Esperado |
|---|---|---|
| CA-70 a CA-73, CA-78, CA-79 e CA-91 | Conforme a seção 9 | Conforme a seção 9 |

**Resultado:** ainda não testado com o computador remoto. No computador local, a janela do brilho foi conferida sozinha, sem o adaptador: aparece acima de um navegador, mais forte no ponto pedido, e o ponto da borda continua pertencendo à janela de baixo.

### C.7 Ida e volta pelos portais (CA-74 a CA-77)

Preparação: o registro aberto, para ler as linhas de cada troca de controle (RF-153). Conferir com um monitor e com vários monitores no computador remoto, com e sem o programa do computador remoto.

| Critério | Como fazer | Esperado |
|---|---|---|
| CA-74 a CA-77 | Conforme a seção 9 | Conforme a seção 9 |
| CA-34 e CA-38 | Conforme a seção 9 | Conforme a seção 9 |

**Resultado:** ainda não testado com o computador remoto.

### C.8 Testes em laço

Com as duas pontas do cabo no mesmo computador, os testes `LoopbackAcceptance` usam o adaptador real nos dois papéis: as regras, a conexão e o canal do computador local pela porta serial, e o programa do computador remoto pelo HID do adaptador. Só o que o usuário faria no computador local é simulado. O computador remoto tem monitores virtuais, e o ponteiro dele só anda com o que o adaptador de fato gerou, visto pelo Raw Input: posição absoluta no monitor principal e 1 pixel por unidade de deslocamento.

Preparação: a Ponte fechada e as duas pontas do cabo no mesmo computador. Execução: `./mvnw test -Dtest=LoopbackAcceptance -Dkvm.laco=true`, que não roda no commit nem no CI.

- **Proteção:** antes de qualquer envio, os testes conferem a resposta do adaptador, o USB reconhecido e o canal. Uma janela cobre os monitores, e ganchos de teclado e mouse retêm toda entrada enquanto os testes rodam. **Esc** cancela; os testes também param se os ganchos deixarem de responder, se a janela perder o primeiro plano ou depois de 15 minutos. Todo quadro passa por um filtro que recusa gravação de configuração, reinício, teclas multimídia, a tecla Windows, Ctrl+Alt+Del, Esc, Print Screen e Alt com Tab, F4 ou espaço. No fim, ou no cancelamento, o adaptador é levado ao estado neutro antes de o teclado e o mouse serem devolvidos.
- **Cobertura:** consulta de situação e luzes (CA-01, A.4); deslocamentos e posição absoluta (A.3 e A.8); todas as teclas da tabela, exceto as reservadas (CA-06, A.5); atalhos com modificadoras (CA-07); travessia e retorno pelos quatro lados (CA-03, CA-18); botões e roda (CA-06); movimento longo (CA-15); segundo monitor (CA-31); emergência (CA-11); remoção e religação do cabo serial, simuladas na porta (CA-12, CA-13); encerramento (CA-16); travas e situação espontânea (CA-39, CA-40); pareamento e monitores (CA-60, CA-47); posição real (CA-34, CA-50, CA-77); brilho (CA-70, CA-73); copiar e colar (CA-53, CA-55, CA-56); intervalos entre movimentos com o canal (CA-46); arquivos nos dois sentidos, com a vazão de cada um e os intervalos entre movimentos com um arquivo a caminho (RF-161, CA-89).
- **Fora do alcance:** o que depende do Windows do computador remoto (aceleração, "Facilitar o movimento do cursor entre telas", tela de bloqueio, Ctrl+Alt+Del) e a captura do computador local (`WindowsInput`), substituída pela simulação.

**Resultado** em 12/12/2026, a 115200, com a versão `02` do canal: 18 dos 19 testes passaram, em cerca de 50 s com a compilação. Nenhum quadro foi recusado pelo filtro. Depois das correções abaixo, os 19 passaram em seis de sete rodadas completas. Na outra, a volta ao computador local não aconteceu no fim do teste da posição real (CA-50), e o registro não mostrou a causa; não se repetiu em 45 execuções desse teste e em mais quatro rodadas completas.

| Critério | Resultado |
|---|---|
| CA-46 | Não atendido por pouco: 99% dos intervalos até 10,1 a 10,4 ms, com o maior entre 12 e 25 ms, em seis medições de 6 s, com o movimento perto da borda de retorno. Sem o canal, 6,5 ms, com o maior em 7,0 ms. A causa principal é o ponto do brilho (RF-152): com o ponteiro perto da borda, ele muda a cada movimento e usa toda vaga do canal (RF-118), cerca de 14 blocos por segundo, cada um com 4 ms em média, somados ao intervalo em que caem. Sem o brilho, 8,3 ms. As posições do computador remoto, a cada 8 ms, também alongam a resposta dos movimentos em que chegam, de 3,2 para cerca de 5,7 ms; com elas a cada 16 ms e sem o brilho, 7,3 ms. **Corrigido:** com o brilho da borda de retorno calculado pelo computador remoto (RF-152), 99% até 8,6 a 9,2 ms, com o maior entre 12 e 13,4 ms, em cinco medições |
| CA-77, intermitente | Em cerca de 1 de 8 idas, o pedido de posicionamento chegou depois do prazo de 300 ms (RF-130), e o clique foi ao ponto anterior. Duas causas: a perda de blocos do Anexo A.9, item 3, que atrasa o pedido em 200 ms por reenvio; e um bloco de até 63 bytes enviado antes do controle e perdido, cujo reenvio esperava o fim do controle e parava tudo o que vinha depois, até o fim do controle. **Corrigidos** os dois: o bloco maior é reenviado como está (RF-119), e o reenvio leva 40 ms durante o controle (RF-116). Depois disso, o posicionamento chegou a tempo em 45 de 45 execuções do teste |
| Demais | Atendidos |

### C.9 Envio de arquivos (CA-87 a CA-90)

Preparação: o programa do computador remoto conectado. No computador local, em **Configurações → Programa remoto**, ligar "Enviar arquivos do computador local para o remoto" e "Enviar arquivos do computador remoto para o local". A área **Transferências** mostra, nas duas janelas, os sentidos em vigor.

| Critério | Como fazer | Esperado |
|---|---|---|
| CA-87 | Enviar um arquivo de cerca de 500 KB, pouco compressível, e, no meio do envio, remover e religar o cabo USB do computador remoto | A barra para e a situação informa que continua quando o canal voltar; depois, o envio continua de onde parou, e o arquivo recebido é idêntico ao original (conferir com `certutil -hashfile <arquivo> SHA256` nos dois). Antes do fim, a pasta só tem o `~ponte-....parcial` |
| CA-88 | Na pasta do computador remoto, criar `nota.txt`; enviar do computador local outro `nota.txt` | Chega como `nota (1).txt`, sem alterar o original. Um nome com `..\` é coberto pelos testes (`FileTransferTest`, `FileNamesTest`) |
| CA-89 | Durante o envio de um arquivo grande, copiar um texto, com copiar e colar permitido, e mover o mouse no computador remoto | A situação do arquivo mostra a pausa pela área de transferência; o texto chega, e o arquivo continua sozinho. A linha "Movimentos enviados" continua abaixo de 10 ms |
| CA-90 | Enviar uma foto de cerca de 1 MB | Antes de começar, a aplicação avisa que o envio será lento, com o tamanho e o tempo estimado, e só envia depois de **Sim** |
| Cancelar | Durante um envio, usar **Cancelar arquivo** em um computador; repetir no outro | O envio para nos dois, e o arquivo temporário é apagado |

**Resultado** em 13/12/2026: CA-87 a CA-90 e o cancelamento atendidos, segundo o usuário. Antes, os critérios foram conferidos pela simulação do canal, com perdas e quedas (`FileTransferTest` e `EndpointFileTest`). Nos testes em laço (Anexo C.8), em 12/12/2026, um arquivo de 128 KB chegou idêntico nos dois sentidos, com a vazão do Anexo A.9. O CA-89 não foi atendido por pouco: com um arquivo a caminho durante o controle, 99% dos intervalos entre movimentos ficaram em 10,1 ms.

### C.10 Trava e movimento automático (CA-94 a CA-101)

Preparação: a Ponte conectada, com ou sem o programa do computador remoto. Para o movimento automático, em **Configurações → Movimento automático**, um intervalo curto, como o fixo de 5 s, facilita a conferência.

| Critério | Como fazer | Esperado |
|---|---|---|
| CA-94 a CA-96 | Seguir a seção 9, com e sem o programa do computador remoto (este com a posição real) | Como na seção 9 |
| CA-97 | Com cada movimento predefinido e com um personalizado desenhado, observar o ponteiro remoto em repouso no monitor principal e num secundário | Ele se move e volta ao ponto de partida; no secundário, a posição pode variar pouco, pelo limite da estimativa (RF-99) |
| CA-98 e CA-99 | Seguir a seção 9 | Como na seção 9 |
| CA-100 | Com o intervalo fixo de 5 s e o aleatório grande, ir ao computador remoto, esperar o movimento começar e mexer o mouse | Como na seção 9 |
| CA-101 | Seguir a seção 9, com e sem o programa do computador remoto, e repetir com o tema escuro | Como na seção 9; com o programa, a folha mostra os monitores informados por ele |
| Bandeja | Ligar e desligar pelo menu do ícone da bandeja e, com "Ligar ao iniciar a aplicação", reabrir a aplicação | O botão da janela e o menu acompanham; ao reabrir, ele já está ligado |

**Resultado:** ainda não conferido no equipamento. Os critérios são cobertos pela simulação (`ControllerLockTest`, `ControllerJiggleTest`, `JigglerTest`, `JigglePatternTest` e `JigglePadTest`).
