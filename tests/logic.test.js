const { test } = require('node:test'), assert = require('node:assert/strict');
const L = require('../web/app/logic.js');
const n = L.today(), T = o => ({ repeat: [], done: {}, skip: [], pri: 1, time: '', ...o });
test('quick add reads time, day and priority', () => {
  assert.deepEqual(L.parseQuick('gym 6pm tomorrow !!', n), { title: 'gym', date: L.shift(n, 1), time: '18:00', pri: 3, repeat: [], monthly: false });
  assert.equal(L.parseQuick('lunch at 12:30 pm', n).time, '12:30');
  assert.equal(L.parseQuick('sleep 12am', n).time, '00:00');
  assert.deepEqual(L.parseQuick('standup 9:15 weekdays', n).repeat, [1, 2, 3, 4, 5]);
  assert.deepEqual(L.parseQuick('call mum every sunday', n).repeat, [0]);
  assert.equal(L.fromKey(L.parseQuick('exam on friday', n).date).getDay(), 5);
});
test('quick add leaves ordinary words alone', () => {
  for (const s of ['buy 6 eggs', 'read 20 pages', 'watch the sun set', 'fix bug 13:75', 'meet at 25:00'])
    assert.equal(L.parseQuick(s, n).title, s);
});
test('recurrence, skips and lateness', () => {
  const t = T({ date: '2026-12-01', repeat: [4] });
  assert.ok(L.occurs(t, '2026-12-24')); assert.ok(!L.occurs(t, '2026-12-25')); assert.ok(!L.occurs(t, '2026-11-26'));
  assert.ok(!L.occurs({ ...t, skip: ['2026-12-24'] }, '2026-12-24'));
  assert.ok(L.isLate(T({ date: '2026-12-01' }), '2026-12-24')); assert.ok(!L.isLate(t, '2026-12-24'));
});
test('monthly tasks use the last day of short months', () => {
  const t = T({ date: '2026-12-31', monthly: true });
  assert.ok(L.occurs(t, '2027-01-31')); assert.ok(L.occurs(t, '2027-02-28')); assert.ok(!L.occurs(t, '2027-02-27')); assert.ok(!L.occurs(t, '2026-11-30'));
  assert.equal(L.parseQuick('pay rent monthly', n).monthly, true);
});
test('versions compare by number, not by letter', () => {
  assert.ok(L.newer('1.10.0', '1.9.0')); assert.ok(!L.newer('1.1.0', '1.1.0')); assert.ok(!L.newer('1.0.9', '1.1.0'));
});
test('levels match their thresholds', () => { for (let l = 1; l < 60; l++) { assert.equal(L.levelOf(L.xpAt(l)), l); assert.equal(L.levelOf(L.xpAt(l + 1) - 1), l); } });
test('streak survives until today is over', () => {
  assert.equal(L.streakOf({ '2026-12-22': 1, '2026-12-23': 2 }, '2026-12-24'), 2);
  assert.equal(L.streakOf({ '2026-12-22': 1 }, '2026-12-24'), 0);
});

const K = require('../web/app/look.js');
test('a saved look keeps good choices and drops anything unknown', () => {
  const d = K.cleanLook();
  assert.equal(d.theme, 'moonlit'); assert.deepEqual(K.cleanLook('x'), d); assert.deepEqual(K.cleanLook(null), d);
  const l = K.cleanLook({ theme: 'frost', check: 'circle', acc: '#12abEF', dim: 40, font: '<b>', scene: 7 });
  assert.deepEqual([l.theme, l.check, l.acc, l.dim, l.font, l.scene], ['frost', 'circle', '#12abEF', 40, 'sharp', 'moon']);
  assert.equal(K.cleanLook({ acc: 'red;}' }).acc, ''); assert.equal(K.cleanLook({ dim: 500 }).dim, 90);
});
test('text stays readable in every theme, with any accent', () => {
  for (const theme of K.LOOK.theme) for (const acc of ['', ...K.ACCENTS, '#000000', '#ffffff', '#0000ff', '#777777']) {
    const c = K.colors(K.cleanLook({ theme, acc }));
    for (const [n, a, b] of [['ink', c.ink, c.bg], ['ink on card', c.ink, c.up], ['ink on chip', c.ink, c.up2], ['dim', c.dim, c.bg], ['dim on card', c.dim, c.up], ['on accent', c.on, c.acc], ['accent text', c.acct, c.up], ['accent text on page', c.acct, c.bg], ['on hot', c.onhot, c.hot], ['late', c.hott, c.up], ['important', c.p2t, c.p2], ['urgent', c.p3t, c.p3]])
      assert.ok(K.contrast(a, b) >= 4.5, `${theme} ${acc} ${n}: ${K.contrast(a, b).toFixed(2)}`);
  }
});
