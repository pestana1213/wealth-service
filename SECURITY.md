# Security Policy

## Reporting a vulnerability

Please do not open a public issue for security problems.

Report them privately through GitHub:
**Security** tab → **Report a vulnerability**
(https://github.com/pestana1213/wealth-service/security/advisories/new).

Include what you found, how to reproduce it, and the impact you expect. You
should get a first reply within a week. Once a fix is available, the advisory
will be published with credit to you unless you prefer otherwise.

## Supported versions

Only the latest commit on `main` is supported.

## Deployment notes

- `/actuator/health/**` and `/actuator/prometheus` are reachable without
  authentication so that Kubernetes probes and Prometheus can scrape them.
  If the service is exposed to the internet, block `/actuator/prometheus` at
  your ingress or reverse proxy.
- Swagger UI and the OpenAPI document are disabled unless
  `API_DOCS_ENABLED=true`. Keep them off in production.
- The default database credentials in `compose.yaml` and
  `application.properties` are for local development only. Always set
  `SPRING_DATASOURCE_PASSWORD` in a real deployment.
