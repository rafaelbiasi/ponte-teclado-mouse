# Ponte de Teclado e Mouse

[English](README.md) · **Português**

Um só teclado e um só mouse para dois computadores na mesma mesa. Basta empurrar o ponteiro pela borda da tela para
passar de um ao outro, como no Synergy, sem o botão de alternância de um KVM comum.

![O ponteiro passa de um computador ao outro pela borda da tela, um texto é digitado em cada um, copiado de um e colado no outro](docs/imagens/demonstracao.gif)

A ideia é ganhar produtividade unindo um programa a um dispositivo físico:

- no **computador local**, esta aplicação decide para onde vão o teclado e o mouse;
- um **adaptador CH9329** os leva por cabo ao outro, o **computador remoto**, que o reconhece como teclado e mouse USB.

No computador remoto, a instalação não é necessária. Opcionalmente, a mesma aplicação pode ser executada nele, no
papel de computador remoto: os dois lados conversam pelo próprio adaptador, e os monitores e a posição real do ponteiro
passam a ser informadas automaticamente. Também é possível copiar e colar texto e enviar arquivos pequenos entre os
dois computadores, nos sentidos permitidos no computador local. O comportamento atual está na
[especificação funcional](docs/especificacao-funcional.md).

## Adaptador

![Cabo com o CH340 em uma ponta e o CH9329 na outra](docs/imagens/ligacao.jpg)

O adaptador é um cabo USB com dois chips. A ponta **CH340** vai ao computador local e aparece nele como porta serial.
A ponta **CH9329** vai ao computador remoto, que a reconhece como teclado e mouse USB comuns, sem driver.

## Gerar e executar

Requer Windows de 64 bits e Java 21. O Maven vem pelo Maven Wrapper, que baixa a versão do projeto na primeira vez:
`./mvnw` no PowerShell e no Git Bash, `mvnw` no Prompt de Comando.

```
./mvnw package
javaw -jar target/kvm.jar
```

