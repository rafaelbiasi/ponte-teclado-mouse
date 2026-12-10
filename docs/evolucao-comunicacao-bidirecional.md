# Evolução: Comunicação Bidirecional com o Computador Remoto

| | |
|---|---|
| **Situação** | Etapas 0 a 3 e 5 concluídas e validadas com o computador remoto (Anexos A.6 a A.10). Etapa 4 adiada, a pedido. Etapas 6 e 7 propostas |
| **Data** | 07/12/2026 |
| **Base** | [Especificação funcional](especificacao-funcional.md), que continua valendo até cada etapa ser implementada |

## 1. Visão geral

O adaptador CH9329 tem um canal de dados livre nos dois sentidos, além do teclado e do mouse. Com a aplicação também em execução no computador remoto, os dois lados podem conversar por esse canal, **pelo mesmo cabo**.

O objetivo é aproximar a experiência da de programas como o Synergy: telas reconhecidas automaticamente, ponteiro preciso e, se o usuário quiser, copiar e colar entre os dois computadores.

```
 Computador local ──(serial)──► Adaptador ──(USB)──► Computador remoto
   aplicação      ◄── canal de dados, nos dois sentidos ──►  aplicação, opcional
```

### 1.1 Objetivos

1. O computador remoto informa suas telas e configurações, no lugar do preenchimento manual.
2. O ponteiro usa movimento relativo e a **posição real** informada pelo computador remoto, para que várias telas e os portais funcionem de forma natural.
3. Comodidades opcionais: copiar e colar entre os computadores e enviar arquivos pequenos, como um documento ou uma imagem.
4. Controle pela **janela de vídeo**: quando a janela que mostra a tela do computador remoto, como a do ffplay, estiver ativa, teclado e mouse atuam nele, como em um VNC.

### 1.2 Princípios

Valem os da seção 1.1 da especificação, na mesma ordem, e mais estes:

1. **O programa no computador remoto é opcional.** Sem ele, tudo funciona como hoje.
2. **O canal nunca atrapalha o controle.** Teclado e mouse têm prioridade, e nenhum movimento espera por uma resposta do computador remoto.
3. **Perder o canal não é falha.** A aplicação volta ao modo atual, sem interromper o controle.
4. **O canal transporta dados, nunca comandos.** Qualquer programa do computador remoto pode usá-lo, então nada recebido é executado.
5. **Compartilhar é uma escolha do usuário.** Copiar e colar e enviar arquivos vêm desligados, precisam ser permitidos nos dois computadores e seguem as regras de uso de cada um.

### 1.3 Ambientes do computador remoto

| Sistema | Situação |
|---|---|
| Windows | Primeiro alvo |
| Linux (Ubuntu ou derivado do Debian) | Suporte posterior, com limites (seção 5) |

O computador local continua sendo Windows de 64 bits.

### 1.4 Termos

| Termo | Significado |
|---|---|
| **Canal** | Comunicação de dados pelo HID personalizado do adaptador |
| **Programa do computador remoto** | Esta mesma aplicação, executada no computador remoto com outro papel |
| **Posição real** | Posição do ponteiro informada pelo sistema do computador remoto |
| **Janela de vídeo** | Janela local que mostra a tela do computador remoto, como a do ffplay com uma placa de captura HDMI |

## 2. Viabilidade

| Uso | Viável? | Condição |
|---|---|---|
| Telas e configurações | Sim | Poucos bytes |
| Posição real do ponteiro | Sim | 115200 |
| Copiar e colar texto | Sim | 10 KB em cerca de 2 s |
| Imagens e arquivos pequenos | Com limite | Cerca de 7 KB/s |
| Janela de vídeo, computador remoto com uma só tela | Sim | **Não exige** o programa do computador remoto |
| Janela de vídeo, computador remoto com várias telas | Sim | Telas e posição real |

Copiar e colar e enviar arquivos **não** são pré-requisitos da janela de vídeo.

