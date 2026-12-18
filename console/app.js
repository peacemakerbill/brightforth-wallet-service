const keys = new Map();
const PROVIDERS = ['MPESA', 'STRIPE', 'PAYPAL', 'FLUTTERWAVE', 'NOWPAYMENTS'];
const keyFor = body => { const slot = JSON.stringify(body); if (!keys.has(slot)) keys.set(slot, uid()); return [slot, keys.get(slot)]; };
const data = r => (r && r.data !== undefined ? r.data : r);
const money = (amount, currency) => (currency && currency !== 'USD' ? currency + ' ' : 'USD ') + Number(amount || 0).toLocaleString('en-US', {minimumFractionDigits: 2, maximumFractionDigits: 2});
const rowCard = r => h('div', {class: 'card'}, h('span', {class: 'pill'}, r.status || r.type || ''), ' ', h('b', {}, money(r.amount, r.currency)),
  h('div', {class: 'muted'}, [r.provider, r.type, r.description, r.reference].filter(Boolean).join('  ') + (r.createdAt ? '  ' + new Date(r.createdAt).toLocaleString() : '')));
const history = async (path, none) => { const rows = data(await api('wallet', 'GET', path)) || []; return rows.length ? rows.map(rowCard) : [empty(none)]; };

const walletCard = w => h('div', {class: 'card'}, h('b', {}, w.accountNumber), ' ', w.frozen || w.isFrozen ? h('span', {class: 'pill'}, 'Frozen') : false,
  h('div', {class: 'muted'}, 'Balance ' + money(w.balance, 'USD') + '   User id ' + w.userId),
  h('div', {class: 'row'},
    btn('Add money', () => adjust(w, 'CREDIT'), 'alt'),
    btn('Take money', () => adjust(w, 'DEBIT'), 'alt'),
    btn(w.frozen || w.isFrozen ? 'Unfreeze' : 'Freeze', async () => {
      await api('wallet', 'PUT', '/api/v1/admin/wallet/wallets/' + encodeURIComponent(w.userId) + (w.frozen || w.isFrozen ? '/unfreeze' : '/freeze'), {});
      toast('Done'); refresh();
    }, 'red')));
const adjust = async (w, type) => {
  const v = await dialog((type === 'CREDIT' ? 'Add to ' : 'Take from ') + w.accountNumber, {fields: [{name: 'amount', label: 'Amount in USD', type: 'number'}, {name: 'reason', label: 'Reason, read by the person who approves it'}], ok: 'Request'});
  if (!v) return;
  await api('wallet', 'POST', '/api/v1/admin/wallet/adjustment-requests', {email: w.accountNumber, type, amount: v.amount, reason: v.reason});
  toast('Requested. A different staff member has to approve it');
};
let WALLET_QUERY = '';
let cardSession = null;
const HIST = {type: '', status: '', q: '', from: '', to: '', page: 0};
const when = at => (at ? new Date(at).toLocaleString() : '');
const signedUsd = n => (n < 0 ? '-' : '+') + money(Math.abs(n), 'USD');
const receiptText = e => ['Brightforth receipt', 'Transaction: ' + e.id, 'Type: ' + e.type, 'Status: ' + e.status, 'Amount: ' + signedUsd(e.amount), 'Date: ' + when(e.createdAt),
  e.description ? 'Details: ' + e.description : '', e.reference ? 'Reference: ' + e.reference : '', e.providerReference ? 'Provider reference: ' + e.providerReference : '',
  e.balanceAfter != null ? 'Balance after: ' + money(e.balanceAfter, 'USD') : ''].filter(Boolean).join('\n');
const entryCard = e => h('div', {class: 'card', style: 'cursor:pointer', onclick: () => attempt(async () => {
    const v = await dialog('Receipt', {pre: receiptText(e), ok: 'Copy receipt', cancel: 'Close'});
    if (v) { await navigator.clipboard.writeText(receiptText(e)); toast('Receipt copied'); }
  })},
  h('span', {class: 'pill'}, e.status || ''), ' ', h('b', {}, signedUsd(e.amount)),
  h('div', {class: 'muted'}, [e.type, e.description, when(e.createdAt)].filter(Boolean).join('  ') + (e.balanceAfter != null ? '   Balance after ' + money(e.balanceAfter, 'USD') : '')));
