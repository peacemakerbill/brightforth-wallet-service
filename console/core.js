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
function dialog(title, {text = '', fields = [], pre = null, ok = 'Continue', cancel = 'Cancel', extra = null} = {}) {
  return new Promise(resolve => {
    let m;
    const onKey = e => { if (e.key === 'Escape') close(null); };
    const close = v => { document.removeEventListener('keydown', onKey); m.remove(); resolve(v); };
    const f = h('form', {class: 'sheet'}, h('h3', {}, title), text ? h('p', {class: 'muted'}, text) : null, pre ? h('pre', {}, pre) : null, fields.map(field), extra,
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
const SOCIAL_ORDER = ['google', 'github', 'facebook', 'apple'];
function socialButtons(title = 'Or sign in with') {
  const box = h('div', {class: 'card social'});
  const draw = ready => {
    const names = [...SOCIAL_ORDER, ...(ready || []).filter(x => !SOCIAL_ORDER.includes(x))];
    box.replaceChildren(h('h4', {}, title),
      h('div', {class: 'row'}, names.map(x => {
        const on = ready && ready.includes(x);
        const b = btn(SOCIAL_NAMES[x] || x, () => socialStart(x), 'alt');
        if (!on) { b.disabled = true; b.title = ready ? 'Not set up on the auth service yet' : 'Checking the auth service'; }
        return b;
      })),
      h('p', {class: 'muted'}, ready === null ? 'The auth service on port 9101 did not answer, so social sign-in cannot start. Start it and reload this page.'
        : ready && ready.length ? 'Signing in with a provider creates your account the first time, so this is also how you sign up.'
        : 'None of these providers is configured yet. Add a provider\'s client ID and secret to the auth service .env file, as its README describes, and restart it.'));
  };
  draw(undefined);
  api('auth', 'GET', '/api/v1/auth/social/providers').then(draw).catch(() => draw(null));
  return box;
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
    ...(window.signedOutExtras ? window.signedOutExtras(start) : [createAccount(start)]), socialButtons('Or sign up with'));
}
async function boot(service, tabs) {
  TABS = [...tabs.filter(t => !t.admin && !t.dev), ...tabs.filter(t => t.admin && !t.dev), ...tabs.filter(t => t.dev)];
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