**Tempo estimado para arquivos a 115200, com o mouse parado**

| 100 KB | 1 MB | 10 MB |
|---|---|---|
| 15 s | 2 a 3 min | 25 min |

Com o mouse em uso, o envio ao computador remoto fica de 5 a 9 vezes mais lento. 115200 é o limite do CH9329. A variante CH9329F aceita velocidades maiores, mas não foi testada.

## 3. Requisitos propostos

Os códigos `EV` são provisórios. Ao implementar, cada requisito entra na especificação com o próximo `RF` livre.

### 3.1 Programa do computador remoto

- **EV-01.** O mesmo `.jar` funciona nos dois computadores. O papel, **computador local** (padrão) ou **computador remoto**, é escolhido na interface ou por parâmetro de linha de comando, e é memorizado.
- **EV-02.** No papel de computador remoto, a aplicação não captura teclado e mouse, não usa portas seriais e, no Windows, roda como usuário comum. Ela fica na bandeja e mostra se há conexão com o computador local.
- **EV-03.** Os dois lados se reconhecem sozinhos, em qualquer ordem de início, e trocam a versão do protocolo e os recursos que suportam. Um recurso só funciona se os dois lados o suportarem e permitirem.
- **EV-04.** Versões incompatíveis desativam o canal, com um aviso. Teclado e mouse continuam funcionando.
- **EV-05.** A ausência do programa é percebida em até 3 segundos ⚙. Durante o uso da posição real, vale o limite do EV-20.
- **EV-06.** A situação do canal é visível na janela principal: ausente, conectado ou incompatível.

### 3.2 Canal

- **EV-07.** Cada mensagem tem tipo, número e verificação. As que não podem se perder são confirmadas e reenviadas, e as repetidas são ignoradas.
- **EV-08.** Posições não são reenviadas. Vale sempre a mais recente.
- **EV-09.** Ordem de prioridade: teclado e mouse; posição; telas e configurações; área de transferência; arquivos.
- **EV-10.** Durante o controle do computador remoto, os blocos enviados têm até 16 bytes ⚙. Blocos maiores só são usados com teclado e mouse parados.
- **EV-11.** O limite vale nos **dois** sentidos, pois os dados vindos do computador remoto também atrasam o mouse. O computador local informa ao computador remoto quando há controle em uso.
- **EV-12.** Dados corrompidos ou inesperados no canal são descartados. Eles não são tratados como falha do adaptador nem devolvem o controle.
- **EV-13.** A posição real e a transferência de arquivos exigem 115200. Em velocidades menores, a aplicação oferece a mudança (RF-18).

### 3.3 Telas e configurações do computador remoto

- **EV-14.** O computador remoto informa, ao conectar e a cada mudança:
  - quantidade, resolução, posição e escala das telas, e qual é a principal;
  - identificação de cada monitor, para reconhecer a tela que vai para a placa de captura;
  - velocidade e aceleração do ponteiro, e a opção "Facilitar o movimento do cursor entre telas";
  - sistema, e se a sessão está bloqueada.
- **EV-15.** Com o canal ativo, as telas informadas substituem as manuais, sem apagá-las. Conectar ou remover uma tela atualiza tudo sozinho.
- **EV-16.** As configurações que deixam de ser necessárias ficam ocultas enquanto o canal estiver ativo, e voltam quando ele se perde:

  | Configuração | Com o canal ativo |
  |---|---|
  | Telas do computador remoto | Automática, somente leitura |
  | Pixels por unidade e **Calibrar telas** | Ocultas |
  | Alcance do posicionamento exato | Oculta |
  | Empurrão adicional fora da tela principal | Oculta |
  | Orientações do RF-103 | Ocultas |
  | Lado do computador remoto, portais e monitores participantes | **Continuam manuais** |

- **EV-17.** Se as telas mudarem durante o controle do computador remoto, o controle é mantido, e o ponteiro passa a seguir a nova disposição.

### 3.4 Posição real do ponteiro

