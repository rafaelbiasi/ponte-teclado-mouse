# Evolução: Comunicação Bidirecional com o Computador Remoto

| | |
|---|---|
| **Situação** | Etapas 0 a 3 e 5 concluídas, validadas com o computador remoto e passadas à especificação (seção 4.18 e Anexos A.9 e C). Etapa 4 adiada, a pedido. Etapas 6 e 7 propostas |
| **Data** | 10/12/2026 |
| **Base** | [Especificação funcional](especificacao-funcional.md), que continua valendo até cada etapa ser implementada |

## 1. Visão geral

O adaptador CH9329 tem um canal de dados livre nos dois sentidos, além do teclado e do mouse. Com o programa do computador remoto (seção 4.18 da especificação), os dois lados já conversam por esse canal, **pelo mesmo cabo**: telas e configurações do computador remoto, posição real do ponteiro e copiar e colar texto.

Este documento trata do que ainda falta para aproximar a experiência da de programas como o Synergy.

```
 Computador local ──(serial)──► Adaptador ──(USB)──► Computador remoto
   aplicação      ◄── canal de dados, nos dois sentidos ──►  aplicação, opcional
```

### 1.1 Objetivos

1. Enviar arquivos pequenos, como um documento ou uma imagem.
2. Controle pela **janela de vídeo**: quando a janela que mostra a tela do computador remoto, como a do ffplay, estiver ativa, teclado e mouse atuam nele, como em um VNC.
3. Computador remoto com Linux.

### 1.2 Princípios

Valem os da seção 1.1 da especificação, inclusive os do programa do computador remoto, e mais este: **compartilhar é uma escolha do usuário.** Como copiar e colar (RF-134), enviar arquivos vem desligado, precisa ser permitido nos dois computadores e segue as regras de uso de cada um.

### 1.3 Ambientes do computador remoto

| Sistema | Situação |
|---|---|
| Windows | Implementado (especificação, seção 4.18) |
| Linux (Ubuntu ou derivado do Debian) | Proposto, com limites (seção 5) |

O computador local continua sendo Windows de 64 bits.

### 1.4 Termos

Os demais termos estão no glossário da especificação.

| Termo | Significado |
|---|---|
| **Janela de vídeo** | Janela local que mostra a tela do computador remoto, como a do ffplay com uma placa de captura HDMI |

## 2. Viabilidade

| Uso | Viável? | Condição |
|---|---|---|
| Imagens e arquivos pequenos | Com limite | Cerca de 7 KB/s |
| Janela de vídeo, computador remoto com uma só tela | Sim | **Não exige** o programa do computador remoto |
| Janela de vídeo, computador remoto com várias telas | Sim | Telas e posição real, já implementadas |

Enviar arquivos **não** é pré-requisito da janela de vídeo.

**Tempo estimado para arquivos a 115200, com o mouse parado**

| 100 KB | 1 MB | 10 MB |
|---|---|---|
| 15 s | 2 a 3 min | 25 min |

Com o mouse em uso, o envio ao computador remoto fica de 5 a 9 vezes mais lento. As medidas do canal estão no Anexo A.9 da especificação.

## 3. Requisitos propostos

Os códigos `EV` são provisórios. Ao implementar, cada requisito entra na especificação com o próximo `RF` livre. Os EV-01 a EV-27, já implementados, estão na especificação; a correspondência está na seção 6.

### 3.1 Envio de arquivos pequenos

- **EV-28.** O envio vem **desligado** ⚙, precisa ser permitido nos dois computadores e é sempre iniciado pelo usuário.
- **EV-29.** Antes de começar, a aplicação mostra tamanho e tempo estimado. Acima de 1 MB ⚙, pede confirmação.
- **EV-30.** Os arquivos chegam a uma única pasta ⚙. Nomes recebidos não podem apontar para fora dela, um arquivo existente nunca é substituído, e nada é aberto ou executado.
- **EV-31.** A transferência pode ser cancelada, continua após uma queda do canal e só é concluída se o conteúdo conferir. Arquivos incompletos não ficam com o nome final.

### 3.2 Janela de vídeo

- **EV-32.** O usuário ativa o recurso (desligado ⚙) e informa o título e o programa da janela. O padrão é o ffplay, mas outros programas, como o mpv, também devem funcionar.
- **EV-33.** O **mouse** atua no computador remoto quando a janela está ativa, o ponteiro está sobre a área do vídeo e nenhuma outra janela a cobre nesse ponto.
- **EV-34.** O ponteiro local continua visível e se move normalmente. Sua posição no vídeo corresponde à mesma posição na tela do computador remoto, descontadas as faixas pretas e considerando qualquer tamanho de janela.
- **EV-35.** Cliques, roda e teclas não chegam ao programa de vídeo. No ffplay, por exemplo, `Q` fecharia a janela, e um clique duplo mudaria para tela cheia.
- **EV-36.** Ao arrastar para fora da janela, o computador remoto continua no controle até o botão ser solto.
- **EV-37.** Ao deixar de atuar no computador remoto, por qualquer motivo, ele recebe o estado neutro. A emergência (RF-64) também desativa o recurso até o usuário reativá-lo.
- **EV-38.** A tela do computador remoto mostrada no vídeo é reconhecida pelo monitor informado pelo programa do computador remoto (RF-123). Se houver dúvida, o usuário escolhe uma vez.
- **EV-39.** Forma de posicionar o ponteiro:

  | Situação no computador remoto | Posicionamento |
  |---|---|
  | Uma só tela | Absoluto, pelo adaptador, **sem** o programa do computador remoto |
  | Várias telas, vídeo mostra a principal | Absoluto, pelo adaptador |
  | Várias telas, vídeo mostra outra | Pelo programa do computador remoto (RF-130) |

