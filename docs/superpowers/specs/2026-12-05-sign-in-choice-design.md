# Sign-in choice: a server password, or any OIDC provider

Date: 2026-12-05
Status: approved direction, not built. Plan: `../plans/2026-12-05-plan-4-server-password.md`.

Running an OIDC provider is the hardest part of self-hosting. This adds an optional server
password; OIDC stays fully supported.

## Decisions

| Decision | Reason |
| --- | --- |
| OIDC stays as today | The homelab keeps Zitadel with no change. |
| Password mode only when `WEALTH_ACCESS_TOKEN` is set; the OIDC settings are then ignored | `OIDC_ISSUER_URI` has a default, so presence of OIDC settings cannot decide. |
| One user per password server | Enough for one person or a household. |
| `GET /client-config` gains `auth`: `"oidc"` with `issuer` and `clientId`, or `"password"` alone | The app follows the server. A missing `auth` means `oidc`, so server and app can land in either order. |
| Every caller is `AuthenticatedUser("urn:wealth:password", "owner")` | Users stay keyed by issuer and subject, so nothing else changes. |
| `POST /users/me` provisions that user without userinfo: fixed name, no email | There is no provider to ask. |
| Bearer compared with `MessageDigest.isEqual`; wrong or missing answers 401 with `WWW-Authenticate: Bearer` | Constant time, same answer as a bad OIDC token. |
| Startup fails for a token shorter than 32 characters | A weak password cannot be set by mistake. README shows `openssl rand -base64 32`. |
| Public endpoints stay public | Health, metrics, API docs, `/client-config`. |

## The app

- `password` shows one field, "Server password", stored where OIDC tokens are stored and sent as
  the bearer on every request.
- A 401 in password mode means the password changed: the app asks again, it does not go offline.
- Settings shows "Change server password" instead of "Sign out".

## Trade-offs

- No per-person accounts on a password server; use OIDC for that.
- Rotation is manual: change the setting, retype on each device.
- The server needs HTTPS, or the password travels readable. README says so.
- No expiry: a leaked password works until changed, like a leaked OIDC refresh token until revoked.

## Not chosen now

- A mock OIDC server (`navikt/mock-oauth2-server`) in place of the dev Keycloak, which uses about
  676 MB against Postgres' 35 MB. It would let tests ask for a token for any user name. A separate
  development cleanup.
- Several passwords mapped to several subjects.

Non-goals: user management, sign-up or password reset in the service; moving data between sign-in
methods, since data belongs to the user identity.