- **EV-18.** Com o canal ativo, o movimento normal usa mensagens relativas em todas as telas. Cada movimento é enviado na hora. A posição recebida apenas corrige a estimativa.
- **EV-19.** O retorno ocorre quando o ponteiro está **de fato** na borda de retorno e o usuário continua empurrando. Ele funciona igual em todas as telas, mesmo que alguém use o mouse ou o touchpad do próprio computador remoto. Continuam valendo o RF-58 e o afastamento do RF-31.
- **EV-20.** Se as posições deixarem de chegar por 300 ms ⚙ durante um movimento, a aplicação volta às regras da seção 4.17 da especificação, sem interromper o controle. Isso inclui a tela de bloqueio e a do UAC.
- **EV-21.** O programa do computador remoto pode colocar o ponteiro em um ponto exato de qualquer tela. Isso é usado na chegada, ao alternar o controle, ao reposicionar e na janela de vídeo. A posição pedida é um dado validado contra as telas existentes.
- **EV-22.** Nenhuma posição recebida transfere o controle **para** o computador remoto.

### 3.5 Copiar e colar entre os computadores

- **EV-23.** A sincronização da área de transferência é **desligada por padrão** ⚙ e precisa ser permitida nos dois computadores. O sentido é configurável: ambos, só para o computador remoto ou só para o computador local.
- **EV-24.** A primeira versão trata texto. Imagens vêm depois, com limite de tamanho.
- **EV-25.** O conteúdo é enviado em segundo plano. Acima de 64 KB ⚙, a aplicação só envia se o usuário pedir, e mostra progresso e cancelamento.
- **EV-26.** Conteúdo marcado pelo programa de origem como confidencial, como o de gerenciadores de senhas, não é enviado.
- **EV-27.** Um conteúdo recebido não é devolvido ao lado que o enviou. O registro informa o tamanho, nunca o conteúdo.

### 3.6 Envio de arquivos pequenos

- **EV-28.** O envio é **desligada por padrão** ⚙, precisa ser permitida nos dois computadores e é sempre iniciado pelo usuário.
- **EV-29.** Antes de começar, a aplicação mostra tamanho e tempo estimado. Acima de 1 MB ⚙, pede confirmação.
- **EV-30.** Os arquivos chegam a uma única pasta ⚙. Nomes recebidos não podem apontar para fora dela, um arquivo existente nunca é substituído, e nada é aberto ou executado.
- **EV-31.** A transferência pode ser cancelada, continua após uma queda do canal e só é concluída se o conteúdo conferir. Arquivos incompletos não ficam com o nome final.

### 3.7 Janela de vídeo

- **EV-32.** O usuário ativa o recurso (desligado ⚙) e informa o título e o programa da janela. O padrão é o ffplay, mas outros programas, como o mpv, também devem funcionar.
- **EV-33.** O **mouse** atua no computador remoto quando a janela está ativa, o ponteiro está sobre a área do vídeo e nenhuma outra janela a cobre nesse ponto.
- **EV-34.** O ponteiro local continua visível e se move normalmente. Sua posição no vídeo corresponde à mesma posição na tela do computador remoto, descontadas as faixas pretas e considerando qualquer tamanho de janela.
- **EV-35.** Cliques, roda e teclas não chegam ao programa de vídeo. No ffplay, por exemplo, `Q` fecharia a janela, e um clique duplo mudaria para tela cheia.
- **EV-36.** Ao arrastar para fora da janela, o computador remoto continua no controle até o botão ser solto.
- **EV-37.** Ao deixar de atuar no computador remoto, por qualquer motivo, ele recebe o estado neutro. A emergência (RF-64) também desativa o recurso até o usuário reativá-lo.
- **EV-38.** A tela do computador remoto mostrada no vídeo é reconhecida pelo monitor informado no EV-14. Se houver dúvida, o usuário escolhe uma vez.
- **EV-39.** Forma de posicionar o ponteiro:

  | Situação no computador remoto | Posicionamento |
  |---|---|
  | Uma só tela | Absoluto, pelo adaptador, **sem** o programa do computador remoto |
  | Várias telas, vídeo mostra a principal | Absoluto, pelo adaptador |
  | Várias telas, vídeo mostra outra | Pelo programa do computador remoto (EV-21) |

