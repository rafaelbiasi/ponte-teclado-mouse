# Como contribuir

O comportamento da aplicação está na [especificação funcional](docs/especificacao-funcional.md). Ao mudar uma regra,
atualize a especificação na mesma alteração. As convenções do código estão em [AGENTS.md](AGENTS.md).

## Comandos

```
mvn test
mvn spotless:apply
mvn verify
```

O `mvn verify` compila, testa, gera `target/kvm.jar` e falha se algum arquivo Java estiver fora do formato
(google-java-format, estilo AOSP). Para corrigir a formatação de uma vez, use `mvn spotless:apply`.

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

Para commitar mesmo assim, use `git commit --no-verify` (no IntelliJ IDEA, desmarque *Run Git hooks*). Sem Maven
disponível, o commit segue com um aviso.
