const BADGE = { busy: ['...', '#6b7a5c'], ok: ['OK', '#3f8f4f'], bad: ['!', '#b5442f'] };

const timers = new Map();

async function show(tabId, kind, text) {
  clearTimeout(timers.get(tabId));
  const [label, color] = BADGE[kind];
  await chrome.action.setBadgeBackgroundColor({ tabId, color }).catch(() => {});
  await chrome.action.setBadgeText({ tabId, text: label }).catch(() => {});
  await chrome.action.setTitle({ tabId, title: text }).catch(() => {});
  if (kind === 'ok') {
    timers.set(tabId, setTimeout(() => {
      chrome.action.setBadgeText({ tabId, text: '' }).catch(() => {});
      chrome.action.setTitle({ tabId, title: 'Play on the TV' }).catch(() => {});
    }, 4000));
  }
}

function readPage() {
  const video = document.querySelector('.html5-main-video') || document.querySelector('video');
  const ad = !!document.querySelector('.ad-showing');
  const live = !!video && !Number.isFinite(video.duration);
  return { time: video && !ad && !live ? Math.floor(video.currentTime) : null };
}

function pausePage() {
  const video = document.querySelector('.html5-main-video') || document.querySelector('video');
  if (video) video.pause();
}

async function inPage(tabId, func) {
  try {
    const [result] = await chrome.scripting.executeScript({ target: { tabId }, func });
    return result ? result.result : null;
  } catch (error) {
    return null;
  }
}

chrome.action.onClicked.addListener(async (tab) => {
  const { host, code } = await chrome.storage.local.get(['host', 'code']);
  const allowed = host && await chrome.permissions.contains({ origins: [`http://${host}/*`] });
  if (!host || !code || !allowed) {
    chrome.runtime.openOptionsPage();
    return;
  }
  if (!/^https?:/.test(tab.url || '')) {
    await show(tab.id, 'bad', 'Open a video first, then press this button');
    return;
  }
  await show(tab.id, 'busy', 'Sending to the TV');
  const page = await inPage(tab.id, readPage);
  const query = new URLSearchParams({ url: tab.url });
  if (page && page.time) query.set('t', String(page.time));
  try {
    const response = await fetch(`http://${host}:8765/play?${query}`, {
      method: 'POST',
      headers: { 'X-Oak-Code': code },
      signal: AbortSignal.timeout(10000),
    });
    const answer = await response.json();
    if (!answer.ok) {
      await show(tab.id, 'bad', answer.error || 'The TV could not open that link');
      return;
    }
    await inPage(tab.id, pausePage);
    await show(tab.id, 'ok', answer.result);
  } catch (error) {
    await show(tab.id, 'bad', 'No answer from the TV. Check that it is on and on the same network.');
  }
});
