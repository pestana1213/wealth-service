# Plan 1: Self-hosted mode on a static PWA — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A public `wealth-frontend-public` repo whose single static build (web PWA + Capacitor Android) logs in to any self-hosted wealth-service with PKCE, reading data through a typed `WealthStore`.

**Architecture:** The service gains configurable CORS and a public `GET /client-config` (issuer + public client id). The frontend becomes a plain Vite + React SPA with no server routes and no inline scripts: `lib/api.ts` calls the server URL the person typed, `lib/auth.ts` (from `native-auth.ts`) runs one PKCE flow for web and Android, and `use-wealth.ts` calls a `WealthStore` whose only implementation in this plan is `HttpStore`. nginx serves the build with a strict CSP.

**Tech Stack:** Spring Boot 4 / Java 25 (service); React 19, TypeScript, Vite, Capacitor 8, Vitest + jsdom, nginx (frontend).

**Spec:** `docs/superpowers/specs/2026-12-03-frontend-local-and-self-hosted-design.md` (sections 1, 2, 4, 8). Later plans: 2 languages, 3 LocalStore + parity tests (including the parity CI job and the service image it pulls), 4 backups + mode picker.

## Global Constraints

- Two repos. Service: this repo (`wealth-service-public`), new branch `feat/cors-client-config` **from `feat/local-oidc-and-load-tests`** (that branch holds the Keycloak realm, compose and OIDC defaults; `main` does not). Frontend: new sibling repo `../wealth-frontend-public`, fresh `git init -b main`, copied from `../wealth-frontend`. Never modify `../wealth-frontend`. Do not create GitHub remotes or push.
- No personal infrastructure in the frontend repo: `git ls-files | xargs grep -lniE '<tailnet>|ts\.net|golias|pestana1213|zitadel|tailscale|openai|wrangler|cloudflare'` (with `<tailnet>` replaced by the private tailnet hostname, and excluding `package-lock.json` and `.gitignore`) prints nothing. The Android app id `com.joaonogueira.wealth` stays.
- UI copy stays Portuguese in this plan (plan 2 moves it to catalogs). New copy is Portuguese too.
- Amounts stay decimal strings in request bodies and numbers in responses (`lib/types.ts` unchanged).
- Frontend dev server: `http://localhost:3000` (set `server.port: 3000` in `vite.config.ts`). The local Keycloak client for it is `wealth-web`.
- Server URLs must be `https://`, except `http://localhost` and `http://127.0.0.1` (any port).
- Service settings: `CORS_ALLOWED_ORIGINS` (comma-separated, empty default = CORS off), `OIDC_PUBLIC_CLIENT_ID` (default `wealth-web`, matching the default local issuer).
- No inline `<script>` anywhere in the built HTML, and no request to a third-party origin at runtime (fonts are self-hosted).

## Review Focus

1. A server URL typed with a trailing slash, spaces, no scheme, or `http://` to a non-local host: normalised or refused with a message, never stored half-valid. (Task 4 `normalizeServerUrl` tests.)
2. Changing the server keeps the old server's token: it must never be sent to the new server. (Task 4 `setServerUrl` test, Task 5 discovery reset test.)
3. A server without `OIDC_PUBLIC_CLIENT_ID`, or an older one without `/client-config` (answers 401 or 404): the person reads that the server has no app login configured and which setting fixes it. (Task 5 `loadClientConfig` tests.)
4. The `/callback` page opened twice (back button, reload) or with a `state` from another attempt: no error screen, the app just opens. (Task 5 `finishLogin` tests.)
5. Two requests needing a refresh at once with a rotating refresh token: exactly one refresh request. (Task 5 `accessToken` test.)

---

### Task 1: Service — configurable CORS

**Files:**
- Modify: `src/main/java/com/finance/wealth_service/config/SecurityConfig.java`, `src/main/resources/application.properties`
- Create: `src/main/java/com/finance/wealth_service/config/CorsProperties.java`
- Test: `src/test/java/com/finance/wealth_service/config/CorsTests.java`, `src/test/java/com/finance/wealth_service/config/CorsDisabledTests.java`

**Interfaces:**
- Produces: property `wealth.cors.allowed-origins=${CORS_ALLOWED_ORIGINS:}`; `CorsProperties(List<String> allowedOrigins)`.

- [ ] **Step 1: Create the branch**

`git switch feat/local-oidc-and-load-tests && git switch -c feat/cors-client-config`