- **EV-40.** Os portais continuam disponíveis e independentes desse recurso.

## 4. Impacto na especificação e no código

| Item | Mudança |
|---|---|
| Seção 1, "a aplicação é instalada somente no computador local" | Passa a "no computador remoto, a instalação é **opcional**" |
| Seção 1.2, escopo | Área de transferência e arquivos pequenos passam a incluídos, como opção. Vídeo continua fora: a aplicação só usa a janela existente |
| Princípio 3, "Entradas separadas" | A área de transferência passa a ser uma exceção autorizada pelo usuário |
| RF-35 | Com a posição real, a velocidade e a aceleração do computador remoto passam a valer (decisão 2) |
| RF-36 | Na janela de vídeo, o ponteiro local se move |
| RF-95 a RF-105 | Continuam valendo sem o canal |
| RQ-04 | "Não usa a rede" é mantido. Conteúdos nunca vão para o registro |

**Pontos do código a tratar primeiro**

- **Tratado nas etapas 0 a 3:** `adapter/Exchange` descartava os dados do canal (`87`). Também perdia os bytes que chegavam depois da resposta, na mesma leitura, e limpava a entrada antes de cada consulta de situação. O canal exige um leitor contínuo, que guarde o que sobrou e separe respostas, situação espontânea e dados.
- Um resto de mensagem cortada pode conter `57 AB` e ser lido como resposta inválida, o que derrubava a conexão. **Tratado** nas etapas 0 a 3 (`adapter/FrameReader`); versões anteriores da aplicação não devem ser usadas com o programa do computador remoto em execução.
- A thread `adaptador` continua sendo a única que usa a porta, e a de captura continua sem esperar por nada.
- O papel de computador remoto não pode depender do pacote `windows` para funcionar no Linux.
- A aplicação exige Java 21. Avaliar um pacote com o Java incluído para o computador remoto.

## 5. Computador remoto com Linux

Nada foi testado. **Tudo nesta seção precisa ser validado** na distribuição escolhida.

| Recurso | Sessão X11 | Sessão Wayland |
|---|---|---|
| Acesso ao canal (`hidraw`) | Exige uma regra `udev`, criada uma vez como administrador | Igual |
| Telas | Viável | Depende do ambiente; no GNOME, por D-Bus |
| Ler a posição do ponteiro | Viável | Não há forma padrão; pode exigir extensão do ambiente |
| Colocar o ponteiro em um ponto | Viável | Exige um dispositivo virtual (`uinput`), com permissão |
| Área de transferência em segundo plano | Viável | Limitada, principalmente no GNOME |
| Arquivos | Viável | Viável |

- **Risco principal:** o manual do CH9329 recomenda para Linux o modo 2, que tem teclado e mouse, mas **não tem o canal**. É preciso confirmar se o modo 0, usado hoje, funciona bem no Linux.
- O posicionamento absoluto pode abranger o conjunto das telas, situação já prevista no RF-105.
- Se houver liberdade de escolha, uma distribuição com sessão X11 torna tudo mais simples.
- No Wayland, o mínimo aceitável é teclado, mouse, telas e arquivos, com a posição estimada, como hoje.

## 6. Ordem de implementação

Cada etapa é útil sozinha e só começa depois de a anterior ser validada com o computador remoto. A etapa 4 foi adiada, a pedido, e a 5 implementada antes dela; elas não dependem uma da outra.

As etapas 0 a 3 foram implementadas juntas, a pedido, antes da validação da etapa 0 com o computador remoto. Elas estão na especificação, seção 4.18 e Anexo B, com estes números:

