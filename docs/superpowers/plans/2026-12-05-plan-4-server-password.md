# Plan 4: server password as an alternative to OIDC

Spec: `docs/superpowers/specs/2026-12-05-sign-in-choice-design.md`.
Status: not started. Independent of plan 3.

Owners: not decided. Either Claude builds both PRs and the owner merges P1, or the owner builds P1
against contract tests Claude writes and Claude builds P2.

| PR | Repo | Change | Depends on |
| --- | --- | --- | --- |
| P1 | `pestana1213/wealth-service` | `WEALTH_ACCESS_TOKEN`, password authentication, `auth` in `/client-config` | none |
| P2 | `pestana1213/wealth-frontend` | Read `auth`, "Server password" screen, bearer from the stored password | none; missing `auth` means `oidc` |

They can land in either order.

## P1: the service

- [ ] `wealth.auth.access-token=${WEALTH_ACCESS_TOKEN:}`. Set means password mode; empty means OIDC as today.
- [ ] Startup fails when set and shorter than 32 characters, saying how to make one.
- [ ] `config/SecurityConfig.java`: in password mode a constant-time bearer check replaces the JWT
      resource server. Principal `AuthenticatedUser("urn:wealth:password", "owner")`. Wrong or
      missing bearer: 401 with `WWW-Authenticate: Bearer`.
- [ ] `account/controller/GetOrCreateUser.java`: provisions that user without userinfo.
- [ ] `clientconfig/dto/ClientConfigResponse.java`: `auth` is `"oidc"` or `"password"`; `issuer`
      and `clientId` only for `oidc`.
- [ ] README: a sign-in section with both ways, the HTTPS warning and `openssl rand -base64 32`.
      `compose.yaml`: a commented example.
- [ ] Tests: right token 200; wrong or missing 401; short token fails startup; `/client-config` in
      both modes; the existing suite passes unchanged.
- [ ] Live: run with the setting, `curl` with and without the token.

## P2: the app

- [ ] Parse `/client-config` as `{ auth: 'oidc', issuer, clientId } | { auth: 'password' }`; no `auth` means `oidc`.
- [ ] A password server shows one field, "Server password" in en and pt, checked with `POST /users/me` before saving.
- [ ] Stored where OIDC tokens are stored; sent as the bearer on every request.
- [ ] A 401 in password mode asks for the password again.
- [ ] Settings: "Change server password" instead of "Sign out".
- [ ] Live, web and Android on AVD `wealth_agent`: wrong password refused, right one shows the
      dashboard, a changed token on a restarted server makes the app ask again.

## Later

- Replace the dev and CI Keycloak with a mock OIDC server; see the spec.
