# Security policy

## Reporting a vulnerability

Don't open a public issue. Report it privately through GitHub, under Security, then Report a
vulnerability: <https://github.com/pestana1213/wealth-service/security/advisories/new>.

Include what you found, how to reproduce it and the impact. Expect a first reply within a week.
The advisory is published with the fix, crediting you unless you prefer otherwise.

Only the latest commit on `main` is supported.

## Deployment notes

- `/client-config` is public. It returns only the issuer and the public client id.
- `/actuator/health/**` and `/actuator/prometheus` need no token, for Kubernetes probes and
  Prometheus. If the service faces the internet, block `/actuator/prometheus` at the ingress or
  reverse proxy.
- Swagger UI and the OpenAPI document are off unless `API_DOCS_ENABLED=true`. Keep them off in
  production.
- The defaults in `compose.yaml`, `keycloak/` and `application.properties` are for local
  development: the database password, Keycloak `admin` / `admin`, the `dev` user and an issuer on
  `localhost:8180`. In a real deployment set `SPRING_DATASOURCE_PASSWORD`, `OIDC_ISSUER_URI` and
  `OIDC_AUDIENCE`.