- [ ] **Step 2: Write the failing tests**

`CorsTests` (`@SpringBootTest`, `@TestPropertySource(properties = "wealth.cors.allowed-origins=https://app.example, http://localhost:3000")`, MockMvc with `springSecurity()` as in `AccountEndpointsTests`):
- `preflightFromAllowedOriginIsAccepted`: `options("/dashboard")` with `Origin: http://localhost:3000`, `Access-Control-Request-Method: PATCH`, `Access-Control-Request-Headers: authorization,content-type` → 200, `Access-Control-Allow-Origin: http://localhost:3000`, `Access-Control-Allow-Methods` contains `PATCH`, header `Access-Control-Allow-Credentials` absent.
- `preflightFromOtherOriginIsRefused`: same with `Origin: https://evil.example` → 403.
- `simpleRequestFromAllowedOriginCarriesTheHeader`: `get("/actuator/health")` with `Origin: https://app.example` → `Access-Control-Allow-Origin: https://app.example`.

`CorsDisabledTests` (no override): `preflightGetsNoCorsHeadersWhenNoOriginIsConfigured` → preflight from `http://localhost:3000` → 401 and `Access-Control-Allow-Origin` absent.

- [ ] **Step 3: Run to verify they fail**

Run: `./mvnw -B test -Dtest='Cors*Tests'`
Expected: `CorsTests` FAIL (no `Access-Control-Allow-Origin`).

- [ ] **Step 4: Implement**

`@ConfigurationProperties("wealth.cors") record CorsProperties(List<String> allowedOrigins)`, trimmed with blanks dropped (an empty env var binds to `[""]`); `@EnableConfigurationProperties(CorsProperties.class)` on `SecurityConfig`. In `api(HttpSecurity, CorsProperties)`: empty list → `http.cors(AbstractHttpConfigurer::disable)`; otherwise `http.cors(c -> c.configurationSource(source))` with one `UrlBasedCorsConfigurationSource` for `/**`: those origins, methods `GET, POST, PATCH, DELETE, OPTIONS`, headers `Authorization, Content-Type`, `allowCredentials=false`, `maxAge=3600`.

- [ ] **Step 5: Verify**

Run: `./mvnw -B test -Dtest='Cors*Tests'` then `./mvnw -B verify`
Expected: PASS, BUILD SUCCESS.

- [ ] **Step 6: Commit**

```bash
git add src/main src/test
git commit -m "Allow browser clients from configured origins (CORS_ALLOWED_ORIGINS)"
```

### Task 2: Service — `GET /client-config` and the local `wealth-web` client

**Files:**
- Create: `src/main/java/com/finance/wealth_service/clientconfig/controller/GetClientConfig.java`, `src/main/java/com/finance/wealth_service/clientconfig/dto/ClientConfigResponse.java`
- Modify: `SecurityConfig.java` (permit `/client-config`), `application.properties`, `keycloak/wealth-realm.json`, `README.md`, `SECURITY.md` (if it lists public endpoints)
- Test: `src/test/java/com/finance/wealth_service/clientconfig/ClientConfigTests.java`, `src/test/java/com/finance/wealth_service/clientconfig/ClientConfigUnsetTests.java`

**Interfaces:**
- Produces: `GET /client-config` → `200 {"issuer": string, "clientId": string}`; `404` problem+json when no client id is set. Properties `wealth.client.issuer=${spring.security.oauth2.resourceserver.jwt.issuer-uri}`, `wealth.client.client-id=${OIDC_PUBLIC_CLIENT_ID:wealth-web}`.

- [ ] **Step 1: Write the failing tests**

- `ClientConfigTests.returnsIssuerAndClientIdWithoutAToken` (`@TestPropertySource(properties = {"wealth.client.issuer=https://idp.example/realms/wealth", "wealth.client.client-id=wealth-web"})`): `get("/client-config")`, no authentication → 200, `$.issuer == "https://idp.example/realms/wealth"`, `$.clientId == "wealth-web"`.
- `ClientConfigUnsetTests.answers404WhenNoPublicClientIsConfigured` (`wealth.client.client-id=`) → 404, `$.detail` contains `OIDC_PUBLIC_CLIENT_ID`.

- [ ] **Step 2: Run to verify they fail**

Run: `./mvnw -B test -Dtest='ClientConfig*Tests'`
Expected: FAIL (401 without token).

- [ ] **Step 3: Implement**

