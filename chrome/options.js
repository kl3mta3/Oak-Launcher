const host = document.getElementById('host');
const code = document.getElementById('code');
const note = document.getElementById('note');

chrome.storage.local.get(['host', 'code']).then((saved) => {
  host.value = saved.host || '';
  code.value = saved.code || '';
});

document.getElementById('form').addEventListener('submit', async (event) => {
  event.preventDefault();
  const address = host.value.trim().replace(/^https?:\/\//, '').split(/[/:]/)[0];
  const digits = code.value.trim();
  if (!/^[A-Za-z0-9.-]+$/.test(address)) {
    note.textContent = 'That address does not look right';
    return;
  }
  const allowed = await chrome.permissions.request({ origins: [`http://${address}/*`] });
  if (!allowed) {
    note.textContent = 'Chrome needs your permission to reach the TV';
    return;
  }
  note.textContent = 'Checking';
  try {
    const response = await fetch(`http://${address}:8765/edit/state`, {
      headers: { 'X-Oak-Code': digits },
      signal: AbortSignal.timeout(6000),
    });
    const answer = await response.json();
    if (!answer.ok) {
      note.textContent = answer.error;
      return;
    }
    await chrome.storage.local.set({ host: address, code: digits });
    host.value = address;
    note.textContent = 'Connected. Open a YouTube video and press the Oak button in the toolbar.';
  } catch (error) {
    note.textContent = 'No answer from the TV. Check the address, and that the TV is on and on the same network.';
  }
});
