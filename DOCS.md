# A-Complete Documentation

Welcome to the documentation for **A-Complete**, a minimalist AI code completion plugin for JetBrains IDEs.

> For agent and contributor rules (build commands, mandatory local mutation testing, coding conventions), see [AGENTS.md](./AGENTS.md).

## Table of Contents

| Document | Description |
|---|---|
| [Architecture](./docs/architecture.md) | Package layout, end-to-end generation pipeline, threading model, and IntelliJ Platform integration |
| [Features](./docs/features.md) | Code generation, stealth typing mode, `@file` context mentions, C/C++ header resolution, and OpenRouter/OpenAI client |
| [Configuration](./docs/configuration.md) | Settings reference (`Settings -> Tools -> A-Complete`), credential storage, and keymap shortcuts |
| [Testing & Mutation Coverage](./docs/testing.md) | JUnit 4 test suites, PITest mutation testing setup (`>= 75%`), exclusions, and CI policy |
