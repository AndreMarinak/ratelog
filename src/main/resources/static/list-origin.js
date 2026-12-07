// Fork (2026-12-07): keep where an official list was opened from. The Official lists page links to
// /list/7?from=official&cat=series (OfficialListOrigin); this keeps those parameters on the list page's own links
// (tabs, Sort, "Mark what you've seen", Done, Edit order...), including links swapped in later, so "← Official lists"
// survives mode switches, in-place swaps and reloads. Form posts keep it on the server (OfficialOriginRedirectInterceptor
// reads the page's URL from the Referer). Without JS the first page still has it; later links fall back to "← Lists".
(function () {
  const match = window.location.pathname.match(/^\/list\/(\d+)\/?$/);
  if (!match) return;
  const here = new URLSearchParams(window.location.search);
  if (here.get('from') !== 'official') return;
  const keep = ['from', 'cat', 'ctype'].filter((k) => here.has(k)).map((k) => [k, here.get(k)]);
  const listPath = '/list/' + match[1];

  function carry(link) {
    const raw = link.getAttribute('href');
    if (!raw || raw.charAt(0) === '#') return;
    let url;
    try { url = new URL(raw, window.location.href); } catch (e) { return; }
    if (url.origin !== window.location.origin || url.pathname.replace(/\/$/, '') !== listPath) return;
    if (url.searchParams.get('from') === 'official') return;
    keep.forEach(([k, v]) => url.searchParams.set(k, v));
    link.setAttribute('href', url.pathname + url.search + url.hash);
  }

  function sweep(root) {
    if (root.matches && root.matches('a[href]')) carry(root);
    if (root.querySelectorAll) root.querySelectorAll('a[href]').forEach(carry);
  }

  function start() {
    sweep(document);
    new MutationObserver((records) => {
      records.forEach((r) => r.addedNodes.forEach((n) => { if (n.nodeType === 1) sweep(n); }));
    }).observe(document.body, { childList: true, subtree: true });
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
  else start();
})();