`record ClientConfigResponse(String issuer, String clientId)`. `GetClientConfig` reads both properties with `@Value`; blank client id throws the existing `NotFoundException("This server has no public client for apps; set OIDC_PUBLIC_CLIENT_ID")`. Permit `/client-config` next to the health matchers.

Realm: add client `wealth-web` — `publicClient: true`, `standardFlowEnabled: true`, `directAccessGrantsEnabled: false`, `redirectUris: ["http://localhost:3000/callback", "com.joaonogueira.wealth:/callback"]`, `webOrigins: ["http://localhost:3000"]`, `attributes: {"pkce.code.challenge.method": "S256", "post.logout.redirect.uris": "http://localhost:3000/##com.joaonogueira.wealth:/logout"}`, the same `oidc-audience-mapper` as `wealth-dev`.

README: in Configuration, `CORS_ALLOWED_ORIGINS` and `OIDC_PUBLIC_CLIENT_ID` (one paragraph each; a server pointed at another identity provider must set `OIDC_PUBLIC_CLIENT_ID` to a public PKCE client that exists there, or set it empty to turn app login off). Quickstart step 2 runs with `CORS_ALLOWED_ORIGINS=http://localhost:3000` and links the frontend repo. "Using another identity provider": the public client uses PKCE, its access tokens carry `OIDC_AUDIENCE`, its redirect URIs are `<frontend origin>/callback` and `com.joaonogueira.wealth:/callback`; providers that need an `audience` parameter on the authorize request (e.g. Auth0) are not supported yet. Compose needs no change.

- [ ] **Step 4: Verify**

Run: `./mvnw -B verify` → BUILD SUCCESS. Then `docker compose down && docker compose up -d`, wait ~20 s, start the service, and `curl -s localhost:8080/client-config` → `{"issuer":"http://localhost:8180/realms/wealth","clientId":"wealth-web"}`.

- [ ] **Step 5: Commit**

```bash
git add src keycloak README.md SECURITY.md
git commit -m "Publish the public OIDC client for apps at GET /client-config"
```

### Task 3: Frontend — public repo as a plain Vite SPA

The vinext static export inlines ~18 `<script>` blocks per page (RSC bootstrap), and vinext supports CSP nonces only when a server renders, so a strict CSP is impossible with it. The app has no `next/*` runtime imports, so it moves to plain Vite + React.

**Files:**
- Create in `../wealth-frontend-public/`: `index.html`, `src/main.tsx`, `LICENSE`, `.env.example`, `.github/workflows/ci.yaml`, `vitest.config.ts`, `test/setup.ts`, `test/smoke.test.ts`
- Delete: `app/api/`, `app/layout.tsx` (its markup moves to `index.html`), `next.config.ts`, `next-env.d.ts`, `lib/auth/`, `.openai/`, `.idea/`, `tsconfig.tsbuildinfo`, `.github/workflows/main.yaml` (or whichever workflow pushes to GHCR), `Dockerfile` (rewritten in Task 6), `branding/zitadel/`
- Modify: `package.json`, `vite.config.ts`, `tsconfig.json`, `.gitignore`, `.dockerignore`, `app/globals.css`, `app/page.tsx` (drop `'use client'`), `lib/platform.ts`, `android/app/src/main/AndroidManifest.xml` and `android/.../AuthSheetPlugin.java` (comments only), `components/native-settings.tsx` (placeholder), `capacitor.config.ts` (`webDir: 'dist'`)

**Interfaces:**
- Produces: scripts `dev` (port 3000), `build` (`vite build` → `dist/`), `lint`, `typecheck` (`tsc --noEmit`), `test` (`vitest run`), `build:android` (`vite build && cap sync android`), `android`. `src/main.tsx` renders `<Page />` from `app/page.tsx`. Env: `import.meta.env.VITE_DEFAULT_SERVER_URL`, `import.meta.env.VITE_PUSH_ENABLED`.

- [ ] **Step 1: Copy tracked files, start fresh history, delete what must not travel**

```bash
cd ..   # the directory that holds wealth-service-public and wealth-frontend
mkdir wealth-frontend-public
git -C wealth-frontend archive HEAD | tar -x -C wealth-frontend-public
cd wealth-frontend-public && git init -b main
rm -rf app/api app/layout.tsx next.config.ts next-env.d.ts lib/auth .openai .idea tsconfig.tsbuildinfo Dockerfile branding/zitadel
```

