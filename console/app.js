const keys = new Map();
let depositId = null;
boot('wallet', [
  {title: 'Balance', sub: 'Your wallet and its history.', render: async () => {
    const [w, rows] = await Promise.all([api('wallet', 'GET', '/api/v1/wallet'), api('wallet', 'GET', '/api/v1/wallet/history')]);
    const me = 'user:' + store.user.id;
    return [h('div', {class: 'balance'}, 'Available balance', h('b', {}, kes(w.balance))),
      ...(rows.length ? rows.map(r => { const d = (r.lines || []).filter(l => l.account === me).reduce((s, l) => s + l.delta, 0);
        return h('div', {class: 'card'}, h('span', {class: 'pill'}, r.type), ' ', h('b', {}, (d > 0 ? '+' : '') + kes(d)), h('div', {class: 'muted'}, r.at ? new Date(r.at).toLocaleString() : '')); }) : [empty('No transactions yet.')])];
  }},
  {title: 'Deposit', sub: 'M-Pesa STK Push. Needs the MPESA values in .env.', render: () => [
    form('Deposit with M-Pesa', [{name: 'phone', label: 'Phone', hint: '254712345678'}, {name: 'shillings', label: 'Amount in KES (whole shillings)', type: 'number'}], 'Send STK push', async v => {
      const d = await api('wallet', 'POST', '/api/v1/wallet/deposits/mpesa', {phone: v.phone, shillings: parseInt(v.shillings, 10)});
      depositId = d.id; toast('Enter your PIN on the phone, then check the deposit'); refresh();
    }),
    form('Check a deposit', [{name: 'id', label: 'Deposit ID', value: depositId}], 'Check', async v => {
      const d = await api('wallet', 'GET', `/api/v1/wallet/deposits/${encodeURIComponent(v.id)}`); toast('Deposit is ' + d.status);
    })]},
  {title: 'Test money', sub: 'Local only. Works while WALLET_DEV_TOPUP=true.', render: () =>
    form('Add test money', [{name: 'amount', label: 'Amount in KES', type: 'number', value: '100000'}], 'Add', async v => {
      await api('wallet', 'POST', '/api/v1/wallet/dev/topup', {amount: cents(v.amount), key: uid()}); show(0);
    })},
  {title: 'Withdraw', sub: 'The money is held until an admin records the payout.', render: () =>
    form('Withdraw to M-Pesa', [{name: 'phone', label: 'Phone', hint: '254712345678'}, {name: 'amount', label: 'Amount in KES', type: 'number'}], 'Request withdrawal', async v => {
      const body = {phone: v.phone, amount: cents(v.amount)}, slot = JSON.stringify(body);
      if (!keys.has(slot)) keys.set(slot, uid());
      await confirmed(h => api('wallet', 'POST', '/api/v1/wallet/withdrawals', body, {'Idempotency-Key': keys.get(slot), ...h}));
      keys.delete(slot); toast('Withdrawal requested'); show(0);
    })},
  {title: 'Withdrawals', admin: true, roles: ['FINANCE'], sub: 'Pay on M-Pesa first, then record the receipt here.', render: async () => {
    const rows = await api('wallet', 'GET', '/api/v1/admin/withdrawals');
    if (!rows.length) return empty('Nothing waiting.');
    return rows.map(w => { const base = `/api/v1/admin/withdrawals/${encodeURIComponent(w.id)}`;
      return h('div', {class: 'card'}, h('h3', {}, `${kes(w.amount)} to ${w.phone}`), h('span', {class: 'pill'}, w.status),
        form('Record payment', [{name: 'receipt', label: 'M-Pesa receipt number'}], 'Mark as paid', async v => { await api('wallet', 'POST', base + '/paid', v); refresh(); }),
        btn('Return to wallet', async () => { await api('wallet', 'POST', base + '/failed', {}); refresh(); }, 'red')); });
  }},
  {title: 'Creditor payouts', admin: true, roles: ['FINANCE'], sub: 'Record money paid to the creditor of a debt campaign.', render: () =>
    form('Record a creditor payout', [{name: 'campaignId', label: 'Campaign ID'}, {name: 'reference', label: 'Payment reference'}, {name: 'amount', label: 'Amount in KES', type: 'number'}], 'Record', async v => {
      const r = await api('wallet', 'POST', `/api/v1/admin/creditor-payouts/${encodeURIComponent(v.campaignId)}`, {reference: v.reference, amount: cents(v.amount)}); toast('Still owed from escrow: ' + kes(r.remaining));
    })},
]);