| Evolução | Especificação |
|---|---|
| EV-01 a EV-22 | RF-110 a RF-131, na mesma ordem |
| Programa mínimo da etapa 0 | RF-132 (`--teste-canal`) |
| Medida da fluidez, para o CE-04 | RF-133 |
| CE-01 a CE-10 | CA-43 a CA-52 |
| EV-23 a EV-27 (etapa 5) | RF-134 a RF-138 |
| CE-15 e CE-16 | CA-53 e CA-54; a etapa 5 acrescentou o CA-55 (texto grande) e o CA-56 (conteúdo confidencial) |

Testadas primeiro com simulações (adaptador, canal com perdas e corrupção, e sistema do computador remoto) e depois validadas com o computador remoto (Anexos A.6 a A.9).

| # | Etapa | Requisitos | Concluída quando |
|---|---|---|---|
| 0 | Validar o canal no computador remoto, com um programa mínimo | – | O computador remoto envia e recebe dados pelo adaptador |
| 1 | Papel de computador remoto e canal confiável | EV-01 a EV-13 | CE-01 a CE-04 |
| 2 | Telas e configurações | EV-14 a EV-17 | CE-05 e CE-06 |
| 3 | Posição real | EV-18 a EV-22 | CE-07 a CE-10 |
| 4 | Janela de vídeo | EV-32 a EV-40 | CE-11 a CE-14 |
| 5 | Copiar e colar texto | EV-23 a EV-27 | CE-15 e CE-16 |
| 6 | Envio de arquivos pequenos | EV-28 a EV-31 | CE-17 e CE-18 |
| 7 | Computador remoto com Linux | Seção 5 | Recursos definidos após a validação |

A parte da etapa 4 para computador remoto com uma só tela não depende das anteriores e pode ser antecipada.

**Como validar a etapa 0**

1. No Gerenciador de Dispositivos do computador remoto, confirmar um dispositivo com `VID_1A86&PID_E129&MI_03`.
2. Fechar a Ponte no computador local.
3. Executar `java -jar kvm.jar --teste-canal` nos dois computadores; no computador remoto, uma vez antes com `--papel=remoto`.
4. Trocar mensagens nos dois sentidos, na velocidade em uso. Iniciar primeiro no computador remoto.

**Como validar a etapa 1**

Preparação: o mesmo `kvm.jar` nos dois computadores, o adaptador a 115200 e, no computador remoto, a aplicação aberta uma vez com `--papel=remoto`. O papel fica memorizado.

| Critério | Como fazer | Esperado |
|---|---|---|
| CE-01 (CA-43) | Com o programa do computador remoto fechado, usar a Ponte normalmente: ir e voltar pelo portal, digitar, clicar, rolar, usar o atalho de alternar | Tudo como antes. Em Situação, o programa remoto aparece como ausente |
| Reconhecimento (RF-112) | Abrir o programa do computador remoto com a Ponte já aberta; depois, o contrário; depois, reabrir cada lado com o outro em execução | Em até 3 s, a Situação mostra "Conectado", com sistema e telas, nas duas janelas |
| CE-02 (CA-44) | Com o controle no computador remoto e o programa conectado, encerrar o `java`/`javaw` do computador remoto pelo Gerenciador de Tarefas, sem parar de mover o mouse | O controle continua. Em até 3 s, o registro informa que o programa deixou de responder. Ao reabri-lo, ele volta a conectar |
| CE-03 (CA-45) | Coberto pela simulação com perdas e corrupção (`EndpointTest`). No equipamento, basta observar o uso das etapas seguintes | Nenhum aviso de dados inválidos, e a conexão mantida |
| CE-04 (CA-46) | Com o programa conectado, mover o mouse sem parar no computador remoto por cerca de 30 s, de preferência um mouse de 1000 Hz, e voltar. Repetir com o programa fechado, para comparar | A linha "Movimentos enviados" do registro (RF-133) mostra 99% até menos de 10 ms |

**Como validar a etapa 5**