Cada [release](https://github.com/rafaelbiasi/ponte-teclado-mouse/releases) também traz o `kvm.jar` pronto, que só
precisa do Java 21, e o `kvm.jar.sha256`. Para conferir o download, compare o resultado de
`Get-FileHash kvm.jar -Algorithm SHA256` (PowerShell) ou `certutil -hashfile kvm.jar SHA256` com o hash desse arquivo
ou das notas da release.

Também é possível executar a classe `br.com.rafaelbiasi.kvm.Main` pela IDE. Só pode haver uma execução por vez.

Para contribuir, veja [CONTRIBUTING.md](CONTRIBUTING.md).

## Usar

Ao abrir, a aplicação conecta ao adaptador (por padrão, COM3 a 115200) e arma os portais. Com o computador remoto à
esquerda, que é o padrão, empurre o ponteiro pela borda esquerda para ir e pela borda direita dele para voltar.

- **Outros equipamentos seriais:** se o adaptador não responder, a aplicação o procura nas demais portas. Abrir a porta
  pode reiniciar alguns equipamentos, como um Arduino. Desligue-os no primeiro uso e depois os inclua em **Portas
  excluídas da busca**, nas configurações, com **Mostrar opções avançadas** marcado.
- **Vários monitores:** a saída pode ser por qualquer monitor. No computador remoto, a chegada é no monitor voltado
  para o portal; no local, sempre no monitor principal. A altura é proporcional à de saída, ao longo de toda a borda: ir e
  voltar sem subir nem descer retorna ao mesmo ponto. Depois de atravessar, afaste o ponteiro da borda antes de voltar
  por ela. O lado e os monitores do computador remoto ficam em **Configurações**, na aba "Monitores e portais".
- **Monitores de saída e de chegada:** **Monitores locais de saída** escolhe por quais monitores locais se vai ao
  computador remoto, e **Monitores remotos de chegada**, com mais de um monitor no computador remoto, em quais deles o
  ponteiro chega. A altura passa a ser proporcional ao longo dos monitores de chegada, e a volta continua possível por
  qualquer monitor. As duas escolhas também se fazem com um clique no monitor, no quadro da posição.
- **Vários monitores no computador remoto:** use **Calibrar monitores**.
- **Brilho na borda:** ao chegar perto do portal, um brilho discreto acende na borda dos dois computadores, mais
  forte onde o ponteiro vai passar, para mostrar com antecedência onde ele vai surgir. O mesmo vale na volta. O brilho
  fica acima das janelas, mas não recebe cliques. No computador remoto, ele exige o programa do computador remoto.
  Cor, concentração em volta do ponteiro (de difuso a concentrado), espessura, distância e desligar ficam em
  **Configurações**, na aba "Monitores e portais"; concentração, espessura e distância são opções avançadas. A cor é
  a mesma nos dois computadores; para dar a cada um a sua,
  desmarque "Mesma cor nos dois computadores" e escolha a cor do computador remoto.
- **Num, Caps e Scroll Lock:** ficam sincronizados. O computador remoto assume a situação do computador local na ida
  e, durante o uso, as luzes do teclado acompanham o computador remoto. Pode ser desligado em **Configurações**.
- **Travar o mouse:** Ctrl + Alt + Shift + F11 trava o ponteiro no computador em que ele está. No computador local, os
  portais deixam de levar ao computador remoto, mesmo armados; no computador remoto, a borda de retorno deixa de
  devolver o controle. O mesmo atalho destrava. O estado mostra "ponteiro travado", e a emergência e **Liberar
  controle** sempre devolvem o controle e tiram a trava.
- **Movimento automático:** mantém o computador remoto ativo, movendo o ponteiro dele de tempos em tempos, sem
  levar nem devolver o controle. Ligue e desligue pelo botão **Iniciar movimento automático** da janela principal ou
  pelo menu do ícone da bandeja. O movimento (mínimo, pequeno quadrado, pequeno círculo, zigue-zague, vai e vem,
  aleatório pequeno, médio ou grande, ou um personalizado, desenhado ou escrito), o intervalo, fixo ou sorteado entre
  um mínimo e um máximo, e ligar ao iniciar a aplicação ficam em **Configurações**, na aba "Movimento automático".
  Todo movimento termina onde começou. Com o controle no computador remoto, ele só acontece depois de um intervalo
  inteiro sem uso do teclado e do mouse ali, e nunca com uma tecla ou um botão pressionado. Se você mexer o mouse
  durante o movimento, ele para na hora, e o ponteiro passa a seguir o seu mouse.

| Atalho | Ação |
|---|---|
| Ctrl + Alt + Shift + F12 | Emergência: devolve o controle na hora e desarma os portais |
| Ctrl + Alt + Shift + F11 | Trava o mouse no computador atual, ou o destrava |
| Ctrl + Alt + Shift + F10 | Envia Ctrl+Alt+Del ao computador remoto |
| Ctrl + Alt + Shift + F9 | Leva o ponteiro ao centro do monitor principal do computador remoto |

### No computador remoto (opcional)

Copie o mesmo `kvm.jar` e execute-o uma vez com o papel de computador remoto. O papel é memorizado.

```
javaw -jar kvm.jar --papel=remoto
```

Nesse papel, a aplicação não captura teclado e mouse nem usa portas seriais: ela fica na bandeja, informa ao
computador local os monitores, a velocidade do ponteiro e, a 115200, a posição real do ponteiro. Com isso, a calibração
e o empurrão adicional deixam de ser necessários. Para voltar ao papel normal, use o botão da janela ou
`--papel=local`. Sem o programa, tudo funciona como antes.

**Pareamento:** na primeira conexão, os dois computadores mostram um código de 6 dígitos. Confirme nos dois só se
for o mesmo. As conexões seguintes são automáticas. Se um dos computadores voltar a perguntar sem que você tenha
reinstalado nada, recuse: outra identidade está se apresentando. Para refazer o pareamento, apague o arquivo
`canal.chave` da pasta de configurações e reabra a aplicação. Se esse arquivo não puder ser lido, a aplicação o
mantém como `canal.chave.invalida` e pede o pareamento de novo.

**Copiar e colar** vem desligado. Para usá-lo, ligue cada sentido no computador local, em **Configurações → Programa
remoto**: do computador local para o remoto e do computador remoto para o local. O computador remoto segue essa escolha
e não tem uma própria. Só texto é enviado, e só o que for copiado depois disso. O texto é comprimido; se ainda passar de
256 KB (limite definido no computador local, para os dois computadores e também para os arquivos), o envio espera o
botão **Enviar cópia**, que avisa que o envio será lento e mostra o tamanho e o tempo estimado (cerca de 7 KB/s com o
mouse parado, de 5 a 9 vezes mais lento com o mouse em uso) antes de pedir a confirmação. Acima de 4 MB, o envio não
acontece. Senhas copiadas de gerenciadores de senhas não são enviadas. Uma nova cópia substitui a que estava em envio.

**Enviar arquivos** vem desligado. Como em copiar e colar, ligue cada sentido no computador local, em **Configurações →
Programa remoto**: do computador local para o remoto e do computador remoto para o local. O computador remoto segue essa
escolha e não tem uma própria. Cada computador escolhe a pasta única dos arquivos que recebe (por padrão, Downloads): o
local nas **Configurações**, o remoto na janela dele. Use **Enviar
arquivo...** na área **Transferências** para escolher um arquivo, de até 64 MB. Acima de 256 KB comprimido, a aplicação
avisa que o envio será lento, com o tamanho e o tempo estimado, e pede confirmação. Vai um arquivo por vez, comprimido
e cifrado como o texto copiado, e ele fica em pausa enquanto um texto copiado é enviado, continuando sozinho depois.
Enquanto chega, o arquivo tem um nome temporário (`~ponte-....parcial`) na pasta; só ganha o nome depois de conferido,
nunca substitui um arquivo existente (vira `nome (1).ext`) e nunca é aberto. Se o cabo ou o canal cair, o envio continua
de onde parou quando o canal voltar. **Cancelar arquivo**, em qualquer um dos computadores, o interrompe e apaga o que
já tinha chegado.

Antes do primeiro uso, valide o canal do adaptador, com a Ponte fechada no computador local, executando nos dois
computadores, ao mesmo tempo, em um console:

```
java -jar kvm.jar --teste-canal
```

No computador local, `--porta=COM3 --velocidade=115200` substituem os valores memorizados. O teste não envia teclas
nem movimentos e não grava nada no adaptador.

As configurações ficam em `%APPDATA%\PonteTecladoMouse`. Para usar outra pasta: `-Dkvm.home=<pasta>`.

**Idioma:** a aplicação está em português do Brasil, inglês e espanhol do México. Na primeira vez, ela segue o idioma
do Windows (qualquer outro idioma usa o inglês). Para trocar, use **Idioma** em **Configurações → Aplicação** ou na
janela do computador remoto; o novo idioma vale ao reabrir a aplicação, que se oferece para isso.

**Apagar dados e encerrar**, em **Configurações** (ou na janela do computador remoto), apaga tudo o que a aplicação
gravou no computador e a encerra: a pasta de configurações, com a identidade do canal e o registro em arquivo, o
início com o Windows e as bibliotecas que o JNA e o FlatLaf extraem na pasta temporária. Só o `.jar` fica. Ao abrir
de novo, ela começa como na primeira vez, e o pareamento precisa ser refeito.

Com uma janela de administrador em primeiro plano, o Windows não permite reter as entradas, e o controle volta
ao computador local. Para usar o computador remoto nessa situação, execute a aplicação como administrador.

## Linha de comando

```
javaw -jar kvm.jar [opções]
```

Sem opções, a aplicação abre no papel memorizado, que na primeira execução é o de computador local. As opções que
escrevem no console, como `--versao` e `--teste-canal`, precisam de `java` no lugar de `javaw`.

| Opção | Efeito |
|---|---|
| `--papel=local` ou `--papel=remoto` | Escolhe o papel deste computador, memoriza-o e abre a aplicação nele |
| `--teste-canal[=segundos]` | Testa o canal do adaptador no papel memorizado, mostra o resultado no console e encerra, sem abrir a aplicação. Dura 20 segundos, ou o tempo indicado, entre 1 e 3600 |
| `--porta=COM3` | No teste do canal, no computador local, usa esta porta no lugar da memorizada |
| `--velocidade=115200` | No teste do canal, no computador local, usa esta velocidade no lugar da memorizada |
| `--versao` | Mostra a versão e o commit de origem e encerra, sem abrir a aplicação |

- `--papel` pode ser combinado com `--teste-canal`: o papel é memorizado e o teste usa o novo papel.
- `--porta` e `--velocidade` não mudam as configurações e são ignoradas fora do teste do canal.
- O teste do canal usa a porta: no computador local, só com a Ponte fechada. Ele não envia teclas nem movimentos e
  não grava nada no adaptador.

A pasta das configurações é uma propriedade do Java, indicada antes de `-jar`:

```
javaw -Dkvm.home=C:\caminho\da\pasta -jar kvm.jar
```

**Códigos de saída:** 0 em caso de sucesso; 1 se o teste do canal falhar ou receber um valor inválido, ou se a
aplicação não puder ser aberta; 2 para uma opção desconhecida ou um papel inválido. Nos erros de opção, a lista das
opções é mostrada.

## Telas

As imagens mostram a aplicação sem conexão com o adaptador. Conectada, a situação e os botões de ação passam a
refletir o uso.

### Janela principal

![Janela principal, ainda desconectada](docs/imagens/pt-BR/tela-principal.png)

Abre ao iniciar a aplicação no computador local e é atualizada continuamente.

- **Cabeçalho:** o estado em destaque (Desconectado, Local, Remoto ou Falha), com o ícone dele e se os portais estão
  armados e se o ponteiro está travado, a última mensagem e o lembrete do atalho de emergência. Os portais são
  armados ao conectar; **Desarmar portais** desliga a passagem pela borda, e **Armar portais** a religa, por exemplo
  depois do atalho de emergência. **Liberar controle** devolve o teclado e o mouse ao computador local, desarma os
  portais e tira a trava do ponteiro, a qualquer momento.
- **Conexão:** porta, velocidade e endereço do adaptador. **Conectar** usa esses valores; **Localizar** procura o
  adaptador nas portas disponíveis.
- **Situação:** o monitor local de onde o ponteiro saiu, o monitor e a posição do ponteiro no computador remoto (exata,
  estimada ou real), os comandos confirmados e pendentes do adaptador, as luzes do teclado remoto, o programa do
  computador remoto e o movimento automático, com o tempo até o próximo movimento.
- **Monitores:** ao lado da situação, nome, posição e tamanho de cada monitor do computador local.
- **Transferências:** copiar e colar e arquivos, cada um com a sua situação, barra de progresso e botão de cancelar:
  **Enviar cópia** aparece quando um texto grande copiado espera a confirmação, e **Enviar arquivo...** escolhe um
  arquivo a enviar.
- **Ações:** enviar Ctrl+Alt+Del, levar o ponteiro ao centro do monitor principal remoto, iniciar e parar o movimento
  automático, calibrar os monitores remotos, ler e gravar a velocidade do adaptador e abrir as configurações. Os
  botões que dependem do adaptador ficam indisponíveis sem conexão; o movimento automático pode ser ligado antes e
  espera a conexão.
- **Registro:** os eventos com horário, como conexões, trocas de controle e falhas. Nunca contém o que é digitado.

### Ícone da bandeja

Mostra o estado por cor e forma. O menu do ícone abre a janela, conecta ou desconecta, arma ou desarma os portais,
libera o controle, envia Ctrl+Alt+Del, inicia e para o movimento automático e encerra a aplicação.

| Ícone | Estado |
|---|---|
| <img src="docs/imagens/icone-desconectado.png" width="24" alt="Círculo cinza"> | Desconectado |
| <img src="docs/imagens/icone-local.png" width="24" alt="Monitor verde vazado"> | Local, com os portais desarmados |
| <img src="docs/imagens/icone-local-armado.png" width="24" alt="Monitor verde cheio"> | Local, com os portais armados |
| <img src="docs/imagens/icone-remoto.png" width="24" alt="Seta azul"> | Remoto: teclado e mouse no computador remoto |
| <img src="docs/imagens/icone-falha.png" width="24" alt="X vermelho"> | Falha: o controle voltou ao computador local |

### Configurações

Aberta pelo botão **Configurações**, com as abas à esquerda. Passar o mouse sobre o **?** ao lado de cada item explica o item e mostra seus
limites, e o botão **Padrão** restaura o padrão dele. **Restaurar todos os padrões** vale para todas as abas, e nada
muda até **Salvar**; **Cancelar** descarta as alterações.

**Mostrar opções avançadas**, no rodapé, mostra ou esconde as opções que dificilmente precisam mudar, inclusive a aba
Avançadas. Começa desmarcado e é lembrado, mesmo depois de **Cancelar**. À vista, cada opção avançada tem uma faixa
fina na cor de destaque do tema, na margem esquerda, e a ajuda dela diz que é avançada. Escondidas, as opções
continuam valendo: enquanto estão escondidas, a escolha informa quantas estão fora do padrão, como em "Mostrar opções
avançadas (alteradas: 3)", e **Restaurar todos os padrões** também as restaura. Se **Salvar** recusar um valor, a
janela mostra o item, avançado ou não. As imagens mostram todas as opções, com a escolha marcada.

**Conexão:** porta, velocidade e endereço usados ao iniciar, a busca automática do adaptador, as portas que ela deve
evitar e a reconexão após uma falha.

![Aba Conexão das configurações](docs/imagens/pt-BR/configuracoes-conexao.png)

**Monitores e portais:** à esquerda, os monitores locais em sua disposição real e todos os monitores do computador
remoto, numerados como "Remoto 1", "Remoto 2". Arraste o computador remoto para o lado onde ele fica; ele se posiciona
de frente para os portais, em laranja, com as bordas de chegada em verde e uma faixa que liga as duas. Os monitores
fora da saída ou da chegada ficam esmaecidos, e um clique em um monitor o inclui ou retira. À direita, reproduza os
monitores do computador remoto, com resolução e monitor principal. Abaixo, as regras dos portais: quais bordas, os
monitores locais de saída, os monitores remotos de chegada, quando desarmá-los e restaurá-los, as distâncias que
evitam passagens acidentais e o brilho na borda. Com o programa do computador remoto em uso, os monitores são
informados por ele.

![Aba Monitores e portais das configurações](docs/imagens/pt-BR/configuracoes-tela-e-portais.png)

**Mouse, teclado e atalhos:** sensibilidade do ponteiro, roda, botões laterais, teclas multimídia, sincronização de
Num, Caps e Scroll Lock e os quatro atalhos.

![Aba Mouse, teclado e atalhos das configurações](docs/imagens/pt-BR/configuracoes-mouse-teclado-atalhos.png)

**Movimento automático:** ligar ao iniciar a aplicação, o movimento e o intervalo. **Personalizado** usa o movimento
do campo ao lado: passos x,y em pixels do computador remoto, com x positivo para a direita e y positivo para baixo,
separados por ponto e vírgula. Por exemplo, `20,0; 0,20; -20,0` faz três lados de um quadrado, e a aplicação
acrescenta o quarto, de volta ao ponto de partida; a ajuda (**?**) do item traz o formato e os exemplos. O movimento
parte de onde o ponteiro estiver, e passos longos são feitos aos poucos. **Desenhar...** abre uma folha do tamanho
dos monitores do computador remoto, que aparecem nela: escolha uma forma (livre, reta, retângulo, quadrado, círculo,
elipse, triângulo, losango ou estrela) e arraste sobre a folha. Ctrl + roda do mouse, ou os botões abaixo dela,
aproximam e afastam. O texto do movimento aparece embaixo e pode ser editado ali mesmo, com o desenho acompanhando.
Só os campos do movimento e do intervalo escolhidos ficam habilitados.

![Aba Movimento automático das configurações](docs/imagens/pt-BR/configuracoes-movimento-automatico.png)

**Aplicação:** iniciar com o Windows, comportamento ao minimizar e ao fechar, notificações, tamanho do registro,
gravação do registro em arquivo, o idioma, o tema e o papel deste computador.

![Aba Aplicação das configurações](docs/imagens/pt-BR/configuracoes-aplicacao.png)

**Programa remoto:** uso do programa do computador remoto, velocidade do ponteiro com a posição real, os dois
sentidos de copiar e colar e os dois sentidos do envio de arquivos, desligados por padrão, o limite acima do qual o
texto copiado e os arquivos pedem confirmação, e a pasta dos arquivos recebidos neste computador. As configurações que
valem para os dois computadores ficam só aqui, e o computador local as informa ao remoto; cada computador tem a sua
pasta.

![Aba Programa remoto das configurações](docs/imagens/pt-BR/configuracoes-programa-remoto.png)

**Avançadas:** tempos de espera, limites da fila de envio e a forma de enviar os botões do mouse. Em geral, não
precisam ser alterados, e a aba só aparece com **Mostrar opções avançadas** marcado.

![Aba Avançadas das configurações](docs/imagens/pt-BR/configuracoes-avancadas.png)

### Temas

A configuração **Tema**, na aba Aplicação, muda a aparência de todas as janelas, inclusive a barra de título, na hora
e sem reabrir. O tema escolhido já aparece com as configurações abertas; **Cancelar** volta ao gravado.
**Automático**, o padrão, segue o modo claro ou escuro do Windows, e o alto contraste, se estiver ligado nele. Todo
tema mantém o texto legível, com contraste de pelo menos 4,5:1 (7:1 no alto contraste). O ícone da bandeja e o
brilho na borda não mudam com o tema.

![A janela principal em cada tema](docs/imagens/pt-BR/temas.png)

### Calibrar monitores

Com mais de um monitor no computador remoto e sem o programa dele, o botão **Calibrar monitores** abre um assistente.
Para cada monitor, a aplicação leva o ponteiro de uma borda à oposta, e o usuário ajusta o deslocamento até que ele encoste
nela. Ao final, o ponteiro percorre os monitores para conferência. Só fica disponível com o adaptador conectado e o
controle no computador local; com o assistente aberto, os portais não funcionam.

### Janela do computador remoto

![Janela do papel de computador remoto, procurando o adaptador](docs/imagens/pt-BR/tela-computador-remoto.png)

Aparece quando a aplicação é executada com `--papel=remoto`. Fechar a janela não a encerra; ela continua na bandeja.

- **Situação:** "Adaptador não encontrado", "Aguardando o computador local", "Conectado ao computador local",
  "Versão incompatível com a do computador local" ou "Desativado por dados com marca inválida", com o motivo
  quando há um problema.
- **Monitores informados ao computador local:** posição, tamanho e escala de cada monitor deste computador.
- **Transferências:** copiar e colar e arquivos, nos sentidos escolhidos no computador local, com as barras de
  progresso, **Enviar cópia**, **Cancelar cópia**, **Enviar arquivo...** e **Cancelar arquivo**. Abaixo, a pasta dos
  arquivos recebidos neste computador, que é escolha dele.
- **Ações:** **Usar como computador local** reabre a aplicação no papel normal; **Idioma** escolhe o idioma, que vale
  ao reabrir; **Tema** escolhe o tema deste computador, na hora; **Encerrar** a fecha.
- **Registro:** os eventos deste lado.

## Privacidade e segurança

- **O que é digitado não é armazenado**, e a aplicação não usa a rede. O registro de eventos fica na memória e, se
  ativado em **Configurações → Aplicação** (uma opção avançada), também em `registro.txt`, na pasta de configurações,
  com o mesmo conteúdo.
- **Copiar e colar** só funciona nos sentidos permitidos no computador local. O texto vai pelo cabo do adaptador, e
  o registro mostra só o tamanho, nunca o conteúdo.
- **Arquivos** só são enviados quando você os escolhe, e só nos sentidos permitidos no computador local. Chegam
  somente à pasta escolhida: nomes recebidos não apontam para fora dela, nenhum arquivo é substituído e nada é aberto
  ou executado. O registro mostra o nome e o tamanho, nunca o conteúdo.
- **O canal entre os computadores é cifrado e autenticado** (ChaCha20-Poly1305), com chaves novas a cada conexão, e
  só funciona entre computadores pareados. A identidade de cada um fica em `canal.chave`, protegida pelo Windows para
  o usuário.
- **Com o controle local**, teclado e mouse funcionam normalmente. A aplicação só reconhece os atalhos e a chegada do
  ponteiro à borda.
- **Com o controle remoto**, as entradas vão direto ao adaptador, e o ponteiro local fica oculto até a volta. A janela e
  o ícone da bandeja mostram qual computador está em uso.
- **Só o teclado e o mouse físicos** controlam o computador remoto. Entradas geradas por programas, como o teclado
  virtual, o AutoHotkey ou um programa de acesso remoto ao computador local, nunca são enviadas a ele nem acionam
  atalhos ou portais. Com o controle remoto, elas são descartadas.
- **No computador remoto**, a aplicação usa o canal do adaptador sozinha: outros programas não leem o que chega nem
  enviam por ele. Os nomes recebidos do computador remoto aparecem sempre como texto simples.
- **Se a aplicação for encerrada à força**, um pequeno processo auxiliar devolve o ponteiro, tenta soltar as
  teclas e termina.

Use em computadores próprios ou com a autorização do responsável.

## Código

Em `src/main/java/br/com/rafaelbiasi/kvm`:

- `base`: registro, versão e arquivos gravados pela aplicação, usados por todos os pacotes
- `core`: regras de travessia, retorno, teclado, sessão e monitores, sem dependência do Windows ou do adaptador
- `adapter`: protocolo do CH9329, fila de envio, busca e reconexão, e o canal pelo adaptador no computador local
- `channel`: canal de dados com o programa do computador remoto (formato, confirmação e reenvio)
- `remote`: o papel de computador remoto, sem dependência do Windows
- `clipboard`: copiar e colar pelo canal, igual nos dois papéis
- `files`: envio de arquivos pelo canal, igual nos dois papéis e sem dependência do Windows
- `windows`: direcionamento do teclado e do mouse, ponteiro, execução única e processo auxiliar de recuperação
- `i18n`: idiomas e textos; as traduções estão em `src/main/resources/br/com/rafaelbiasi/kvm/i18n`
- `config` e `ui`: configurações e interface, com os temas desenhados pelo [FlatLaf](https://www.formdev.com/flatlaf/)

Cada pacote só usa os das camadas abaixo dele, o que o `ArchitectureTest` confere a cada build.

O protocolo do adaptador está no Anexo A da [especificação](docs/especificacao-funcional.md), e o do canal, no
Anexo B. Orientações para agentes de código estão em [AGENTS.md](AGENTS.md).

As imagens das janelas e dos ícones, em `docs/imagens`, são refeitas por um comando, depois de commitar a mudança
na interface, para que a versão no título não apareça "com alterações". As janelas são capturadas em português, em
`docs/imagens/pt-BR`, para este LEIAME, e em inglês, em `docs/imagens/en-US`, para o README:

```
./mvnw test -Dtest=DocumentationImages -Dkvm.capturas=true
```

Ele monta só as janelas, com as configurações padrão e uma pasta temporária: não usa o adaptador, não captura teclado
e mouse e pode rodar com a Ponte aberta. As janelas aparecem por alguns segundos, e o registro delas mostra os
monitores do computador em que o comando roda. `ligacao.jpg` e `demonstracao.gif` são feitas à mão.

O comando também grava em `textos.txt`, na pasta de cada idioma, os textos que as imagens mostram. Quando a interface passa a
mostrar outros, ou um ícone muda, os testes avisam no commit e no CI que as imagens estão desatualizadas, sem impedir
o commit.

### Testes em laço

Com as duas pontas do cabo do adaptador no mesmo computador, um conjunto de testes usa o adaptador real nos dois
papéis: a porta serial, como computador local, e o USB, como computador remoto, com o programa do computador remoto
no canal real. Eles não rodam no commit nem no CI, só quando pedidos, com a Ponte fechada:

```
./mvnw test -Dtest=LoopbackAcceptance -Dkvm.laco=true
```

Durante os testes, cerca de dois minutos a 115200, uma janela escura cobre os monitores e o teclado e o mouse deste
computador ficam bloqueados: nada do que o adaptador digita ou clica chega aos programas abertos. **Esc** cancela. A
porta e a velocidade vêm das configurações da Ponte, que são só lidas, ou de `-Dkvm.laco.porta=COM3` e
`-Dkvm.laco.velocidade=115200`. Nada é gravado no adaptador, e a área de transferência não é tocada. O roteiro está no
Anexo C.8 da [especificação](docs/especificacao-funcional.md).

## Uso de IA

A aplicação foi desenvolvida com a ajuda de IA: o [Claude Code](https://claude.com/claude-code), da Anthropic,
escreveu código, testes e documentação sob a orientação do autor.

## Licença

[MIT](LICENSE).
