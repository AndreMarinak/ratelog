// Your profile picture (fork, profile pictures 2026-12-19; user: "limit photo size or we auto size it down is better").
// Markup: templates/fragments/avatar-editor.html (a <details> menu on your own profile). Progressive enhancement: without
// this script the form posts the original photo and the server shrinks it.
//
// Choosing a photo: the browser decodes it (iPhone Safari also reads HEIC, and every browser turns it upright by its
// EXIF orientation), shrinks it to MAX_SIDE px on the long side on a canvas (halving first, for a smooth result), and
// uploads that as a JPEG of a few dozen KB, so even a 10 MB photo never meets the 2 MB upload limit. The canvas copy
// carries no EXIF, so the GPS position never leaves the phone. If the browser can't decode it (HEIC on Windows), a
// JPEG or PNG under 2 MB is sent as it is; anything else gets a toast. The server re-checks everything anyway
// (avatar/AvatarImages.kt). Remove: posts in the background. After either, the page's own pictures (every
// [data-avatar-user="<me>"], the header's included) and the menu are swapped in from a fresh copy of the page.
(function () {
  if (!window.fetch || !window.FormData || !window.DOMParser) return;

  const MAX_SIDE = 512;
  const QUALITY = 0.88;
  const MAX_ORIGINAL = 2 * 1024 * 1024;
  const toast = (text, isError) => { if (text && window.RatelogToast) window.RatelogToast(text, isError); };

  function readAsDataUrl(file) {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(reader.result);
      reader.onerror = () => reject(reader.error || new Error('read failed'));
      reader.readAsDataURL(file);
    });
  }

  // A data: URL, not a blob: one: the Content-Security-Policy allows `data:` images only.
  function loadImage(src) {
    return new Promise((resolve, reject) => {
      const img = new Image();
      img.onload = () => resolve(img);
      img.onerror = () => reject(new Error('decode failed'));
      img.src = src;
    });
  }

  function canvasOf(width, height) {
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    return canvas;
  }

  async function shrink(file) {
    const img = await loadImage(await readAsDataUrl(file));
    const w = img.naturalWidth;
    const h = img.naturalHeight;
    if (!w || !h) throw new Error('no size');
    const scale = Math.min(1, MAX_SIDE / Math.max(w, h));
    const tw = Math.max(1, Math.round(w * scale));
    const th = Math.max(1, Math.round(h * scale));
    let source = img;
    let sw = w;
    let sh = h;
    const used = [];
    // Halve while the picture is over twice the target: one big jump looks grainy in Safari.
    while (sw / 2 >= tw * 2) {
      sw = Math.round(sw / 2);
      sh = Math.round(sh / 2);
      const step = canvasOf(sw, sh);
      const c = step.getContext('2d');
      c.imageSmoothingQuality = 'high';
      c.drawImage(source, 0, 0, sw, sh);
      used.push(step);
      source = step;
    }
    const out = canvasOf(tw, th);
    const ctx = out.getContext('2d');
    ctx.fillStyle = '#fff'; // a transparent PNG gets a white background in the JPEG
    ctx.fillRect(0, 0, tw, th);
    ctx.imageSmoothingQuality = 'high';
    ctx.drawImage(source, 0, 0, tw, th);
    const blob = await new Promise((resolve) => out.toBlob(resolve, 'image/jpeg', QUALITY));
    // Let iPhone Safari free the canvases' memory straight away.
    used.concat(out).forEach((c) => { c.width = 0; c.height = 0; });
    if (!blob) throw new Error('no blob');
    return blob;
  }

  const editorOf = (el) => el.closest('[data-avatar-editor]');
  const userOf = (editor) => {
    const own = editor && editor.querySelector('[data-avatar-user]');
    return own ? own.getAttribute('data-avatar-user') : null;
  };

  // Fork (2026-12-28): a page can hold several menus (Admin > Users has one per card), each with its own id.
  async function refresh(userId, editorId) {
    const response = await fetch(window.location.href, { credentials: 'same-origin', headers: { Accept: 'text/html' } });
    if (!response.ok) throw new Error('not loaded');
    const fresh = new DOMParser().parseFromString(await response.text(), 'text/html');
    const selector = '[data-avatar-user="' + CSS.escape(userId) + '"]';
    const current = [...document.querySelectorAll(selector)];
    const next = [...fresh.querySelectorAll(selector)];
    const editor = document.getElementById(editorId);
    const nextEditor = fresh.getElementById(editorId);
    if (current.length !== next.length || !editor || !nextEditor) { window.location.reload(); return; }
    current.forEach((el, i) => el.replaceWith(document.importNode(next[i], true)));
    document.getElementById(editorId).replaceWith(document.importNode(nextEditor, true));
    if (window.lucide && window.lucide.createIcons) window.lucide.createIcons();
  }

  /** Posts `body`; resolves with the JSON answer, or toasts the problem and resolves null. */
  async function post(form, body) {
    const csrf = form.querySelector('input[type=hidden][name]');
    const headers = { 'X-Requested-With': 'fetch', Accept: 'application/json' };
    if (csrf) headers['X-CSRF-TOKEN'] = csrf.value;
    const response = await fetch(form.action, { method: 'POST', body, credentials: 'same-origin', headers });
    if (new URL(response.url, window.location.href).pathname === '/login') { window.location.reload(); return null; }
    if (response.status === 429) {
      const limited = new DOMParser().parseFromString(await response.text(), 'text/html').querySelector('.feedback.error');
      toast(limited ? limited.textContent.trim() : 'Too many requests', true);
      return null;
    }
    let data = null;
    try { data = await response.json(); } catch (e) { data = null; }
    if (!response.ok || !data || !data.ok) {
      toast((data && data.message) || editorOf(form).dataset.errorNetwork, true);
      return null;
    }
    return data;
  }

  async function run(editor, work) {
    if (editor.classList.contains('is-busy')) return;
    const userId = userOf(editor);
    editor.removeAttribute('open');
    editor.classList.add('is-busy');
    editor.setAttribute('aria-busy', 'true');
    try {
      const data = await work();
      if (!data) return;
      await refresh(userId, editor.id);
      toast(data.message, false);
    } catch (err) {
      toast(editor.dataset.errorNetwork, true);
    } finally {
      editor.classList.remove('is-busy');
      editor.removeAttribute('aria-busy');
    }
  }

  document.addEventListener('change', (event) => {
    const input = event.target.closest && event.target.closest('.avatar-upload-form .avatar-file');
    if (!input || !input.files || !input.files[0]) return;
    const form = input.closest('form');
    const editor = editorOf(form);
    const file = input.files[0];
    run(editor, async () => {
      let upload;
      try {
        upload = await shrink(file);
      } catch (err) {
        // This browser can't decode it: a JPEG or PNG under the limit can still go as it is (the server shrinks it).
        if (/^image\/(jpeg|png)$/.test(file.type) && file.size <= MAX_ORIGINAL) upload = file;
        else { toast(editor.dataset.errorDecode, true); return null; }
      } finally {
        input.value = '';
      }
      const body = new FormData();
      const csrf = form.querySelector('input[type=hidden][name]');
      if (csrf) body.append(csrf.name, csrf.value);
      body.append('file', upload, upload === file ? (file.name || 'photo') : 'avatar.jpg');
      // For the release gate (tools/uitest/gates/avatars.js): how many bytes left the browser.
      document.documentElement.dataset.avatarSentBytes = String(upload.size);
      return post(form, body);
    });
  });

  document.addEventListener('submit', (event) => {
    const form = event.target.closest && event.target.closest('.avatar-remove-form');
    if (!form || event.defaultPrevented) return;
    event.preventDefault();
    run(editorOf(form), () => post(form, new URLSearchParams(new FormData(form))));
  });

  // Close the menu on a tap or click elsewhere (iPhone Safari: modal.js's `ratelog:tap`) and on Escape.
  const closeOutside = (target) => document.querySelectorAll('[data-avatar-editor][open]').forEach((menu) => {
    if (!menu.contains(target)) menu.removeAttribute('open');
  });
  document.addEventListener('click', (event) => closeOutside(event.target));
  document.addEventListener('ratelog:tap', (event) => closeOutside(event.detail && event.detail.target));
  document.addEventListener('keydown', (event) => {
    if (event.key !== 'Escape') return;
    document.querySelectorAll('[data-avatar-editor][open]').forEach((menu) => {
      menu.removeAttribute('open');
      const toggle = menu.querySelector('summary');
      if (toggle) toggle.focus();
    });
  });
})();