Preparação: o mesmo `kvm.jar` nos dois computadores, com o programa do computador remoto conectado. No computador local, em **Configurações → Programa remoto**, escolher "Copiar e colar com o outro computador". No computador remoto, a mesma escolha fica na janela da aplicação. A linha "Área de transferência" da Situação mostra o resultado combinado dos dois lados.

| Critério | Como fazer | Esperado |
|---|---|---|
| CE-15 (CA-53) | Com "Enviar e receber" nos dois, copiar no Bloco de Notas de um computador um texto com acentos, emojis e várias linhas, e colar no outro. Repetir no sentido contrário | Texto idêntico. O registro mostra só o tamanho |
| CE-16 (CA-54) | Desligar em um dos computadores e copiar um texto no outro | Nada chega. A Situação mostra "Desligada no outro computador" |
| CA-55 | Copiar um texto de cerca de 200 KB | Só é enviado com **Enviar cópia**. A Situação mostra o progresso, e **Cancelar cópia** interrompe o envio sem nada chegar |
| CA-56 | Copiar uma senha de um gerenciador de senhas, como o KeePass ou o 1Password | Nada é enviado, e o registro informa que o conteúdo é confidencial |
| Fluidez (RF-135) | Copiar um texto de cerca de 50 KB e passar logo ao computador remoto, movendo o mouse sem parar | O ponteiro não perde fluidez: a linha "Movimentos enviados" continua abaixo de 10 ms |

## 7. Critérios de aceitação

