# Plan 1: self-hosted mode on a static PWA

Spec: `docs/superpowers/specs/2026-12-03-frontend-local-and-self-hosted-design.md`, sections 1, 2, 4 and 8.
Status: merged by 2026-12-05.

Goal: a public `wealth-frontend-public` repo whose single static build, web PWA and Capacitor
Android, logs in to any self-hosted wealth-service with PKCE and reads data through `WealthStore`,
with `HttpStore` as its only implementation.

## Constraints

- Service branch `feat/cors-client-config` from `feat/local-oidc-and-load-tests`, which held the
  Keycloak realm, compose and OIDC defaults. Frontend: a fresh `git init` copied from
  `../wealth-frontend`, which stays untouched.
- No personal infrastructure in the frontend: a `git ls-files | xargs grep` for the tailnet host,
  `ts.net`, golias, pestana1213, zitadel, tailscale, openai, wrangler and cloudflare prints nothing.
- UI copy stays Portuguese; plan 2 moved it to catalogs.
- Dev server on `http://localhost:3000`, whose local Keycloak client is `wealth-web`.
- Server URLs must be `https://`, except `http://localhost` and `http://127.0.0.1`.
- No inline `<script>` in the built HTML, no third-party origin at runtime; fonts are self-hosted.

## Decisions

| Decision | Reason |
| --- | --- |
| Move from vinext to plain Vite and React | vinext's static export inlines about 18 scripts per page and supports CSP nonces only with a server, so a strict CSP was impossible. The app had no `next/*` runtime imports. |
| CORS: `CORS_ALLOWED_ORIGINS`, methods `GET, POST, PATCH, DELETE, OPTIONS`, no credentials, max age 3600 | Empty keeps CORS off. |
| `GET /client-config` answers `{ issuer, clientId }`, or 404 naming `OIDC_PUBLIC_CLIENT_ID` | The person types only the server URL. |
| Realm client `wealth-web`: public, standard flow, PKCE S256, no direct grants | Redirects `http://localhost:3000/callback` and `com.joaonogueira.wealth:/callback`. |
| Changing the server forgets the session, client config and discovery | The old server's token must never reach the new one. |
| One single-flight token refresh | Two requests needing a refresh with a rotating refresh token send one refresh. |
| `/callback` opened twice or with a foreign `state` opens the app without an error | Back button and reload are normal. |
| Scope `openid profile email`, plus `offline_access` on Android only | Web sessions keep no offline token. |
| Generated service worker: precache the app shell and hashed assets, network-first navigations with cached `/index.html` offline | A new build replaces the cache by `BUILD_ID`. |
| nginx CSP with `connect-src 'self' ${CSP_CONNECT_SRC}` on every location; the image refuses to start without `CSP_CONNECT_SRC` | No permissive default. |

## Tasks

All done.

1. Service: configurable CORS, `CorsTests` and `CorsDisabledTests`.
2. Service: `GET /client-config`, the `wealth-web` realm client, README and SECURITY updates.
3. Frontend: public repo as a plain Vite SPA, hosting plugins removed, Vitest and CI.
4. Frontend: `WealthStore`, `HttpStore`, server URL normalisation; switching servers signs out.
5. Frontend: one PKCE login for web and Android in `lib/auth.ts`.
6. Frontend: manifest, service worker, nginx with CSP, docs, end-to-end check against the local
   service and Keycloak.
