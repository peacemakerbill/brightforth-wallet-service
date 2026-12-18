const keys = new Map();
const PROVIDERS = ['MPESA', 'STRIPE', 'PAYPAL', 'FLUTTERWAVE', 'NOWPAYMENTS'];
const keyFor = body => { const slot = JSON.stringify(body); if (!keys.has(slot)) keys.set(slot, uid()); return [slot, keys.get(slot)]; };
const data = r => (r && r.data !== undefined ? r.data : r);
const money = (amount, currency) => (currency && currency !== 'USD' ? currency + ' ' : 'USD ') + Number(amount || 0).toLocaleString('en-US', {minimumFractionDigits: 2, maximumFractionDigits: 2});
const rowCard = r => h('div', {class: 'card'}, h('span', {class: 'pill'}, r.status || r.type || ''), ' ', h('b', {}, money(r.amount, r.currency)),
  h('div', {class: 'muted'}, [r.provider, r.type, r.description, r.reference].filter(Boolean).join('  ') + (r.createdAt ? '  ' + new Date(r.createdAt).toLocaleString() : '')));
const history = async (path, none) => { const rows = data(await api('wallet', 'GET', path)) || []; return rows.length ? rows.map(rowCard) : [empty(none)]; };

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
  {title: 'Finance summary', admin: true, roles: ['FINANCE'], sub: 'Totals across every wallet.', render: async () => {
    const s = data(await api('wallet', 'GET', '/api/v1/admin/finance/reports/summary'));
    return [h('div', {class: 'card'}, h('pre', {}, JSON.stringify(s, null, 2)))];
  }},
  {title: 'Gateway balances', admin: true, roles: ['FINANCE'], sub: 'What each provider holds for the company.', render: async () => {
    const s = data(await api('wallet', 'GET', '/api/v1/admin/gateway-balances/saved'));
    return Array.isArray(s) && s.length ? s.map(r => h('div', {class: 'card'}, h('pre', {}, JSON.stringify(r, null, 2)))) : [empty('No balances saved yet.')];
  }},
  {title: 'To reconcile', admin: true, roles: ['FINANCE'], sub: 'Payments waiting for a staff decision.', render: async () => {
    const s = data(await api('wallet', 'GET', '/api/v1/admin/reconciliation/pending'));
    return h('div', {class: 'card'}, h('pre', {}, JSON.stringify(s, null, 2)));
  }},
  {title: 'Creditor payouts', admin: true, roles: ['FINANCE'], sub: 'Record money paid to the creditor of a debt campaign.', render: () =>
    form('Record a creditor payout', [{name: 'campaignId', label: 'Campaign ID'}, {name: 'reference', label: 'Payment reference'}, {name: 'amount', label: 'Amount in USD', type: 'number'}], 'Record', async v => {
      const r = await api('wallet', 'POST', `/api/v1/admin/creditor-payouts/${encodeURIComponent(v.campaignId)}`, {reference: v.reference, amount: Math.round(parseFloat(v.amount) * 100)});
      toast('Still held for the creditor: ' + usd(r.remaining / 100));
    })},
]);
