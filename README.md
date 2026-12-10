# Ponte de Teclado e Mouse

> **In English:** one keyboard and one mouse for two computers on the same desk. Push the pointer past the screen edge
> to move from one to the other, as in Synergy, with no KVM button to press. A Java 21 application on the local Windows
> computer sends the input over a serial port to a CH9329 adapter, which the other computer sees as a standard USB
> keyboard and mouse. It supports multiple monitors on both sides, an emergency shortcut and automatic recovery from
> failures. The interface and the documentation are in Brazilian Portuguese.

Um só teclado e um só mouse para dois computadores na mesma mesa. Basta empurrar o ponteiro pela borda da tela para
passar de um ao outro, como no Synergy, sem o botão de alternância de um KVM comum.

![O ponteiro passa de um computador ao outro pela borda da tela, e um texto é digitado em cada um](docs/imagens/demonstracao.gif)

A ideia é ganhar produtividade unindo um programa a um dispositivo físico:

- no **computador local**, esta aplicação decide para onde vão o teclado e o mouse;
- um **adaptador CH9329** os leva por cabo ao outro, o **computador remoto**, que o reconhece como teclado e mouse USB.

No computador remoto, a instalação não é necessária. Opcionalmente, a mesma aplicação pode ser executada nele, no
papel de computador remoto: os dois lados conversam pelo próprio adaptador, e as telas e a posição real do ponteiro
passam a ser informadas automaticamente. Também é possível copiar e colar texto entre os dois computadores, se
permitido nos dois. Outros recursos estão [em estudo](docs/evolucao-comunicacao-bidirecional.md).
O comportamento atual está na [especificação funcional](docs/especificacao-funcional.md).

## Adaptador

![Cabo com o CH340 em uma ponta e o CH9329 na outra](docs/imagens/ligacao.png)

O adaptador é um cabo USB com dois chips. A ponta **CH340** vai ao computador local e aparece nele como porta serial.
A ponta **CH9329** vai ao computador remoto, que a reconhece como teclado e mouse USB comuns, sem driver.

## Gerar e executar

Requer Windows de 64 bits, Java 21 e Maven.

```
mvn package
javaw -jar target/kvm.jar
```

Também é possível executar a classe `br.com.rafaelbiasi.kvm.Main` pela IDE. Só pode haver uma execução por vez.

Para contribuir, veja [CONTRIBUTING.md](CONTRIBUTING.md).

## Usar

Ao abrir, a aplicação conecta ao adaptador (por padrão, COM3 a 115200) e arma os portais. Com o computador remoto à
esquerda, que é o padrão, empurre o ponteiro pela borda esquerda para ir e pela borda direita dele para voltar.

- **Outros equipamentos seriais:** se o adaptador não responder, a aplicação o procura nas demais portas. Abrir a porta
  pode reiniciar alguns equipamentos, como um Arduino. Desligue-os no primeiro uso e depois os inclua em **Portas
  excluídas da busca**, nas configurações.
- **Vários monitores:** a saída pode ser por qualquer monitor, e a chegada é sempre no principal do outro
  computador, em altura proporcional à de saída. O lado e as telas do computador remoto ficam em **Configurações**,
  na aba "Tela e portais".
- **Várias telas no computador remoto:** desarme os portais e use **Calibrar telas**.
- **Num, Caps e Scroll Lock:** ficam sincronizados. O computador remoto assume a situação do computador local na ida
  e, durante o uso, as luzes do teclado acompanham o computador remoto. Pode ser desligado em **Configurações**.

| Atalho | Ação |
|---|---|
| Ctrl + Alt + Shift + F12 | Emergência: devolve o controle na hora e desarma os portais |
| Ctrl + Alt + Shift + F11 | Alterna o controle, na última posição do ponteiro em cada computador |
| Ctrl + Alt + Shift + F10 | Envia Ctrl+Alt+Del ao computador remoto |
| Ctrl + Alt + Shift + F9 | Leva o ponteiro ao centro da tela principal do computador remoto |

### No computador remoto (opcional)

Copie o mesmo `kvm.jar` e execute-o uma vez com o papel de computador remoto. O papel é memorizado.

```
javaw -jar kvm.jar --papel=remoto
```

Nesse papel, a aplicação não captura teclado e mouse nem usa portas seriais: ela fica na bandeja, informa ao
computador local as telas, a velocidade do ponteiro e, a 115200, a posição real do ponteiro. Com isso, a calibração
e o empurrão adicional deixam de ser necessários. Para voltar ao papel normal, use o botão da janela ou
`--papel=local`. Sem o programa, tudo funciona como antes.

**Copiar e colar** vem desligado. Para usá-lo, escolha o sentido nos dois computadores: no computador local, em
**Configurações → Programa remoto**; no computador remoto, na janela da aplicação. Só texto é enviado, e só o que for
copiado depois disso. Acima de 64 KB, o envio espera o botão **Enviar cópia**, e acima de 1 MB não acontece.
Senhas copiadas de gerenciadores de senhas não são enviadas.

Antes do primeiro uso, valide o canal do adaptador, com a Ponte fechada no computador local, executando nos dois
computadores, ao mesmo tempo, em um console:

```
java -jar kvm.jar --teste-canal
```

No computador local, `--porta=COM3 --velocidade=115200` substituem os valores memorizados. O teste não envia teclas
nem movimentos e não grava nada no adaptador.

As configurações ficam em `%APPDATA%\PonteTecladoMouse`. Para usar outra pasta: `-Dkvm.home=<pasta>`.

Com uma janela de administrador em primeiro plano, o Windows não permite reter as entradas, e o controle volta
ao computador local. Para usar o computador remoto nessa situação, execute a aplicação como administrador.

## Privacidade e segurança

- **O que é digitado não é armazenado**, e a aplicação não usa a rede. O registro de eventos fica só na memória.
- **Copiar e colar** só funciona se permitido nos dois computadores. O texto vai pelo cabo do adaptador, e o registro
  mostra só o tamanho, nunca o conteúdo.
- **Com o controle local**, teclado e mouse funcionam normalmente. A aplicação só reconhece os atalhos e a chegada do
  ponteiro à borda.
- **Com o controle remoto**, as entradas vão direto ao adaptador, e o ponteiro local fica oculto até a volta. A janela e
  o ícone da bandeja mostram qual computador está em uso.
- **Se a aplicação for encerrada à força**, um pequeno processo auxiliar devolve o ponteiro, tenta soltar as
  teclas e termina.

Use em computadores próprios ou com a autorização do responsável.

## Código

Em `src/main/java/br/com/rafaelbiasi/kvm`:

- `core`: regras de travessia, retorno, teclado, sessão e telas, sem dependência do Windows ou do adaptador
- `adapter`: protocolo do CH9329, fila de envio, busca e reconexão
- `channel`: canal de dados com o programa do computador remoto (formato, confirmação e reenvio)
- `remote`: o papel de computador remoto, sem dependência do Windows
- `clipboard`: copiar e colar pelo canal, igual nos dois papéis
- `windows`: direcionamento do teclado e do mouse, ponteiro, execução única e processo auxiliar de recuperação
- `config` e `ui`: configurações e interface

O protocolo do adaptador está no Anexo A da [especificação](docs/especificacao-funcional.md), e o do canal, no
Anexo B. Orientações para agentes de código estão em [AGENTS.md](AGENTS.md).

## Licença

[MIT](LICENSE).