Remove the GHCR/GitOps workflow. `.gitignore`: add `dist/`, `.idea/`, `tsconfig.tsbuildinfo`, and `!.env.example` after `.env*`. `.dockerignore`: drop `wrangler.toml`, add `dist`, `android`.

- [ ] **Step 2: Move to Vite + React**

`package.json`: remove `vinext`, `react-server-dom-webpack`, `@vitejs/plugin-rsc`, `@openai/sites-vite-plugin`, `@cloudflare/vite-plugin`, `@cloudflare/workers-types`, `wrangler`, `oauth4webapi` (unused); add `vitest`, `jsdom`, `@fontsource-variable/bricolage-grotesque`, `@fontsource-variable/instrument-sans`; keep `@vitejs/plugin-react` and all Capacitor packages. `tsconfig.json`: remove `@cloudflare/workers-types` from `types`, drop Next plugin/includes, set `"types": ["node", "vite/client"]`. `vite.config.ts`: `react()`, Tailwind via PostCSS, alias `@` → repo root, `server.port: 3000`, `build.outDir: 'dist'`. `index.html`: `lang="pt-PT"`, the `title`, `description`, viewport (`viewport-fit=cover`) and both `theme-color` metas from the old `layout.tsx`, `<script src="/theme.js"></script>` in `<head>` (today's `themeScript`, moved to `public/theme.js`), `<div id="root">`, `<script type="module" src="/src/main.tsx">`. `src/main.tsx`: imports `app/globals.css`, renders `<Page />`. `app/globals.css`: replace the Google Fonts `@import` with imports of the two fontsource packages (same family names in CSS). Convert every `process.env.NEXT_PUBLIC_*` in browser code to `import.meta.env.VITE_*` (`NEXT_PUBLIC_PUSH_ENABLED` → `VITE_PUSH_ENABLED`, `NEXT_PUBLIC_WEALTH_API_URL` → `VITE_DEFAULT_SERVER_URL`, `NEXT_PUBLIC_ZITADEL_ISSUER`/`NEXT_PUBLIC_ZITADEL_NATIVE_CLIENT_ID` → `VITE_OIDC_ISSUER`/`VITE_OIDC_CLIENT_ID` until Task 5 removes them); `grep -rn 'process\.env' app lib components hooks src` prints nothing. Replace `README.md` with a short English stub (one paragraph; Task 6 writes the full one) and reword every comment or string naming Zitadel or Tailscale in `lib/use-wealth.ts`, `lib/native-auth.ts` and `components/welcome.tsx` ("the identity provider" / "o fornecedor de identidade"). Remove "Zitadel"/"Tailscale" wording from the Android comments and the `.ts.net` placeholder in `native-settings.tsx` (use `https://wealth.example.com`).

- [ ] **Step 3: Tests and CI**

`vitest.config.ts`: `environment: 'jsdom'`, `setupFiles: ['test/setup.ts']`, alias `@`. `test/setup.ts`: `import { webcrypto } from 'node:crypto'; if (!globalThis.crypto?.subtle) Object.defineProperty(globalThis, 'crypto', { value: webcrypto });`. `test/smoke.test.ts`: the EUR formatter exported by `lib/format.ts` formats `1234.5` to a string containing `1234` (or `1 234`) and `€`. `.github/workflows/ci.yaml`: push and pull_request; Node 22; `npm ci`, `npm run lint`, `npm run typecheck`, `npm test`, `npm run build`. `.env.example`: `VITE_DEFAULT_SERVER_URL=` with a comment (optional server suggested on first launch). `LICENSE`: MIT, copied from the service repo.

- [ ] **Step 4: Verify**

Run: `npm install && npm run lint && npm run typecheck && npm test && npm run build && grep -c '<script>' dist/index.html`
Expected: all succeed except typecheck errors from `use-wealth.ts` reaching `/api/auth/*` (none expected: it does so by URL, fixed in Task 5); grep prints `0`. `npm run dev`, open `http://localhost:3000`: the app renders its welcome screen with the right fonts and no requests to `fonts.googleapis.com` in the network tab. The Global Constraints grep prints nothing.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Initial public import as a plain Vite SPA, without hosting plugins"
```

### Task 4: Frontend — `WealthStore`, `HttpStore` and the server address

**Files:**
- Create: `lib/store/types.ts`, `lib/store/http.ts`, `lib/store/index.ts`, `lib/server.ts`
- Modify: `lib/api.ts`, `lib/use-wealth.ts`, `lib/platform.ts` (remove `apiUrl`/`setApiUrl`), `lib/native-auth.ts` (use `serverUrl`; delete the form login: `signInWithPassword`, `confirmCode`, `formRequest`, `formErrors`, the `/auth/login` contract comment), `components/native-settings.tsx` (use `serverUrl`/`setServerUrl`), `components/welcome.tsx` (drop the password/OTP form; keep the "Entrar pelo navegador" button), `lib/use-wealth.ts` (drop `signInWithPassword`/`confirmCode`)
- Test: `test/store/http.test.ts`, `test/api.test.ts`, `test/server.test.ts`

**Interfaces:**
- Consumes: `Movement` (`lib/movement.ts`), types in `lib/types.ts`, `accessToken`/`forgetSession`/`SignedOut` from `lib/native-auth.ts` (renamed in Task 5).
- Produces (`lib/store/types.ts`), used by plans 3 and 4:

```ts
export interface WealthStore {
  register(): Promise<{ id: string }>;
  dashboard(): Promise<Dashboard>;                // already normalized
  transactions(page: number): Promise<TransactionPage>;
  createTransaction(input: Movement): Promise<void>;
  reverseTransaction(id: string): Promise<void>;
  createAccount(input: { name: string; type: AccountType; currentAmount: string }): Promise<void>;
  updateAccount(id: string, body: AccountUpdate): Promise<void>;
  valuations(accountId: string, from?: string): Promise<Valuation[]>;
  createValuation(accountId: string, input: { value: string; valuedAt: string }): Promise<Valuation>;
  createBucket(input: { accountId: string; name: string; currentAmount: string }): Promise<{ id: string }>;
  updateBucket(id: string, body: BucketUpdate): Promise<void>;
  archiveBucket(id: string): Promise<void>;
  createGoal(input: { bucketId: string; goalAmount: string; goalObjective: string | null }): Promise<void>;
  updateGoal(id: string, body: GoalUpdate): Promise<void>;
  deleteGoal(id: string): Promise<void>;
  recurring(): Promise<Recurring[]>;
  dueOccurrences(): Promise<DueOccurrence[]>;
  createRecurring(body: RecurringInput): Promise<void>;
  updateRecurring(id: string, body: RecurringUpdate): Promise<void>;
  deleteRecurring(id: string): Promise<void>;
  confirmOccurrence(id: string, body?: ConfirmBody): Promise<void>;
  skipOccurrence(id: string): Promise<void>;
}
```

- `lib/store/http.ts`: `createHttpStore(send: typeof request): WealthStore`.
- `lib/store/index.ts`: `currentStore(): WealthStore` (the HTTP store; plan 4 adds the mode switch here).
- `lib/server.ts`:
  - `normalizeServerUrl(input: string): string` — trims, strips trailing `/`, adds `https://` when no scheme; throws `Error` (Portuguese message mentioning `https`) for `http://` to anything but `localhost`/`127.0.0.1`, or an unparsable URL.
  - `serverUrl(): string` — stored `wealth:server` (migrating the old `wealth:apiUrl` once), else `import.meta.env.VITE_DEFAULT_SERVER_URL`, else `''`.
  - `setServerUrl(url: string): Promise<void>` — stores the normalized value; when it differs from the current one, also clears `wealth:client-config`, the stored session and the pending login (`forgetSession()` and the pending key), and calls `resetDiscovery()` from the auth module.
- `lib/api.ts`: `request<T>(path, body?, method?)` keeps its signature and `ApiError`/`withRetry`/`isApiError`; it always calls `${serverUrl()}${path}` with `Authorization: Bearer ${await accessToken()}`. A 401 calls `forgetSession()`, dispatches `SIGNED_OUT_EVENT` and throws `SignedOut` on every platform.

- [ ] **Step 1: Write the failing tests**

`test/server.test.ts`: `' https://w.example/ '` → `'https://w.example'`; `'w.example'` → `'https://w.example'`; `'http://localhost:8080/'` → `'http://localhost:8080'`; `'http://127.0.0.1:8080'` kept; `'http://w.example'` throws with `https` in the message; `'::'` throws; `await setServerUrl('w.example/')` then `serverUrl()` → `'https://w.example'`; `changingTheServerForgetsTheSession`: with a stored session, `setServerUrl('https://other.example')` → `readSession()` resolves `null`; setting the same URL again keeps the session.

`test/store/http.test.ts`, with a recording fake `send(path, body, method)`, one test per row of the spec table asserting exact path, method and body, including:
- `reverseTransaction('a/b')` → `('/transactions/a%2Fb/reversal', undefined, 'POST')`.
- `valuations('acc', '2026-01-01')` → `('/accounts/acc/valuations?from=2026-01-01', undefined, 'GET')`; `valuations('acc')` → no query.
- `confirmOccurrence('r', {})` → body `undefined`; `confirmOccurrence('r', { occurredAt: '2026-12-01' })` → that body.
- `archiveBucket('b')` → `('/buckets/b', undefined, 'DELETE')`.
- `dashboard()` with a fake answering `{ accounts: [{ id: 'a', currentAmount: 10, buckets: [{ id: 'b', currentAmount: 4 }] }] }` → `accounts[0].availableAmount === 6`, `accounts[0].buckets[0].goals` equals `[]`.

`test/api.test.ts` (mock `fetch`; `vi.mock('@/lib/server')` → `serverUrl` `'https://w.example'`; `vi.mock('@/lib/native-auth')` → `accessToken` `'t'`):
- `sendsTheBearerTokenToTheServerUrl`: `request('/dashboard')` fetches `https://w.example/dashboard` with `Authorization: Bearer t`.
- `explainsAnUnreachableServer`: fetch rejects with `TypeError` → message contains `https://w.example` and `CORS_ALLOWED_ORIGINS`.
- `turns409RetryIntoRetryable`: 409 `{ detail: 'busy; retry' }` → `ApiError` with `retryable === true`.

- [ ] **Step 2: Run to verify they fail**

Run: `npx vitest run test/store test/api.test.ts test/server.test.ts`
Expected: FAIL (modules not found).

- [ ] **Step 3: Implement**

`http.ts` maps each method to today's call in `use-wealth.ts` (same paths, `encodeURIComponent` on ids). Unreachable message: `Não foi possível contactar ${serverUrl()}. Confirma o endereço e que o servidor aceita esta origem (CORS_ALLOWED_ORIGINS).` `native-auth.ts` gains `resetDiscovery()` (clears its cached discovery promise). `use-wealth.ts`: `const store = useMemo(currentStore, [])`; replace every `request` call with the matching store method; keep state, `run`, `runRecurring`, messages and `withRetry` wrapping as they are; `valuationsSince` uses `currentStore().valuations`.

- [ ] **Step 4: Verify**

Run: `npm test && npm run typecheck && npm run lint && grep -nE '\brequest\b' lib/use-wealth.ts`
Expected: PASS; grep prints nothing.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Read and write through a WealthStore; the server address is checked and switching it signs out"
```

### Task 5: Frontend — one PKCE login for web and Android

**Files:**
- Create: `lib/navigate.ts`
- Rename/modify: `lib/native-auth.ts` → `lib/auth.ts`; modify `lib/server.ts` (add `loadClientConfig`), `lib/api.ts`, `lib/use-wealth.ts`, `src/main.tsx` (callback route), `components/welcome.tsx`, `components/native-settings.tsx` and `components/flows.tsx` (settings), `lib/types.ts` (comment on `Me`), `test/api.test.ts` and `test/server.test.ts` (mock path `@/lib/auth`)
- Test: `test/auth.test.ts`, `test/server.test.ts` (add)

**Interfaces:**
- Consumes: `serverUrl()`, `setServerUrl()` (Task 4).
- Produces:
  - `lib/server.ts`: `loadClientConfig(): Promise<{ issuer: string; clientId: string }>` — `GET ${serverUrl()}/client-config`, cached in `wealth:client-config`; 401 or 404 → `Error` whose message says the server has no app login configured and names `OIDC_PUBLIC_CLIENT_ID`.
  - `lib/navigate.ts`: `navigate(url: string): void` (web: `location.assign`), `replace(url: string): void` — so tests can mock navigation.
  - `lib/auth.ts`: `startLogin(): Promise<void>`, `finishLogin(url: string): Promise<Session | null>`, `isCallback(url: string): boolean`, `readSession()`, `rememberUser(id)`, `accessToken(): Promise<string>`, `forgetSession()`, `resetDiscovery()`, `logout()`, `SignedOut`, `type Session` (was `NativeSession`, without `via`).
  - `redirectUri()`: `${location.origin}/callback` on the web, `com.joaonogueira.wealth:/callback` on Android. Scope: `openid profile email` on the web, plus `offline_access` on Android only.

- [ ] **Step 1: Write the failing tests**

`test/server.test.ts` (add): `loadClientConfig` with fetch answering 404 problem → throws with `OIDC_PUBLIC_CLIENT_ID`; same for 401 with an empty body; with 200 → returns it, and a second call does not fetch again.

`test/auth.test.ts` (jsdom; `vi.mock('@/lib/navigate')`; fetch mocked for `/client-config`, discovery and token endpoints; `@capacitor/preferences` uses localStorage on the web):
- `startLoginSendsPkceToTheIssuer`: `navigate` called with the discovery `authorization_endpoint`, `client_id=wealth-web`, `redirect_uri=http://localhost:3000/callback`, `code_challenge_method=S256`, `response_type=code`, `scope=openid profile email`.
- `finishLoginIgnoresAForeignState`: callback URL with `state=other` → `null`, no token request.
- `finishLoginIgnoresTheSameUrlTwice`: second call with the same URL → `null`, one token request in total.
- `accessTokenRefreshesOnceForConcurrentCalls`: expired session with refresh token; `Promise.all([accessToken(), accessToken()])` → one POST to the token endpoint, both get the new token.
- `accessTokenSignsOutWhenTheRefreshIsRejected`: token endpoint 400 `invalid_grant` → rejects with `SignedOut`, session cleared.
- `resetDiscoveryFetchesTheNewIssuer`: after `resetDiscovery()` and a different `/client-config`, `startLogin` fetches the new issuer's discovery document.
- `logoutEndsTheProviderSession`: `logout()` revokes the refresh token when present and calls `navigate` with the `end_session_endpoint`, `post_logout_redirect_uri=http://localhost:3000/` and `id_token_hint`.

- [ ] **Step 2: Run to verify they fail**

Run: `npx vitest run test/server.test.ts test/auth.test.ts`
Expected: FAIL.

- [ ] **Step 3: Implement**

`auth.ts` keeps `native-auth.ts`'s PKCE, discovery, single-flight refresh and logout with these changes: issuer and client id from `loadClientConfig()` (no `NEXT_PUBLIC_ZITADEL_*`); `redirect_uri` from `redirectUri()`; the web opens URLs with `navigate`, Android with the existing `AuthSheet` plugin; logout always calls the end-session endpoint (web: `navigate` with `post_logout_redirect_uri=${origin}/`; Android: AuthSheet with `com.joaonogueira.wealth:/logout`); no message names Zitadel or Tailscale ("o fornecedor de identidade" / "o servidor").
`src/main.tsx`: when `location.pathname === '/callback'`, run `finishLogin(location.href)` and then `replace('/')` whatever the result (an error is kept in `sessionStorage['wealth:login-error']` and shown by the welcome screen); otherwise render `<Page />`.
`use-wealth.ts`: one start-up path for both platforms — read the stored session; with one, `setMe` and `refresh()` (first start after login: no `userId` yet → `enter()`, which registers, remembers the id and refreshes); without one, stop restoring and show `Welcome`. Android keeps `appUrlOpen` → `finishLogin` → `enter()`. `disconnect()` calls `logout()` then `forget()` on both platforms. Remove every `/api/auth/*` use.
`welcome.tsx`: without `me`, the server URL field (prefilled from `serverUrl()`, saved through `setServerUrl`, showing its error) and one "Entrar" button calling `w.signIn()`; shows `wealth:login-error` once if present.
Settings: the server address field shows on both platforms (from `native-settings.tsx`, moved to a component both use); push and reminders stay Android-only.

- [ ] **Step 4: Verify**

Run: `npm test && npm run typecheck && npm run lint && git ls-files | xargs grep -lniE 'zitadel|tailscale|/api/auth|/api/wealth|native-auth'`
Expected: PASS; grep prints nothing.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Log in with PKCE from the browser and Android against the server's public client"
```

### Task 6: Frontend — PWA, nginx with CSP, and end-to-end check

**Files:**
- Create: `public/manifest.webmanifest`, `public/icon-192.png`, `public/icon-512.png`, `scripts/build-sw.mjs`, `sw/sw.template.js`, `components/service-worker.tsx`, `Dockerfile`, `nginx/default.conf.template`, `nginx/security-headers.conf.template`
- Modify: `package.json` (`"build": "vite build && node scripts/build-sw.mjs"`), `index.html` (manifest link), `app/page.tsx` (render `<ServiceWorker />`), `README.md`, `CONTRIBUTING.md`, `SECURITY.md`

**Interfaces:**
- Produces: `dist/sw.js` generated per build; image serving `dist/` on port 8080 with env `CSP_CONNECT_SRC`.

- [ ] **Step 1: Icons and manifest**

Render `public/favicon.svg` to 192 and 512 PNGs once (`npx --yes @resvg/resvg-js-cli` or `rsvg-convert -w 512 -h 512 public/favicon.svg > public/icon-512.png`) and commit the PNGs. Manifest: `name`/`short_name` `wealth`, `start_url` `/`, `display` `standalone`, `background_color` and `theme_color` `#0c0d0f`, both icons.

- [ ] **Step 2: Generated service worker**

`scripts/build-sw.mjs` reads `dist/.vite/manifest.json` (enable `build.manifest: true`), writes `dist/sw.js` from `sw/sw.template.js` with `BUILD_ID` (a hash of the contents of every precached file) and `PRECACHE` = `/`, `/index.html`, `/theme.js`, `/manifest.webmanifest`, the icons and every hashed file under `/assets/`. The worker: precaches on `install` into `wealth-${BUILD_ID}` and calls `skipWaiting()`; deletes other `wealth-*` caches on `activate`; navigations are network-first with the cached `/index.html` as the offline fallback; GETs for paths in `PRECACHE` are cache-first; every other request, same-origin or not, goes untouched to the network. `components/service-worker.tsx` registers `/sw.js` on the web only (`!isNative()`) and only when `import.meta.env.PROD`.

- [ ] **Step 3: Dockerfile and nginx**

Stage 1 `node:22-alpine`: `npm ci && npm run build`. Stage 2 `nginx:1.27-alpine`: copy `dist/` to `/usr/share/nginx/html`, both templates to `/etc/nginx/templates/` (rendered at start by envsubst), `EXPOSE 8080`. `security-headers.conf.template` (rendered to `/etc/nginx/conf.d/security-headers.conf`, included in **every** `location`): `add_header Content-Security-Policy "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; font-src 'self'; img-src 'self' data:; connect-src 'self' ${CSP_CONNECT_SRC}; frame-ancestors 'none'; base-uri 'self'; form-action 'self'" always;` plus `X-Content-Type-Options nosniff` and `Referrer-Policy no-referrer`. `default.conf.template`: listen 8080; `location /assets/` → `Cache-Control "public, max-age=31536000, immutable"`; `location = /sw.js` and `location = /index.html` → `Cache-Control no-cache`; `location /` → `try_files $uri /index.html` with `no-cache`. `CSP_CONNECT_SRC` has no permissive default: the image refuses to start (entrypoint check) when it is unset, and the README explains to set it to the server and identity provider origins, e.g. `https://wealth.example.com https://id.example.com`.

- [ ] **Step 4: Docs**

English `README.md`: what the app is, the two modes (local arrives with plan 4), running against a self-hosted wealth-service (link the service README, `CORS_ALLOWED_ORIGINS`, the public client), `npm run dev`, Docker with `CSP_CONNECT_SRC`, Android build. `CONTRIBUTING.md` and `SECURITY.md` adapted from the service repo; SECURITY says tokens live in browser storage (no offline token on the web) and what the CSP covers.

- [ ] **Step 5: End-to-end verification**

Service repo: `docker compose up -d`, then `CORS_ALLOWED_ORIGINS=http://localhost:3000 ./mvnw spring-boot:run`. Frontend: `npm run dev`, open `http://localhost:3000`, enter `http://localhost:8080`, "Entrar", log in as `dev` / `dev`. Expected: back on the dashboard; create an account and a movement; a reload keeps the session; "Terminar sessão" returns to the welcome screen. Then `docker build -t wealth-frontend . && docker run --rm -p 3000:8080 -e CSP_CONNECT_SRC="http://localhost:8080 http://localhost:8180" wealth-frontend` and repeat the login; `curl -sI localhost:3000/ | grep -i content-security-policy` and `curl -sI localhost:3000/sw.js | grep -i content-security-policy` both print the header; `curl -s -o /dev/null -w '%{http_code}' localhost:3000/callback` prints `200`; the browser console shows no CSP violations; after a rebuild with a changed file, a reload picks up the new version.

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "Installable PWA served by nginx with a strict CSP; docs for self-hosting"
```
