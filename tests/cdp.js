// Runs JavaScript inside the debug app's page: node tests/cdp.js "expression"
const { execSync } = require('node:child_process');
(async () => {
  const pid = execSync('adb shell pidof io.github.snoopyzak.duskwarden').toString().trim();
  execSync(`adb forward tcp:9222 localabstract:webview_devtools_remote_${pid}`);
  const pages = await (await fetch('http://127.0.0.1:9222/json')).json();
  const ws = new WebSocket(pages.find(p => p.type === 'page').webSocketDebuggerUrl);
  const timer = setTimeout(() => { console.error('no answer from the page'); process.exit(1); }, 15000);
  ws.onopen = () => ws.send(JSON.stringify({ id: 1, method: 'Runtime.evaluate', params: { expression: process.argv[2], returnByValue: true } }));
  ws.onmessage = e => {
    const m = JSON.parse(e.data); if (m.id !== 1) return; clearTimeout(timer);
    if (m.result.exceptionDetails) { console.error(JSON.stringify(m.result.exceptionDetails)); process.exit(1); }
    console.log(m.result.result.value); ws.close();
  };
})().catch(e => { console.error(e.message); process.exit(1); });
