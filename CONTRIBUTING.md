# Contributing

Issues and pull requests are welcome. For anything larger than a small fix, open an issue first.
The [ledger rules](README.md#ledger-rules) are deliberate; a change to them needs a clear reason.

## Build and test

Requires Java 25 and Docker. Use the bundled `./mvnw`.

```bash
./mvnw verify
```

Each run starts a throwaway PostgreSQL 17 container through Testcontainers, configured in
`src/test/resources/config/application.properties`. To run the service locally, see the
[Quickstart](README.md#quickstart). [CLAUDE.md](CLAUDE.md) lists the rules the build enforces.

## Code style

- No `var`; declare every type.
- Repository queries use `@Query(nativeQuery = true)`, not JPQL.
- Schema changes go in a new Liquibase file in `src/main/resources/db/changelog/migrations/`,
  numbered after the last one. Never edit a merged migration.
- Money is `BigDecimal` with 2 decimals.
- Only the `Ledger` changes `currentAmount`.
- Each feature package has `controller`, `actions`, `dto`, `entity` and `repository`.

## Pull requests

- One change per pull request.
- Add or update tests for any behaviour you change.
- `./mvnw verify` passes; CI runs the same command.
- Update `README.md` when you change an endpoint or a rule it documents.

By contributing, you agree that your contributions are licensed under the [MIT License](LICENSE).