const cardName = b => ({visa: 'Visa', mastercard: 'Mastercard', amex: 'American Express'}[String(b || '').toLowerCase()] || (b ? b[0].toUpperCase() + b.slice(1) : 'Card'));
const CARDS = '/api/v1/wallet/stripe/cards';
const SETUP = '/api/v1/wallet/stripe/card-setup';

boot('wallet', [
  {title: 'Balance', sub: 'Your wallet. The first visit opens it. Every balance is in US dollars.', render: async () => {
    const w = data(await api('wallet', 'GET', '/api/v1/wallet'));
    const rates = (data(await api('wallet', 'GET', '/api/v1/wallet/rates')) || {}).rates || {};
    const pref = w.preferredCurrency || 'USD';
    return [h('div', {class: 'balance'}, 'Available balance', h('b', {}, money(w.balance, w.currency)),
        pref !== 'USD' && rates[pref] ? h('div', {class: 'muted'}, 'About ' + money(w.balance * rates[pref], pref)) : false),
      h('div', {class: 'card'}, h('div', {}, 'Account number: ' + w.accountNumber),
        h('div', {class: 'muted'}, w.frozen || w.isFrozen ? 'This wallet is frozen.' : 'Active'),
        h('div', {class: 'muted'}, 'M-Pesa: ' + (w.mpesaPhoneNumber || 'not linked') + '   PayPal: ' + (w.paypalEmail || 'not linked') + '   Card: ' + (w.hasSavedCard ? w.cardBrand + ' ' + w.cardLast4 : 'none'))),
      form('Display currency', [{name: 'currency', label: 'Show my balance in', options: ['USD', ...Object.keys(rates).filter(c => c !== 'USD').sort()], value: pref}], 'Save', async v => {
        await api('wallet', 'PUT', '/api/v1/wallet/preferred-currency', {currency: v.currency}); toast('Display currency changed. Your money is still kept in USD.'); refresh();
      })];
  }},
  {title: 'Deposit', sub: 'Pay in with M-Pesa, card, PayPal, Flutterwave or crypto. Each needs its keys in .env.', render: () =>
    form('Deposit', [{name: 'provider', label: 'Provider', hint: PROVIDERS.join(', '), value: 'STRIPE'}, {name: 'amount', label: 'Amount (KES for M-Pesa, USD for the others)', type: 'number', value: '10'},
      {name: 'phoneNumber', label: 'Phone (M-Pesa only)', hint: '254712345678'},
      {name: 'extra', label: 'Other fields as JSON (optional)', hint: 'Flutterwave: {"currency":"GHS","customerName":"Ama","customerPhone":"241234567","flutterwaveCountryCode":"233","flutterwaveMobileNetwork":"MTN"}. Crypto: {"currency":"usdttrc20"}'}], 'Start deposit', async v => {
      const provider = v.provider.trim().toUpperCase();
      const body = {provider, amount: parseFloat(v.amount), currency: provider === 'MPESA' ? 'KES' : 'USD'};
      if (v.phoneNumber) body.phoneNumber = v.phoneNumber.trim();
      if (v.extra && v.extra.trim()) Object.assign(body, JSON.parse(v.extra));
      const [slot, key] = keyFor(body);
      const r = data(await api('wallet', 'POST', '/api/v1/wallet/deposit', body, {'Idempotency-Key': key}));
      keys.delete(slot); toast(r && r.message ? r.message : 'Deposit started'); show(2);
    })},
  {title: 'Deposits', sub: 'Everything you have paid in.', render: () => history('/api/v1/deposits/history', 'No deposits yet.')},
  {title: 'Withdraw', sub: 'Pay out to M-Pesa, PayPal, a bank, mobile money or a crypto address.', render: () =>
    form('Withdraw', [{name: 'provider', label: 'Provider', hint: PROVIDERS.join(', '), value: 'PAYPAL'}, {name: 'amount', label: 'Amount in USD', type: 'number'},
      {name: 'destination', label: 'Destination (phone, email or address)'},
      {name: 'extra', label: 'Other fields as JSON (optional)', hint: 'Flutterwave bank: {"flutterwaveTransferType":"BANK","currency":"NGN","flutterwaveAccountNumber":"0690000031","flutterwaveAccountBank":"044","flutterwaveBeneficiaryName":"Ama Mensah"}. Crypto: {"nowPaymentsCurrency":"usdttrc20"}'}], 'Request withdrawal', async v => {
      const body = {provider: v.provider.trim().toUpperCase(), amount: parseFloat(v.amount), currency: 'USD'};
      if (v.destination) body.destination = v.destination.trim();
      if (v.extra && v.extra.trim()) Object.assign(body, JSON.parse(v.extra));
      const [slot, key] = keyFor(body);
      await confirmed(h => api('wallet', 'POST', '/api/v1/disbursements', body, {'Idempotency-Key': key, ...h}));
      keys.delete(slot); toast('Withdrawal requested'); show(4);
    })},
  {title: 'Withdrawals', sub: 'Everything you have paid out.', render: () => history('/api/v1/disbursements/history', 'No withdrawals yet.')},
  {title: 'Send money', sub: 'Move USD to another wallet by the owner\'s email.', render: () =>
    form('Transfer', [{name: 'to', label: 'Recipient email'}, {name: 'amount', label: 'Amount in USD', type: 'number'}, {name: 'description', label: 'Note'}], 'Send', async v => {
      const body = {recipientAccountNumber: v.to.trim(), amount: parseFloat(v.amount), description: v.description || undefined};
      await confirmed(h => api('wallet', 'POST', '/api/v1/wallet/transfer', body, h));
      toast('Sent'); show(0);
    })},
  {title: 'History', sub: 'Every movement on your wallet with the balance after each one. Click a row for its receipt.', render: async () => {
    const qs = new URLSearchParams({page: HIST.page, size: 30});
    for (const k of ['type', 'status', 'q', 'from', 'to']) if (HIST[k]) qs.set(k, HIST[k]);
    const r = data(await api('wallet', 'GET', '/api/v1/transactions/search?' + qs));
    const filters = form('Filter', [
      {name: 'type', label: 'Type (a withdrawal is DISBURSEMENT)', options: ['', 'DEPOSIT', 'DISBURSEMENT', 'WITHDRAWAL', 'TRANSFER', 'PAYMENT', 'REFUND'], value: HIST.type},
      {name: 'status', label: 'Status', options: ['', 'COMPLETED', 'PENDING', 'FAILED', 'CANCELLED'], value: HIST.status},
      {name: 'q', label: 'Search', hint: 'Note, reference or amount', value: HIST.q},
      {name: 'from', label: 'From', type: 'date', value: HIST.from}, {name: 'to', label: 'To', type: 'date', value: HIST.to}], 'Apply', async v => {
      Object.assign(HIST, {type: v.type, status: v.status, q: v.q.trim(), from: v.from, to: v.to, page: 0}); refresh();
    });
    const statement = form('Statement', [{name: 'from', label: 'First day', type: 'date'}, {name: 'to', label: 'Last day (empty means today)', type: 'date'}], 'Download CSV', async v => {
      if (!v.from) throw new Error('Choose the first day');
      const s = data(await api('wallet', 'GET', '/api/v1/wallet/statement/export?from=' + v.from + (v.to ? '&to=' + v.to : '')));
      const a = h('a', {href: URL.createObjectURL(new Blob([s.csv], {type: 'text/csv'})), download: s.filename});
      document.body.append(a); a.click(); a.remove();
      toast('Saved ' + s.filename + '. Opening ' + money(s.statement.openingBalance, 'USD') + ', closing ' + money(s.statement.closingBalance, 'USD'));
    });
    const pager = h('div', {class: 'row'}, HIST.page > 0 ? btn('Newer', async () => { HIST.page--; refresh(); }, 'alt') : false,
      r.hasMore ? btn('Older', async () => { HIST.page++; refresh(); }, 'alt') : false);
    return [filters, statement, ...(r.items.length ? r.items.map(entryCard) : [empty('Nothing matches these filters.')]), pager];
  }},
  {title: 'Providers', sub: 'Which payment providers this server has keys for.', render: async () => {
    const s = data(await api('wallet', 'GET', '/api/v1/wallet/providers'));
    return (s.providers || []).map(r => h('div', {class: 'card'}, h('b', {}, r.label),
      h('div', {class: 'muted'}, 'Deposits: ' + (r.deposit ? 'ready' : 'not set up') + '   Withdrawals: ' + (r.withdraw ? 'ready' : 'not set up'))));
  }},
  {title: 'Cards', sub: 'Cards saved for adding money. On a sandbox server, Stripe test cards are one click each.', render: async () => {
    const mode = data(await api('wallet', 'GET', SETUP + '/mode')) || {};
    const cards = data(await api('wallet', 'GET', CARDS)) || [];
    const saved = cards.length ? cards.map(c => {
      const isDefault = c.default || c.isDefault;
      const id = encodeURIComponent(c.paymentMethodId);
      return h('div', {class: 'card'}, h('b', {}, cardName(c.brand) + ' ending ' + c.last4), ' ', isDefault ? h('span', {class: 'pill'}, 'Default') : false,
        h('div', {class: 'row'},
          isDefault ? false : btn('Use for adding money', async () => { await api('wallet', 'PUT', `${CARDS}/${id}/default`); toast('Default card changed'); refresh(); }, 'alt'),
          btn('Remove', async () => { await api('wallet', 'DELETE', `${CARDS}/${id}`); toast('Card removed'); refresh(); }, 'red')));
    }) : [empty('No card saved yet.')];
    const add = h('div', {class: 'card'}, h('h3', {}, 'Add a card on Stripe'),
      h('div', {class: 'muted'}, 'Opens Stripe\'s own page in a new tab, so card numbers never reach this service.'),
      h('div', {class: 'row'},
        btn('Add on Stripe', async () => {
          const r = data(await api('wallet', 'POST', SETUP + '/checkout', {}));
          cardSession = r.sessionId; window.open(r.url, '_blank', 'noopener');
          toast('Enter the card on Stripe, then press "I have added it"');
        }),
        btn('I have added it', async () => {
          if (!cardSession) { toast('Press "Add on Stripe" first'); return; }
          const r = data(await api('wallet', 'GET', SETUP + '/checkout/' + encodeURIComponent(cardSession)));
          if (r.status === 'saved') { cardSession = null; toast('Card saved'); refresh(); }
          else toast(r.status === 'expired' ? 'That page expired. Add the card again.' : 'Stripe does not have the card yet');
        }, 'alt')));
    const tests = (mode.testCards || []).length
      ? [h('h3', {}, 'Test cards (sandbox only)'), h('div', {class: 'muted'}, 'These are Stripe\'s test cards. No money moves. On Stripe\'s own page you can also type 4242 4242 4242 4242 with any future date and any security code.'),
        ...mode.testCards.map(t => h('div', {class: 'card'}, h('b', {}, t.label), h('div', {class: 'muted'}, t.note),
          h('div', {class: 'row'}, btn('Save this card', async () => {
            const r = data(await api('wallet', 'POST', SETUP + '/simulate', {card: t.key}));
            toast(t.label + ' saved, ending ' + r.last4); refresh();
          }, 'alt'))))]
      : [h('div', {class: 'card muted'}, 'Test cards are off on this server. They need a Stripe test key (sk_test_) and a sandbox deployment.')];
    return [...saved, add, ...tests];
  }},
  {title: 'Recipients', sub: 'People you pay often. Bank, mobile money and crypto recipients are offered for saving in the app after a first withdrawal.', render: async () => {
    const list = data(await api('wallet', 'GET', '/api/v1/wallet/payees')) || [];
    const kind = {WALLET: 'Brightforth wallet', FLUTTERWAVE: 'Bank or mobile money', NOWPAYMENTS: 'Crypto'};
    const detail = p => p.provider === 'WALLET' ? p.details.email : (p.details.destination || '');
    return [form('New wallet recipient', [{name: 'name', label: 'Name'}, {name: 'email', label: 'Their wallet email'}], 'Save', async v => {
        await api('wallet', 'POST', '/api/v1/wallet/payees', {name: v.name, provider: 'WALLET', details: {email: v.email}}); toast('Recipient saved'); refresh();
      }),
      ...(list.length ? list.map(p => h('div', {class: 'card'}, h('b', {}, p.name), ' ', h('span', {class: 'pill'}, kind[p.provider] || p.provider), h('div', {class: 'muted'}, detail(p)),
        h('div', {class: 'row'}, btn('Remove', async () => { await api('wallet', 'DELETE', '/api/v1/wallet/payees/' + encodeURIComponent(p.id)); toast('Recipient removed'); refresh(); }, 'red')))) : [empty('No recipients yet.')])];
  }},
  {title: 'Requests', sub: 'Ask someone to pay you, or pay a request you were sent. Each request can be paid once and stays open for 7 days.', render: async () => {
    const r = data(await api('wallet', 'GET', '/api/v1/wallet/requests')) || {sent: [], received: []};
    const link = code => location.origin + '/pay/request.html?c=' + code;
    const copy = async text => { try { await navigator.clipboard.writeText(text); toast('Copied'); } catch (e) { toast(text); } };
    const state = {OPEN: 'Waiting for payment', PAYING: 'Being paid', PAID: 'Paid', DECLINED: 'Declined', CANCELLED: 'Cancelled', EXPIRED: 'Expired'};
    const payCode = async code => {
      const q = data(await api('wallet', 'GET', '/api/v1/wallet/requests/public/' + encodeURIComponent(code)));
      if (q.status !== 'OPEN') { toast('That request is ' + (state[q.status] || q.status).toLowerCase()); return; }
      const ok = await dialog('Pay this request?', {pre: q.requester + ' asks for ' + money(q.amount, 'USD') + (q.note ? '\nFor: ' + q.note : ''), ok: 'Pay', cancel: 'Cancel'});
      if (!ok) return;
      await confirmed(h => api('wallet', 'POST', '/api/v1/wallet/requests/' + encodeURIComponent(code) + '/pay', {}, h));
      toast('Paid ' + money(q.amount, 'USD')); refresh();
    };
    return [
      form('Ask someone to pay', [{name: 'amount', label: 'Amount in USD', type: 'number'}, {name: 'note', label: 'What it is for (optional)'}, {name: 'payerEmail', label: 'Their wallet email (optional, only they can then pay it)'}], 'Create request', async v => {
        const c = data(await api('wallet', 'POST', '/api/v1/wallet/requests', {amount: Number(v.amount), note: v.note.trim() || null, payerEmail: v.payerEmail.trim() || null}));
        await copy(link(c.code)); toast('Request created. Code ' + c.code + '. Its link is copied.'); refresh();
      }),
      form('Pay with a code', [{name: 'code', label: 'Payment code or link'}], 'Look it up', async v => {
        let code = v.code.trim(); const at = code.indexOf('c='); if (at >= 0) code = code.slice(at + 2);
        await payCode(code.toUpperCase());
      }),
      ...(r.received.length ? [h('h4', {}, 'Waiting for you'), ...r.received.map(q => h('div', {class: 'card'}, h('b', {}, money(q.amount, 'USD')), ' from ', q.requester,
        h('div', {class: 'muted'}, [q.note, 'Until ' + when(q.expiresAt)].filter(Boolean).join('. ')),
        h('div', {class: 'row'}, btn('Pay', () => payCode(q.code)),
          btn('Decline', async () => { await api('wallet', 'POST', '/api/v1/wallet/requests/' + encodeURIComponent(q.id) + '/decline', {}); toast('Declined'); refresh(); }, 'alt'))))] : []),
      ...(r.sent.length ? [h('h4', {}, 'Your requests'), ...r.sent.map(q => h('div', {class: 'card'}, h('b', {}, money(q.amount, 'USD')), ' ', h('span', {class: 'pill'}, state[q.status] || q.status),
        h('div', {class: 'muted'}, [q.note, 'Code ' + q.code, when(q.createdAt)].filter(Boolean).join('. ')),
        h('div', {class: 'row'}, btn('Copy link', () => copy(link(q.code)), 'alt'), btn('Copy code', () => copy(q.code), 'alt'),
          q.status === 'OPEN' ? btn('Cancel request', async () => { await api('wallet', 'POST', '/api/v1/wallet/requests/' + encodeURIComponent(q.id) + '/cancel', {}); toast('Request cancelled'); refresh(); }, 'red') : false)))] : [])];
  }},
  {title: 'Top-ups', sub: 'Add money on a schedule by charging your default card. A card that asks for approval each time cannot be charged while you are away, and three failed tries in a row pause the top-up.', render: async () => {
    const list = data(await api('wallet', 'GET', '/api/v1/wallet/topups')) || [];
    const line = t => [t.active ? 'Next charge ' + when(t.nextRunAt) : 'Paused', t.lastResult === 'OK' ? 'Last charged ' + when(t.lastRunAt) : (t.lastResult === 'FAILED' ? 'Last try failed: ' + (t.lastError || 'the card was not charged') : '')].filter(Boolean).join('. ');
    return [form('New scheduled top-up', [{name: 'amount', label: 'Amount in USD, from 1 to 500', type: 'number'}, {name: 'frequency', label: 'How often', options: ['WEEKLY', 'MONTHLY']}], 'Schedule it', async v => {
        const t = data(await confirmed(h => api('wallet', 'POST', '/api/v1/wallet/topups', {amount: Number(v.amount), frequency: v.frequency}, h)));
        toast('Scheduled. The first charge is on ' + when(t.nextRunAt)); refresh();
      }),
      ...(list.length ? list.map(t => h('div', {class: 'card'}, h('b', {}, money(t.amount, 'USD')), ' ', t.frequency === 'WEEKLY' ? 'every week' : 'every month', ' ', h('span', {class: 'pill'}, t.active ? 'Active' : 'Paused'),
        h('div', {class: 'muted'}, line(t)),
        h('div', {class: 'row'},
          btn(t.active ? 'Pause' : 'Resume', async () => { await api('wallet', 'POST', '/api/v1/wallet/topups/' + encodeURIComponent(t.id) + (t.active ? '/pause' : '/resume'), {}); refresh(); }, 'alt'),
          btn('Remove', async () => { await api('wallet', 'DELETE', '/api/v1/wallet/topups/' + encodeURIComponent(t.id)); toast('Removed'); refresh(); }, 'red')))) : [empty('No scheduled top-ups.')])];
  }},
  {title: 'Limits', sub: 'The most that can leave your wallet. The 24 hours roll, so there is no midnight reset. A lower limit of your own protects you if someone else gets into your session.', render: async () => {
    const l = data(await api('wallet', 'GET', '/api/v1/wallet/limits'));
    return [h('div', {class: 'card'}, h('div', {}, h('b', {}, 'One payment: '), 'up to ' + money(l.perTransactionUsd, 'USD')),
        h('div', {}, h('b', {}, 'Any 24 hours: '), 'up to ' + money(l.dailyUsd, 'USD') + '. Used ' + money(l.spentUsd, 'USD') + ', ' + money(l.leftUsd, 'USD') + ' left'),
        h('div', {class: 'muted'}, l.myDailyUsd == null ? 'You have set no limit of your own. The platform limit of ' + money(l.platformDailyUsd, 'USD') + ' applies.' : 'Your own daily limit is ' + money(l.myDailyUsd, 'USD') + '.')),
      form('My daily limit', [{name: 'dailyUsd', label: 'Most to send or withdraw in 24 hours, in USD', type: 'number'}], 'Save', async v => {
        await confirmed(h => api('wallet', 'POST', '/api/v1/wallet/limits', {dailyUsd: Number(v.dailyUsd)}, h)); toast('Limit saved'); refresh();
      }),
      l.myDailyUsd == null ? false : h('div', {class: 'row'}, btn('Remove my own limit', async () => {
        await confirmed(h => api('wallet', 'POST', '/api/v1/wallet/limits', {dailyUsd: null}, h)); toast('Your own limit was removed'); refresh();
      }, 'alt'))];
  }},
  {title: 'Notifications', sub: 'Money received, requests, top-ups and limit changes. The last 50, kept for 90 days.', render: async () => {
    const r = data(await api('wallet', 'GET', '/api/v1/wallet/notifications'));
    return [r.unread ? h('div', {class: 'row'}, btn('Mark all ' + r.unread + ' as read', async () => { await api('wallet', 'POST', '/api/v1/wallet/notifications/read-all', {}); refresh(); }, 'alt')) : false,
      ...(r.items.length ? r.items.map(n => h('div', {class: 'card', style: n.read ? '' : 'border-left:3px solid #FF5A36', onclick: () => attempt(async () => {
          if (!n.read) { await api('wallet', 'POST', '/api/v1/wallet/notifications/' + encodeURIComponent(n.id) + '/read', {}); refresh(); }
        })}, h('b', {}, n.title), h('div', {}, n.text), h('div', {class: 'muted'}, when(n.createdAt)))) : [empty('Nothing yet.')])];
  }},
  {title: 'Finance summary', admin: true, roles: ['FINANCE'], sub: 'Totals across every wallet.', render: async () => {
    const s = data(await api('wallet', 'GET', '/api/v1/admin/finance/reports/summary'));
    return [h('div', {class: 'card'}, h('pre', {}, JSON.stringify(s, null, 2)))];
  }},
  {title: 'Alerts', admin: true, roles: ['FINANCE'], sub: 'What needs a decision first: stuck payments, balance changes waiting for a second person, frozen wallets and failed provider checks.', render: async () => {
    const list = data(await api('wallet', 'GET', '/api/v1/admin/wallet/alerts')) || [];
    return list.length ? list.map(a => h('div', {class: 'card'}, h('span', {class: 'pill'}, a.severity), ' ', h('b', {}, a.title), h('div', {class: 'muted'}, a.detail))) : [empty('Nothing needs attention.')];
  }},
  {title: 'Wallets', admin: true, roles: ['FINANCE'], sub: 'Find a wallet by email or user id. Freeze it, or ask for its balance to be changed. A different staff member approves the change under Adjustments.', render: async () => {
    const found = WALLET_QUERY.length >= 3 ? data(await api('wallet', 'GET', '/api/v1/admin/wallet/wallets/search?query=' + encodeURIComponent(WALLET_QUERY))) || [] : [];
    return [form('Find a wallet', [{name: 'q', label: 'Email or user id, at least 3 letters', value: WALLET_QUERY}], 'Search', async v => { WALLET_QUERY = v.q.trim(); refresh(); }),
      ...(WALLET_QUERY.length < 3 ? [] : found.length ? found.map(walletCard) : [empty('No wallet matches.')])];
  }},
  {title: 'Adjustments', admin: true, roles: ['FINANCE'], sub: 'Balance changes wait here for a second person. You cannot approve your own request.', render: async () => {
    const list = data(await api('wallet', 'GET', '/api/v1/admin/wallet/adjustment-requests?status=ALL')) || [];
    return list.length ? list.map(r => h('div', {class: 'card'},
      h('span', {class: 'pill'}, r.status), ' ', h('b', {}, (r.type === 'CREDIT' ? 'Add ' : 'Take ') + money(r.amount, 'USD') + (r.type === 'CREDIT' ? ' to ' : ' from ') + r.accountNumber),
      h('div', {}, r.reason),
      h('div', {class: 'muted'}, 'Asked by ' + r.requestedBy + ', ' + when(r.createdAt) + (r.decidedBy ? '. ' + r.status + ' by ' + r.decidedBy : '') + (r.decisionNote ? '. ' + r.decisionNote : '')),
      r.status === 'PENDING' ? h('div', {class: 'row'},
        btn('Approve', async () => {
          await confirmed(h => api('wallet', 'POST', '/api/v1/admin/wallet/adjustment-requests/' + encodeURIComponent(r.id) + '/approve', {}, h));
          toast('The balance was changed'); refresh();
        }),
        btn('Reject', async () => {
          const v = await dialog('Reject', {fields: [{name: 'note', label: 'Reason'}], ok: 'Reject'});
          if (!v || !v.note) return;
          await api('wallet', 'POST', '/api/v1/admin/wallet/adjustment-requests/' + encodeURIComponent(r.id) + '/reject', {note: v.note});
          refresh();
        }, 'alt')) : false)) : [empty('No adjustment requests yet.')];
  }},
  {title: 'Gateway balances', admin: true, roles: ['FINANCE'], sub: 'What each provider holds for the company. M-Pesa answers a few moments after you ask.', render: async () => {
    const saved = Object.fromEntries((data(await api('wallet', 'GET', '/api/v1/admin/gateway-balances/saved')) || []).map(s => [s.provider, s]));
    return PROVIDERS.map(name => {
      const s = saved[name];
      const lines = !s ? 'Never checked.' : [...(s.balances || []).map(b => b.currency + ': ' + Object.entries(b.amounts || {}).map(([k, v]) => k + ' ' + v).join(', ')), s.message, s.lastUpdated ? 'Checked ' + when(s.lastUpdated) : ''].filter(Boolean).join('. ');
      return h('div', {class: 'card'}, h('b', {}, name), ' ', s ? h('span', {class: 'pill'}, s.status) : false, h('div', {class: 'muted'}, lines),
        h('div', {class: 'row'}, btn('Check now', async () => {
          const r = data(await api('wallet', 'GET', '/api/v1/admin/gateway-balances/' + name.toLowerCase()));
          toast((r && r.message) || 'Checked'); refresh();
        }, 'alt')));
    });
  }},
  {title: 'To reconcile', admin: true, roles: ['FINANCE'], sub: 'Payments waiting for a staff decision. Approve or reject them in the app.', render: async () => {
    const list = data(await api('wallet', 'GET', '/api/v1/admin/reconciliation/pending')) || [];
    return list.length ? list.map(x => h('div', {class: 'card'}, h('b', {}, x.displaySummary), x.amount != null ? ' ' + money(x.amount, 'USD') : false,
      h('div', {class: 'muted'}, 'Waiting ' + x.minutesPending + ' minutes. Reference ' + x.reference + (x.resolutionMessage ? '. ' + x.resolutionMessage : '')))) : [empty('Nothing is waiting.')];
  }},
  {title: 'Platform', admin: true, roles: ['FINANCE'], sub: 'How each provider has been doing over the last 7 days, and whether every balance is explained by its transactions.', render: async () => {
    const stats = data(await api('wallet', 'GET', '/api/v1/admin/finance/provider-stats?days=7')) || [];
    const last = data(await api('wallet', 'GET', '/api/v1/admin/finance/ledger-check'));
    const has = last && last.checkedAt;
    return [h('div', {class: 'card'}, h('b', {}, 'Ledger check'),
        h('div', {class: 'muted'}, !has ? 'Not run since the service started. It also runs every night.' : last.wallets + ' wallets and ' + last.transactions + ' transactions checked ' + when(last.checkedAt) + '. ' + (last.mismatches ? last.mismatches + ' do not match.' : 'Every balance matches its transactions.') + (last.negative ? ' ' + last.negative + ' negative.' : '')),
        ...(has ? last.items.map(i => h('div', {}, i.accountNumber + ': balance ' + money(i.balance, 'USD') + ', transactions ' + money(i.transactions, 'USD') + ', difference ' + money(i.difference, 'USD'))) : []),
        h('div', {class: 'row'}, btn('Run the check now', async () => { await api('wallet', 'POST', '/api/v1/admin/finance/ledger-check/run', {}); toast('Checked'); refresh(); }, 'alt'))),
      ...(stats.length ? stats.map(r => h('div', {class: 'card'}, h('b', {}, r.provider + ' ' + (r.kind === 'DEPOSIT' ? 'deposits' : 'withdrawals')),
        h('div', {class: 'muted'}, [r.total + ' started', r.success + ' succeeded', r.failed + ' failed', r.pending + ' pending'].join(', ') + (r.successRate != null ? '. Success rate ' + r.successRate + '%' : '') + (r.oldestPendingMinutes != null ? '. Oldest pending ' + r.oldestPendingMinutes + ' minutes' : '') + (r.commonFailure ? '. Most common failure: ' + r.commonFailure : '')))) : [empty('Nothing started in the last 7 days.')])];
  }},
  {title: 'Creditor payouts', admin: true, roles: ['FINANCE'], sub: 'Record money paid to the creditor of a debt campaign.', render: () =>
    form('Record a creditor payout', [{name: 'campaignId', label: 'Campaign ID'}, {name: 'reference', label: 'Payment reference'}, {name: 'amount', label: 'Amount in USD', type: 'number'}], 'Record', async v => {
      const r = await api('wallet', 'POST', `/api/v1/admin/creditor-payouts/${encodeURIComponent(v.campaignId)}`, {reference: v.reference, amount: Math.round(parseFloat(v.amount) * 100)});
      toast('Still held for the creditor: ' + usd(r.remaining / 100));
    })},
]);
