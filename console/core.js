// Shared console runtime: session, API calls with a traffic log, and small UI helpers.
const PORTS = {auth: 9101, social: 9102, messenger: 9103, funding: 9104, wallet: 9105, ai: 9106, hakikisha: 9110};
const host = location.hostname || 'localhost';
const url = (svc, path) => `${location.protocol}//${host}:${PORTS[svc]}${path}`;
// Behind a service the page lives under /console. Served on its own (python3 -m http.server) it is at the root, on the service port plus 100.
const SERVED_BY_SERVICE = location.pathname.startsWith('/console');
const consoleUrl = svc => SERVED_BY_SERVICE ? url(svc, '/console/') : `${location.protocol}//${host}:${PORTS[svc] + 100}/`;
const store = {
  get token() { try { return sessionStorage.getItem('bf.token'); } catch { return this._t || null; } },
  set token(v) { this._t = v; try { v ? sessionStorage.setItem('bf.token', v) : sessionStorage.removeItem('bf.token'); } catch {} },
  get refresh() { try { return sessionStorage.getItem('bf.refresh'); } catch { return this._r || null; } },
  set refresh(v) { this._r = v; try { v ? sessionStorage.setItem('bf.refresh', v) : sessionStorage.removeItem('bf.refresh'); } catch {} },
  user: null,
};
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
function dialog(title, {text = '', fields = [], pre = null, ok = 'Continue', cancel = 'Cancel'} = {}) {
  return new Promise(resolve => {
    let m;
    const onKey = e => { if (e.key === 'Escape') close(null); };
    const close = v => { document.removeEventListener('keydown', onKey); m.remove(); resolve(v); };
    const f = h('form', {class: 'sheet'}, h('h3', {}, title), text ? h('p', {class: 'muted'}, text) : null, pre ? h('pre', {}, pre) : null, fields.map(field),
      h('div', {class: 'row'}, h('button', {class: 'btn', type: 'submit'}, ok),
        cancel ? h('button', {class: 'btn alt', type: 'button', onclick: () => close(null)}, cancel) : null));
    f.addEventListener('submit', ev => { ev.preventDefault(); close(Object.fromEntries(new FormData(f))); });
    m = h('div', {class: 'modal', onclick: ev => { if (ev.target === m) close(null); }}, f);
    document.addEventListener('keydown', onKey);
    document.body.append(m);
    (f.querySelector('input, select, textarea') || f.querySelector('button')).focus();
  });
}
async function askOne(title, label, {text = '', type = 'text', ok = 'Continue'} = {}) {
  const v = await dialog(title, {text, fields: [{name: 'value', label, type}], ok});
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
    r = await fetch(full, {method, body: body === undefined ? undefined : JSON.stringify(body), headers: {
      ...(body === undefined ? {} : {'Content-Type': 'application/json'}),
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
      fields: [{name: 'password', label: 'Password', type: 'password'}, {name: 'code', label: 'Authenticator code', hint: 'Leave empty if you do not use one'}]});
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
const SOCIAL_NAMES = {google: 'Google', facebook: 'Facebook', github: 'GitHub', apple: 'Apple'};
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
  let extra = {};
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
      const code = await askOne('Two-factor code', 'Code from your authenticator app', {text: e.message});
      if (!code) return false;
      extra = {details: {code}};
    }
  }
}
/** Called on every load: finishes a sign-in the provider sent us back from. True when the person is now signed in. */
async function socialReturn() {
  const q = new URLSearchParams(location.search), ticket = q.get('bf_ticket'), error = q.get('bf_error');
  if (!ticket && !error) return false;
  history.replaceState(null, '', location.pathname);
  if (error) { toast(error); return false; }
  let verifier = null;
  try { verifier = sessionStorage.getItem('bf.verifier'); sessionStorage.removeItem('bf.verifier'); } catch {}
  if (!verifier) { toast('That sign-in was started in another window. Start it again here.'); return false; }
  let done = false;
  await attempt(async () => { done = await socialFinish({verifier, ticket}); });
  return done;
}
function socialButtons() {
  const box = h('div', {});
  api('auth', 'GET', '/api/v1/auth/social/providers').then(list => {
    box.replaceChildren(...(list.length
      ? [h('h4', {}, 'Sign up or sign in with'), h('div', {class: 'row'}, list.map(x => btn(SOCIAL_NAMES[x] || x, () => socialStart(x), 'alt')))]
      : [h('p', {class: 'muted'}, 'No social sign-in is set up yet. Add a provider\'s keys to the auth service .env file, as its README describes.')]));
  }).catch(() => {});
  return box;
}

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
  nav.replaceChildren(...tabs.flatMap((t, i) => t.admin && !tabs[i - 1]?.admin ? [h('h4', {}, 'Admin'), item(t, i)] : [item(t, i)]));
  const who = document.getElementById('who');
  who.replaceChildren(h('span', {}, store.user.name), h('span', {class: 'pill'}, store.user.role), btn('Sign out', signOut, 'alt'));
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
/** Sign up with an email and password. Social sign up is in the buttons above; both end in the same account. */
const createAccount = start => form('Create an account',
  [...signupFields(), {name: 'email', label: 'Email', type: 'email', required: true}, {name: 'password', label: 'Password (10+ characters)', type: 'password', required: true}],
  'Register', async v => {
    const r = await api('auth', 'POST', '/api/v1/auth/register', Object.fromEntries(Object.entries(v).filter(([, x]) => x !== '')));
    adopt(r);
    if (r.user?.activationRequired) toast('Check your email for the activation link');
    start();
  });
function loginScreen(start) {
  document.getElementById('nav').replaceChildren();
  const box = h('div', {},
    form('Account', [{name: 'email', label: 'Email or username'}, {name: 'password', label: 'Password', type: 'password'}], 'Sign in', async v => {
      try { adopt(await api('auth', 'POST', '/api/v1/auth/login', v)); start(); }
      catch (e) { if (e.status === 428 && e.body?.methods) secondStep(v, e.body, start, box); else throw e; }
    }));
  document.getElementById('main').replaceChildren(
    h('h2', {}, 'Sign in'), h('p', {class: 'sub'}, 'Use your Brightforth account. Accounts are created by the auth service on port 9101.'),
    box,
    socialButtons(),
    h('div', {class: 'row'}, btn('Resend activation link', async () => {
      const email = await askOne('Resend activation link', 'Email or username', {ok: 'Send the link'});
      if (email) toast((await api('auth', 'POST', '/api/v1/auth/activation/resend', {email})).message);
    }, 'alt')),
    h('div', {class: 'row'}, btn('Sign in with a passkey', () => passkeySignIn(start), 'alt')),
    ...(window.signedOutExtras ? window.signedOutExtras(start) : [createAccount(start)]));
}
async function boot(service, tabs) {
  TABS = tabs;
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
