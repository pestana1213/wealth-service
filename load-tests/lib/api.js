import http from 'k6/http';
import { check } from 'k6';

import {
  BASE_URL, TAGS, TIMEOUT,
  NUM_USERS, ACCOUNTS_PER_USER, BUCKETS_PER_USER, INITIAL_BALANCE, SETUP_CONCURRENCY,
  ACCOUNT_NAMES, BUCKET_NAMES,
  ISSUER, TOKEN_URL, CLIENT_ID, CLIENT_SECRET, USER_PREFIX, USER_PASSWORD,
  PROVISION_IDP_USERS, KEYCLOAK_ADMIN_USER, KEYCLOAK_ADMIN_PASSWORD,
} from './config.js';

// k6 2.x takes an exact status list here; (200, 499) would reject every 201.
http.setResponseCallback(http.expectedStatuses(200, 201, 400, 409));

const FORM_HEADERS = { 'Content-Type': 'application/x-www-form-urlencoded' };

function form(fields) {
  return Object.keys(fields)
    .filter(function (key) { return fields[key] !== undefined && fields[key] !== null && fields[key] !== ''; })
    .map(function (key) { return encodeURIComponent(key) + '=' + encodeURIComponent(fields[key]); })
    .join('&');
}

function headers(token) {
  return { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token };
}

function tags(name, extra) {
  return Object.assign({ name: name }, TAGS, extra || {});
}

function request(method, path, body, token, extraTags) {
  return {
    method: method,
    url: BASE_URL + path,
    body: body === null ? null : JSON.stringify(body),
    params: { headers: headers(token), timeout: TIMEOUT, tags: tags(path, extraTags) },
  };
}

function batches(items, run) {
  for (let start = 0; start < items.length; start += SETUP_CONCURRENCY) {
    run(items.slice(start, start + SETUP_CONCURRENCY), start);
  }
}

function fail(step, res, subject) {
  throw new Error(
    'provision: ' + step + ' failed with ' + res.status + ' for ' + subject +
    ' -> ' + (res.body || '').slice(0, 300)
  );
}

function tokenEndpoint() {
  if (TOKEN_URL) return TOKEN_URL;
  const res = http.get(ISSUER + '/.well-known/openid-configuration', {
    timeout: TIMEOUT,
    tags: tags('idp discovery', { phase: 'provision' }),
  });
  if (res.status !== 200 || !res.json('token_endpoint')) {
    throw new Error('provision: no OpenID Connect discovery document at ' + ISSUER + ' (' + res.status + ')');
  }
  return res.json('token_endpoint');
}

function keycloakRealm() {
  const match = ISSUER.match(/^(.*)\/realms\/([^/]+)$/);
  if (!match) {
    throw new Error('provision: PROVISION_IDP_USERS needs a Keycloak issuer ending in /realms/<realm>, got ' + ISSUER);
  }
  return { base: match[1], realm: match[2] };
}

function createIdentityUsers(usernames) {
  const keycloak = keycloakRealm();
  const admin = http.post(keycloak.base + '/realms/master/protocol/openid-connect/token', form({
    grant_type: 'password',
    client_id: 'admin-cli',
    username: KEYCLOAK_ADMIN_USER,
    password: KEYCLOAK_ADMIN_PASSWORD,
  }), { headers: FORM_HEADERS, timeout: TIMEOUT, tags: tags('idp admin token', { phase: 'provision' }) });
  if (admin.status !== 200) fail('Keycloak admin login', admin, KEYCLOAK_ADMIN_USER);
  const adminToken = admin.json('access_token');
  const url = keycloak.base + '/admin/realms/' + keycloak.realm + '/users';

  batches(usernames, function (chunk, start) {
    const responses = http.batch(chunk.map(function (username, i) {
      return {
        method: 'POST',
        url: url,
        body: JSON.stringify({
          username: username,
          email: username + '@loadtest.local',
          emailVerified: true,
          firstName: 'Load',
          lastName: 'Test ' + (start + i),
          enabled: true,
          credentials: [{ type: 'password', value: USER_PASSWORD, temporary: false }],
        }),
        params: { headers: headers(adminToken), timeout: TIMEOUT, tags: tags('idp create user', { phase: 'provision' }) },
      };
    }));
    responses.forEach(function (res, i) {
      if (res.status !== 201 && res.status !== 409) fail('Keycloak user creation', res, chunk[i]);
    });
  });
}

