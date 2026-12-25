// Shared console runtime: session, API calls with a traffic log, and small UI helpers.
const PORTS = {auth: 9101, social: 9102, messenger: 9103, funding: 9104, wallet: 9105, ai: 9106, hakikisha: 9110};
const host = location.hostname || 'localhost';
const url = (svc, path) => `${location.protocol}//${host}:${PORTS[svc]}${path}`;
// Behind a service the page lives under /console. Served on its own (python3 -m http.server) it is at the root, on the service port plus 100.
const SERVED_BY_SERVICE = location.pathname.startsWith('/console');
const consoleUrl = svc => SERVED_BY_SERVICE ? url(svc, '/console/') : `${location.protocol}//${host}:${PORTS[svc] + 100}/`;
/** One sign-in for every console. Each console is on its own port, so the browser keeps its session storage apart, but
 *  cookies are shared by every port on the same host. The cookie is the source of truth; session storage is only the
 *  fallback when cookies are switched off. */
const store = (() => {
  const secure = location.protocol === 'https:' ? '; Secure' : '';
  const read = name => {
    for (const part of document.cookie ? document.cookie.split('; ') : []) {
      const i = part.indexOf('=');
      if (part.slice(0, i) === name) { try { return decodeURIComponent(part.slice(i + 1)); } catch { return null; } }
    }
    return null;
  };
  const write = (name, v) => {
    document.cookie = v
      ? `${name}=${encodeURIComponent(v)}; Path=/; SameSite=Strict${secure}`
      : `${name}=; Path=/; Max-Age=0; SameSite=Strict${secure}`;
  };
  const keep = {};
  // With cookies on, the cookie alone decides, so signing out in one console signs out of all of them.
  const cookiesOn = (() => { try { document.cookie = 'bf_probe=1; Path=/; SameSite=Strict'; return document.cookie.includes('bf_probe=1'); } catch { return false; } })();
  const field = (cookie, key) => ({
    get() {
      if (cookiesOn) return read(cookie);
      try { return sessionStorage.getItem(key) || keep[key] || null; } catch { return keep[key] || null; }
    },
    set(v) {
      if (cookiesOn) { write(cookie, v); return; }
      keep[key] = v || null;
      try { v ? sessionStorage.setItem(key, v) : sessionStorage.removeItem(key); } catch {}
    },
  });
  const t = field('bf_token', 'bf.token'), r = field('bf_refresh', 'bf.refresh');
  return {
    get token() { return t.get(); }, set token(v) { t.set(v); },
    get refresh() { return r.get(); }, set refresh(v) { r.set(v); },
    user: null,
  };
})();
/** Whose token this is, read from its payload, so a console can tell when the person signed in as someone else elsewhere. */
function tokenOwner(t) {
  try { return JSON.parse(atob(t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).sub || null; } catch { return null; }
}
/** When the person signs in, signs out or changes account in another console, this one follows as soon as they come back to it. */
function followSharedSignIn() {
  const mine = store.token ? tokenOwner(store.token) : null;
  const check = () => {
    if (document.hidden) return;
    const now = store.token ? tokenOwner(store.token) : null;
    if (now !== mine) location.reload();
  };
  document.addEventListener('visibilitychange', check);
  window.addEventListener('focus', check);
}
function adopt(r) { store.token = r.token; store.refresh = r.refreshToken; store.user = r.user; }
let refreshing = null;
async function freshToken() {
  const t = store.token;
  if (!t || !store.refresh) return t;
  try {
    const exp = JSON.parse(atob(t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).exp;
    if (exp - Date.now() / 1000 > 60) return t;
  } catch {}
  refreshing ??= (async () => {
    const r = await fetch(url('auth', '/api/v1/auth/refresh'), {method: 'POST',
      headers: {'Content-Type': 'application/json'}, body: JSON.stringify({refreshToken: store.refresh})});
    if (r.ok) adopt(await r.json());
    else if (r.status === 401) { store.token = null; store.refresh = null; }
  })().finally(() => { refreshing = null; });
  await refreshing;
  return store.token;
}
async function signOut() {
  const refreshToken = store.refresh;
  store.token = null; store.refresh = null;
  if (refreshToken) {
    try {
      await fetch(url('auth', '/api/v1/auth/logout'), {method: 'POST',
        headers: {'Content-Type': 'application/json'}, body: JSON.stringify({refreshToken})});
    } catch {}
  }
  location.reload();
}
const uid = () => Array.from(crypto.getRandomValues(new Uint8Array(16)), b => b.toString(16).padStart(2, '0')).join('');
const usd = v => 'USD ' + Number(v || 0).toLocaleString('en-US', {minimumFractionDigits: 2, maximumFractionDigits: 2});
const cents = s => Math.round(parseFloat(s || 0) * 100);
const list = s => (s || '').split(',').map(x => x.trim()).filter(Boolean);

function h(tag, attrs = {}, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (v !== false && v != null) e.setAttribute(k, v === true ? '' : v);
  }
  e.append(...kids.flat().filter(k => k != null && k !== false));
  return e;
}
function toast(msg) {
  const t = document.getElementById('toast');
  t.textContent = msg; t.classList.add('show');
  clearTimeout(t._h); t._h = setTimeout(() => t.classList.remove('show'), 2600);
}
// A dialog in the page, in place of the browser's own prompt and alert boxes. Resolves with the typed values, or null when closed.
function dialog(title, {text = '', fields = [], pre = null, qr = null, ok = 'Continue', cancel = 'Cancel', extra = null} = {}) {
  return new Promise(resolve => {
    let m;
    const onKey = e => { if (e.key === 'Escape') close(null); };
    const close = v => { document.removeEventListener('keydown', onKey); m.remove(); resolve(v); };
    const f = h('form', {class: 'sheet'}, h('h3', {}, title), text ? h('p', {class: 'muted'}, text) : null, qr, pre ? h('pre', {}, pre) : null, fields.map(field), extra,
      h('div', {class: 'row'}, h('button', {class: 'btn', type: 'submit'}, ok),
        cancel ? h('button', {class: 'btn alt', type: 'button', onclick: () => close(null)}, cancel) : null));
    f.addEventListener('submit', ev => { ev.preventDefault(); close(Object.fromEntries(new FormData(f))); });
    m = h('div', {class: 'modal', onclick: ev => { if (ev.target === m) close(null); }}, f);
    document.addEventListener('keydown', onKey);
    document.body.append(m);
    (f.querySelector('input, select, textarea') || f.querySelector('button')).focus();
  });
}
async function askOne(title, label, {text = '', type = 'text', ok = 'Continue', value = ''} = {}) {
  const v = await dialog(title, {text, fields: [{name: 'value', label, type, value}], ok});
  const x = v && v.value.trim();
  return x ? x : null;
}
const SECRET_KEYS = /password|token|idNumber/i;
const redact = v => JSON.parse(JSON.stringify(v ?? null), (k, x) => SECRET_KEYS.test(k) && x ? '***' : x);
function logCall(method, path, status, req, res) {
  const d = h('details', {},
    h('summary', {}, h('span', {class: status && status < 400 ? 'ok' : 'bad'}, String(status || 'ERR')), ` ${method} ${path}`),
    req != null ? h('pre', {}, 'request\n' + JSON.stringify(redact(req), null, 2)) : null,
    h('pre', {}, 'response\n' + JSON.stringify(redact(res), null, 2)));
  const log = document.getElementById('log');
  log.prepend(d);
  while (log.children.length > 100) log.lastChild.remove();
}
async function api(svc, method, path, body, headers = {}) {
  const full = url(svc, path);
  let r;
  try {
    await freshToken();
    const form = typeof FormData !== 'undefined' && body instanceof FormData;
    r = await fetch(full, {method, body: body === undefined ? undefined : form ? body : JSON.stringify(body), headers: {
      ...(body === undefined || form ? {} : {'Content-Type': 'application/json'}),
      ...(store.token ? {Authorization: 'Bearer ' + store.token} : {}), ...headers}});
  } catch (e) {
    logCall(method, full, 0, body, String(e));
    throw new Error(`Cannot reach the ${svc} service on port ${PORTS[svc]}. Is it running?`);
  }
  const raw = await r.text();
  let data = null;
  try { data = raw ? JSON.parse(raw) : null; } catch { data = raw; }
  logCall(method, full, r.status, body, data);
  if (!r.ok) throw Object.assign(new Error((data && data.message) || `Request failed (${r.status})`), {status: r.status, body: data});
  return data;
}
async function confirmed(fn) {
  try { return await fn({}); }
  catch (e) {
    if (e.status !== 428) throw e;
    const v = await dialog('Confirm it is you', {text: 'This change needs your password again.', ok: 'Confirm',
      fields: [{name: 'password', label: 'Password', type: 'password'}, ...(store.user?.totpEnabled ? [{name: 'code', label: 'Authenticator code'}] : [])]});
    if (!v) throw new Error('Cancelled');
    const r = await api('auth', 'POST', '/api/v1/auth/security/confirm', {password: v.password, code: (v.code || '').trim()});
    return await fn({'X-Confirm-Token': r.token});
  }
}
const b64enc = buf => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const b64dec = s => Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/')), c => c.charCodeAt(0));
async function passkeySignIn(start) {
  const o = await api('auth', 'POST', '/api/v1/auth/passkey/options', {});
  const c = await navigator.credentials.get({publicKey: {challenge: b64dec(o.challenge), rpId: o.rpId, userVerification: 'required'}});
  adopt(await api('auth', 'POST', '/api/v1/auth/passkey/login', {id: b64enc(c.rawId), authenticatorData: b64enc(c.response.authenticatorData), clientDataJSON: b64enc(c.response.clientDataJSON), signature: b64enc(c.response.signature)}));
  start();
}
async function attempt(fn) { try { await fn(); } catch (e) { toast(e.message); } }

function field(f) {
  let input;
  if (f.options) input = h('select', {name: f.name}, f.options.map(o => h('option', {value: o}, o)));
  else if (f.type === 'textarea') input = h('textarea', {name: f.name, placeholder: f.hint || ''});
  else input = h('input', {name: f.name, type: f.type || 'text', placeholder: f.hint || ''});
  if (f.value != null) input.value = f.value;
  if (f.required) input.required = true;
  return h('label', {}, f.label, input);
}
function form(title, fields, button, submit) {
  const b = h('button', {class: 'btn'}, button);
  const f = h('form', {class: 'card'}, h('h3', {}, title), h('div', {class: 'grid'}, fields.map(field)), h('div', {class: 'row'}, b));
  f.addEventListener('submit', async ev => {
    ev.preventDefault();
    b.disabled = true;
    await attempt(() => submit(Object.fromEntries(new FormData(f))));
    b.disabled = false;
  });
  return f;
}
const btn = (text, fn, cls = '') => h('button', {class: 'btn ' + cls, type: 'button', onclick: () => attempt(fn)}, text);
const empty = text => h('div', {class: 'card muted'}, text);

// Social sign-in. The browser leaves for the provider and comes back to this page with ?bf_ticket=... (or ?bf_error=...).
const SOCIAL_NAMES = {google: 'Google', facebook: 'Facebook', github: 'GitHub'};
const signupFields = (k = {}) => [
  {name: 'firstName', label: 'First name', value: k.firstName, required: true}, {name: 'middleName', label: 'Middle name (optional)'},
  {name: 'lastName', label: 'Last name', value: k.lastName, required: true}, {name: 'dateOfBirth', label: 'Date of birth', type: 'date', required: true},
  {name: 'phone', label: 'Phone', hint: '254712345678', required: true}, {name: 'country', label: 'Country code', value: 'KE', required: true},
  {name: 'address1', label: 'Address line 1', required: true}, {name: 'address2', label: 'Address line 2 (optional)'},
  {name: 'city', label: 'City or town', required: true}, {name: 'region', label: 'County, state or province'}, {name: 'postalCode', label: 'Postal code (optional)'}];
const sha256Hex = async s => Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(s))), b => b.toString(16).padStart(2, '0')).join('');
async function socialStart(provider) {
  if (!crypto.subtle) throw new Error('Social sign-in needs this page on localhost or https');
  const verifier = uid() + uid();
  try { sessionStorage.setItem('bf.verifier', verifier); } catch { throw new Error('This browser blocks storage, so the sign-in cannot continue'); }
  const back = location.origin + location.pathname;
  location.href = url('auth', `/api/v1/auth/social/${provider}/start?challenge=${await sha256Hex(verifier)}&returnTo=${encodeURIComponent(back)}`);
}
async function socialFinish(proof) {
  let extra = {}, method = null;
  for (;;) {
    try {
      const r = await api('auth', 'POST', '/api/v1/auth/social/finish', {...proof, ...extra});
      if (r.signup) {
        const v = await dialog('Finish creating your account', {text: `Creating an account for ${r.signup.email}.`, fields: signupFields(r.signup), ok: 'Create account'});
        if (!v) return false;
        extra = {details: Object.fromEntries(Object.entries(v).filter(([, x]) => x !== ''))};
        continue;
      }
      adopt(r);
      return true;
    } catch (e) {
      if (e.status !== 428) throw e;
      const emailed = e.body?.method !== 'totp';
      let code;
      if (emailed) code = await askOne('Check your email', 'Code from your email', {text: e.message});
      else {
        // They use an authenticator app, but it may not be with them: they can ask for a code by email instead.
        const via = h('input', {type: 'hidden', name: 'via', value: ''});
        const other = h('button', {class: 'btn alt', type: 'button', onclick: ev => { via.value = 'email'; ev.target.form.requestSubmit(); }}, 'Email me a code instead');
        const v = await dialog('Two-factor code', {text: e.message, fields: [{name: 'code', label: 'Code from your authenticator app'}], extra: h('div', {class: 'row'}, via, other)});
        if (!v) return false;
        if (v.via === 'email') { method = 'otp'; extra = {details: {method}}; continue; }
        code = (v.code || '').trim();
      }
      if (!code) return false;
      extra = {details: {code, ...(method ? {method} : {})}};
    }
  }
}
/** Called on every load: finishes a sign-in the provider sent us back from. True when the person is now signed in. */
async function socialReturn() {
  const q = new URLSearchParams(location.search), ticket = q.get('bf_ticket'), error = q.get('bf_error');
  if (!ticket && !error) return false;
  window.history.replaceState(null, '', location.pathname);
  if (error) { toast(error); return false; }
  let verifier = null;
  try { verifier = sessionStorage.getItem('bf.verifier'); sessionStorage.removeItem('bf.verifier'); } catch {}
  if (!verifier) { toast('That sign-in was started in another window. Start it again here.'); return false; }
  let done = false;
  await attempt(async () => { done = await socialFinish({verifier, ticket}); });
  return done;
}
// Signed-out pages. Each step is its own page with its own address (#/signin, #/signup, ...), the same steps as the Brightforth app.
const MARKS = {google: 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAYAAADimHc4AAAABmJLR0QA/wD/AP+gvaeTAAAM4ElEQVR4nO2daXBUVRbH/+f2knQWA4SQsIk6zgCCKGRhWIRsLI4iw9KggKhYOqKjluUGBMdIiTjlOKJoTVmKltYAMSwygIMsWYCwxojlABaK4IKEJEBI0glJd7975gPQZE8v93WSTn6fujvv/c/NOX1v3+Xc+whtlOLEQWHSGDbYADlEMvcnUG8w+kBQNJi7giDA6ALACYKNmMqZ+RIIFQB+AeEESToBIU9ownwsZvu+4tb+nxqDWrsAVzmdkhBphkwCKAngJIAGKC7fcYDzmMRuTTp29co+/LNCba9p1QCcTkmINBHuImYrgAkATP6yzcAxEK0F+NPonfkn/WW3Pn4PAANUnBqfQhLzQbgHgNHfZaiHBGMPiN+NuuOrDZQO6U/jfgsAJyYaS0TlHBAWAOjvL7seQXSCJd60XzJ80nf//kt+Mam3AbZaDSWlpx4AUxqAm/S2p4giIrzUfXT+Sr1rhK4BOJcSH89EK5h5uJ52dOQwQE/3yDq0Ry8DugTg4ujRXe1B1csBur+1f+gVwAA+NZjFU5FbD5arFlfunKLUhAnE/CGAPqq1WxMC/czA/aprg7IAsHWQueRCyD8BPKFKsw3iZKKlPUYfWqLqt0FJAErGDe3F0rgWwEgVem0dAm90hPDsXpsLqnzX8pGS5NhhTOILADG+arUzviKjvCdqW0GhLyLCl5uLUuLGMYncDuh8AIhjTWxmH7/EXgegKDVuGkBbAIT7UoB2C6NEQj5El3tJXuNV9IpT4icC2AggyBfj7RZGiRQyJWZnwf98lfK4BhQlDx/f6Xw1zoenNeB8yvBbNMh9ACJUGG93KHY+ABjcvbA4MT4GAjkAolUZb1fo4Hy42wRxYqIRBqxncD+VxtsNOjkf7s7Flxgql7TiIEsjoq9YykMAHQbRCYOBfzJUBdkievYsB4CywsLrnGYtRIOzH8C/E4TBDDES4DgAwT5Z19H5cOc3oCglbhyBvvR1zOAhGoCtBGSYjcatEdv2X/BG5NcRIyxmizYRQlqJ6c8ALB4J6Ox8tBSAklGjwjnYfhRAX70KUI9yAO8JNr7XPXv/byqFC+8cGmW0G+cz468gRLV4gx+cj5YCUJwc9w6IntSzALg832sXoLdNNeZlXfLySvW0dSE1NkKDWCwZTxFgbqJAfnE+mgvAueS4BEm0X/emh7GXiOZFZR36Xlc79bjSpV4F4PZ65fGb89GccyXRP3R2vgamxVGRN4z1t/MBIDLr4LEyc+kfwbzC9aGfnY+masDZ1LjJgmmjjnbLiTEnKjt/s4423KYkNf4RZrwiSU7wp/PRWAA4HaL054H5zl/Chulk84wBYlxk1sFjOul7xdnxQ0Jjtn9b6W+7DQLg3GGexsC6S7tjUL0/2se5vgacZpaJ0dkFPypVbcc0aOOZeAGIYRlbiDDrKZDFqcpWGUPc1en8utSpAY4dxtEgqrPoLEvNsG24EVqxZ2OYejhJIDVqR/4uX0QCkTo1gIn+0uCCrnaEz/0BQbd6NRi9osuLOp3fOK4awHvQ1VljOtPc3EnNkW649GUfsMP93ikD2T2y8lN9XTkKVFyedNSYprY0cRU0+ALCZ5+AIcLhpjzZpGZ4uNP5TeMKAAEz3bnB0LMKYQ8dh+kmN5LEGK/3zD3wk29FDGwEAPB/cR2ARLdvsjgRNvMkgkedbe6y35yh2lsqChnICADQzOZkbzZHWMacRZj1JCi40a7qGyoSlwKdK00Qp3orYLq5HNfN+x6GmFrp9IRSaFUrVRQw0LncBAF3+CQSYUf43O9hvv08AIDMcn2P3KM2RWUMaIy8DaFO4BZfhcjACL3zV5h6VsH+bcRqNcULfKix0a8vMPCLOdXRMRfvvcDIggaQwl66ALaoU2uZ5KW2djfGYCA1Jy0sCwAEMf1BqTpRrlK9AEQQ3eB6DUilG+ccQuSr1AtIWLqaaAEmlanlpZak6s6Rbwsw16oBREpz+08p1ApcCNdffSkY6KJOmdvE+QvtANeeCuFz6l4tiOmiKq0AJ/TqC6UBAOD3Re12Sp0AdOJ/6gSgWpksIUSZVmAjar9QFgAGd8ydM57jmqgUxFCYDEvXu3FRJ7UDwECRQuEbFWoFMtcCAOJm1xU9pDvnWALqkA6dcPUWBSCUZqppUotXqReglF19IZj4B6XSkpOV6gUmrkMCBWn8nUplSZikUi8wYVerI4w1zsMAlGXgbq/u023s+qmdzVAzMF1r9o00CVWOnTjSYKuOh9jZgDdtg7Gppl84gLkA/LIuYBfObnrbMEnTSAKrW+nTtGsBAABi5DF5H4BCGYKF5fE47rw8DiNg9qBM68KjM9bqnhmRt7CLrpv6ACD5tcqhCpMrHd21cNe0/ZUhMe30Vm2fPRoPlo5xOR+X1zy7WjT5iK8lbTMwJqqSInDB2nSyX30vAMBgsWcDcDfjFgAgQfigqj+eL09AOTfc7cmEZ2M3T2r3c0PJr17qB7CyUwIk0+7a7wUA0GhUAJTlrkgZm/Fs2XB8VNUfsomdrgT0FpXm53wvcutC5HxY5eGGBMqr/d41K8fEn7kjcNwZgYdKx+CAo0eL1zLwQkKmtd1OT4x/g0MZNF+hpDQ5nXtrf+AKgEk4NgJo9rzkjdU34NGLd6BQut2yhEopPwK3z8NbnY6qZwB0Vyj5zbb0iDpbja7tD0jCRWasa+wuOxuwzHYb/m4bArvnaziJsRnTX/CywK3G+Fer+oJ5gUpNIjRoZep4k5jfr3/BWWnBY2WjsKna+2xDIl46bPWUdjNFkZ7OwklyZe2VKwUwS0PzATCNd+6tPYDKs0djbmkivnP6nDhhEEJsiM+0+jTY8xe7TFVpAMapVaV92YstDbJGGrQnxPS6BGFlVX+8WJ6AClb2UIsIKeWW4aum/V6VoB6kLK24l8DpqnWZZaMZ4w0CYNhr3/hMWcKRD5vpYnoLAb01A3bHZUwZrFRYEUmvVf6JQZ/okKxQ4TBoaxr7Q8MakA55yN4jTXEBahMDiH1xa6beo6MNj0lZaptDzBvR1BlCvsB4v6kpkya/4nEZ03YBGKO8MNfQmOmV8Jhzy3KTcpXNxnpKYjobhcm2GKCXdErTqTEY6aYdL4aeaeyPTRok8HNXzm7TCwMRL7Gd7bZ7WMaUgTraaZJhq6cNccZ8nAfgZb1ypAj8SVPOR0tD7NiMacsJeFqPgtXDAcK7wiSXHpr6+Xm9jcVnWmNYyjQAjwEwGiuHwVL8KEj6dB5GY1QLYRy0c2Fwk4/JajYAgzKtYRYpjwDw15YjG4B/ETtX5N/3n19Vi8eunjaABJ4AMA+om0QmHNGwnH0SBrvK8wn5ley08GZ7VC12c+LXTE9h4u1+TmOUALaBeQ1z0NaCWWvOeSuUkGm9UdPkJCLMuHL2aZP/M8kgBJ97EKYKFZOf9KN0hAzOTadmE9/c6mfGZUx7FYCePaPm0Aj4hgkHAHwNSSeNcP5UKUPKInudqchNzNVuXT2ri1lWBxuM1FsS9WbwQALfBtAIb2qvqSwZwedng9j7Z8wx6O6ctNAvWrrOrQAk5iQaK4sis33dT9yeMFTfDEvR4xDOSI/vZcKqnEVhc9y51q1mJTcp1ymleSqADnPalRZ8ApV9/gan5Yintx4Pttc87u7FHg11h2VMGSgg9kHprpq2jkDQhckwl04GtegushHJ4VmLwt0+kNDjuYYrP8pbFG/saPMYq4bBUvwISGt6LYTBM3PSwjM90fVqsic2Y/p4Am/qaE/REI4esJx9qtGuKgOLctLClnmq6fVsW8KaqVMk0ZqOFgSSQQgueQAm2yjXZ8y8JGdx+Mte6flSmNjPpiYR0+cd8ZEmJtsoWIofBGBenr0o7BlvdXyeb47PtN7Okr8AuJevWu0NY2XsigPzFj4N8v60DSUT/kMzrVFG5gzmDpMZbSfQY/n3rvvYVyEl0wuHZ6wtkRe7TWTgbQT+CYklkilVhfOhx+Ns41ZPGQchVvrxqRv+ZLvByQ8fnLPhtCpBXfJ1bl01q2uwqHmLCXMD4IHOAFBBwHP5M9d/AFJbw3V1Tvya6SNB/A4DsXra0REmYB0J8eKhGWt1OYhE/29nerqIG3BkDoMXE9CmMyLqwJwnCc9/fe+GA3qa8VvzYM20Gk5p2iwmWkAKDgnUCQaQxczLC+7b0OJUsgr83z4zKC5j+lgGzyfCFG8OjNWBSoD/TZJW5M9af9Sfhlv1B3JEprWbQ/LdDLYSMMHPwahkIIdAa4Ms9s/3Tt5U4UfbLtpMD2VEprWbpmljJYkkgJMADPTkYaNucBHAfgIOgGlvlYH2HJ2x1u7GfbrSZgJQn9jNk0JEpWmQhLgNxP1JojfAfZkoWhAiwDDx5TkoSUAFEyrBqCagTAKFgnCSmU8B4hRLPl5w3/rjqruQKvg/idacQX4r/fsAAAAASUVORK5CYII=', facebook: 'data:image/png;base64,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', github: 'data:image/png;base64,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', githubDark: 'data:image/png;base64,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'};
const SOCIAL_ORDER = ['google', 'github', 'facebook'];
const AUTH = {email: '', password: '', sentTo: '', note: '', providers: undefined, second: null, sms: false, start: null, keep: false};
const providerList = () => api('auth', 'GET', '/api/v1/auth/social/providers').catch(() => null);
const markEl = id => {
  const img = (key, cls) => h('img', {class: 'mark ' + cls, src: MARKS[key], alt: '', width: '24', height: '24'});
  return MARKS[id + 'Dark'] ? h('span', {class: 'marks'}, img(id, 'lm'), img(id + 'Dark', 'dm')) : h('span', {class: 'marks'}, img(id, ''));
};
async function pickProvider(id) {
  if (!AUTH.providers) AUTH.providers = await providerList();
  if (!AUTH.providers) return toast('Cannot reach the auth service on port 9101. Start it and try again.');
  if (!AUTH.providers.includes(id)) return toast(`${SOCIAL_NAMES[id]} sign-in is not set up on this server yet. Add its keys to the auth service .env file and switch it on in the admin settings.`);
  await socialStart(id);
}
function socialButtons(label) {
  return h('div', {class: 'social'},
    h('div', {class: 'or'}, h('span', {class: 'rule'}), h('span', {}, label), h('span', {class: 'rule'})),
    h('div', {class: 'prov'}, SOCIAL_ORDER.map(id => h('button', {class: 'btn alt prov-btn', type: 'button', onclick: () => attempt(() => pickProvider(id))}, markEl(id), SOCIAL_NAMES[id]))));
}
const authGo = (route, note = '') => {
  AUTH.note = note; AUTH.keep = true;
  if (location.hash === '#/' + route) { AUTH.keep = false; authRender(); } else location.hash = '#/' + route;
};
const lnk = (text, route) => h('a', {class: 'lnk', href: '#/' + route}, text);
const lnkBtn = (text, fn) => h('button', {class: 'lnk', type: 'button', onclick: () => attempt(fn)}, text);
const links = (...items) => h('div', {class: 'links'}, items);
function passwordField(f) {
  const input = h('input', {name: f.name, type: 'password', autocomplete: f.name === 'password' ? 'current-password' : 'new-password'});
  if (f.required) input.required = true;
  const toggle = h('button', {class: 'lnk show', type: 'button', onclick: () => { const on = input.type === 'password'; input.type = on ? 'text' : 'password'; toggle.textContent = on ? 'Hide' : 'Show'; }}, 'Show');
  return h('label', {}, f.label, h('span', {class: 'pw'}, input, toggle));
}
/** A form for a page: the page already has its heading, so the card holds only the fields and one button. */
function authForm(fields, button, submit, extra) {
  const b = h('button', {class: 'btn wide', type: 'submit'}, button);
  const f = h('form', {class: 'card', novalidate: ''}, h('div', {class: 'grid one'}, fields.map(x => x.password ? passwordField(x) : field(x))), extra || null, h('div', {class: 'row'}, b));
  f.addEventListener('submit', async ev => {
    ev.preventDefault();
    const bad = [...f.elements].find(el => el.name && el.willValidate && !el.checkValidity());
    if (bad) { bad.reportValidity(); return; }
    b.disabled = true;
    await attempt(() => submit(Object.fromEntries(new FormData(f))));
    b.disabled = false;
  });
  return f;
}
const authPage = (title, sub, ...body) => [h('h2', {}, title), sub ? h('p', {class: 'sub'}, sub) : null, AUTH.note ? h('div', {class: 'note'}, AUTH.note) : null, ...body];
const PAGES = {
  signin() {
    const forgot = h('div', {class: 'forgot'}, lnk('Forgot password?', 'forgot'));
    const f = authForm([{name: 'email', label: 'Email or username', required: true, value: AUTH.email}, {name: 'password', label: 'Password', password: true, required: true}], 'Sign in', async v => {
      AUTH.email = v.email.trim();
      try { adopt(await api('auth', 'POST', '/api/v1/auth/login', {email: AUTH.email, password: v.password})); AUTH.start(); }
      catch (e) {
        if (e.status === 428 && e.body?.methods) { AUTH.second = {v: {email: AUTH.email, password: v.password}, step: e.body}; return authGo('verify'); }
        if (e.status === 403 && e.body?.code === 'ACTIVATION_REQUIRED') { AUTH.sentTo = String(e.body.email || AUTH.email); return authGo('sent', 'Your account is not activated yet. We just sent you a new link.'); }
        throw e;
      }
    }, forgot);
    return authPage('Welcome back', 'Sign in to continue to Brightforth.', f,
      window.PublicKeyCredential ? h('div', {class: 'row center'}, btn('Sign in with a passkey', () => passkeySignIn(AUTH.start), 'alt')) : null,
      socialButtons('or continue with'),
      links(h('span', {class: 'muted'}, 'New here?'), lnk('Create an account', 'signup')),
      links(lnk("Didn't get your activation link?", 'resend')));
  },
  signup() {
    const f = authForm([{name: 'email', label: 'Email', required: true, value: AUTH.email}, {name: 'password', label: 'Password (10+ characters)', password: true, required: true}, {name: 'confirm', label: 'Confirm password', password: true, required: true}], 'Continue', async v => {
      if (!v.email.includes('@')) throw new Error('Enter a valid email');
      if (v.password.length < 10) throw new Error('The password needs at least 10 characters');
      if (v.password !== v.confirm) throw new Error('The passwords do not match');
      AUTH.email = v.email.trim(); AUTH.password = v.password;
      authGo('signup/details');
    });
    return authPage('Create your account', 'Step 1 of 2. Your sign in details. We will create your username from your name.', f,
      socialButtons('or sign up with'),
      links(h('span', {class: 'muted'}, 'Already have an account?'), lnk('Sign in', 'signin')));
  },
  'signup/details'() {
    if (!AUTH.email || !AUTH.password) { location.hash = '#/signup'; return null; }
    const f = authForm(signupFields(), 'Create account', async v => {
      const r = await api('auth', 'POST', '/api/v1/auth/register', {email: AUTH.email, password: AUTH.password, ...Object.fromEntries(Object.entries(v).filter(([, x]) => x !== ''))});
      if (r && r.token) { adopt(r); return AUTH.start(); }
      AUTH.sentTo = AUTH.email; AUTH.password = '';
      authGo('sent');
    });
    f.querySelector('.grid').className = 'grid two';
    return authPage('Tell us about you', 'Step 2 of 2. We need this to keep money and accounts safe.', f, links(lnk('Back', 'signup')));
  },
  sent() {
    const to = AUTH.sentTo || AUTH.email;
    return authPage('Check your email', `We sent an activation link to ${to || 'your email'}. Open it to activate your account, then come back and sign in. If you cannot see it, look in your spam folder.`,
      h('div', {class: 'row center'}, h('a', {class: 'btn', href: '#/signin'}, 'Go to sign in')),
      links(lnkBtn('Send the link again', async () => { const r = await api('auth', 'POST', '/api/v1/auth/activation/resend', {email: to}); AUTH.note = r.message || 'Check your email.'; authRender(); }),
        lnk('Use a different email', 'signup')));
  },
  forgot() {
    const channel = h('div', {class: 'seg', role: 'group'}, [[false, 'By email'], [true, 'By SMS']].map(([sms, label]) =>
      h('button', {type: 'button', class: AUTH.sms === sms ? 'on' : '', onclick: ev => { AUTH.sms = sms; [...channel.children].forEach(c => c.classList.toggle('on', c === ev.currentTarget)); }}, label)));
    const f = authForm([{name: 'email', label: 'Email, username or phone', required: true, value: AUTH.email}], 'Send code', async v => {
      AUTH.email = v.email.trim();
      await api('auth', 'POST', '/api/v1/auth/password/forgot', {email: AUTH.email, channel: AUTH.sms ? 'SMS' : 'EMAIL'});
      authGo('reset', 'If that account exists, a 6 digit code is on its way. It works for 15 minutes.');
    }, h('div', {class: 'chan'}, channel, h('p', {class: 'muted'}, 'SMS works if your phone number is verified. Otherwise the code goes to your email.')));
    return authPage('Forgot your password?', 'Enter your email, username or phone number and we will send you a code.', f, links(lnk('Back to sign in', 'signin')));
  },
  reset() {
    const fields = [...(AUTH.email ? [] : [{name: 'email', label: 'Email, username or phone', required: true}]),
      {name: 'code', label: 'Code', required: true, hint: '6 digits'}, {name: 'newPassword', label: 'New password (10+ characters)', password: true, required: true}];
    const f = authForm(fields, 'Change password', async v => {
      if (!/^\d{6}$/.test(v.code.trim())) throw new Error('Enter the 6 digit code');
      if (v.newPassword.length < 10) throw new Error('The password needs at least 10 characters');
      await api('auth', 'POST', '/api/v1/auth/password/reset', {email: (v.email || AUTH.email).trim(), code: v.code.trim(), newPassword: v.newPassword});
      authGo('signin', 'Password changed. Sign in with your new password.');
    });
    return authPage('Set a new password', AUTH.email ? `For ${AUTH.email}.` : '', f, links(lnk('Send the code again', 'forgot'), lnk('Back to sign in', 'signin')));
  },
  resend() {
    const f = authForm([{name: 'email', label: 'Email or username', required: true, value: AUTH.email}], AUTH.note ? 'Send it again' : 'Send the link', async v => {
      AUTH.email = v.email.trim();
      const r = await api('auth', 'POST', '/api/v1/auth/activation/resend', {email: AUTH.email});
      AUTH.note = r.message || 'Check your email.'; authRender();
    });
    return authPage('Resend your activation link', 'We will send a new link to the email on your account.', f, links(lnk('Back to sign in', 'signin')));
  },
  verify() {
    if (!AUTH.second) { location.hash = '#/signin'; return null; }
    const box = h('div', {});
    secondStep(AUTH.second.v, AUTH.second.step, AUTH.start, box);
    return authPage('Confirm it is you', 'Your account asks for one more step before it signs you in.', box, links(lnk('Back to sign in', 'signin')));
  }
};
function authRender() {
  if (!document.body.classList.contains('signedout')) return;
  const route = location.hash.replace(/^#\//, '');
  const name = PAGES[route] ? route : 'signin';
  const out = PAGES[name]();
  if (!out) return;
  document.getElementById('nav').replaceChildren();
  const main = document.getElementById('main');
  main.classList.toggle('wide', name === 'signup/details');
  main.replaceChildren(...out.filter(Boolean));
  window.scrollTo(0, 0);
  const first = document.querySelector('#main input:not([type=hidden])');
  if (first && !first.value) first.focus();
}
let authWired = false;
function loginScreen(start) {
  AUTH.start = () => { window.history.replaceState(null, '', location.pathname + location.search); start(); };
  providerList().then(p => { AUTH.providers = p; });
  if (!authWired) { authWired = true; window.addEventListener('hashchange', () => { if (!AUTH.keep) AUTH.note = ''; AUTH.keep = false; authRender(); }); }
  authRender();
}

/* Emoji for typing and reacting: a grid to pick from, and a box that takes any emoji typed or pasted from the system picker. */
const EMOJI_SET = ['\u{1F600}', '\u{1F603}', '\u{1F604}', '\u{1F601}', '\u{1F606}', '\u{1F605}', '\u{1F602}', '\u{1F923}', '\u{1F642}', '\u{1F609}', '\u{1F60A}', '\u{1F607}', '\u{1F60D}', '\u{1F618}', '\u{1F60B}', '\u{1F61C}',
  '\u{1F914}', '\u{1F610}', '\u{1F644}', '\u{1F62E}', '\u{1F62D}', '\u{1F622}', '\u{1F620}', '\u{1F621}', '\u{1F44D}', '\u{1F44E}', '\u{1F44F}', '\u{1F64C}', '\u{1F64F}', '\u{1F4AA}', '\u{1F44B}', '\u{1F91D}',
  '\u2764\uFE0F', '\u{1F494}', '\u{1F525}', '\u2728', '\u{1F389}', '\u{1F680}', '\u{1F4A1}', '\u2705', '\u274C', '\u2B50', '\u{1F4B0}', '\u{1F381}', '\u{1F31F}', '\u{1F4AF}', '\u{1F440}', '\u{1F44C}'];
const QUICK = ['\u{1F44D}', '\u2764\uFE0F', '\u{1F602}', '\u{1F62E}', '\u{1F622}', '\u{1F64F}', '\u{1F525}', '\u{1F389}'];
function pickEmoji(title = 'Emoji') {
  return new Promise(resolve => {
    let m;
    const close = v => { m.remove(); resolve(v); };
    const any = h('input', {placeholder: 'Or type or paste any emoji', maxlength: '16', style: 'flex:1'});
    const grid = h('div', {class: 'emojis'}, EMOJI_SET.map(e => h('button', {type: 'button', class: 'emoji', onclick: () => close(e)}, e)));
    const use = h('button', {class: 'btn', type: 'button', onclick: () => { const v = any.value.trim(); if (v) close(v); }}, 'Use');
    any.addEventListener('keydown', ev => { if (ev.key === 'Enter') { ev.preventDefault(); use.click(); } });
    m = h('div', {class: 'modal', onclick: ev => { if (ev.target === m) close(null); }},
      h('div', {class: 'sheet'}, h('h3', {}, title), grid, h('div', {class: 'row'}, any, use), h('div', {class: 'row'}, h('button', {class: 'btn alt', type: 'button', onclick: () => close(null)}, 'Cancel'))));
    document.body.append(m);
    any.focus();
  });
}
/** A button that puts an emoji into a text box at the cursor. */
function emojiButton(input) {
  return h('button', {class: 'btn alt', type: 'button', onclick: async () => {
    const e = await pickEmoji('Add an emoji');
    if (!e) return;
    const a = input.selectionStart ?? input.value.length, b = input.selectionEnd ?? a;
    input.value = input.value.slice(0, a) + e + input.value.slice(b);
    input.focus();
    input.setSelectionRange(a + e.length, a + e.length);
    input.dispatchEvent(new Event('input', {bubbles: true}));
  }}, 'Emoji');
}
/** Adds the Emoji button to a form made by form(), next to the submit button. */
function withEmoji(f, name) {
  const input = f.querySelector(`[name="${name}"]`), row = f.querySelector('.row');
  if (input && row) row.append(emojiButton(input));
  return f;
}
/** True when a text is only one to three emoji, so it can be shown large. */
function emojiOnly(t) {
  const s = (t || '').trim();
  if (!s || !/\p{Extended_Pictographic}|\p{Regional_Indicator}/u.test(s) || !/^[\p{Extended_Pictographic}\p{Emoji_Component}\s]+$/u.test(s)) return false;
  const n = typeof Intl !== 'undefined' && Intl.Segmenter ? [...new Intl.Segmenter().segment(s.replace(/\s+/g, ''))].length : 1;
  return n <= 3;
}
const mediaUrl = u => !u ? '' : /^(https?:|data:)/.test(u) ? u : url('social', u);
/** A round picture, or the first letter of the name when there is no picture. */
function avatarEl(p, size = 40) {
  const name = (p && (p.name || p.displayName || p.senderName || p.username)) || '?';
  const src = p && (p.profilePictureUrl || p.avatarUrl || p.senderProfilePic || p.authorAvatar);
  const s = `width:${size}px;height:${size}px`;
  return src ? h('img', {class: 'av', src: mediaUrl(src), alt: '', style: s})
    : h('span', {class: 'av', 'aria-hidden': 'true', style: s + `;font-size:${Math.round(size * 0.42)}px`}, String(name).trim().charAt(0).toUpperCase() || '?');
}

/* Staff screens: the same pieces the app uses. A search box that filters as you type, filter pills, a row per person with a badge or two, a menu of actions, and paging. */
const debounce = (fn, ms = 300) => { let t; return (...a) => { clearTimeout(t); t = setTimeout(() => fn(...a), ms); }; };
const GOOD = /^(ACTIVE|VERIFIED|APPROVED|OK|SUCCESS|SUCCEEDED|COMPLETED|COMPLETE|SETTLED|MATCHED|FOUND|LIVE|FUNDED|PAID|RELEASED)$/;
const WAIT = /^(PENDING|IN_REVIEW|UNDER_REVIEW|DOCUMENTS|SUSPENDED|WARNING|MEDIUM|HELD|OPEN|RELEASING|REFUNDING|PROCESSING|DEACTIVATED)$/;
const STOP = /^(BANNED|REJECTED|FAILED|DECLINED|CANCELLED|CANCELED|ARCHIVED|HIGH|CRITICAL|FROZEN|ERROR|NOT_FOUND|BLOCKED)$/;
/** A small coloured label for a status. Green for fine, amber for waiting, red for stopped. */
function badge(text, kind) {
  const t = String(text ?? '');
  const k = kind || (GOOD.test(t) ? 'good' : STOP.test(t) ? 'stop' : WAIT.test(t) ? 'warn' : '');
  return h('span', {class: 'pill ' + k}, t);
}
function chip(label, n) { return h('span', {class: 'chip'}, label, h('b', {}, String(n ?? 0))); }
/** A search box. onQuery runs a moment after the person stops typing. */
function searchBox(hint, onQuery, value = '') {
  const i = h('input', {type: 'search', placeholder: hint, 'aria-label': hint});
  i.value = value;
  i.addEventListener('input', debounce(() => onQuery(i.value)));
  i.addEventListener('keydown', ev => { if (ev.key === 'Enter') { ev.preventDefault(); onQuery(i.value); } });
  return h('div', {class: 'finder'}, i);
}
/** A drop-down shaped like a pill, with its label inside. options is {value: text}. */
function filterPill(label, options, value, onChange) {
  const s = h('select', {'aria-label': label}, Object.entries(options).map(([v, t]) => h('option', {value: v}, t)));
  s.value = value;
  s.addEventListener('change', () => onChange(s.value));
  return h('label', {class: 'pillsel'}, h('span', {}, label), s);
}
/** A button that opens a list of actions. items are {text, fn, danger}, or '-' for a line between groups. */
function menu(label, items, cls = 'alt') {
  const b = h('button', {class: 'btn ' + cls, type: 'button', 'aria-haspopup': 'true'}, label);
  let m = null;
  const key = ev => { if (ev.key === 'Escape') close(); };
  const away = ev => { if (m && !m.contains(ev.target) && !b.contains(ev.target)) close(); };
  const close = () => {
    if (!m) return;
    m.remove(); m = null;
    document.removeEventListener('click', away, true);
    document.removeEventListener('keydown', key);
  };
  b.addEventListener('click', ev => {
    ev.stopPropagation();
    if (m) { close(); return; }
    m = h('div', {class: 'menu', role: 'menu'}, items.filter(Boolean).map(it => it === '-' ? h('hr') :
      h('button', {type: 'button', role: 'menuitem', class: it.danger ? 'danger' : '', onclick: () => { close(); attempt(it.fn); }}, it.text)));
    document.body.append(m);
    const r = b.getBoundingClientRect(), w = m.offsetWidth, ht = m.offsetHeight;
    m.style.left = Math.max(8, Math.min(window.innerWidth - w - 8, r.right - w)) + 'px';
    const room = window.innerHeight - 8;
    const top = r.bottom + 4 + ht <= room ? r.bottom + 4 : r.top - 4 - ht >= 8 ? r.top - 4 - ht : Math.max(8, room - ht);
    m.style.top = top + 'px';
    document.addEventListener('click', away, true);
    document.addEventListener('keydown', key);
  });
  return b;
}
/** One row: a picture or letter, a title with badges, a line of detail, and something on the right. */
function item({avatar, title, badges = [], sub = '', trailing = null, onclick = null}) {
  return h('div', {class: 'item' + (onclick ? ' tap' : ''), onclick, tabindex: onclick ? '0' : null, onkeydown: onclick ? ev => { if (ev.key === 'Enter') onclick(); } : null},
    avatar ? avatarEl(avatar, 44) : null,
    h('div', {class: 'grow'}, h('div', {class: 'head'}, h('b', {}, title), badges), sub ? h('div', {class: 'muted text'}, sub) : null),
    trailing ? h('div', {class: 'end'}, trailing) : null);
}
/** A list that is already loaded, with a search box over it that hides the rows that do not match. */
function finder(rows, hint = 'Search') {
  const none = h('div', {class: 'card muted'}, 'Nothing matches.');
  none.hidden = true;
  const list = h('div', {class: 'rows'}, rows);
  const box = searchBox(hint, v => {
    const s = v.trim().toLowerCase();
    let n = 0;
    for (const r of rows) { const on = !s || r.textContent.toLowerCase().includes(s); r.hidden = !on; if (on) n++; }
    none.hidden = n > 0;
  });
  return rows.length > 4 ? [box, list, none] : [list];
}
/** A box with a list of labelled facts, for a person's details. */
function facts(pairs) {
  return h('dl', {class: 'facts'}, pairs.filter(([, v]) => v != null && v !== '').flatMap(([k, v]) => [h('dt', {}, k), h('dd', {}, String(v))]));
}
/** A switch that saves as soon as it is turned. */
function toggle(on, save) {
  const i = h('input', {type: 'checkbox', role: 'switch'});
  i.checked = !!on;
  i.addEventListener('change', async () => {
    i.disabled = true;
    try { await save(i.checked); } catch (e) { i.checked = !i.checked; toast(e.message); }
    i.disabled = false;
  });
  return h('label', {class: 'switch'}, i, h('span', {}));
}
/** A date and time as the person's browser writes it, or the text as it came when it is not a date. */
function stamp(x) {
  if (x == null || x === '') return '';
  const d = new Date(x);
  return isNaN(d) ? String(x) : d.toLocaleString();
}
/** Asks a yes or no question in a dialog. */
async function sure(title, text, ok = 'Continue') {
  return !!(await dialog(title, {text, ok}));
}

/* The profile, as one screen like the app's: cover and picture, name, headline, numbers, and Posts, About and Settings. Editing opens inside it. */
const PROFILE_TAB = {value: 'posts'};
function pickFile(accept) {
  return new Promise(resolve => {
    const i = h('input', {type: 'file', accept});
    i.addEventListener('change', () => resolve(i.files[0] || null));
    i.addEventListener('cancel', () => resolve(null));
    i.click();
  });
}
/** Uploads a picture to the social service and returns the path the profile stores. */
async function uploadPicture(file) {
  if (!file) return null;
  if (file.size > 5 * 1024 * 1024) throw new Error('That picture is bigger than 5 MB');
  const fd = new FormData();
  fd.append('file', file);
  const r = await api('social', 'POST', '/api/v1/media', fd);
  return '/api/v1/media/' + r.id;
}
async function profilePage(opts) {
  const o = opts && typeof opts === 'object' && !opts.nodeType ? opts : {};
  const me = store.user = await api('auth', 'GET', '/api/v1/auth/me');
  let social = null, stars = [], note = '';
  try {
    social = await api('social', 'GET', `/api/v1/profiles/${me.id}`);
    try { stars = (await api('social', 'GET', `/api/v1/reviews/${me.id}`)).map(x => Number(x.stars) || 0); } catch { stars = []; }
  } catch (e) {
    note = 'The social service did not answer, so the picture, headline and posts are not shown. ' + e.message;
  }
  const p = social?.profile || {};
  const saveProfile = changes => api('social', 'PUT', '/api/v1/profiles/me', {headline: p.headline || '', bio: p.bio || '', location: p.location || '', avatarUrl: p.avatarUrl || '', skills: p.skills || [], ...changes});
  const done = msg => { toast(msg); (o.onDone || refresh)(); };

  const changePicture = async () => {
    const path = await uploadPicture(await pickFile('image/*'));
    if (!path) return;
    await saveProfile({avatarUrl: path});
    done('Your picture is updated');
  };
  const changeCover = async () => {
    const path = await uploadPicture(await pickFile('image/*'));
    if (!path) return;
    await api('social', 'PUT', '/api/v1/profiles/me/cover', {coverUrl: path});
    done('Your cover photo is updated');
  };
  const editPublic = async () => {
    const v = await dialog('Edit profile', {text: 'What other people see on your profile.', ok: 'Save', fields: [
      {name: 'headline', label: 'Headline', value: p.headline || ''}, {name: 'location', label: 'Location', value: p.location || ''},
      {name: 'skills', label: 'Skills, separated by commas', value: (p.skills || []).join(', ')}, {name: 'bio', label: 'About you', type: 'textarea', value: p.bio || ''}]});
    if (!v) return;
    await saveProfile({headline: v.headline.trim(), location: v.location.trim(), bio: v.bio.trim(), skills: list(v.skills)});
    done('Saved');
  };
  const editDetails = async () => {
    const fields = [
      {name: 'firstName', label: 'First name', value: me.firstName}, {name: 'middleName', label: 'Middle name (optional)', value: me.middleName},
      {name: 'lastName', label: 'Last name', value: me.lastName}, {name: 'dateOfBirth', label: 'Date of birth (optional)', type: 'date', value: me.dateOfBirth},
      {name: 'phone', label: 'Phone', hint: '254712345678', value: me.phone}, {name: 'country', label: 'Country code', value: me.country || 'KE'},
      {name: 'address1', label: 'Address line 1', value: me.address1}, {name: 'address2', label: 'Address line 2 (optional)', value: me.address2},
      {name: 'city', label: 'City or town', value: me.city}, {name: 'region', label: 'County, state or province', value: me.region},
      {name: 'postalCode', label: 'Postal code (optional)', value: me.postalCode}];
    const v = await dialog('My details', {text: 'Name and date of birth lock once your identity check is submitted.', ok: 'Save',
      extra: h('div', {class: 'grid2'}, fields.map(field))});
    if (!v) return;
    await confirmed(async hd => { store.user = await api('auth', 'PUT', '/api/v1/auth/me', v, hd); });
    renderNav();
    done('Saved');
  };
  const rename = async () => {
    const v = await dialog('Change username', {text: `Your username is @${me.username} now. After you change it, @${me.username} can be taken by someone else. You can change it once a day.`,
      ok: 'Update username', fields: [{name: 'username', label: 'New username', value: me.username || ''}]});
    if (!v) return;
    const name = v.username.trim().replace(/^@/, '');
    if (!name || name === me.username) return;
    const r = await api('auth', 'GET', '/api/v1/auth/username/check?name=' + encodeURIComponent(name));
    if (r.available !== true) throw new Error(r.reason || 'That username cannot be used');
    await api('auth', 'PUT', '/api/v1/auth/username', {username: name});
    done('Your username is now @' + name);
  };

  const cover = h('div', {class: 'cover'}, btn('Change cover', changeCover, 'alt tiny'));
  if (p.coverUrl) cover.style.backgroundImage = 'url("' + mediaUrl(p.coverUrl).replace(/"/g, '%22') + '")';
  const average = stars.length ? stars.reduce((a, b) => a + b, 0) / stars.length : null;
  const stat = (label, n) => h('div', {class: 'stat'}, h('b', {}, n == null ? '0' : String(n)), h('span', {}, label));
  const avatarButton = h('button', {class: 'pavatar', type: 'button', title: 'Change picture', onclick: () => attempt(changePicture)},
    avatarEl({name: me.name, profilePictureUrl: p.avatarUrl}, 104), h('span', {class: 'cam'}, 'Change'));
  const header = h('div', {class: 'card phead'}, cover, h('div', {class: 'pbody'}, avatarButton,
    h('h3', {}, me.name), h('div', {class: 'muted'}, me.username ? '@' + me.username : ''),
    p.headline ? h('p', {class: 'headline'}, p.headline) : null,
    p.bio ? h('p', {class: 'text'}, p.bio) : null,
    p.location ? h('div', {class: 'muted'}, p.location) : null,
    (p.skills || []).length ? h('div', {class: 'skills'}, p.skills.map(s => h('span', {class: 'pill role'}, s))) : null,
    average == null ? null : h('div', {class: 'muted'}, `${'\u2605'.repeat(Math.round(average))}${'\u2606'.repeat(5 - Math.round(average))}  ${average.toFixed(1)} from ${stars.length} ${stars.length === 1 ? 'review' : 'reviews'}`),
    h('div', {class: 'stats'}, stat('Posts', social?.posts), stat('Followers', social?.followers), stat('Following', social?.following), stat('Likes', social?.likes)),
    h('div', {class: 'chips'}, me.email ? chip('Email', me.email) : null, chip('Identity', me.kycStatus || 'NONE'), chip('Sponsor', me.sponsorStatus || 'NONE'),
      me.activationRequired ? badge('Not activated yet', 'warn') : null),
    h('div', {class: 'row'}, btn('Edit profile', editPublic), btn('My details', editDetails, 'alt'), btn('Change username', rename, 'alt'))));

  const tabsBar = h('div', {class: 'pilltabs', role: 'tablist'});
  const body = h('div', {});
  const go = title => { const i = visibleTabs().findIndex(t => t.title === title); if (i >= 0) { if (o.leave) o.leave(); show(i); } };
  const have = title => visibleTabs().some(t => t.title === title);
  const draw = () => {
    tabsBar.replaceChildren(...[['posts', 'Posts'], ['about', 'About'], ['settings', 'Settings']].map(([k, t]) =>
      h('button', {type: 'button', role: 'tab', class: PROFILE_TAB.value === k ? 'on' : '', onclick: () => { PROFILE_TAB.value = k; draw(); }}, t)));
    const section = (title, pairs) => h('div', {class: 'card'}, h('h3', {}, title), facts(pairs.map(([k, v]) => [k, v || 'Not added yet'])));
    if (PROFILE_TAB.value === 'posts') {
      body.replaceChildren(h('div', {class: 'muted'}, 'Loading'));
      feedPage({authorId: me.id}).then(nodes => { if (PROFILE_TAB.value === 'posts') body.replaceChildren(...nodes); }).catch(e => body.replaceChildren(empty(e.message)));
    } else if (PROFILE_TAB.value === 'about') {
      body.replaceChildren(
        section('Personal details', [['First name', me.firstName], ['Middle name', me.middleName], ['Last name', me.lastName], ['Date of birth', me.dateOfBirth]]),
        section('Contact', [['Email', me.email], ['Phone', me.phone]]),
        section('Location', [['Country', me.country], ['Address line 1', me.address1], ['Address line 2', me.address2], ['City or town', me.city], ['County, state or province', me.region], ['Postal code', me.postalCode]]),
        section('Account', [['Username', me.username], ['User ID', me.id]]));
    } else {
      const rows = [['Edit my details', 'Name, phone and address.', editDetails], ['Edit profile', 'Headline, location, skills and about you.', editPublic], ['Change username', 'Once a day.', rename]];
      for (const [title, sub] of [['Verify identity', 'Submit a document for review.'], ['Become a sponsor', 'Needs a verified identity.'], ['Change password', 'Signs out your other devices.'],
        ['Security', 'Verification, one-time codes and two-factor.'], ['My devices', 'Where you are signed in.'], ['Passkeys', 'Sign in with your device.'], ['My data', 'Download or erase what we hold.']]) {
        if (have(title)) rows.push([title, sub, () => go(title)]);
      }
      if (!have('Security')) rows.push(['Security and password', 'Open the Auth console.', () => { window.location.href = consoleUrl('auth'); }]);
      body.replaceChildren(h('div', {class: 'rows'}, rows.map(([title, sub, fn]) => item({title, sub, onclick: () => attempt(fn)}))));
    }
  };
  draw();
  return [note ? h('div', {class: 'card muted'}, note) : null, header, tabsBar, body].filter(Boolean);
}

/* What staff can do to an account, as one list of menu items. The Users screen and a person's profile sheet both use it. */
const USER_ROLES = ['USER', 'SPONSOR', 'MODERATOR', 'COMPLIANCE', 'FINANCE', 'ADMIN'];
const USER_STATUSES = ['ACTIVE', 'DEACTIVATED', 'SUSPENDED', 'BANNED', 'ARCHIVED'];
const adminSend = (method, path, body) => api('auth', method, '/api/v1/admin/users' + path, body);
async function userEdit(u) {
  const keys = [['firstName', 'First name'], ['middleName', 'Middle name'], ['lastName', 'Last name'], ['email', 'Email'], ['phone', 'Phone'], ['country', 'Country code'],
    ['address1', 'Address line 1'], ['address2', 'Address line 2'], ['city', 'City'], ['region', 'Region'], ['postalCode', 'Postal code'], ['dateOfBirth', 'Date of birth, like 1998-07-24']];
  const v = await dialog('Edit ' + u.name, {text: 'Change what is needed. Empty fields stay as they are.', ok: 'Save',
    extra: h('div', {class: 'grid2'}, keys.map(([name, label]) => field({name, label, value: u[name] ?? ''})))});
  if (!v) return false;
  const body = {};
  for (const [k] of keys) {
    const x = (v[k] || '').trim();
    if (x && x !== (u[k] ?? '')) body[k] = k === 'country' ? x.toUpperCase() : x;
  }
  if (!Object.keys(body).length) { toast('Nothing changed'); return false; }
  await adminSend('PUT', '/' + u.id, body);
}
async function userPick(u, title, label, options, current, path, key) {
  const v = await dialog(title, {fields: [{name: 'choice', label, options, value: current}], ok: 'Save'});
  if (!v || v.choice === current) return false;
  await adminSend('PUT', '/' + u.id + path, {[key]: v.choice});
}
async function userSetStatus(u, status, label) {
  const body = {status};
  if (status !== 'ACTIVE') {
    const fields = [{name: 'reason', label: 'Reason, shown to the user'}];
    if (status === 'SUSPENDED') fields.push({name: 'days', label: 'Days (empty means until you lift it)', type: 'number'});
    const v = await dialog(label + ' ' + u.name, {fields, ok: label});
    if (!v) return false;
    body.reason = v.reason.trim();
    if (status === 'SUSPENDED' && v.days) body.days = parseInt(v.days, 10);
  }
  await adminSend('PUT', '/' + u.id + '/status', body);
}
async function userNewPassword(u) {
  const v = await dialog('New password for ' + u.name, {text: 'At least 10 characters. Tell them through a safe channel, or send a reset code instead.', fields: [{name: 'password', label: 'New password', type: 'password'}], ok: 'Set password'});
  if (!v) return false;
  await adminSend('PUT', '/' + u.id + '/password', {password: v.password});
}

const userActions = (u, after, {view = true} = {}) => {
  // Runs an action. It returns false when the person closed the dialog without going on.
  const run = fn => async () => { if (await fn() === false) return; toast('Done'); await after(); };
  return [
  view ? {text: 'View details', fn: () => openProfile(u.id, {admin: true})} : null,
  {text: 'Edit details', fn: run(() => userEdit(u))},
  {text: 'Change role', fn: run(() => userPick(u, 'Role for ' + u.name, 'Role', USER_ROLES, u.role, '/role', 'role'))},
  '-',
  ...(u.status === 'ACTIVE' ? [['Suspend', 'SUSPENDED'], ['Ban', 'BANNED'], ['Deactivate', 'DEACTIVATED'], ['Archive', 'ARCHIVED']].map(([t, s]) => ({text: t, fn: run(() => userSetStatus(u, s, t))}))
    : [{text: 'Activate', fn: run(() => userSetStatus(u, 'ACTIVE', 'Activate'))}]),
  '-',
  {text: 'Set identity status', fn: run(() => userPick(u, 'Identity status', 'Identity status', ['NONE', 'PENDING', 'VERIFIED', 'REJECTED'], u.kycStatus, '/verification', 'kycStatus'))},
  {text: 'Set sponsor status', fn: run(() => userPick(u, 'Sponsor status', 'Sponsor status', ['NONE', 'PENDING', 'APPROVED', 'REJECTED'], u.sponsorStatus, '/verification', 'sponsorStatus'))},
  '-',
  {text: 'Set a new password', fn: run(() => userNewPassword(u))},
  {text: 'Send a reset code', fn: run(() => adminSend('POST', '/' + u.id + '/password-reset', {}))},
  {text: 'Sign out everywhere', fn: run(() => adminSend('POST', '/' + u.id + '/logout', {}))},
  {text: 'Reset two-factor', fn: run(async () => { if (!await sure('Turn off two-factor', `Turn off two-factor for ${u.name}? They can set it up again.`, 'Turn off')) return false; await adminSend('DELETE', '/' + u.id + '/2fa'); })},
  {text: 'Set code channel', fn: run(() => userPick(u, 'Send their codes by', 'Channel', ['EMAIL', 'SMS'], '', '/otp-channel', 'channel'))},
  '-',
  {text: 'Delete', danger: true, fn: run(async () => { if (!await sure('Delete ' + u.name, 'Delete this account for good? Their wallet and campaigns are not moved. Ban or archive is usually safer.', 'Delete for good')) return false; await adminSend('DELETE', '/' + u.id); })},
].filter(x => x !== null);
};

/* Posts as the app shows them: cards with reactions, comments and replies, shares and quotes, saved posts, pictures and video, and the patterned backgrounds
 * for posts that are only words. The Feed, the profile sheet and the saved list all use these. */

const REACTIONS = [['LIKE', 'Like', '#2F6FDE'], ['LOVE', 'Love', '#D64562'], ['CELEBRATE', 'Celebrate', '#D98A1F'],
  ['SUPPORT', 'Support', '#7A55C7'], ['INSIGHT', 'Insightful', '#2E9D7A'], ['LAUGH', 'Funny', '#D9A21F']];
const reactionName = t => (REACTIONS.find(r => r[0] === t) || [t, t])[1];
const reactionColor = t => (REACTIONS.find(r => r[0] === t) || [0, 0, '#2F6FDE'])[2];

/** The same fourteen looks as the app: two colours, a fine pattern over them, and the colour of the words. */
const POST_BACKGROUNDS = [
  {id: 'midnight-grid', label: 'Midnight grid', from: '#111A2E', to: '#1C2B4A', pattern: 'grid', mark: '#FFFFFF', text: '#F4F6FB', alpha: 0.12},
  {id: 'dusk-dots', label: 'Dusk dots', from: '#3B2A5C', to: '#6A4C93', pattern: 'dots', mark: '#FFFFFF', text: '#FFFFFF', alpha: 0.18},
  {id: 'ocean-waves', label: 'Ocean waves', from: '#0B3C5D', to: '#1C7C9C', pattern: 'waves', mark: '#FFFFFF', text: '#FFFFFF', alpha: 0.12},
  {id: 'forest-hex', label: 'Forest hex', from: '#123524', to: '#2F6B4A', pattern: 'hex', mark: '#FFFFFF', text: '#F2F8F4', alpha: 0.12},
  {id: 'ember-stripes', label: 'Ember stripes', from: '#7A2E1D', to: '#B5502F', pattern: 'stripes', mark: '#FFFFFF', text: '#FFFFFF', alpha: 0.10},
  {id: 'rose-rings', label: 'Rose rings', from: '#7D2E4C', to: '#B4506F', pattern: 'rings', mark: '#FFFFFF', text: '#FFFFFF', alpha: 0.12},
  {id: 'gold-chevrons', label: 'Gold chevrons', from: '#6B4E16', to: '#A9822B', pattern: 'chevrons', mark: '#FFFFFF', text: '#FFFFFF', alpha: 0.14},
  {id: 'slate-blueprint', label: 'Slate blueprint', from: '#263847', to: '#3B5568', pattern: 'blueprint', mark: '#FFFFFF', text: '#F1F5F8', alpha: 0.12},
  {id: 'sunrise-rays', label: 'Sunrise rays', from: '#E08A3C', to: '#F2C14E', pattern: 'rays', mark: '#FFFFFF', text: '#2A1A08', alpha: 0.22},
  {id: 'mint-scales', label: 'Mint scales', from: '#CFEBDD', to: '#A5D8C0', pattern: 'scales', mark: '#1F5E46', text: '#0F3325', alpha: 0.20},
  {id: 'plum-triangles', label: 'Plum triangles', from: '#E6D9F0', to: '#CDB6E3', pattern: 'triangles', mark: '#4A2A6B', text: '#2A1640', alpha: 0.12},
  {id: 'sand-contours', label: 'Sand contours', from: '#F1E6D2', to: '#E2CFAE', pattern: 'contours', mark: '#7A5A2B', text: '#3A2A10', alpha: 0.28},
  {id: 'paper-lines', label: 'Paper lines', from: '#FAF7F0', to: '#F1ECDF', pattern: 'lines', mark: '#3B5C8A', text: '#1E2430', alpha: 0.22},
  {id: 'cream-dots', label: 'Cream dots', from: '#FFF4E0', to: '#FBE3B6', pattern: 'dots', mark: '#B5502F', text: '#3A1F10', alpha: 0.22},
];
const backgroundFor = id => POST_BACKGROUNDS.find(b => b.id === id) || null;
const MOST_ON_BACKGROUND = 300;
const backgroundTextSize = text => { const n = [...String(text || '')].length; return n <= 40 ? 30 : n <= 90 ? 25 : n <= 160 ? 21 : 18; };

/** The pattern of a background drawn as an SVG, the way the app paints it, on a 640 by 360 sheet that scales to fit. */
function backgroundSvg(b) {
  const W = 640, H = 360, f = n => Math.round(n * 10) / 10;
  const line = w => `fill="none" stroke="${b.mark}" stroke-opacity="${b.alpha}" stroke-width="${w}" stroke-linejoin="round"`;
  const fill = `fill="${b.mark}" fill-opacity="${b.alpha}"`;
  const grid = (step, w) => { let d = ''; for (let x = 0; x <= W; x += step) d += `M${x} 0V${H}`; for (let y = 0; y <= H; y += step) d += `M0 ${y}H${W}`; return `<path d="${d}" ${line(w)}/>`; };
  let s = '';
  switch (b.pattern) {
    case 'grid': s = grid(28, 1.1); break;
    case 'blueprint': s = grid(14, 0.7) + grid(70, 1.3) + `<circle cx="${W * 0.86}" cy="${H * 0.2}" r="46" ${line(1.1)}/><circle cx="${W * 0.86}" cy="${H * 0.2}" r="22" ${line(1.1)}/>`; break;
    case 'dots': {
      const step = b.id === 'cream-dots' ? 26 : 20, r = b.id === 'cream-dots' ? 3.2 : 1.8;
      let row = 0;
      for (let y = step / 2; y < H + step; y += step) { for (let x = row % 2 ? step / 2 : 0; x < W + step; x += step) s += `<circle cx="${x}" cy="${y}" r="${r}" ${fill}/>`; row++; }
      break;
    }
    case 'waves': {
      for (let y = 16; y < H + 24; y += 22) {
        let d = `M0 ${y}`;
        for (let x = 0; x <= W; x += 4) d += `L${x} ${f(y + Math.sin(x / 38 + y / 30) * 7)}`;
        s += `<path d="${d}" ${line(1.1)}/>`;
      }
      break;
    }
    case 'hex': {
      const r = 22, w = r * Math.sqrt(3);
      let row = 0, d = '';
      for (let y = 0; y < H + r * 2; y += r * 1.5) {
        for (let x = (row % 2 ? w / 2 : 0) - w; x < W + w; x += w) {
          for (let i = 0; i < 6; i++) { const a = Math.PI / 6 + i * Math.PI / 3; d += `${i ? 'L' : 'M'}${f(x + r * Math.cos(a))} ${f(y + r * Math.sin(a))}`; }
          d += 'Z';
        }
        row++;
      }
      s = `<path d="${d}" ${line(1.1)}/>`;
      break;
    }
    case 'stripes': { let d = ''; for (let k = -H; k < W + H; k += 16) d += `M${k} ${H}L${k + H} 0`; s = `<path d="${d}" ${line(5)}/>`; break; }
    case 'rings': { for (let r = 26; r < W + H; r += 26) s += `<circle cx="${W * 0.9}" cy="${H * 1.05}" r="${r}" ${line(1.1)}/>`; break; }
    case 'chevrons': {
      const hh = 18;
      let d = '';
      for (let y = 0; y < H + hh * 2; y += hh * 1.6) {
        d += `M${-hh} ${y}`;
        let up = false;
        for (let x = -hh; x < W + hh * 2; x += hh * 1.6) { d += `L${f(x + hh * 0.8)} ${up ? y : y + hh}`; up = !up; }
      }
      s = `<path d="${d}" ${line(2)}/>`;
      break;
    }
    case 'rays': {
      const cx = W / 2, cy = H * 1.15, reach = W + H;
      for (let i = 0; i < 28; i += 2) {
        const a = Math.PI + (i / 27) * Math.PI;
        s += `<path d="M${cx} ${cy}L${f(cx + reach * Math.cos(a - 0.03))} ${f(cy + reach * Math.sin(a - 0.03))}L${f(cx + reach * Math.cos(a + 0.03))} ${f(cy + reach * Math.sin(a + 0.03))}Z" ${fill}/>`;
      }
      break;
    }
    case 'scales': {
      const r = 20;
      let row = 0, d = '';
      for (let y = 0; y < H + r * 2; y += r * 0.9) { for (let x = (row % 2 ? r : 0) - r * 2; x < W + r * 2; x += r * 2) d += `M${x + r} ${y}A${r} ${r} 0 0 1 ${x - r} ${y}`; row++; }
      s = `<path d="${d}" ${line(1.1)}/>`;
      break;
    }
    case 'triangles': {
      const sz = 44, hgt = sz * Math.sqrt(3) / 2;
      let row = 0, d = '', dark = '';
      for (let y = 0; y < H + hgt; y += hgt) {
        for (let x = -sz; x < W + sz; x += sz) {
          const o = row % 2 ? sz / 2 : 0, t = `M${f(x + o)} ${f(y + hgt)}L${f(x + o + sz / 2)} ${f(y)}L${f(x + o + sz)} ${f(y + hgt)}Z`;
          d += t;
          if ((Math.floor(x / sz) + row) % 3 === 0) dark += t;
        }
        row++;
      }
      s = `<path d="${d}" ${line(1.1)}/><path d="${dark}" ${fill}/>`;
      break;
    }
    case 'contours': {
      for (let k = 1; k < 16; k++) {
        let d = '';
        for (let i = 0; i <= 120; i++) {
          const a = i / 120 * Math.PI * 2, wob = 1 + 0.12 * Math.sin(a * 3 + k * 0.5) + 0.06 * Math.sin(a * 5 - k);
          d += `${i ? 'L' : 'M'}${f(W * 0.78 + Math.cos(a) * k * 22 * wob * 1.3)} ${f(H * 0.3 + Math.sin(a) * k * 22 * wob)}`;
        }
        s += `<path d="${d}Z" ${line(1.1)}/>`;
      }
      break;
    }
    case 'lines': {
      let d = '';
      for (let y = 38; y < H; y += 30) d += `M0 ${y}H${W}`;
      s = `<path d="${d}" ${line(1.1)}/><path d="M44 0V${H}" fill="none" stroke="#C0392B" stroke-opacity="0.28" stroke-width="1.2"/>`;
      break;
    }
  }
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" preserveAspectRatio="xMidYMid slice"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">`
    + `<stop offset="0" stop-color="${b.from}"/><stop offset="1" stop-color="${b.to}"/></linearGradient></defs><rect width="${W}" height="${H}" fill="url(#g)"/>${s}</svg>`;
}
const backgroundCss = b => `background:url("data:image/svg+xml,${encodeURIComponent(backgroundSvg(b))}") center/cover no-repeat,${b.from};color:${b.text}`;
/** The words of a post set on a background, larger the shorter they are. */
function backgroundBox(b, text, min = 240) {
  return h('div', {class: 'bgpost', style: backgroundCss(b) + `;min-height:${min}px`}, h('div', {style: `font-size:${backgroundTextSize(text)}px`}, text));
}

/** A window that stays open over the console, with a close button; it is the shape the profile, a post and the composer share. */
function openSheet(title, {wide = true, onClose = null} = {}) {
  const body = h('div', {class: 'sbody'});
  const ctl = {body, close() { document.removeEventListener('keydown', onKey); m.remove(); if (onClose) onClose(); }};
  const m = h('div', {class: 'modal', onclick: ev => { if (ev.target === m) ctl.close(); }},
    h('div', {class: 'sheet' + (wide ? ' wide' : '')},
      h('div', {class: 'shead'}, h('h3', {}, title), h('button', {class: 'btn alt tiny', type: 'button', onclick: () => ctl.close()}, 'Close')), body));
  function onKey(e) { if (e.key === 'Escape' && [...document.querySelectorAll('.modal')].pop() === m) ctl.close(); }
  document.addEventListener('keydown', onKey);
  document.body.append(m);
  return ctl;
}

function timeAgo(t) {
  const s = (Date.now() - new Date(t).getTime()) / 1000;
  if (!(s >= 0)) return '';
  if (s < 60) return 'just now';
  if (s < 3600) return Math.floor(s / 60) + ' min ago';
  if (s < 86400) return Math.floor(s / 3600) + ' h ago';
  if (s < 604800) return Math.floor(s / 86400) + ' d ago';
  return new Date(t).toLocaleDateString();
}
/** Replaces what is inside an element, leaving out anything that is null. */
const put = (el, ...kids) => el.replaceChildren(...kids.flat().filter(k => k != null && k !== false));
const mediaSrc = id => url('social', '/api/v1/media/' + id);

async function reportThis(type, id) {
  const v = await dialog('Report', {text: 'The moderators will look at it.', ok: 'Send report', fields: [{name: 'reason', label: 'What is wrong with it?', type: 'textarea'}]});
  if (!v || !v.reason.trim()) return;
  await api('social', 'POST', '/api/v1/reports', {targetType: type, targetId: String(id), reason: v.reason.trim()});
  toast('Thank you. The moderators will look at it.');
}

/** Uploads one picture or video for a post or comment. */
async function uploadMedia(file) {
  const big = file.type.startsWith('video/') ? 60 : 5;
  if (file.size > big * 1024 * 1024) throw new Error(`That ${big === 60 ? 'video' : 'picture'} is bigger than ${big} MB`);
  const fd = new FormData();
  fd.append('file', file);
  const r = await api('social', 'POST', '/api/v1/media', fd);
  return {id: r.id, type: r.type || file.type};
}
const kindOfType = t => String(t || '').startsWith('video/') ? 'video' : t === 'image/gif' ? 'gif' : 'image';

function mediaGrid(items) {
  if (!items.length) return null;
  return h('div', {class: 'pmedia n' + Math.min(items.length, 4)}, items.map(a => {
    const kind = a.kind || kindOfType(a.type);
    if (kind === 'video') return h('video', {src: mediaSrc(a.id), controls: true, preload: 'metadata'});
    const img = h('img', {src: mediaSrc(a.id), alt: '', loading: 'lazy'});
    img.addEventListener('click', () => window.open(mediaSrc(a.id), '_blank', 'noopener'));
    return kind === 'gif' ? h('span', {class: 'gifwrap'}, img, h('span', {class: 'gifmark'}, 'GIF')) : img;
  }));
}

/** What a post says: its words, on a background if it has one, then its pictures or video. */
function postBody(p, {detail = false} = {}) {
  const bg = backgroundFor(p.background);
  const kids = [];
  if (bg) kids.push(backgroundBox(bg, p.text || ''));
  else if (p.text) {
    const t = h('p', {class: 'text ptext'}, p.text);
    if (!detail && p.text.length > 320) {
      t.classList.add('clamp');
      kids.push(t, h('button', {class: 'link', type: 'button', onclick: ev => { t.classList.remove('clamp'); ev.target.remove(); }}, 'See more'));
    } else kids.push(t);
  }
  const m = mediaGrid(p.attachments || (p.media || []).map(id => ({id, type: 'image/jpeg'})));
  if (m) kids.push(m);
  return kids;
}

/** One post as the feed, a profile and the saved list show it. A plain repost shows the post it shares, with the one who reposted named above it. */
function postCard(post, {onRemoved = () => {}, onPosted = () => {}, detail = false} = {}) {
  const root = h('div', {class: 'card post'});
  const isRepost = () => post.kind === 'REPOST';
  const shown = () => isRepost() ? (post.original || (post.original = {deleted: true})) : post;
  const me = () => store.user.id;
  const merge = res => { Object.assign(shown(), res); draw(); };
  const open = () => { if (!detail) openPost(shown(), {onRemoved: () => onRemoved(post), onChange: draw}); };
  const who = (p, small) => h('div', {class: 'pwho'},
    h('button', {class: 'plink', type: 'button', onclick: () => attempt(() => openProfile(p.authorId))}, avatarEl({name: p.authorName, authorAvatar: p.authorAvatar}, small ? 28 : 40)),
    h('div', {},
      h('button', {class: 'plink name', type: 'button', onclick: () => attempt(() => openProfile(p.authorId))}, p.authorName || 'Someone'),
      h('div', {class: 'muted'}, timeAgo(p.createdAt) + (p.editedAt ? ' (edited)' : ''))));

  const act = (text, fn, on = false) => h('button', {class: 'pact' + (on ? ' on' : ''), type: 'button', onclick: () => attempt(fn)}, text);

  function draw() {
    const s = shown();
    if (isRepost() && s.deleted) {
      root.replaceChildren(h('div', {class: 'muted'}, 'The post you shared was removed by its author.'),
        h('div', {class: 'row'}, btn('Undo this repost', remove, 'alt tiny')));
      return;
    }
    const mineShown = s.authorId === me(), minePost = post.authorId === me();
    const items = [
      mineShown && !isRepost() ? {text: 'Edit', fn: edit} : null,
      minePost ? {text: isRepost() ? 'Undo repost' : 'Delete', fn: remove, danger: true} : null,
      !mineShown ? {text: 'Follow', fn: async () => { await api('social', 'PUT', `/api/v1/follows/${s.authorId}`); toast('Following'); }} : null,
      !mineShown ? {text: 'Report', fn: () => reportThis('POST', s.id)} : null,
      !minePost && store.user.role && /ADMIN|MODERATOR/.test(store.user.role) ? {text: 'Remove as moderator', fn: async () => { await api('social', 'DELETE', `/api/v1/admin/posts/${s.id}`); onRemoved(post); }, danger: true} : null,
    ].filter(Boolean);
    const reactions = Object.entries(s.reactions || {}).sort((a, b) => b[1] - a[1]);
    const total = Number(s.likes) || 0, comments = Number(s.comments) || 0, shares = (Number(s.reposts) || 0) + (Number(s.quotes) || 0);
    const summary = total || comments || shares ? h('div', {class: 'psummary'},
      h('span', {}, ...reactions.slice(0, 3).map(([t]) => h('i', {class: 'dot', style: `background:${reactionColor(t)}`, title: reactionName(t)})), total ? ' ' + total : ''),
      h('button', {class: 'plink muted', type: 'button', onclick: open}, [comments ? `${comments} ${comments === 1 ? 'comment' : 'comments'}` : '', shares ? `${shares} ${shares === 1 ? 'repost' : 'reposts'}` : ''].filter(Boolean).join('   '))) : null;
    const my = s.myReaction;
    const bar = h('div', {class: 'pbar'},
      act(my ? reactionName(my) : 'Like', async () => {
        merge(my ? await api('social', 'DELETE', `/api/v1/posts/${s.id}/like`) : await api('social', 'PUT', `/api/v1/posts/${s.id}/reaction/LIKE`));
      }, !!my),
      menu('React', REACTIONS.map(([t, label]) => ({text: label + (my === t ? '  (yours)' : ''), fn: async () => merge(await api('social', 'PUT', `/api/v1/posts/${s.id}/reaction/${t}`))})), 'pact'),
      detail ? null : act('Comment', async () => open()),
      menu(s.repostedByMe ? 'Reposted' : 'Share', [
        {text: s.repostedByMe ? 'Undo repost' : 'Repost as it is', fn: async () => {
          if (s.repostedByMe) await api('social', 'DELETE', `/api/v1/posts/${s.id}/repost`); else await api('social', 'POST', `/api/v1/posts/${s.id}/repost`);
          merge(await api('social', 'GET', `/api/v1/posts/${s.id}`));
          toast(s.repostedByMe ? 'Reposted' : 'Repost removed');
          onPosted();
        }},
        {text: 'Quote with your own words', fn: async () => { const made = await openComposer({quote: s}); if (made) { merge(await api('social', 'GET', `/api/v1/posts/${s.id}`)); toast('Posted'); onPosted(); } }},
      ], 'pact' + (s.repostedByMe ? ' on' : '')),
      act(s.bookmarked ? 'Saved' : 'Save', async () => {
        const was = s.bookmarked;
        merge(was ? await api('social', 'DELETE', `/api/v1/posts/${s.id}/bookmark`) : await api('social', 'PUT', `/api/v1/posts/${s.id}/bookmark`));
        toast(was ? 'Removed from saved' : 'Saved');
      }, !!s.bookmarked));
    put(root,
      isRepost() ? h('div', {class: 'muted prepost'}, (post.authorId === me() ? 'You' : post.authorName || 'Someone') + ' reposted') : null,
      h('div', {class: 'phead2'}, who(s), items.length ? menu('More', items, 'alt tiny') : null),
      h('div', {class: 'pcontent' + (detail ? '' : ' tap'), onclick: ev => { if (!ev.target.closest('a,button,video,img')) open(); }}, postBody(s, {detail}), s.kind === 'QUOTE' ? embedded(s.original) : null),
      summary, bar);
  }
  async function edit() {
    const bg = !!post.background;
    const v = await dialog('Edit post', {ok: 'Save', fields: [{name: 'text', label: bg ? `Words (up to ${MOST_ON_BACKGROUND} characters)` : 'Words', type: 'textarea', value: post.text || ''}]});
    if (!v) return;
    const text = v.text.trim();
    if (!text) throw new Error('Write something first');
    if (bg && [...text].length > MOST_ON_BACKGROUND) throw new Error(`A post with a background can have up to ${MOST_ON_BACKGROUND} characters`);
    Object.assign(post, await api('social', 'PUT', `/api/v1/posts/${post.id}`, {text}));
    draw();
  }
  async function remove() {
    const rep = isRepost();
    if (!await sure(rep ? 'Undo this repost' : 'Delete this post', rep ? 'It will no longer show on your page.' : 'Its reactions and comments go with it. Posts that quote it stay, and say it was removed.', rep ? 'Undo' : 'Delete')) return;
    await api('social', 'DELETE', `/api/v1/posts/${post.id}`);
    onRemoved(post);
  }
  draw();
  return root;
}
/** A shared post shown inside a quote. */
function embedded(o) {
  if (!o || o.deleted) return h('div', {class: 'embed muted'}, 'This post was removed by its author.');
  return h('div', {class: 'embed'}, h('div', {class: 'pwho'}, avatarEl({name: o.authorName, authorAvatar: o.authorAvatar}, 24), h('b', {}, o.authorName || 'Someone'), h('span', {class: 'muted'}, timeAgo(o.createdAt))), postBody(o, {detail: false}));
}

/** One post opened in its own window, with every comment under it. */
function openPost(p, {onRemoved = () => {}, onChange = () => {}} = {}) {
  const ctl = openSheet('Post', {onClose: onChange});
  const card = postCard(p, {detail: true, onRemoved: x => { ctl.close(); onRemoved(x); }});
  ctl.body.append(card, h('h3', {class: 'sub'}, 'Comments'), commentsSection(p.id, p.authorId));
  return ctl;
}

function commentsSection(postId, postAuthorId) {
  const root = h('div', {class: 'comments'});
  const state = {sort: 'top', page: 0, rows: [], more: false, open: new Set(), replies: {}, replyTo: null, media: null};
  const meId = store.user.id;
  const load = async (reset = true) => {
    if (reset) { state.page = 0; state.rows = []; }
    const got = await api('social', 'GET', `/api/v1/posts/${postId}/comments?sort=${state.sort}&page=${state.page}`);
    state.rows = reset ? got : state.rows.concat(got);
    state.more = got.length >= 20;
    for (const id of state.open) state.replies[id] = await api('social', 'GET', `/api/v1/comments/${id}/replies`);
    draw();
  };
  const row = (c, nested) => {
    const mine = c.authorId === meId;
    const items = [
      mine ? {text: 'Edit', fn: async () => {
        const v = await dialog('Edit comment', {ok: 'Save', fields: [{name: 'text', label: 'Comment', type: 'textarea', value: c.text || ''}]});
        if (v && v.text.trim()) { await api('social', 'PUT', `/api/v1/comments/${c.id}`, {text: v.text.trim()}); await load(); }
      }} : null,
      mine || postAuthorId === meId ? {text: 'Delete', danger: true, fn: async () => { if (await sure('Delete this comment', 'It will be removed for everyone.', 'Delete')) { await api('social', 'DELETE', `/api/v1/posts/${postId}/comments/${c.id}`); await load(); } }} : null,
      !mine ? {text: 'Report', fn: () => reportThis('COMMENT', c.id)} : null,
    ].filter(Boolean);
    const rootId = c.rootId || c.id;
    return h('div', {class: 'comment' + (nested ? ' nested' : '')},
      h('button', {class: 'plink', type: 'button', onclick: () => attempt(() => openProfile(c.authorId))}, avatarEl({name: c.authorName, authorAvatar: c.authorAvatar}, nested ? 26 : 32)),
      h('div', {class: 'cbody'},
        h('div', {class: 'cbubble'},
          h('div', {class: 'chead'}, h('b', {}, c.authorName || 'Someone'), c.authorId === postAuthorId ? h('span', {class: 'pill role'}, 'Author') : null, h('span', {class: 'muted'}, timeAgo(c.createdAt) + (c.editedAt ? ' (edited)' : ''))),
          c.replyToName && nested ? h('div', {class: 'muted'}, 'Replying to ' + c.replyToName) : null,
          c.text ? h('p', {class: 'text'}, c.text) : null,
          mediaGrid(c.attachments || [])),
        h('div', {class: 'cacts'},
          h('button', {class: 'link' + (c.liked ? ' on' : ''), type: 'button', onclick: () => attempt(async () => {
            await api('social', c.liked ? 'DELETE' : 'PUT', `/api/v1/comments/${c.id}/like`); await load(); })}, `${c.liked ? 'Liked' : 'Like'}${c.likes ? ' ' + c.likes : ''}`),
          h('button', {class: 'link', type: 'button', onclick: () => { state.replyTo = {id: c.id, name: c.authorName, root: rootId}; draw(); }}, 'Reply'),
          items.length ? menu('More', items, 'alt tiny') : null),
        !nested && c.replies > 0 ? h('div', {}, h('button', {class: 'link', type: 'button', onclick: () => attempt(async () => {
          if (state.open.has(c.id)) state.open.delete(c.id); else { state.open.add(c.id); state.replies[c.id] = await api('social', 'GET', `/api/v1/comments/${c.id}/replies`); }
          draw();
        })}, state.open.has(c.id) ? 'Hide replies' : `View ${c.replies} ${c.replies === 1 ? 'reply' : 'replies'}`)) : null,
        !nested && state.open.has(c.id) ? h('div', {class: 'replies'}, (state.replies[c.id] || []).map(r => row(r, true))) : null));
  };
  const input = h('textarea', {rows: 2, placeholder: 'Write a comment', maxlength: 4000});
  const attached = h('div', {class: 'row'});
  const picker = h('button', {class: 'btn alt tiny', type: 'button', onclick: () => attempt(async () => {
    const f = await pickFile('image/*'); if (!f) return;
    state.media = await uploadMedia(f); drawAttached();
  })}, 'Add picture');
  const drawAttached = () => attached.replaceChildren(...(state.media ? [h('span', {class: 'pill'}, 'Picture attached'), btn('Remove', () => { state.media = null; drawAttached(); }, 'alt tiny')] : []));
  const send = btn('Comment', async () => {
    const text = input.value.trim();
    if (!text && !state.media) throw new Error('Write a comment first');
    const body = {text};
    if (state.replyTo) body.parentId = state.replyTo.id;
    if (state.media) body.media = state.media.id;
    await api('social', 'POST', `/api/v1/posts/${postId}/comments`, body);
    if (state.replyTo) state.open.add(state.replyTo.root);
    input.value = ''; state.media = null; state.replyTo = null;
    await load();
  });
  const sort = h('select', {onchange: ev => { state.sort = ev.target.value; attempt(load); }},
    [['top', 'Top comments'], ['new', 'Newest first'], ['old', 'Oldest first']].map(([v, t]) => h('option', {value: v}, t)));
  function draw() {
    put(root,
      h('div', {class: 'row sortbar'}, sort),
      state.rows.length ? state.rows.map(c => row(c, false)) : h('div', {class: 'muted'}, 'No comments yet. Start the conversation.'),
      state.more ? h('div', {class: 'row'}, btn('More comments', async () => { state.page++; await load(false); }, 'alt')) : null,
      h('div', {class: 'composer-line'},
        state.replyTo ? h('div', {class: 'muted'}, 'Replying to ' + state.replyTo.name + ' ', h('button', {class: 'link', type: 'button', onclick: () => { state.replyTo = null; draw(); }}, 'Cancel')) : null,
        input, attached, h('div', {class: 'row'}, send, picker)));
  }
  attempt(load);
  return root;
}

/** Writing a post: words, pictures or one video, or a background for words alone; or a quote of someone else's post. */
async function openComposer({quote = null} = {}) {
  return new Promise(resolve => {
    const state = {files: [], background: null, busy: false};
    let made = null;
    const ctl = openSheet(quote ? 'Quote post' : 'Create post', {onClose: () => resolve(made)});
    const text = h('textarea', {rows: 5, placeholder: quote ? 'Add your own words' : 'What are you working on?', maxlength: 10000, oninput: () => redraw()});
    const stage = h('div', {class: 'cstage'});
    const swatches = h('div', {class: 'swatches'});
    const previews = h('div', {class: 'previews'});
    const counter = h('div', {class: 'muted'});
    const pickMedia = (accept, one) => btn(one ? 'Add video' : 'Add pictures', async () => {
      const f = await pickFile(accept); if (!f) return;
      if (f.type.startsWith('video/') && state.files.length) throw new Error('A post can have one video, or pictures, but not both');
      if (!f.type.startsWith('video/') && state.files.some(x => x.type.startsWith('video/'))) throw new Error('A post can have one video, or pictures, but not both');
      if (!f.type.startsWith('video/') && state.files.length >= 4) throw new Error('A post can have up to 4 pictures');
      state.busy = true; redraw();
      try { state.files.push(await uploadMedia(f)); state.background = null; } finally { state.busy = false; redraw(); }
    }, 'alt');
    const post = btn('Post', async () => {
      const words = text.value.trim();
      if (!words && !state.files.length && !quote) throw new Error('Write something, or add a picture or a video');
      if (state.background && !words) throw new Error('Write something to put on the background');
      if (state.background && [...words].length > MOST_ON_BACKGROUND) throw new Error(`A post with a background can have up to ${MOST_ON_BACKGROUND} characters`);
      made = await api('social', 'POST', '/api/v1/posts', {text: words, media: state.files.map(f => f.id), ...(state.background ? {background: state.background} : {}), ...(quote ? {repostOf: quote.id} : {})}, {'Idempotency-Key': uid()});
      ctl.close();
    });
    function redraw() {
      const bg = backgroundFor(state.background);
      stage.replaceChildren();
      if (bg) {
        text.className = 'onbg';
        text.style.cssText = `color:${bg.text};font-size:${backgroundTextSize(text.value)}px`;
        stage.append(h('div', {class: 'bgpost edit', style: backgroundCss(bg) + ';min-height:280px'}, text));
      } else { text.className = ''; text.style.cssText = ''; stage.append(text); }
      const canBg = !state.files.length && !quote;
      swatches.replaceChildren(...(canBg ? [h('button', {class: 'swatch none' + (!bg ? ' on' : ''), type: 'button', title: 'No background', onclick: () => { state.background = null; redraw(); }}, 'None'),
        ...POST_BACKGROUNDS.map(b => h('button', {class: 'swatch' + (state.background === b.id ? ' on' : ''), type: 'button', title: b.label, style: backgroundCss(b), onclick: () => { state.background = b.id; redraw(); }}))] : []));
      previews.replaceChildren(...state.files.map((f, i) => h('div', {class: 'preview'},
        kindOfType(f.type) === 'video' ? h('video', {src: mediaSrc(f.id), muted: true}) : h('img', {src: mediaSrc(f.id), alt: ''}),
        h('button', {class: 'btn alt tiny', type: 'button', onclick: () => { state.files.splice(i, 1); redraw(); }}, 'Remove'))));
      counter.textContent = bg ? `${[...text.value].length} of ${MOST_ON_BACKGROUND} characters` : state.busy ? 'Uploading' : '';
      post.disabled = state.busy;
    }
    ctl.body.append(...[stage, counter, swatches, previews, quote ? h('div', {}, h('div', {class: 'muted'}, 'You are quoting'), embedded(quote)) : null,
      h('div', {class: 'row'}, ...[post, quote ? null : pickMedia('image/*', false), quote ? null : pickMedia('video/*', true)].filter(Boolean))].filter(Boolean));
    redraw();
    text.focus();
  });
}

/** The feed as the app has it: Everyone, Following and Saved, a search that filters what is loaded, a prompt to post, and Load more. */
async function feedPage({authorId = null} = {}) {
  const st = {scope: 'all', page: 0, rows: [], more: false, loading: false, query: '', problem: null};
  const root = h('div', {class: 'feed'});
  const list = h('div', {class: 'plist'});
  const tabs = h('div', {class: 'pilltabs', role: 'tablist'});
  const status = h('div', {});
  const loadBtn = btn('Load more', () => load(false), 'alt');
  const hay = p => ((p.text || '') + ' ' + (p.authorName || '') + ' ' + ((p.original && p.original.text) || '') + ' ' + ((p.original && p.original.authorName) || '')).toLowerCase();
  const draw = () => {
    const q = st.query.trim().toLowerCase();
    const shownRows = q ? st.rows.filter(p => hay(p).includes(q)) : st.rows;
    list.replaceChildren(...shownRows.map(p => postCard(p, {onRemoved: x => { st.rows = st.rows.filter(r => r !== x); draw(); }, onPosted: () => load(true)})));
    const empty_ = {all: 'No posts yet. Share your work.', following: 'Nobody you follow has posted yet. Follow people from the People tab.', saved: 'Nothing saved yet. Use Save on a post to keep it here.'}[st.scope];
    status.replaceChildren(...[
      st.problem ? empty(st.problem) : null,
      !st.problem && !st.loading && !st.rows.length ? empty(authorId ? 'No posts yet.' : empty_) : null,
      !st.problem && q && st.rows.length && !shownRows.length ? empty(`No post you have loaded matches "${st.query}". Load more to search further.`) : null,
      st.loading ? h('div', {class: 'muted'}, 'Loading') : null].filter(Boolean));
    loadBtn.hidden = !st.more || st.loading;
    tabs.replaceChildren(...(authorId ? [] : [['all', 'Everyone'], ['following', 'Following'], ['saved', 'Saved']].map(([k, t]) =>
      h('button', {type: 'button', role: 'tab', class: st.scope === k ? 'on' : '', onclick: () => { if (st.scope !== k) { st.scope = k; load(true); } }}, t))));
  };
  async function load(reset) {
    if (st.loading) return;
    st.loading = true; st.problem = null;
    if (reset) { st.page = 0; st.rows = []; }
    draw();
    try {
      const path = authorId ? `/api/v1/users/${authorId}/posts?page=${st.page}` : st.scope === 'saved' ? `/api/v1/bookmarks?page=${st.page}` : `/api/v1/feed?page=${st.page}&scope=${st.scope}`;
      const got = await api('social', 'GET', path);
      st.rows = reset ? got : st.rows.concat(got);
      st.more = got.length >= 20;
      st.page++;
    } catch (e) { st.problem = e.message; }
    st.loading = false;
    draw();
  }
  const prompt = authorId || false ? null : h('button', {class: 'prompt', type: 'button', onclick: () => attempt(async () => { if (await openComposer()) load(true); })},
    avatarEl({name: store.user.name, profilePictureUrl: store.user.profilePictureUrl}, 36), h('span', {}, 'What are you working on?'));
  const search = searchBox('Search posts and people', v => { st.query = v; draw(); });
  root.append(...[tabs, search, prompt, status, list, h('div', {class: 'row center'}, loadBtn)].filter(Boolean));
  await load(true);
  return [root];
}

/* People as the app has them: everyone on a list that filters as you type, Following and Followers, follow buttons, and a profile that opens in its own window. */

const starsText = n => '\u2605'.repeat(n) + '\u2606'.repeat(5 - n);
const personLine = (p, q) => {
  const bits = [p.headline, p.username ? '@' + p.username : '', p.email].filter(Boolean);
  const s = (q || '').toLowerCase();
  return (s && bits.find(x => String(x).toLowerCase().includes(s))) || bits[0] || '';
};

/** The People screen: Discover, Following and Followers, one search that filters the list and also looks everyone up once two letters are typed. */
async function peoplePage() {
  const st = {tab: 'discover', query: '', following: new Set(), followers: new Set(), known: {}, suggested: [], more: false, found: [], searching: false, problem: null, loading: true, ticket: 0};
  const root = h('div', {class: 'people'});
  const tabs = h('div', {class: 'pilltabs', role: 'tablist'});
  const list = h('div', {class: 'rows'});
  const status = h('div', {});
  const moreBtn = btn('Load more', () => loadMore(), 'alt');
  const me = store.user.id;
  const PAGE = 40;

  async function hydrate(ids) {
    const todo = [...new Set(ids)].filter(id => !st.known[id]);
    for (let i = 0; i < todo.length && i < 240; i += PAGE) {
      const batch = todo.slice(i, i + PAGE);
      try { for (const p of await api('social', 'GET', '/api/v1/people/cards?ids=' + batch.map(encodeURIComponent).join(','))) st.known[p.id] = p; } catch {}
      for (const id of batch) st.known[id] ??= {id, name: 'Member'};
      draw();
    }
  }
  async function load() {
    st.loading = true; st.problem = null; draw();
    try {
      const [a, b] = await Promise.all([api('social', 'GET', '/api/v1/follows/me/following'), api('social', 'GET', '/api/v1/follows/me/followers')]);
      st.following = new Set(a.map(String)); st.followers = new Set(b.map(String));
      try {
        st.suggested = await api('social', 'GET', `/api/v1/people/suggested?limit=${PAGE}`);
        st.more = st.suggested.length >= PAGE;
        for (const p of st.suggested) st.known[p.id] = p;
      } catch {}
      st.loading = false; draw();
      await hydrate([...st.following, ...st.followers]);
    } catch (e) { st.problem = e.message; st.loading = false; draw(); }
  }
  async function loadMore() {
    const got = await api('social', 'GET', `/api/v1/people/suggested?limit=${PAGE}&offset=${st.suggested.length}`);
    const have = new Set(st.suggested.map(p => p.id));
    for (const p of got) if (!have.has(p.id)) { st.suggested.push(p); st.known[p.id] = p; }
    st.more = got.length >= PAGE;
    draw();
  }
  async function toggle(id) {
    if (st.following.has(id)) { await api('social', 'DELETE', `/api/v1/follows/${id}`); st.following.delete(id); }
    else { await api('social', 'PUT', `/api/v1/follows/${id}`); st.following.add(id); }
    draw();
  }
  const typed = v => {
    const t = v.trim();
    st.query = t; st.found = [];
    const mine = ++st.ticket;
    if (t.length < 2) { st.searching = false; draw(); return; }
    st.searching = true; draw();
    api('auth', 'GET', '/api/v1/directory/search?query=' + encodeURIComponent(t)).then(rows => {
      if (mine !== st.ticket) return;
      st.found = rows.filter(r => r.id !== me).map(r => ({id: r.id, name: r.name || r.displayName || r.username || 'Member', headline: personLine(r, t), avatarUrl: r.profilePictureUrl}));
      st.searching = false; draw();
    }).catch(e => { if (mine === st.ticket) { st.searching = false; draw(); toast(e.message); } });
  };
  const relation = id => st.following.has(id) && st.followers.has(id) ? 'Friends' : st.followers.has(id) ? 'Follows you' : '';
  const row = p => {
    const id = String(p.id), rel = relation(id), on = st.following.has(id);
    return item({avatar: {name: p.name || 'Member', profilePictureUrl: p.avatarUrl}, title: p.name || 'Member',
      sub: [rel, p.headline].filter(Boolean).join(', '),
      onclick: () => attempt(() => openProfile(id, {after: () => load()})),
      trailing: btn(on ? 'Following' : st.followers.has(id) ? 'Follow back' : 'Follow', async () => { await toggle(id); }, on ? 'alt' : '')});
  };
  const matches = p => {
    const s = st.query.toLowerCase();
    return !s || [p.name, p.headline, p.username, p.place].some(x => String(x || '').toLowerCase().includes(s));
  };
  function draw() {
    const counts = {discover: 'Discover', following: `Following ${st.following.size}`, followers: `Followers ${st.followers.size}`};
    tabs.replaceChildren(...Object.entries(counts).map(([k, t]) => h('button', {type: 'button', role: 'tab', class: st.tab === k ? 'on' : '', onclick: () => { st.tab = k; draw(); }}, t)));
    const base = st.tab === 'discover' ? st.suggested : [...(st.tab === 'following' ? st.following : st.followers)].filter(id => id !== me).map(id => st.known[id] || {id, name: 'Loading'});
    const local = base.filter(matches);
    const seen = new Set(local.map(p => String(p.id)));
    const others = st.found.filter(p => !seen.has(String(p.id)));
    const kids = [];
    if (local.length) kids.push(...local.map(row));
    if (st.query.length >= 2 && others.length) kids.push(h('h3', {class: 'sub'}, local.length ? 'More people' : 'People'), ...others.map(row));
    list.replaceChildren(...kids);
    status.replaceChildren(...[
      st.problem ? empty(st.problem) : null,
      st.loading ? h('div', {class: 'muted'}, 'Loading') : null,
      !st.loading && !st.problem && !kids.length && !st.searching ? empty(st.query
        ? `Nobody matches "${st.query}".`
        : st.tab === 'following' ? 'You are not following anyone yet. Find people on Discover.' : st.tab === 'followers' ? 'Nobody follows you yet. Share what you are working on.' : 'Nobody to show yet.') : null,
      st.searching ? h('div', {class: 'muted'}, 'Searching everyone') : null].filter(Boolean));
    moreBtn.hidden = !(st.tab === 'discover' && st.more && !st.query);
  }
  root.append(tabs, searchBox('Search people by name, username or email', typed), status, list, h('div', {class: 'row center'}, moreBtn));
  load();
  return [root];
}

/** A person, in a window: their picture and cover, what they wrote about themselves, their posts and reviews, and what you can do. For your own profile it is the profile screen itself. For staff it adds the account and the buttons that change it. */
async function openProfile(id, {admin = null, after = () => {}} = {}) {
  if (id === store.user.id) {
    const ctl = openSheet('Profile', {onClose: after});
    const reload = async () => ctl.body.replaceChildren(...await profilePage({onDone: reload, leave: () => ctl.close()}));
    await reload();
    return ctl;
  }
  const ctl = openSheet('Profile', {onClose: after});
  const load = async () => {
    const [social, fl, fr] = await Promise.all([api('social', 'GET', `/api/v1/profiles/${id}`).catch(() => null),
      api('social', 'GET', '/api/v1/follows/me/following').catch(() => []), api('social', 'GET', '/api/v1/follows/me/followers').catch(() => [])]);
    let reviews = [];
    try { reviews = await api('social', 'GET', `/api/v1/reviews/${id}`); } catch {}
    let account = null;
    if (admin !== false && /^(ADMIN|COMPLIANCE|FINANCE|MODERATOR)$/.test(store.user.role || '')) {
      try { account = await api('auth', 'GET', `/api/v1/admin/users/${id}`); } catch {}
    }
    return {social, reviews, account, following: fl.map(String).includes(id), followsYou: fr.map(String).includes(id)};
  };
  const state = {tab: 'posts'};
  async function render() {
    const d = await load();
    const p = d.social?.profile || {};
    const name = d.account?.name || d.social?.name || 'Member';
    const username = d.account?.username || d.social?.username;
    const ratings = d.reviews.map(r => Number(r.stars) || 0);
    const average = ratings.length ? ratings.reduce((a, b) => a + b, 0) / ratings.length : null;
    const cover = h('div', {class: 'cover'});
    if (p.coverUrl) cover.style.backgroundImage = 'url("' + mediaUrl(p.coverUrl).replace(/"/g, '%22') + '")';
    const stat = (label, n) => h('div', {class: 'stat'}, h('b', {}, String(n ?? 0)), h('span', {}, label));
    const refresh2 = async () => { await render(); };
    const follow = btn(d.following ? 'Following' : d.followsYou ? 'Follow back' : 'Follow', async () => {
      await api('social', d.following ? 'DELETE' : 'PUT', `/api/v1/follows/${id}`); await refresh2(); }, d.following ? 'alt' : '');
    const review = btn(d.reviews.some(r => r.authorId === store.user.id) ? 'Edit your review' : 'Leave a review', async () => {
      const mine = d.reviews.find(r => r.authorId === store.user.id);
      const v = await dialog('Review ' + name, {text: 'Say how it was to work with them.', ok: 'Save review', fields: [
        {name: 'stars', label: 'Stars', options: ['5', '4', '3', '2', '1'], value: String(mine?.stars || 5)}, {name: 'text', label: 'What happened', type: 'textarea', value: mine?.text || ''}]});
      if (!v) return;
      await api('social', 'POST', `/api/v1/reviews/${id}`, {stars: Number(v.stars), text: v.text.trim()});
      toast('Thank you'); await refresh2();
    }, 'alt');
    const report = btn('Report', () => reportThis('USER', id), 'alt');
    const staffRow = d.account ? [btn('Edit details', async () => { if (await userEdit(d.account) !== false) { toast('Done'); await refresh2(); after(); } }),
      menu('Manage', userActions(d.account, async () => { await refresh2(); after(); }, {view: false}), 'alt')] : [];
    const header = h('div', {class: 'card phead'}, cover, h('div', {class: 'pbody'},
      h('div', {class: 'pavatar plain'}, avatarEl({name, profilePictureUrl: p.avatarUrl}, 104)),
      h('h3', {}, name), h('div', {class: 'muted'}, username ? '@' + username : ''),
      p.headline ? h('p', {class: 'headline'}, p.headline) : null,
      p.bio ? h('p', {class: 'text'}, p.bio) : null,
      p.location ? h('div', {class: 'muted'}, p.location) : null,
      (p.skills || []).length ? h('div', {class: 'skills'}, p.skills.map(s => h('span', {class: 'pill role'}, s))) : null,
      average == null ? null : h('div', {class: 'muted'}, `${starsText(Math.round(average))}  ${average.toFixed(1)} from ${ratings.length} ${ratings.length === 1 ? 'review' : 'reviews'}`),
      h('div', {class: 'stats'}, stat('Posts', d.social?.posts), stat('Followers', d.social?.followers), stat('Following', d.social?.following), stat('Likes', d.social?.likes)),
      d.account ? h('div', {class: 'chips'}, d.account.email ? chip('Email', d.account.email) : null, chip('Role', d.account.role), chip('Status', d.account.status || 'ACTIVE'),
        chip('Identity', d.account.kycStatus || 'NONE'), chip('Sponsor', d.account.sponsorStatus || 'NONE')) : null,
      h('div', {class: 'row'}, follow, review, report, ...staffRow)));
    const tabKeys = [['posts', 'Posts'], ['reviews', `Reviews ${ratings.length}`], ...(d.account ? [['account', 'Account']] : [])];
    const bar = h('div', {class: 'pilltabs', role: 'tablist'});
    const body = h('div', {});
    const drawTab = async () => {
      bar.replaceChildren(...tabKeys.map(([k, t]) => h('button', {type: 'button', role: 'tab', class: state.tab === k ? 'on' : '', onclick: () => { state.tab = k; drawTab(); }}, t)));
      if (state.tab === 'posts') {
        body.replaceChildren(h('div', {class: 'muted'}, 'Loading'));
        try { const nodes = await feedPage({authorId: id}); if (state.tab === 'posts') body.replaceChildren(...nodes); } catch (e) { body.replaceChildren(empty(e.message)); }
      } else if (state.tab === 'reviews') {
        body.replaceChildren(...(d.reviews.length ? d.reviews.map(r => h('div', {class: 'card'},
          h('div', {class: 'pwho'}, avatarEl({name: r.authorName, authorAvatar: r.authorAvatar}, 32), h('div', {}, h('b', {}, r.authorName || 'Someone'), h('div', {class: 'muted'}, starsText(Number(r.stars) || 0) + '  ' + timeAgo(r.createdAt)))),
          r.text ? h('p', {class: 'text'}, r.text) : null)) : [empty('No reviews yet.')]));
      } else {
        const a = d.account;
        const address = [a.address1, a.address2, a.city, a.region, a.postalCode].filter(Boolean).join(', ');
        const st2 = (a.status || 'ACTIVE') + (a.statusReason ? ': ' + a.statusReason : '') + (a.suspendedUntil ? ', until ' + stamp(a.suspendedUntil) : '');
        body.replaceChildren(h('div', {class: 'card'}, h('h3', {}, 'Account'), facts([['First name', a.firstName], ['Middle name', a.middleName], ['Last name', a.lastName], ['Username', a.username ? '@' + a.username : ''],
          ['Email', a.email], ['Phone', a.phone], ['Country', a.country], ['Address', address], ['Date of birth', a.dateOfBirth], ['Role', a.role], ['Status', st2],
          ['Identity', a.kycStatus], ['Sponsor', a.sponsorStatus], ['Account id', a.id]].map(([k, v]) => [k, v || 'Not added yet']))));
      }
    };
    ctl.body.replaceChildren(header, bar, body);
    await drawTab();
  }
  try { await render(); } catch (e) { ctl.close(); throw e; }
  return ctl;
}

/* The API tab: every endpoint of this service, with a sample request you can change and send, and the answer under it. */
const WRITES = /^(POST|PUT|PATCH|DELETE)$/;
const RISKY = /\/(refund|release|credit|debit|reversal|payout|payouts|disburse|purge|erase|erasure)\b/i;
const ACCESS_NOTE = {public: 'No sign-in needed', internal: 'Service to service, needs the internal API key', 'signed in': 'Any signed-in account'};
function endpointCard(svc, e) {
  const inputs = {};
  const own = n => (n === 'userId' || n === 'ownerId') ? (store.user?.id || '') : '';
  const field_ = (key, label, value, hint) => { const i = h('input', {placeholder: hint || '', value: value || ''}); inputs[key] = i; return h('label', {}, label, i); };
  const vars = [...e.p.matchAll(/\{(\w+)\}/g)].map(m => m[1]);
  const fields = [
    ...vars.map(v => field_('v:' + v, 'Path: ' + v, own(v))),
    ...e.q.map(([n, opt, def]) => field_('q:' + n, 'Query: ' + n + (opt ? ' (optional)' : ''), def || '')),
    ...(e.a === 'internal' ? [field_('key', 'Internal API key', '', 'The INTERNAL_API_KEY from the .env files')] : [])];
  const bodyBox = e.b != null ? h('textarea', {style: 'min-height:130px;font:13px/1.5 var(--mono)'}) : null;
  if (bodyBox) bodyBox.value = JSON.stringify(e.b, null, 2).replaceAll('{{userId}}', store.user?.id || '<userId>').replace(/\{\{(\w+)\}\}/g, '<$1>');
  const file = e.f.length ? h('input', {type: 'file'}) : null;
  const out = h('div', {});
  const send = async () => {
    let path = e.p.replace(/\{(\w+)\}/g, (_, v) => encodeURIComponent((inputs['v:' + v].value || '').trim() || v));
    const qs = e.q.map(([n]) => [n, inputs['q:' + n].value.trim()]).filter(([, v]) => v !== '');
    if (qs.length) path += '?' + qs.map(([n, v]) => encodeURIComponent(n) + '=' + encodeURIComponent(v)).join('&');
    if (e.m === 'DELETE' || RISKY.test(e.p)) {
      const ok = await dialog('Send ' + e.m + '?', {text: 'This changes data on the ' + svc + ' service.', pre: e.m + ' ' + path, ok: 'Send'});
      if (!ok) return;
    }
    const headers = inputs.key && inputs.key.value.trim() ? {'X-Internal-Api-Key': inputs.key.value.trim()} : {};
    let body;
    if (file) { body = new FormData(); if (file.files[0]) body.append(e.f[0], file.files[0]); }
    else if (bodyBox && bodyBox.value.trim()) {
      try { body = JSON.parse(bodyBox.value); } catch { throw new Error('The body is not valid JSON'); }
    } else if (WRITES.test(e.m)) body = {};
    out.replaceChildren(h('p', {class: 'muted'}, 'Sending...'));
    const t0 = performance.now();
    const took = () => Math.round(performance.now() - t0) + ' ms';
    try {
      const r = await confirmed(extra => api(svc, e.m, path, body, {...headers, ...extra}));
      out.replaceChildren(h('p', {}, h('span', {class: 'ok'}, 'Done'), ' ', h('span', {class: 'muted'}, took())), h('pre', {class: 'answer'}, r == null ? '(empty answer)' : (typeof r === 'string' ? r : JSON.stringify(r, null, 2)).slice(0, 20000)));
    } catch (err) {
      out.replaceChildren(h('p', {}, h('span', {class: 'bad'}, err.status ? 'Error ' + err.status : 'Not sent'), ' ', h('span', {class: 'muted'}, took())),
        h('pre', {class: 'answer'}, err.body ? JSON.stringify(err.body, null, 2) : err.message));
    }
  };
  const go = h('button', {class: 'btn', type: 'button'}, 'Send');
  go.addEventListener('click', async () => { go.disabled = true; await attempt(send); go.disabled = false; });
  const access = ACCESS_NOTE[e.a] || 'Needs the role: ' + e.a;
  return h('details', {class: 'ep'},
    h('summary', {}, h('span', {class: 'm ' + e.m}, e.m), h('code', {}, e.p), e.a !== 'signed in' ? h('span', {class: 'pill'}, e.a) : null),
    h('div', {class: 'epbody'}, h('p', {class: 'muted'}, (e.d ? e.d + ' ' : '') + access + '.'),
      fields.length ? h('div', {class: 'grid'}, fields) : null,
      file ? h('label', {}, 'File (' + e.f[0] + ')', file) : null,
      bodyBox ? h('label', {}, 'Body (JSON)', bodyBox) : null,
      h('div', {class: 'row'}, go), out));
}
function explorerTab(svc, endpoints) {
  return {title: 'All endpoints', dev: true, sub: `Every endpoint of this service, ${endpoints.length} in all, taken from its controllers. Open one, change the values and send it. The answer shows under the request and in the traffic panel.`,
    render: () => {
      const search = h('input', {type: 'search', placeholder: 'Search by path, method, role or words', 'aria-label': 'Search endpoints'});
      const list = h('div', {});
      const draw = () => {
        const q = search.value.trim().toLowerCase();
        const rows = endpoints.filter(e => !q || `${e.m} ${e.p} ${e.d} ${e.g} ${e.a}`.toLowerCase().includes(q));
        const groups = new Map();
        for (const e of rows) { if (!groups.has(e.g)) groups.set(e.g, []); groups.get(e.g).push(e); }
        list.replaceChildren(...(rows.length
          ? [...groups].map(([g, es]) => h('details', {class: 'card grp', open: q ? '' : null}, h('summary', {}, h('b', {}, g), h('span', {class: 'count'}, String(es.length))), ...es.map(e => endpointCard(svc, e))))
          : [empty('Nothing matches that search.')]));
      };
      search.addEventListener('input', draw);
      draw();
      return [h('div', {class: 'card'}, search), list];
    }};
}

/* The Appearance dialog: light or dark, style, font and text size, the same choices as in the app. Changes apply at once and are kept in this browser. */
function lookMini(st, dark) {
  const p = dark ? st.dark : st.light, bar = (w, hgt, c) => h('i', {style: `display:block;width:${w};height:${hgt}px;border-radius:9px;background:${c}`});
  return h('div', {class: 'mini', style: `background:${p.bg};border-color:${p.line}`},
    h('div', {class: 'mini-top', style: `background:${p.surface};border-color:${p.line}`}, bar('34px', 6, p.text)),
    h('div', {class: 'mini-body'},
      h('div', {class: 'mini-card', style: `background:${p.surface};border:${st.cardBorder ? '1px solid ' + p.line : '0'};border-radius:${Math.round(st.cardRadius / 1.8)}px`},
        h('div', {class: 'mini-row'}, h('i', {style: `width:14px;height:14px;border-radius:50%;background:${p.fill}`}), h('div', {}, bar('40px', 5, p.text), h('span', {style: 'display:block;height:3px'}), bar('26px', 4, p.muted))),
        bar('100%', 5, p.fill), h('span', {style: 'display:block;height:4px'}), bar('62%', 5, p.fill),
        h('span', {style: 'display:block;height:10px'}), bar('58px', 15, p.primary))),
    h('div', {class: 'mini-nav', style: `background:${p.surface};border-color:${p.line}`},
      [true, false, false, false].map(on => h('i', {style: `display:block;width:${st.navPill && on ? 22 : 8}px;height:${st.navPill && on ? 9 : 8}px;border-radius:9px;background:${st.navPill && on ? p.primary + '40' : on ? p.text : p.muted}`}))));
}
function openLook() {
  const L = window.LOOK;
  if (!L) return;
  let m;
  const close = () => m.remove();
  const seg = (items, current, on) => h('div', {class: 'seg', role: 'group'}, items.map(([value, label]) =>
    h('button', {type: 'button', class: String(value) === String(current) ? 'on' : '', 'aria-pressed': String(value) === String(current), onclick: () => { on(value); draw(); }}, label)));
  const heading = (title, note) => h('div', {class: 'look-h'}, h('b', {}, title), h('span', {class: 'muted'}, note));
  const body = h('div', {});
  const draw = () => {
    body.replaceChildren(
      heading('Light or dark', 'Device follows the setting of this computer.'),
      seg([['system', 'Device'], ['light', 'Light'], ['dark', 'Dark']], L.state.mode, v => L.set('mode', v)),
      heading('Style', 'Four ways for the whole console to look and feel. Each has a light and a dark version.'),
      h('div', {class: 'tiles'}, L.STYLES.map(st => h('button', {type: 'button', class: 'tile' + (st.id === L.state.style ? ' on' : ''), 'aria-pressed': String(st.id === L.state.style), onclick: () => { L.set('style', st.id); draw(); }},
        lookMini(st, L.dark()), h('b', {}, st.name), h('span', {class: 'muted'}, st.note)))),
      heading('Font', 'Used everywhere in the console. Fonts load from Google Fonts, so they need a connection; without one a system font is used.'),
      h('div', {class: 'fonts'}, L.FONTS.map(f => { L.load(f); return h('button', {type: 'button', class: 'frow' + (f.id === L.state.font ? ' on' : ''), style: `font-family:${f.css}`, onclick: () => { L.set('font', f.id); draw(); }},
        h('b', {}, f.label), h('span', {class: 'muted'}, f.note + '. Brightforth connects people and projects.')); })),
      heading('Text size', 'Makes everything larger or smaller.'),
      seg(L.SIZES.map(([n, v]) => [v, n]), L.state.scale, v => L.set('scale', v)));
  };
  draw();
  m = h('div', {class: 'modal', onclick: ev => { if (ev.target === m) close(); }},
    h('div', {class: 'sheet look-sheet', role: 'dialog', 'aria-label': 'Appearance'},
      h('h3', {}, 'Appearance'), body,
      h('div', {class: 'row'}, h('button', {class: 'btn', type: 'button', onclick: close}, 'Done'),
        h('button', {class: 'btn alt', type: 'button', onclick: () => { L.reset(); draw(); }}, 'Back to the defaults'))));
  document.addEventListener('keydown', function esc(ev) { if (ev.key === 'Escape') { close(); document.removeEventListener('keydown', esc); } });
  document.body.append(m);
}
document.getElementById('look')?.addEventListener('click', openLook);

let TABS = [], current = 0, cleanup = null;
async function show(i) {
  if (cleanup) { cleanup(); cleanup = null; }
  current = i;
  renderNav();
  const t = visibleTabs()[i];
  const body = h('div', {}, h('p', {class: 'muted'}, 'Loading...'));
  document.getElementById('main').replaceChildren(h('h2', {}, t.title), h('p', {class: 'sub'}, t.sub || ''), body);
  try { const out = [].concat(await t.render()); body.replaceChildren(...out); }
  catch (e) { body.replaceChildren(empty(e.message)); }
}
const refresh = () => show(current);
const visibleTabs = () => TABS.filter(t => !t.admin || store.user?.role === 'ADMIN' || (t.roles || []).includes(store.user?.role));
function renderNav() {
  const nav = document.getElementById('nav');
  const tabs = visibleTabs();
  const item = (t, i) => h('button', {class: i === current ? 'on' : '', onclick: () => show(i)}, t.title);
  const section = t => t.dev ? 'Developer' : t.admin ? 'Admin' : '';
  nav.replaceChildren(...tabs.flatMap((t, i) => section(t) && section(t) !== section(tabs[i - 1] || {}) ? [h('h4', {}, section(t)), item(t, i)] : [item(t, i)]));
  const who = document.getElementById('who');
  const me = h('button', {class: 'me', type: 'button', title: 'Open your profile', onclick: () => attempt(() => openProfile(store.user.id))}, headerFace(), h('span', {class: 'mename'}, store.user.name));
  who.replaceChildren(me, h('span', {class: 'pill'}, store.user.role), btn('Sign out', signOut, 'alt'));
}
/** The signed-in person's picture for the header. It is looked up once per sign-in and kept. */
const HEADER_FACE = {id: null, src: null};
function headerFace() {
  const slot = h('span', {class: 'mefaceSlot'});
  const draw = () => slot.replaceChildren(avatarEl({name: store.user.name, profilePictureUrl: HEADER_FACE.src || store.user.profilePictureUrl}, 34));
  draw();
  if (HEADER_FACE.id !== store.user.id) {
    HEADER_FACE.id = store.user.id; HEADER_FACE.src = null;
    api('social', 'GET', '/api/v1/profiles/avatars?ids=' + encodeURIComponent(store.user.id))
      .then(m => { HEADER_FACE.src = (m && m[store.user.id]) || null; if (HEADER_FACE.src) draw(); }).catch(() => {});
  }
  return slot;
}
const WAYS = {totp: 'Use my authenticator app', otp: 'Send me an OTP', prompt: 'Get a prompt and enter a number'};
function secondStep(v, step, start, box) {
  let timer = null;
  const stop = () => { clearInterval(timer); timer = null; };
  const done = r => { stop(); adopt(r); start(); };
  const pick = async method => {
    stop();
    try { done(await api('auth', 'POST', '/api/v1/auth/login', {...v, method})); }
    catch (e) { if (e.status === 428) draw(e.body); else toast(e.message); }
  };
  function draw(s) {
    const ways = s.methods.filter(m => m !== s.method || m === 'otp').map(m =>
      btn(m === 'otp' && s.method === 'otp' ? 'Send the OTP again' : WAYS[m], () => pick(m), 'alt'));
    const body = s.method === 'prompt'
      ? h('div', {class: 'card'}, h('h3', {}, 'Check your other device'), h('p', {class: 'muted'}, s.message),
          h('p', {style: 'font-size:56px;font-weight:700;text-align:center;margin:12px 0'}, String(s.number)))
      : form(s.message, [{name: 'code', label: 'Code'}], 'Verify', async f => done(await api('auth', 'POST', '/api/v1/auth/login', {...v, method: s.method, code: f.code})));
    box.replaceChildren(body, h('h4', {}, 'Try another way'), h('div', {class: 'row'}, ways));
    if (s.method === 'prompt') {
      let busy = false;
      timer = setInterval(async () => {
        if (!box.isConnected) return stop();
        if (busy) return;
        busy = true;
        try {
          const r = await api('auth', 'POST', '/api/v1/auth/login/prompt', {id: s.promptId, secret: s.promptSecret});
          if (r.token && timer) done(r);
        } catch (e) { stop(); toast(e.message); }
        busy = false;
      }, 2500);
    }
  }
  draw(step);
}
let promptTimer = null;
function watchPrompts() {
  if (promptTimer) return;
  let open = null;
  promptTimer = setInterval(async () => {
    if (open || !store.token || document.hidden) return;
    try {
      const token = await freshToken();
      const r = await fetch(url('auth', '/api/v1/auth/security/prompts'), {headers: {Authorization: 'Bearer ' + token}});
      if (!r.ok) return;
      const p = (await r.json())[0];
      if (!p || open) return;
      const close = () => { open.remove(); open = null; };
      const answer = body => attempt(async () => {
        try { await api('auth', 'POST', '/api/v1/auth/security/prompts/' + p.id, body); toast(body.deny ? 'Sign-in blocked' : 'Sign-in approved'); }
        finally { close(); }
      });
      const input = h('input', {inputmode: 'numeric', maxlength: '2', placeholder: 'Number'});
      open = h('div', {class: 'card', style: 'position:fixed;right:16px;bottom:16px;z-index:50;max-width:320px'},
        h('h3', {}, 'Is it you trying to sign in?'),
        h('p', {class: 'muted'}, `${p.device} (${p.ip}). Enter the number shown on that screen.`), input,
        h('div', {class: 'row'}, btn('Approve', () => answer({number: parseInt(input.value, 10) || 0})), btn("It's not me", () => answer({deny: true}), 'alt')));
      document.body.append(open);
    } catch {}
  }, 4000);
}
async function boot(service, tabs) {
  TABS = [...tabs.filter(t => !t.admin && !t.dev), ...tabs.filter(t => t.admin && !t.dev), ...tabs.filter(t => t.dev)];
  followSharedSignIn();
  document.getElementById('service').textContent = (service === 'ai' ? 'AI' : service) + ' console';
  document.title = service + ' console | Brightforth';
  document.getElementById('links').replaceChildren(...Object.keys(PORTS).flatMap(s => [h('a', {href: consoleUrl(s)}, s === 'ai' ? 'AI' : s)]));
  const start = () => { document.body.classList.remove('signedout'); watchPrompts(); show(0); };
  document.body.classList.add('signedout');
  if (await socialReturn()) return start();
  if (store.token) {
    try { store.user = await api('auth', 'GET', '/api/v1/auth/me'); return start(); } catch { store.token = null; }
  }
  document.body.classList.add('signedout');
  loginScreen(start);
}
