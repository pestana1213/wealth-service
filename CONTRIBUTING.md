# Contributing

Thanks for taking the time to contribute. Issues and pull requests are welcome.

## Before you start

For anything larger than a small fix, open an issue first so we can agree on the
approach before you spend time on it. The ledger rules in the `README.md`
(locking, bucket balances, reversals) are deliberate; changes to them need a
clear reason.

## Requirements

- Java 25
- Docker, for PostgreSQL locally and for Testcontainers in the tests

Maven is not required; use the bundled wrapper (`./mvnw`).

## Build and test

```bash
./mvnw verify
```

Each test run starts a throwaway PostgreSQL 17 container through Testcontainers
(see `src/test/resources/config/application.properties`), so tests never touch
your local database and need no setup beyond a running Docker daemon.

## Running locally

See the *Quickstart* section of the `README.md`.

## Code style

- Declare explicit types; do not use `var`.
- Repository queries use `@Query(nativeQuery = true)`, not JPQL.
- Schema changes go in a new Liquibase file under
  `src/main/resources/db/changelog/migrations/`, numbered after the last one.
  Never edit a migration that has already been merged.
- Money is `BigDecimal` with two decimal places.
- Balances only change through the `Ledger`; do not update `currentAmount`
  directly from a new code path.
- Follow the existing package layout: `controller`, `actions`, `dto`, `entity`,
  `repository` per feature.

## Pull requests

- Keep each pull request focused on one change.
- Add or update tests for any behaviour you change.
- Make sure `./mvnw verify` passes; CI runs the same command.
- Update the `README.md` when you change an endpoint or a rule it documents.

## License

By contributing, you agree that your contributions are licensed under the
[MIT License](LICENSE).
