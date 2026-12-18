# Como contribuir

O comportamento da aplicação está na [especificação funcional](docs/especificacao-funcional.md). Ao mudar uma regra,
atualize a especificação na mesma alteração. As convenções do código estão em [AGENTS.md](AGENTS.md).

## Comandos

```
./mvnw test
./mvnw spotless:apply
./mvnw verify
```

O `mvnw` é o Maven Wrapper: baixa a versão do Maven usada pelo projeto na primeira vez e dispensa instalá-lo. No
Prompt de Comando, use `mvnw` sem o `./`. O `./mvnw verify` compila, testa, gera `target/kvm.jar` e falha se algum arquivo Java estiver fora do formato
(google-java-format, estilo AOSP). Para corrigir a formatação de uma vez, use `./mvnw spotless:apply`.

## Release

Ao fazer o merge de um PR na `main`, o workflow `.github/workflows/release.yml` gera o `kvm.jar` e o publica na release
`v<versão>`, com a versão do `pom.xml`, junto com o `kvm.jar.sha256`, no formato do `sha256sum`; o hash também vai nas
notas da release. Para uma release nova, mude a versão no PR, pelas regras da seção Versão do [AGENTS.md](AGENTS.md) (Versionamento Semântico). Se a versão não mudou, a tag dessa versão passa para o
commit do merge, e o `kvm.jar` e o `kvm.jar.sha256` da release existente são substituídos juntos. O job de release não
usa o cache do Maven: um cache gravado pelo workflow de um PR, no mesmo escopo, poderia levar dependências alteradas
ao jar publicado.

O job de release também confere o SHA-256 do Maven baixado pelo wrapper. A conferência fica só no workflow, e não em
`.mvn/wrapper/maven-wrapper.properties`, porque o `mvnw` do Git Bash, usado pelo hook de commit, baixa o `.tar.gz` em
vez do `.zip`, e o wrapper aceita um só hash. Ao mudar a versão do Maven em `distributionUrl`, atualize `MAVEN_URL` e
`MAVEN_SHA256` no passo **Conferir o Maven** do `release.yml`, com o SHA-256 do `.zip`; senão, a release falha com um
aviso. O hash só vale no download, que o passo faz com `mvnw --version`; depois, o arquivo volta ao que está no Git,
porque com ele alterado o build gravaria `alterado=true` no `kvm.jar` publicado (RF-146), e a janela mostraria a versão
"com alterações". O passo falha se a árvore não estiver limpa antes do build.

## Hook de commit

Ative uma vez, em cada cópia do repositório:

```
git config core.hooksPath .githooks
```

A cada commit, o hook confere o que está incluído no commit: a formatação dos arquivos Java, a compilação e os testes.
Ele trabalha em uma cópia, em `target/pre-commit`, sem interferir em uma execução aberta, e as alterações que ficaram
fora do commit não contam. Se encontrar algo, o commit não é feito:

- formatação: o hook já a corrige nos arquivos; revise com `git diff`, inclua com `git add` e commite de novo;
- compilação ou testes: ele mostra o erro.

Se as imagens do README e do LEIAME ficarem desatualizadas, o hook só avisa, e o commit é feito: elas são refeitas
depois dele, com o comando da seção Código do LEIAME.

Para commitar mesmo assim, use `git commit --no-verify` (no IntelliJ IDEA, desmarque *Run Git hooks*). O hook usa o
Maven Wrapper, ou o Maven indicado na variável `MAVEN_CMD`.