- **EV-40.** Os portais continuam disponíveis e independentes desse recurso.

## 4. Impacto na especificação e no código

| Item | Mudança |
|---|---|
| Seção 1.2, escopo | Imagens e arquivos pequenos passam a incluídos, como opção. Vídeo continua fora: a aplicação só usa a janela existente |
| Princípio 3, "Entradas separadas" | Enviar arquivos passa a ser mais uma exceção autorizada pelo usuário, como copiar e colar |
| RF-36 | Na janela de vídeo, o ponteiro local se move |
| RQ-04 | "Não usa a rede" é mantido. Conteúdos nunca vão para o registro |

**Pontos do código**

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
- No Wayland, o mínimo aceitável é teclado, mouse, telas e arquivos, com a posição estimada, como no Windows sem o programa.

## 6. Ordem de implementação

Cada etapa é útil sozinha e só começa depois de a anterior ser validada com o computador remoto. A etapa 4 foi adiada, a pedido, e a 5 implementada antes dela; elas não dependem uma da outra.

| # | Etapa | Requisitos | Situação |
|---|---|---|---|
| 0 | Validar o canal no computador remoto, com um programa mínimo | RF-132 | Concluída (especificação, Anexo C.1) |
| 1 | Papel de computador remoto e canal confiável | RF-110 a RF-122 | Concluída (Anexo C.2) |
| 2 | Telas e configurações | RF-123 a RF-126 | Concluída (Anexo C.3) |
| 3 | Posição real | RF-127 a RF-131 | Concluída (Anexo C.4) |
| 4 | Janela de vídeo | EV-32 a EV-40 | Adiada. Concluída com CE-11 a CE-14 |
| 5 | Copiar e colar texto | RF-134 a RF-138 | Concluída (Anexo C.5) |
| 6 | Envio de arquivos pequenos | EV-28 a EV-31 | Proposta. Concluída com CE-17 e CE-18 |
| 7 | Computador remoto com Linux | Seção 5 | Proposta. Recursos definidos após a validação |

A parte da etapa 4 para computador remoto com uma só tela não depende das anteriores e pode ser antecipada.

Números usados antes de as etapas concluídas entrarem na especificação, que podem aparecer no histórico do repositório:

| Evolução | Especificação |
|---|---|
| EV-01 a EV-22 | RF-110 a RF-131, na mesma ordem |
| EV-23 a EV-27 | RF-134 a RF-138, na mesma ordem |
| CE-01 a CE-10 | CA-43 a CA-52, na mesma ordem |
| CE-15 e CE-16 | CA-53 e CA-54 |
| Programa mínimo da etapa 0 | RF-132 (`--teste-canal`) |
| Medida da fluidez, para o CE-04 | RF-133 |
| Princípios 1 a 4 | Seção 1.1, depois dos princípios gerais |
| Decisões 1 e 2 | RF-127 |
| Anexo A.1 a A.5 | Anexo A.9 |
| Anexo A.6 a A.10 e roteiros de validação | Anexo C |

## 7. Critérios de aceitação

| # | Dado | Quando | Então |
|---|---|---|---|
| CE-11 | Computador remoto com uma só tela, sem o programa dele | O usuário clica em um ícone pela janela de vídeo | O clique acerta o ícone |
| CE-12 | Vídeo mostra a segunda tela | O ponteiro percorre os quatro cantos do vídeo | O do computador remoto atinge os mesmos cantos, só nessa tela |
| CE-13 | Janela de vídeo ativa | O usuário digita `Q` e dá um clique duplo | Só o computador remoto reage |
| CE-14 | Outra janela cobre parte do vídeo | O usuário clica nela | Só o computador local reage |
| CE-17 | Arquivo de 500 KB em transferência | O cabo é removido e religado | A transferência continua, e o arquivo chega idêntico |
| CE-18 | Nome recebido com `..\` ou igual a um arquivo existente | O arquivo chega | Fica dentro da pasta, sem substituir nada |

## 8. Riscos

Os riscos das etapas concluídas foram afastados por elas ou passaram à especificação (seção 10).

| # | Risco | Como tratar |
|---|---|---|
| 1 | Cada computador pode ter regras próprias de compartilhamento | Confirmar com o responsável antes de ligar o envio de arquivos. Ele vem desligado e precisa ser permitido nos dois lados (EV-28) |
| 2 | Atraso da captura HDMI na janela de vídeo, ainda não medido | Medir antes da etapa 4. O ponteiro local ajuda a apontar, mas não a arrastar ou digitar |
| 3 | Linux sem o canal, ou com limites do Wayland | Seção 5 |

## 9. Decisões em aberto

| # | Pergunta | Sugestão |
|---|---|---|
| 1 | Na janela de vídeo, o teclado continua no computador remoto se o ponteiro sair da janela ainda ativa? | Sim. O teclado segue a janela ativa, e o mouse, a posição do ponteiro |
| 2 | Para onde vão Alt+Tab e a tecla Windows na janela de vídeo? | Computador local, para sempre haver uma saída. Configurável |
| 3 | O clique que ativa a janela de vídeo também vai para o computador remoto? | Não. Ele apenas ativa a janela |
| 4 | Arquivos grandes devem ter outro caminho, como a rede? | Não. O recurso é voltado a arquivos pequenos, e a aplicação continua sem usar a rede (RQ-04) |
