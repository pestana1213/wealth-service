# Sign-in choice: a server password, or any OIDC provider

Date: 2026-12-05
Status: approved direction, not built

## Intent

Someone who runs their own wealth-service today needs three things: the
service, Postgres, and an OIDC sign-in server (Zitadel, Keycloak, Authentik,
Auth0…). The service only accepts tokens issued by one. Setting that up
(a realm, a public client, users, redirect URIs) is the hardest part of
self-hosting, and most people hosting a personal finance app for themselves
do not want to run an identity provider.

This adds a second way to sign in, a **server password**, while OIDC stays
fully supported. Whoever runs the server picks one through its settings, and
the app follows what the server says.

## Decisions taken

- **OIDC stays.** Any standard provider works as today; the author's homelab
  keeps Zitadel and sees no change.
- **The server password is optional.** It is used only when
  `WEALTH_ACCESS_TOKEN` is set.
- **One user per password server.** Everyone with the password sees the same
  data: fine for one person or a household sharing finances.

## How a server chooses

| Server settings | Sign-in |
|---|---|
| `OIDC_ISSUER_URI` (+ `OIDC_PUBLIC_CLIENT_ID`, `OIDC_AUDIENCE`), no `WEALTH_ACCESS_TOKEN` | OIDC with PKCE, as today |
| `WEALTH_ACCESS_TOKEN=<long random secret>` | Server password; the OIDC settings are ignored |

`OIDC_ISSUER_URI` has a default (the dev Keycloak), so "both set" cannot be
detected from presence: `WEALTH_ACCESS_TOKEN` being set decides.

## Contract

### `GET /client-config` (public)

Gains one field, `auth`:

```json
{ "auth": "oidc", "issuer": "https://zitadel.example", "clientId": "wealth-web" }
{ "auth": "password" }
```

An answer without `auth` is read by the app as `oidc`, so the app already
installed and older servers keep working, and the server and app changes can
land in either order.

### Password mode

- Every protected endpoint accepts `Authorization: Bearer <WEALTH_ACCESS_TOKEN>`.
  Wrong or missing: `401` with `WWW-Authenticate: Bearer`, as for a bad OIDC
  token.
- Compared in constant time (`MessageDigest.isEqual`).
- Every caller is the same user, a fixed identity such as issuer
  `urn:wealth:password`, subject `owner`. Users stay keyed by
  (issuer, subject), so nothing else in the service changes.
- `POST /users/me` provisions that user without a userinfo call (there is no
  provider to ask): a fixed display name, no email.
- The service refuses to start if the token is shorter than 32 characters,
  so a weak password cannot be configured by mistake. The README shows how to
  make one (`openssl rand -base64 32`).
- Public endpoints stay public: health, metrics, API docs, `/client-config`.

## The app

- Connecting to a server reads `/client-config`. For `oidc`, today's PKCE
  login. For `password`, one field: **Server password**.
- The password is stored where the OIDC tokens are stored today (Capacitor
  Preferences on Android, localStorage on the web) and sent as the bearer on
  every request, including `X-Device-Id` requests and the snapshot.
- A `401` in password mode means the password was changed on the server: the
  app asks for it again. It is not "offline".
- Settings shows "Change server password" in password mode, in place of
  "Sign out".

## Trade-offs

- **No per-person accounts** on a password server. People who need them use
  OIDC.
- **Rotation is manual**: change the setting, type the new password on each
  device.
- **The server must be on HTTPS**, or the password travels readable. Tailscale
  and any reverse proxy with a certificate give that; the README says so.
- **No expiry.** A leaked password works until it is changed. The same holds
  for a leaked refresh token under OIDC until it is revoked.

## Considered, not chosen now

- **Replacing the dev Keycloak with a mock OIDC server**
  (`navikt/mock-oauth2-server`). Keycloak is only used for local development
  (`compose.yaml`) and the frontend's parity and contract CI jobs; it takes
  about 676 MB of memory against Postgres' 35 MB. A mock server would make
  both lighter and let the test harness ask for a token for any user name
  instead of creating users through Keycloak's admin API. A development
  cleanup, independent of this design.
- **Several passwords for several users.** Possible later (a list of
  token → subject pairs); one password covers the case this is for.

## Non-goals

- User management, sign-up or password reset in the service.
- Migrating a server from one sign-in method to the other with its data
  (the data belongs to the user identity; switching methods means a new user).
