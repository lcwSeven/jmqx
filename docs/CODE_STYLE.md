# JMQX Java Code Style & Engineering Standard

This document defines the coding, formatting, concurrency, and review standards for JMQX. Formatting and static checks are enforced automatically by **Spotless** and **Checkstyle** on every Maven build (`./mvnw -B test`).

## 1. Formatting & EditorConfig

The repository ships a root [.editorconfig](../.editorconfig) recognized by IntelliJ IDEA, VS Code, and most editors.

- **Encoding & line endings**: UTF-8, LF (`\n`), final newline required, no trailing whitespace.
- **Indentation**: 4 spaces for `.java` / `.xml` / `.sh`; 2 spaces for `.yml` / `.yaml` / `.json` / `.js` / `.css` / `.html`. Tabs are forbidden in Java sources.
- **Braces**: K&R style (`LeftCurly` on same line, `RightCurly` aligned); braces are required on all `if` / `else` / `for` / `while` / `do` blocks (`NeedBraces`).
- **Line length**: soft guideline of ~120 characters; wrap long method signatures and fluent chains for readability.

## 2. License Header

Every `.java` source and test file must begin with the Apache 2.0 header defined in `config/spotless/apache-license-header.txt`:

```java
/*
 * Copyright 2026 The JMQX Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * ...
 */
```

Run `./mvnw -B spotless:apply` to insert or normalize headers automatically.

## 3. Imports

- **No wildcard imports** (`AvoidStarImport`).
- **No unused or redundant imports** (`UnusedImports`, `RedundantImport`).
- **Import order** (enforced by Spotless):
  1. Project and third-party imports (`com.*`, `io.*`, `org.*`, etc.)
  2. Blank line
  3. `javax.*` and `java.*` imports
  4. Blank line
  5. `static` imports

## 4. Naming & Class Structure

- Standard Java naming conventions apply (`PackageName`, `TypeName`, `MethodName`, `MemberName`, `ParameterName`, `LocalVariableName`, `ConstantName`).
- Prefer **small, cohesive classes** (target `<= 600` lines per processor or handler). Avoid adding large new branches to legacy oversized classes; extract focused collaborators instead.
- Prefer immutable `record` types and `final` fields where practical.
- Avoid `MultipleVariableDeclarations`, `OneStatementPerLine` violations, C-style array brackets (`ArrayTypeStyle`), lowercase `l` long literals (`UpperEll`), and `==` on strings (`StringLiteralEquality`).
- Always override `equals` and `hashCode` together (`EqualsHashCode`) and keep `default` last in `switch` statements (`DefaultComesLast`).

## 5. Concurrency & Netty Hot-Path Safety

Because JMQX is a high-throughput Netty broker:

- **Never block Netty `EventLoop` threads** on disk I/O, RocksDB writes, JDBC/Redis/HTTP calls, or Raft consensus. Offload blocking work to dedicated executors.
- **Guard `ByteBuf` ownership explicitly**: release retained or newly allocated buffers on every path (including exceptions) using `try`/`finally` or `ReferenceCountUtil.safeRelease(...)`.
- **Order state transitions safely**: use explicit locks or per-channel/per-key sequencers where ordering matters (for example, Raft apply sequence + dispatch or session takeover).
- **Bound queues and apply backpressure**: avoid unbounded queues in network, bridge, rule, or persistence pipelines.

## 6. Logging, Observability & Security

- Use SLF4J / `com.jmqx.common.logging.Loggers` (avoid `System.out.println` in runtime code).
- Avoid eager string or object allocations on broker hot paths (guard verbose logs with `isDebugEnabled()` or lazy suppliers).
- **Never log secrets** (passwords, session tokens, API keys, private keys, or raw auth credentials).
- Empty `catch` blocks are forbidden unless the exception variable is named `expected`, `ignore`, or `ignored` or a comment explains why it is safe (`EmptyCatchBlock`).

## 7. Documentation & Testing

- Write Javadoc comments, inline comments, and commit messages in **English**.
- Document public SPI/API interfaces and non-obvious concurrency or protocol invariants.
- Every bug fix or feature should include targeted unit or integration tests.
- Before opening a PR, run:

```bash
./mvnw -B spotless:apply
./mvnw -B test
```

## 8. Git Hygiene & Blame

- Use [Conventional Commits](https://www.conventionalcommits.org/) (`feat(core): ...`, `fix(cluster): ...`, `refactor: ...`, `style: ...`, `ci: ...`, `docs: ...`).
- Keep bulk formatting commits strictly separate from behavioral changes.
- Configure Git to ignore pure formatting commits listed in `.git-blame-ignore-revs`:

```bash
git config blame.ignoreRevsFile .git-blame-ignore-revs
```