| # | Dado | Quando | Então |
|---|---|---|---|
| CE-01 | Computador remoto sem o programa | A aplicação é usada | Tudo funciona como hoje |
| CE-02 | Controle no computador remoto, canal ativo | O programa do computador remoto é encerrado à força | O controle continua, no modo atual |
| CE-03 | Canal com perdas e dados corrompidos simulados | Dados são trocados por 10 minutos | Tudo chega íntegro e em ordem, e a conexão é mantida |
| CE-04 | Controle no computador remoto, a 115200, com transferência em andamento | O mouse é movido sem parar | 99% dos intervalos entre movimentos ficam abaixo de 10 ms, conforme o registro (RF-133) |
| CE-05 | Computador remoto com duas telas, nada configurado | O programa do computador remoto conecta | As duas telas aparecem corretamente |
| CE-06 | Situação do CE-05 | Uma das telas é removida e reconectada | As telas são atualizadas, sem intervenção |
| CE-07 | Duas telas, aceleração do ponteiro ligada | O usuário vai à segunda tela e volta ao computador local, dez vezes | O retorno sempre ocorre na borda real, sem empurrão extra |
| CE-08 | Controle no computador remoto | O mouse ou touchpad do próprio computador remoto move o ponteiro, e o usuário segue com o mouse local | O ponteiro continua de onde estava, sem salto |
| CE-09 | Ponteiro na segunda tela | O computador remoto é bloqueado | Teclado e mouse continuam funcionando |
| CE-10 | Duas telas | Uma janela é arrastada de uma à outra e de volta | Não é solta no caminho |
| CE-11 | Computador remoto com uma só tela, sem o programa dele | O usuário clica em um ícone pela janela de vídeo | O clique acerta o ícone |
| CE-12 | Vídeo mostra a segunda tela | O ponteiro percorre os quatro cantos do vídeo | O do computador remoto atinge os mesmos cantos, só nessa tela |
| CE-13 | Janela de vídeo ativa | O usuário digita `Q` e dá um clique duplo | Só o computador remoto reage |
| CE-14 | Outra janela cobre parte do vídeo | O usuário clica nela | Só o computador local reage |
| CE-15 | Sincronização ligada nos dois lados | Um texto com acentos e emojis é copiado em um e colado no outro | O texto é idêntico, nos dois sentidos |
| CE-16 | Sincronização desligada em um dos lados | Um texto é copiado | Nada é enviado |
| CE-17 | Arquivo de 500 KB em transferência | O cabo é removido e religado | A transferência continua, e o arquivo chega idêntico |
| CE-18 | Nome recebido com `..\` ou igual a um arquivo existente | O arquivo chega | Fica dentro da pasta, sem substituir nada |

## 8. Riscos

| # | Risco | Como tratar |
|---|---|---|
| 1 | O canal não estar acessível no computador remoto | **Afastado** pela etapa 0 (Anexo A.6) |
| 2 | Cada computador pode ter regras próprias de compartilhamento | Confirmar com o responsável antes de ligar os recursos das etapas 5 e 6. Eles vêm desligados e precisam ser permitidos nos dois lados (RF-134 e EV-28) |
| 3 | Atraso da captura HDMI na janela de vídeo, ainda não medido | Medir antes da etapa 4. O ponteiro local ajuda a apontar, mas não a arrastar ou digitar |
| 4 | Posicionar o ponteiro pelo programa durante um arraste | **Afastado** pela etapa 3 (CE-10, Anexo A.9) |
| 5 | Travamento do sentido serial → USB, visto uma vez (Anexo A.4) | Repetir a mudança de velocidade em outra controladora USB. Na dúvida, desligar as duas pontas do cabo após a mudança |
| 6 | Linux sem o canal, ou com limites do Wayland | Seção 5 |

## 9. Decisões em aberto

| # | Pergunta | Sugestão |
|---|---|---|
| 1 | Com a posição real, a chegada ao computador remoto continua sempre na tela principal (RF-34)? | **Decidido:** a tela do computador remoto voltada para o portal (RF-127) |
| 2 | O ponteiro usa a aceleração do computador remoto ou mantém 1 para 1 (RF-35)? | **Decidido:** a do computador remoto, com a opção "1 pixel por unidade" (RF-127) |
| 3 | Na janela de vídeo, o teclado continua no computador remoto se o ponteiro sair da janela ainda ativa? | Sim. O teclado segue a janela ativa, e o mouse, a posição do ponteiro |
| 4 | Para onde vão Alt+Tab e a tecla Windows na janela de vídeo? | Computador local, para sempre haver uma saída. Configurável |
| 5 | O clique que ativa a janela de vídeo também vai para o computador remoto? | Não. Ele apenas ativa a janela |
| 6 | Arquivos grandes devem ter outro caminho, como a rede? | Não. O recurso é voltado a arquivos pequenos, e a aplicação continua sem usar a rede (RQ-04) |

---

## Anexo A: Canal do CH9329

Resultados obtidos com um único adaptador e as duas pontas no mesmo computador, com Windows.

### A.1 Formato

| Sentido | Envio | Recebimento |
|---|---|---|
| Serial → USB | Comando `06` com N bytes. Resposta `86` com `00` | Relatório HID de 64 bytes: N, dados e zeros |
| USB → serial | Relatório HID de 64 bytes: N, dados e zeros | Quadro `87` com N bytes, sem pedido e sem resposta |

- No Windows, os relatórios têm 65 bytes, com o identificador `00` no início.
- Dispositivo: VID `1A86`, PID `E129`, interface `MI_03`, página de uso `FFA0`, uso `01`. Segundo o manual, o PID muda conforme o modo.
- **Use N de até 63.** O chip não valida esse valor. Com 79, ele enviou restos da própria memória.
- No Windows, o acesso usa o driver HID padrão do sistema.

### A.2 Configuração

- Lida no adaptador: modo `80` (modo 0, definido pelos pinos), comunicação `80`, endereço `00`, 9600.
- A gravação (`09`) com o modo `80` **foi aceita** (Anexo A.7 da especificação).
- A nova velocidade vale após o reinício (`0F`) ou o religamento. Até lá, o chip segue na anterior, embora a leitura já mostre a nova.
- O adaptador manteve 115200 depois de religado.

### A.3 Desempenho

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

**Mouse no ritmo máximo junto com o canal, a 115200**

| Dados | Movimentos por segundo | Intervalo, 99% até | Canal |
|---|---|---|---|
| Nenhum | 315 | 3,4 ms | – |
| Recebendo 8 B sem parar | 238 | 5,8 ms | 2.875 B/s |
| Recebendo 63 B sem parar | 127 | 8,9 ms | 7.980 B/s |
| Enviando 16 B a cada 5 movimentos | 249 | 7,6 ms | 797 B/s |
| Enviando 63 B a cada 10 movimentos | 248 | 11,7 ms | 1.561 B/s |
| 63 B nos dois sentidos, com teclas e cliques | 98 | 47,9 ms | 591 B/s enviando, 7.957 B/s recebendo |

Nenhum dos 12.600 eventos de mouse e 500 de teclado dos testes combinados se perdeu.

### A.4 Defeitos observados

1. **Mensagem sem cabeçalho.** No sentido USB → serial, com o mouse em uso, 4 de 6.014 mensagens de 8 bytes se perderam. Nas três gravadas em detalhe, faltavam os bytes `57 AB`, logo após a confirmação de um movimento, e o quadro terminava com 2 bytes do anterior. Não ocorreu em 5.366 mensagens de 63 bytes, o que não garante que não possa ocorrer. Justifica o EV-07 e o EV-12.
2. **Travamento do sentido serial → USB.** Ocorreu uma vez, depois de mudar para 115200 e reiniciar o chip por comando (`0F`). O chip confirmava os envios, mas nada chegava ao USB. Após religar o cabo, 7.400 de 7.400 mensagens passaram. A causa não foi determinada; a suspeita é a controladora USB usada no teste ou o próprio reinício por comando, que a aplicação também usa no RF-19.

### A.5 Ainda não testado

Outros adaptadores, Linux, teclas multimídia a 115200, uso por horas e atraso da captura HDMI.

### A.6 Validação da etapa 0

Teste do canal (`--teste-canal`) em 09/12/2026, com o adaptador ligado aos dois computadores, a 115200, por 20 s, com o mouse parado. O teste foi iniciado cerca de 3 s antes no computador local.

| Sentido | Resultado |
|---|---|
| Computador local → remoto | 200 mensagens confirmadas pelo adaptador. 169 devolvidas pelo computador remoto: as 31 restantes foram enviadas antes de o teste começar nele |
| Computador remoto → local | 180 recebidas, nenhuma faltando e nenhuma repetida. As últimas chegaram depois do fim da escuta no computador local |
| Integridade | Nenhuma mensagem inválida e nenhum byte descartado pelo leitor |

- O canal funciona nos dois sentidos com o computador remoto, com mensagens de 8 e 63 bytes.
- 9600 não foi testado com o computador remoto, e o teste não é necessário: a velocidade só afeta o trecho serial, já medido a 9600 no Anexo A.3, e o computador remoto usa o USB do mesmo modo nas duas. Mudar a velocidade só para testar exigiria a gravação e o reinício do adaptador, ligados ao defeito 2 do Anexo A.4.
- Ainda não testado: o canal com o mouse em uso entre computadores diferentes e o uso por mais tempo, cobertos pela etapa 1 (CE-04).

### A.7 Validação da etapa 1

Em 09/12/2026, a 115200, pelo roteiro da seção 6: CE-01 a CE-04 atendidos, segundo o usuário. Os valores medidos (RF-133) não foram registrados.

### A.8 Validação da etapa 2

Em 09/12/2026: CE-05 e CE-06 atendidos, segundo o usuário.

### A.9 Validação da etapa 3

Em 09/12/2026, a 115200, com duas telas no computador remoto: chegada na tela voltada para o portal, CE-07 a CE-10 e reposicionamento atendidos, segundo o usuário.

### A.10 Validação da etapa 5

Em 10/12/2026, pelo roteiro da seção 6: CE-15 e CE-16 (CA-53 e CA-54), CA-55, CA-56 e a fluidez com texto em envio atendidos, segundo o usuário. A gravação na área de transferência, não testada antes no equipamento, foi conferida nos dois computadores.
