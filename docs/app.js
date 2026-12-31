{
  const REPO = "kl3mta3/Oak-Launcher";
  const KEEP = 10 * 60 * 1000;
  const SAVED = "oak-releases-2";
  const DEVICES = {
    tv: { file: /^OakLauncher-.+\.apk$/i, label: "Download for TV" },
    android: { file: /^OakLauncherCompanion-.+-android\.apk$/i, label: "Download for Android" },
    ios: { file: /^OakLauncherCompanion-.+-ios-sideload\.ipa$/i, label: "Download the sideload file" }
  };
  const STORES = {
    amazonAppstore: "Get it on the Amazon Appstore",
    googlePlay: "Get it on Google Play",
    appStore: "Get it on the App Store"
  };

  const card = device => document.querySelector(`[data-device="${device}"]`);

  const newest = (releases, pattern) => {
    let best = null;
    for (const release of releases) {
      if (release.draft || release.prerelease) continue;
      const asset = release.assets.find(each => pattern.test(each.name) && each.browser_download_url.startsWith(`https://github.com/${REPO}/releases/download/`));
      if (asset && (!best || release.published_at > best.published)) {
        best = { published: release.published_at, name: release.name || release.tag_name, file: asset.name, url: asset.browser_download_url, size: asset.size, updated: asset.updated_at };
      }
    }
    return best;
  };

  const show = found => {
    for (const [device, { label }] of Object.entries(DEVICES)) {
      const item = found[device];
      if (!item) continue;
      const button = card(device).querySelector("[data-get]");
      button.href = item.url;
      button.textContent = label;
      const version = item.name.replace(/^Oak Launcher( Companion)?\s*/i, "");
      const day = new Date(item.updated).toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" });
      card(device).querySelector("[data-version]").textContent = `Version ${version}, ${day}, ${(item.size / 1e6).toFixed(1)} MB`;
    }
    if (found.tv) document.getElementById("apk").textContent = found.tv.file;
  };

  const saved = () => {
    try { return JSON.parse(localStorage.getItem(SAVED)); } catch { return null; }
  };

  const load = async () => {
    const before = saved();
    if (before) show(before.found);
    if (before && Date.now() - before.at < KEEP) return;
    try {
      const response = await fetch(`https://api.github.com/repos/${REPO}/releases?per_page=100`, { headers: { accept: "application/vnd.github+json" } });
      if (!response.ok) return;
      const releases = await response.json();
      const found = {};
      for (const [device, { file }] of Object.entries(DEVICES)) found[device] = newest(releases, file);
      show(found);
      try { localStorage.setItem(SAVED, JSON.stringify({ at: Date.now(), found })); } catch {}
    } catch {}
  };

  for (const [store, label] of Object.entries(STORES)) {
    const address = String((window.OAK_LINKS || {})[store] || "").trim();
    if (!address.startsWith("https://")) continue;
    const link = document.createElement("a");
    link.className = "button green";
    link.href = address;
    link.textContent = label;
    document.querySelector(`[data-store="${store}"]`).replaceWith(link);
    if (store === "appStore") card("ios").querySelector(".caution").textContent = "Most people should use the App Store. The downloaded file is for AltStore or SideStore.";
  }

  const agent = navigator.userAgent;
  const mine = /AFT|Android TV|BRAVIA/i.test(agent) ? "tv" : /iPhone/i.test(agent) ? "ios" : /Android.+Mobile/i.test(agent) ? "android" : null;
  if (mine) {
    card(mine).classList.add("mine");
    card(mine).parentNode.prepend(card(mine));
  }

  load();
}
