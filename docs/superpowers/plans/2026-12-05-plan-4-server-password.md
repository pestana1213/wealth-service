# Plan 4: server password as an alternative to OIDC

Spec: `docs/superpowers/specs/2026-12-05-sign-in-choice-design.md`.
Independent of plan 3. Not started.

**Owners:** not decided yet. Either Claude builds both PRs (the owner merges
P1), or the owner builds P1 against contract tests Claude writes, and Claude
builds P2.

## PRs

Repos: **S** = `pestana1213/wealth-service`, **F** = `pestana1213/wealth-frontend`.

| PR | Repo | Change | Depends on |
|---|---|---|---|
| P1 | S | `WEALTH_ACCESS_TOKEN`, password authentication, `auth` in `/client-config` | none |
| P2 | F | Read `auth`; "Server password" screen; bearer from the stored password | none (missing `auth` = `oidc`) |

They can land in either order.

## P1: password authentication in the service

- [ ] Setting `wealth.auth.access-token=${WEALTH_ACCESS_TOKEN:}`. Set: password
      mode. Empty: OIDC, exactly as today.
- [ ] Startup fails when set and shorter than 32 characters, with a message
      saying how to make one.
- [ ] `config/SecurityConfig.java`: in password mode, a bearer check instead
      of the JWT resource server; constant-time compare; the principal is the
      fixed `AuthenticatedUser("urn:wealth:password", "owner")`, so actions and
      repositories do not change. Wrong or missing bearer: 401 with
      `WWW-Authenticate: Bearer`. Public endpoints stay public.
- [ ] `POST /users/me` (`account/controller/GetOrCreateUser.java`) provisions
      that user without a userinfo call.
- [ ] `clientconfig/dto/ClientConfigResponse.java`: add `auth` (`"oidc"` |
      `"password"`); `issuer` and `clientId` only for `oidc`.
- [ ] README: a "Sign-in" section with both ways, the HTTPS warning, and
      `openssl rand -base64 32`. `compose.yaml`: a commented example.
- [ ] Tests: right token → 200; wrong or missing → 401; short token → startup
      fails; `/client-config` in both modes; OIDC mode unchanged (the
      existing suite passes as is).
- [ ] Live: run with the setting, `curl` with and without the token.

## P2: the app

- [ ] Parse `/client-config` at the boundary: `{ auth: 'oidc', issuer, clientId }
      | { auth: 'password' }`; no `auth` → `oidc`.
- [ ] Connecting to a password server shows one field, "Server password"
      (en and pt), checked with `POST /users/me` before it is saved.
- [ ] Stored where OIDC tokens are stored; sent as the bearer on every request.
- [ ] 401 in password mode: ask for the password again (not "offline", not
      today's OIDC sign-in).
- [ ] Settings: "Change server password" instead of "Sign out" in password mode.
- [ ] Live, web and Android (AVD `wealth_agent`): connect to a service running
      with `WEALTH_ACCESS_TOKEN`; wrong password refused; right one shows the
      dashboard; change the token on the server and restart: the app asks again.

## Later, separate

- Replace the dev and CI Keycloak with a mock OIDC server (see the spec's
  "Considered" section).
