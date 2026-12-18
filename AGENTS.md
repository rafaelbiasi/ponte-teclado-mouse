# Orientações para agentes

Ponte de Teclado e Mouse: alternativa ao Synergy, em Java 21 com Swing (aparência do FlatLaf) e JNA, que leva o teclado e o mouse a um segundo
computador por meio de um adaptador CH9329. Só funciona no Windows. O uso está em [README.md](README.md), em inglês, e em [LEIAME.md](LEIAME.md), em português.

## Especificação

[docs/especificacao-funcional.md](docs/especificacao-funcional.md) define o comportamento. Leia a parte relacionada
antes de alterar uma regra.

- Ao mudar um comportamento, atualize a especificação na mesma alteração, e o README e o LEIAME se o uso mudar.
- Não renumere requisitos (`RF`, `RQ`) nem critérios de aceitação (`CA`). Os novos recebem o próximo número livre.
- Em conflito entre requisitos, vale a ordem dos princípios da seção 1.1. O primeiro é nunca deixar o usuário sem o
  controle do computador local.

## Versão

Todo PR que muda o que o usuário recebe no `kvm.jar` já traz a nova versão no `<version>` do `pom.xml`, seguindo o
[Versionamento Semântico 2.0.0](https://semver.org/lang/pt-BR/) (`MAJOR.MINOR.PATCH`). Cada PR sobe a versão uma vez, pelo
maior nível entre suas mudanças, e zera os níveis à direita. Parta da versão que está na `main`, não da do seu branch.

| Nível | Quando | Exemplos |
|---|---|---|
| `MAJOR` (2.0.0) | Mudança incompatível: algo que funcionava deixa de funcionar ou exige ação do usuário | Remover ou renomear uma configuração, opção de linha de comando ou atalho sem migração em `SettingsMigration`; formato do canal que não conversa com a versão anterior do outro computador; abandonar um requisito do sistema |
| `MINOR` (1.1.0) | Funcionalidade nova ou alteração de comportamento compatível com o que existe; também marcar algo como obsoleto | Configuração, tela, idioma ou requisito `RF` novo; melhoria de um comportamento existente |
| `PATCH` (1.0.2) | Correção de erro, sem mudar o que está especificado | Correção de falha, de texto errado ou de desempenho; atualização de dependência sem efeito visível |

- Não sobe a versão o PR que só mexe em documentação, testes, CI, formatação ou refatoração sem efeito para o usuário;
  o `release.yml` então só reaponta a tag da versão atual (veja o CONTRIBUTING).
- Na dúvida entre dois níveis, escolha o maior. Não pule números, não use sufixos (`-SNAPSHOT`, `-rc`) e não reutilize
  uma versão já publicada com conteúdo diferente do que está na `main`.
- Uma mudança que quebra o canal ou o arquivo de configurações é `MAJOR`, a menos que a migração ou a negociação com
  a versão anterior a deixe compatível.
- Diga no PR o nível escolhido e o motivo, em uma linha (por exemplo, "MINOR: configuração nova").
- Ao subir a versão, confira se algum documento a cita (`grep` pela versão antiga) e atualize junto.

## Comandos

```
./mvnw test
./mvnw test -Dtest=ControllerTest
./mvnw spotless:apply
./mvnw package
./mvnw test -Dtest=DocumentationImages -Dkvm.capturas=true
./mvnw test -Dtest=LoopbackAcceptance -Dkvm.laco=true
```

`spotless:apply` formata o código (google-java-format, estilo AOSP); `./mvnw verify` falha se algo estiver fora do
formato. `package` gera `target/kvm.jar`. O penúltimo refaz as imagens de `docs/imagens` usadas no README e no LEIAME (as janelas em
`en-US` e `pt-BR`; veja a seção Código do LEIAME); rode-o quando a interface mudar, depois do commit; o hook e o CI avisam se as imagens ficarem
desatualizadas (`DocumentationImagesCurrentTest`). O `mvnw` é o Maven Wrapper: usa o Maven 3.9.16,
baixado na primeira vez para `~/.m2/wrapper`, e precisa só do Java.

A compilação passa pelo Error Prone, com as opções de `.mvn/jvm.config`: os avisos dele não param o build, os erros
sim. O `verify` também gera a cobertura dos testes, pelo JaCoCo, em `target/site/jacoco/index.html`.

Ao fazer o merge de um PR na `main`, o workflow `release.yml` publica o `kvm.jar` e o `kvm.jar.sha256` na release
`v<versão do pom.xml>`, sem o cache do Maven e com o Maven baixado conferido (ao mudar a versão do Maven, atualize o
hash no `release.yml`); se ela já existe, a tag passa para o commit do merge e os dois são
substituídos (veja o CONTRIBUTING).

O último são os testes de aceitação em laço (`src/test/java/.../loopback`, Anexo C.8 da especificação): o adaptador
real com as duas pontas do cabo neste computador. Não rodam no commit nem no CI; só quando o usuário pedir.

## Estrutura

Código em `src/main/java/br/com/rafaelbiasi/kvm`, testes em `src/test/java`, nos mesmos pacotes.

| Pacote | Conteúdo |
|---|---|
| raiz | `Main` (escolhe o papel e inicia) |
| `local` | Papel de computador local: `Application` (liga as partes, vigia a captura e encerra) |
| `base` | `EventLog` e `LogFile` (registro na memória e em arquivo), `Version` e `StoredData` (arquivos gravados pela aplicação e sua remoção) |
| `core` | Regras. `Controller` decide, com `RemoteKeyboard` (teclado no computador remoto), `LockSync` (Num, Caps e Scroll Lock), `RemoteProgram` (o que o programa do computador remoto informa), `PositionSource` (fontes de posição), `LateMoves` (movimentos em trânsito), `CalibrationMoves` (movimentos da calibração), `GlowControl` (brilho mostrado e pedido ao computador remoto), `SessionWatch` (sessão do Windows suspensa e sua volta), `Drain` (teclas e botões retidos até a soltura), `Crossing` (etapas da ida e da volta), `Jiggler`, `JigglePattern` e `JigglePath` (movimento automático) e `Hints` (orientações enquanto algo espera a soltura); `RemotePointer`, `RemoteMouse` (botões e rodas) e `ScreenLayout` cuidam do ponteiro e das telas remotas; `Glow` descreve o brilho na borda |
| `adapter` | `Ch9329` e `Exchange` (protocolo), `AdapterLink` (fila de envio), `ConnectionManager` (conexão, busca e reconexão), `LocalChannel` (o canal pelo adaptador, no computador local) |
| `windows` | `WindowsInput` (ganchos, Raw Input e eventos do sistema), `SystemCursor`, `SingleInstance`, `Guard`, `WindowsClipboard`, `WindowsVault` e `EdgeGlowWindow` (brilho na borda) (nos dois papéis); no papel de computador remoto, `WindowsHidPort` e `WindowsRemoteDesktop` |
| `channel` | Canal com o programa do computador remoto: `Segment` e `Message` (formato), `Endpoint` (apresentação e cifra), `ReliableStream` (fragmentos, confirmação e reenvio), `Handshake` (troca de chaves), `Pairing` (identidade e pareamento) e `SessionKeys` (cifra) |
| `remote` | Papel de computador remoto: `RemoteAgent` e `RemoteApplication`, sem dependência do Windows |
| `clipboard` | `ClipboardSync`: copiar e colar pelo canal, igual nos dois papéis e sem dependência do Windows |
| `files` | `FileTransfer` (envio e recebimento, com a retomada) e `FileNames` (nomes recebidos): arquivos pelo canal, iguais nos dois papéis e sem dependência do Windows |
| `config` | `SettingDefs`: o catálogo das configurações, com padrão e limites; `Settings`: os valores em uso e o arquivo; `SettingsConflicts` (valores incompatíveis entre si) e `SettingsMigration` (arquivos de versões antigas); as opções de enum (`OnClose`, `Role`, `Reach` etc.); `Theme` (temas que podem ser escolhidos) |
| `ui` | Janelas e bandeja; `Palette` (cores de cada tema) e `Appearance` (aplica o tema e reúne cartões, títulos e botões de destaque) |
| `i18n` | `Language` (idiomas e o do sistema) e `Texts` (textos de `textos_<idioma>.properties`, em `src/main/resources`); `Labeled` (opção com texto) |

- Cada pacote só usa os das camadas abaixo dele: `i18n`, `base`, `core` e `config`, `channel`, `clipboard` e
  `files`, `adapter`, `remote`, `windows` e, por último, `ui`, `local` e a raiz. Na mesma camada, só `core` e `config`, e
  `ui`, `local` e a raiz, usam um ao outro. `ArchitectureTest` confere isso e onde cada biblioteca pode ser usada; um pacote
  novo precisa entrar nas camadas dele.
- `core` não usa Windows nem porta serial. Ele fala com o exterior por `LocalDesktop` e `RemoteSink`, simulados nos
  testes por `Bench`.
- Uma configuração nova é uma constante em `SettingDefs`, incluída em `SettingDefs.ALL`. A janela de configurações a mostra
  sozinha. A exceção é `ADAPTER_SEEN`, gravada pela própria aplicação (RF-109).
- Uma configuração que valha para os dois computadores fica só no computador local, que a informa ao computador
  remoto pelo canal, como copiar e colar e o brilho na borda (RF-154). A janela do computador remoto não ganha
  escolhas desse tipo. A exceção é a pasta dos arquivos recebidos, que é de cada computador (RF-160).
- Na interface, as cores vêm do tema em uso (`Appearance.palette()` ou as chaves `Kvm.*` do `UIManager`), lidas no
  desenho ou pelos estilos do FlatLaf, para acompanhar a troca de tema com as janelas abertas (RF-157). Não fixe cores
  nas janelas; o ícone da bandeja é a exceção.
- `tmp/` é uma pasta local, fora do Git e do build. Não a altere.
- O hook `.githooks/pre-commit` (ativado por `git config core.hooksPath .githooks`) confere, em uma cópia do que está
  incluído no commit (`target/pre-commit`), a formatação dos arquivos Java, a compilação e os testes. Se encontrar
  algo, o commit não é feito; a formatação já fica corrigida nos arquivos, para revisar e incluir. Corrija a causa e
  commite de novo; não use `--no-verify` sem pedido do usuário.

## Threads

| Thread | Papel |
|---|---|
| `captura` | Ganchos, mensagens do Windows e regras do `Controller`. **Nunca pode esperar** pelo adaptador, pela porta ou pela interface |
| `adaptador` | Única que usa a porta durante a conexão |
| `conexao` | Conectar, buscar, reconectar e mudar a velocidade |
| `vigia` | A cada 100 ms, verifica a captura e aciona `Controller.tick` na thread de captura |
| `canal`, `canal-leitura` | Somente no papel de computador remoto: envio e leitura do canal pelo HID do adaptador |
| `registro` | Nos dois papéis: grava o registro em arquivo, se ativado. Ninguém espera por ela |
| `area-transferencia` | Nos dois papéis: lê e grava a área de transferência. As threads do canal só entregam o que chega e nunca esperam por ela |
| `arquivos` | Nos dois papéis: lê e grava os arquivos enviados e recebidos. As threads do canal só entregam o que chega e nunca esperam por ela |
| `brilho` | Nos dois papéis: desenha o brilho na borda; no computador remoto, só depois do primeiro pedido. Desenha só o pedido mais recente, e ninguém espera por ela |
| EDT | Interface |

- Fora da thread de captura, chame os comandos do `Controller` por `Application.control`. As consultas e
  `Controller.fail` aceitam qualquer thread.
- Em uma falha, o controle é devolvido primeiro. Só depois se trata do adaptador.

## Comportamentos que já causaram erros

- **Movimento em trânsito:** ao devolver o controle, o Windows ainda pode entregar movimentos calculados a partir da
  posição antiga do ponteiro. `Controller.lateMove` os descarta.
- **Mensagem espontânea:** o CH9329 envia a situação (`81`) sem pedido quando Num, Caps ou Scroll Lock muda. Não é a
  resposta do comando em andamento. O mesmo vale para os dados do canal (`87`), que podem chegar a qualquer momento.
- **Quadro sem cabeçalho:** o CH9329 pode perder o `57 AB` de um quadro `87`. `FrameReader` descarta o resto em vez de
  tratá-lo como resposta inválida, que derrubaria a conexão.
- **Canal:** nunca é falha (RF-121). O canal é atendido pela thread `adaptador` entre os comandos, e o `Controller`
  recebe as informações dele pela thread de captura, por `input.post`. Mensagens grandes, como o texto da área de
  transferência, vão por `Endpoint.bulk()`, que só usa o canal quando nada mais tem a enviar (RF-135).
- **Blocos do canal seguidos:** o CH9329 responde `86` a um bloco do canal e mesmo assim o perde, se o próximo chegar
  antes dessa resposta ou se o outro sentido estiver muito ocupado (Anexo A.9). Por isso, um bloco só vai depois da
  resposta do anterior, e as confirmações dos dados de menor prioridade são acumuladas fora do controle.
- **Travas:** o computador local repete só as *mudanças* informadas pelo computador remoto, para não desfazer o
  que ele ainda não confirmou.
- **Mensagens absolutas:** fora da tela principal do computador remoto, qualquer uma puxa o ponteiro de volta. Use
  relativas, inclusive para botões, roda e soltura.
- **Constantes de ponteiro no JNA:** `Pointer.createConstant(-1)`, com `int`, vira `0xFFFFFFFF` em 64 bits, e o
  Windows recusa o `HWND_TOPMOST` sem erro aparente. Use `-1L`.
- **Entradas próprias:** teclas geradas pela aplicação levam a marca `OWN_INPUT`, para que os ganchos as ignorem.

## Cuidados com o equipamento

- Executar a aplicação com as configurações padrão **conecta ao adaptador real e move o ponteiro do computador
  remoto**. Para testar sem isso, use `-Dkvm.home=<pasta temporária>` com um `configuracoes.properties` que contenha
  `conectar.ao.iniciar=false`.
- Antes de usar a porta, simular entradas ou compilar em `target`, verifique se o usuário está com a aplicação aberta.
  Se estiver, compile em uma cópia do projeto.
- Não grave configurações no adaptador (`09`) sem pedido explícito.
- `--teste-canal` usa a porta: só com a Ponte fechada no computador local.
- Os testes em laço usam a porta e o adaptador e bloqueiam o teclado e o mouse deste computador enquanto rodam: só
  com pedido do usuário, a Ponte fechada e as duas pontas do cabo neste computador. Esc cancela. Todo quadro passa
  pelo `FrameGuard`, que recusa gravação no adaptador, reinício, teclas multimídia, a tecla Windows, Ctrl+Alt+Del e
  Esc; não o afrouxe.
- O que não foi testado com o computador remoto deve ser informado como não testado.

## Convenções

- Comentários e documentação técnica em português do Brasil. Identificadores em inglês.
- Interface, mensagens e registro em pt-BR, en-US e es-MX (RF-149): nenhum texto visível fica no código. Cada um é uma
  chave em `Texts.get`, presente nos três `textos_*.properties` com os mesmos `%s`/`%d`; `TextsTest` confere. Uma
  opção de enum implementa `Labeled`, com a chave `Classe.CONSTANTE`; uma configuração usa `setting.<chave>`. O
  arquivo de configurações e as opções de linha de comando não mudam com o idioma.
- README em inglês e LEIAME em português, com o mesmo conteúdo.
- Comentários curtos, que expliquem o motivo, com o requisito quando ajudar, como `(RF-59)`.
- Os pacotes `i18n`, `base`, `core`, `config`, `channel`, `clipboard` e `files` são `@NullMarked` (no
  `package-info.java`): nada neles é nulo, salvo o marcado com `@Nullable` (JSpecify), e o NullAway confere na
  compilação. Um campo preenchido fora do construtor, mas sempre antes do uso, leva
  `@SuppressWarnings("NullAway.Init")`; uma suposição que o código já faz, como um ponto sempre dentro das telas, vira
  `Objects.requireNonNull`. Os demais pacotes ainda não são conferidos; os testes, nunca.
- Sem novas dependências sem necessidade clara.
- Uma mudança de regra ou correção de erro vem com teste. O nome do teste descreve o comportamento.
- O registro nunca contém o que o usuário digita, e a aplicação não usa a rede.