function login(usernames) {
  const endpoint = tokenEndpoint();
  const tokens = [];
  batches(usernames, function (chunk) {
    const responses = http.batch(chunk.map(function (username) {
      return {
        method: 'POST',
        url: endpoint,
        body: form({
          grant_type: 'password',
          client_id: CLIENT_ID,
          client_secret: CLIENT_SECRET,
          username: username,
          password: USER_PASSWORD,
          scope: 'openid profile email',
        }),
        params: { headers: FORM_HEADERS, timeout: TIMEOUT, tags: tags('idp token', { phase: 'provision' }) },
      };
    }));
    responses.forEach(function (res, i) {
      if (res.status !== 200) fail('login', res, chunk[i]);
      tokens.push(res.json('access_token'));
    });
  });
  return tokens;
}

/**
 * Onboards NUM_USERS users: identity provider login -> POST /users/me ->
 * POST /accounts -> POST /buckets. Runs inside setup(), so it is not
 * attributed to the measured scenarios.
 */
export function provisionUsers(runId) {
  const prefix = USER_PREFIX || (PROVISION_IDP_USERS ? 'k6-' + runId + '-' : 'loadtest-');
  const usernames = [];
  for (let i = 0; i < NUM_USERS; i++) usernames.push(prefix + i);

  if (PROVISION_IDP_USERS) createIdentityUsers(usernames);
  const tokens = login(usernames);

  const users = usernames.map(function (username, index) {
    return { index: index, username: username, token: tokens[index], id: null, accounts: [], buckets: [] };
  });

  batches(users, function (chunk) {
    http.batch(chunk.map(function (user) {
      return request('POST', '/users/me', null, user.token, { phase: 'provision', entity: 'user' });
    })).forEach(function (res, i) {
      if (res.status !== 200 && res.status !== 201) fail('POST /users/me', res, chunk[i].username);
      chunk[i].id = res.json('id');
    });

    const accounts = [];
    chunk.forEach(function (user) {
      for (let a = 0; a < ACCOUNTS_PER_USER; a++) {
        accounts.push({ user: user, body: {
          name: ACCOUNT_NAMES[a % ACCOUNT_NAMES.length] + ' ' + user.index,
          currentAmount: INITIAL_BALANCE,
          type: 'SAVINGS',
        } });
      }
    });
    http.batch(accounts.map(function (a) {
      return request('POST', '/accounts', a.body, a.user.token, { phase: 'provision', entity: 'account' });
    })).forEach(function (res, i) {
      if (res.status !== 201) fail('POST /accounts', res, accounts[i].user.username);
      accounts[i].user.accounts.push(res.json('id'));
    });

    const buckets = [];
    chunk.forEach(function (user) {
      for (let b = 0; b < BUCKETS_PER_USER; b++) {
        buckets.push({ user: user, body: {
          accountId: user.accounts[b % user.accounts.length],
          name: BUCKET_NAMES[b % BUCKET_NAMES.length] + ' ' + user.index,
          currentAmount: 0,
        } });
      }
    });
    http.batch(buckets.map(function (b) {
      return request('POST', '/buckets', b.body, b.user.token, { phase: 'provision', entity: 'bucket' });
    })).forEach(function (res, i) {
      if (res.status !== 201) fail('POST /buckets', res, buckets[i].user.username);
      buckets[i].user.buckets.push({ id: res.json('id'), accountId: res.json('accountId') });
    });
  });

  return users;
}

export function createTransaction(user, body, extraTags) {
  const res = http.post(BASE_URL + '/transactions', JSON.stringify(body), {
    headers: headers(user.token),
    timeout: TIMEOUT,
    tags: tags('/transactions', Object.assign({ phase: 'workload' }, extraTags || {})),
  });
  check(res, {
    'transaction responded 201 or 409': function (r) {
      return r.status === 201 || r.status === 409;
    },
    'transaction did not hit the server': function (r) {
      return r.status < 500;
    },
  });
  return res;
}

export function readDashboard(user, extraTags) {
  const res = http.get(BASE_URL + '/dashboard', {
    headers: headers(user.token),
    timeout: TIMEOUT,
    tags: tags('/dashboard', Object.assign({ phase: 'workload' }, extraTags || {})),
  });
  check(res, {
    'dashboard responded 200': function (r) { return r.status === 200; },
  });
  return res;
}

export function healthCheck() {
  const res = http.get(BASE_URL + '/actuator/health', {
    timeout: TIMEOUT,
    tags: Object.assign({ name: '/actuator/health' }, TAGS),
  });
  if (res.status !== 200) {
    throw new Error(
      'service not healthy at ' + BASE_URL + ' (' + res.status + ') - start the app or set BASE_URL'
    );
  }
  return res;
}
