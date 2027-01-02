/*!
 * book-scanner.js  -  drop-in ISBN barcode scanner (no build step, no dependencies)
 * Works on any web frontend (plain HTML, React, Vue, Next...). Needs HTTPS or localhost.
 *
 * USAGE (after including the file):
 *   BookScanner.init({
 *     searchInput: 'input[placeholder*="Search"]',   // adds a scan icon inside your search bar
 *     apiBaseUrl: '',                                // optional: your backend, GET {apiBaseUrl}/books/:isbn
 *     onFound: (book) => { location.href = '/book-test?isbn=' + book.isbn; }
 *   });
 *   // Any element with  data-scan-book  also opens the scanner (e.g. your "Book Test" card).
 *   // Or call BookScanner.open() yourself.
 * backend not running 
 * Backend contract (optional): { isbn, title, author?, cover?, chapters?: [...] }
 * Without apiBaseUrl it looks the book up on Open Library for the preview card.
 */
(function (global) {
  'use strict';

  var cfg = { searchInput: null, apiBaseUrl: '', onFound: null, lookup: null };
  var built = false, el = {}, stream = null, reader = null, raf = 0, locked = false, torchOn = false;
  var ZXING_URL = 'https://cdn.jsdelivr.net/npm/@zxing/library@0.21.3/umd/index.min.js';

  var CSS = '\
#bs-root{position:fixed;inset:0;z-index:99999;background:#000;display:none;flex-direction:column;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;color:#fff}\
#bs-root.open{display:flex}\
#bs-root *{box-sizing:border-box}\
#bs-video{position:absolute;inset:0;width:100%;height:100%;object-fit:cover}\
.bs-shade{position:absolute;inset:0;background:radial-gradient(ellipse 160px 100px at 50% 40%,transparent 98%,rgba(10,5,40,.75) 100%);pointer-events:none}\
.bs-bar{position:relative;display:flex;justify-content:space-between;padding:calc(env(safe-area-inset-top,0px) + 14px) 16px 0}\
.bs-ic{width:42px;height:42px;border-radius:50%;border:0;background:rgba(21,11,63,.7);color:#fff;font-size:18px;cursor:pointer;display:grid;place-items:center}\
.bs-ic.on{background:#FFD34D;color:#000}\
.bs-mid{position:relative;flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;margin-bottom:40px}\
.bs-box{position:relative;width:min(78vw,320px);height:190px}\
.bs-box i{position:absolute;width:34px;height:34px;border:4px solid #22D3EE;border-radius:6px}\
.bs-box i:nth-child(1){top:0;left:0;border-right:0;border-bottom:0}\
.bs-box i:nth-child(2){top:0;right:0;border-left:0;border-bottom:0}\
.bs-box i:nth-child(3){bottom:0;left:0;border-right:0;border-top:0}\
.bs-box i:nth-child(4){bottom:0;right:0;border-left:0;border-top:0}\
.bs-line{position:absolute;left:8px;right:8px;height:3px;border-radius:2px;background:#22D3EE;box-shadow:0 0 14px #22D3EE;animation:bs-sweep 2s ease-in-out infinite alternate}\
@keyframes bs-sweep{from{top:10px}to{top:176px}}\
@media (prefers-reduced-motion:reduce){.bs-line{animation:none;top:50%}}\
.bs-hint{margin-top:18px;padding:8px 16px;border-radius:20px;background:rgba(21,11,63,.8);font-size:14px;font-weight:600;text-align:center}\
.bs-bottom{position:relative;padding:14px 16px calc(env(safe-area-inset-bottom,0px) + 16px);background:rgba(21,11,63,.95);border-radius:24px 24px 0 0}\
.bs-sheet{display:none;background:#fff;color:#0B1330;border-radius:18px;padding:14px;margin-bottom:12px}\
.bs-sheet.show{display:block}\
.bs-row{display:flex;gap:12px;align-items:center}\
.bs-cover{width:54px;height:76px;border-radius:6px;object-fit:cover;background:#EEF2FF;flex:none}\
.bs-title{font-weight:700;font-size:16px;display:block}\
.bs-meta{color:#6B7280;font-size:13px}\
.bs-go{width:100%;margin-top:12px;height:46px;border:0;border-radius:14px;background:#2F7BFF;color:#fff;font-weight:700;font-size:15px;cursor:pointer}\
.bs-form{display:flex;gap:8px;margin:0}\
.bs-form input{flex:1;min-width:0;height:46px;border-radius:12px;border:1px solid rgba(255,255,255,.25);background:rgba(255,255,255,.08);color:#fff;padding:0 14px;font-size:15px;outline:none}\
.bs-form input::placeholder{color:#A9B4E0}\
.bs-form button{width:46px;border:0;border-radius:12px;background:#2F7BFF;color:#fff;font-size:18px;cursor:pointer}\
.bs-err{min-height:18px;margin-top:8px;font-size:13px;color:#FCA5A5}\
.bs-msg{position:absolute;inset:0;display:none;flex-direction:column;gap:12px;align-items:center;justify-content:center;text-align:center;padding:30px;background:#150B3F}\
.bs-msg.show{display:flex}\
.bs-msg button{height:44px;padding:0 24px;border:0;border-radius:12px;background:#2F7BFF;color:#fff;font-weight:700;cursor:pointer}\
.bs-trigger{flex:none;width:42px;height:42px;margin-left:6px;border:0;border-radius:12px;background:#2F7BFF;cursor:pointer;display:inline-grid;place-items:center;padding:0}';

  var HTML = '\
<video id="bs-video" playsinline muted></video><div class="bs-shade"></div>\
<div class="bs-bar"><button class="bs-ic" data-r="close" aria-label="Close">&#x2715;</button>\
<button class="bs-ic" data-r="torch" aria-label="Flashlight" hidden>&#x26A1;</button></div>\
<div class="bs-mid"><div class="bs-box"><i></i><i></i><i></i><i></i><div class="bs-line"></div></div>\
<div class="bs-hint" data-r="hint">Point at the barcode on the back cover</div></div>\
<div class="bs-bottom">\
<div class="bs-sheet" data-r="sheet"><div class="bs-row"><img class="bs-cover" data-r="cover" alt="">\
<div><span class="bs-title" data-r="title"></span><span class="bs-meta" data-r="meta"></span></div></div>\
<button class="bs-go" data-r="go">Start chapter tests &rarr;</button></div>\
<form class="bs-form" data-r="form"><input data-r="isbn" inputmode="numeric" placeholder="Or type ISBN manually" autocomplete="off">\
<button aria-label="Search ISBN">&rarr;</button></form>\
<div class="bs-err" data-r="err" aria-live="polite"></div></div>\
<div class="bs-msg" data-r="msg"><h3>Camera access needed</h3><p data-r="msgt"></p><button data-r="retry">Allow camera</button></div>';

  var ICON = '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="#fff" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M4 8V5a1 1 0 0 1 1-1h3M16 4h3a1 1 0 0 1 1 1v3M20 16v3a1 1 0 0 1-1 1h-3M8 20H5a1 1 0 0 1-1-1v-3M7 12h10"/></svg>';

  /* ---------- ISBN validation ---------- */
  function isIsbn(s) {
    s = s.replace(/[-\s]/g, '');
    var i, sum = 0;
    if (/^97[89]\d{10}$/.test(s)) {
      for (i = 0; i < 13; i++) sum += +s[i] * (i % 2 ? 3 : 1);
      return sum % 10 === 0;
    }
    if (/^\d{9}[\dXx]$/.test(s)) {
      for (i = 0; i < 10; i++) sum += (/x/i.test(s[i]) ? 10 : +s[i]) * (10 - i);
      return sum % 11 === 0;
    }
    return false;
  }

  /* ---------- book lookup ---------- */
  function lookup(isbn) {
    if (typeof cfg.lookup === 'function') return Promise.resolve(cfg.lookup(isbn));
    var fallback = { isbn: isbn, title: 'Book found', author: 'ISBN ' + isbn, cover: '' };
    if (cfg.apiBaseUrl) {
      return fetch(cfg.apiBaseUrl.replace(/\/$/, '') + '/books/' + encodeURIComponent(isbn))
        .then(function (r) { if (!r.ok) throw 0; return r.json(); })
        .catch(function () { return fallback; });
    }
    return fetch('https://openlibrary.org/api/books?bibkeys=ISBN:' + isbn + '&format=json&jscmd=data')
      .then(function (r) { return r.json(); })
      .then(function (d) {
        var b = d['ISBN:' + isbn];
        return b ? { isbn: isbn, title: b.title, author: (b.authors && b.authors[0] && b.authors[0].name) || '',
                     cover: (b.cover && b.cover.medium) || '' } : fallback;
      }).catch(function () { return fallback; });
  }

  /* ---------- build UI once ---------- */
  function build() {
    if (built) return;
    var st = document.createElement('style'); st.textContent = CSS; document.head.appendChild(st);
    var root = document.createElement('div');
    root.id = 'bs-root'; root.setAttribute('role', 'dialog'); root.setAttribute('aria-label', 'Book barcode scanner');
    root.innerHTML = HTML; document.body.appendChild(root);
    el.root = root; el.video = root.querySelector('#bs-video');
    root.querySelectorAll('[data-r]').forEach(function (n) { el[n.getAttribute('data-r')] = n; });
    el.close.onclick = close; el.retry.onclick = start;
    el.torch.onclick = function () {
      torchOn = !torchOn;
      stream.getVideoTracks()[0].applyConstraints({ advanced: [{ torch: torchOn }] }).catch(function () {});
      el.torch.classList.toggle('on', torchOn);
    };
    el.form.onsubmit = function (e) { e.preventDefault(); handle(el.isbn.value); };
    document.addEventListener('keydown', function (e) { if (e.key === 'Escape' && root.classList.contains('open')) close(); });
    built = true;
  }

  /* ---------- scan result ---------- */
  function handle(raw) {
    if (locked) return;
    var code = String(raw).replace(/[-\s]/g, '');
    if (!isIsbn(code)) { el.err.textContent = 'That is not a book ISBN. Use the barcode starting 978 or 979.'; return; }
    locked = true; el.err.textContent = '';
    if (navigator.vibrate) navigator.vibrate(60);
    el.hint.textContent = 'Barcode detected';
    lookup(code).then(function (book) {
      el.title.textContent = book.title || 'Book found';
      el.meta.textContent = book.author || ('ISBN ' + code);
      el.cover.src = book.cover || '';
      el.cover.style.visibility = book.cover ? 'visible' : 'hidden';
      el.sheet.classList.add('show');
      el.go.onclick = function () {
        close();
        window.dispatchEvent(new CustomEvent('book-scanned', { detail: book }));
        if (typeof cfg.onFound === 'function') cfg.onFound(book);
      };
    });
  }

  /* ---------- camera ---------- */
  function loadZXing() {
    return new Promise(function (res, rej) {
      if (global.ZXing) return res();
      var s = document.createElement('script'); s.src = ZXING_URL; s.onload = res; s.onerror = rej;
      document.head.appendChild(s);
    });
  }

  function start() {
    locked = false;
    el.sheet.classList.remove('show'); el.msg.classList.remove('show'); el.err.textContent = '';
    el.hint.textContent = 'Point at the barcode on the back cover';
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
      el.msgt.textContent = 'This browser cannot open the camera. Type the ISBN instead.';
      el.msg.classList.add('show'); return;
    }
    navigator.mediaDevices.getUserMedia({
      video: { facingMode: { ideal: 'environment' }, width: { ideal: 1280 }, height: { ideal: 720 } }
    }).then(function (s) {
      stream = s; el.video.srcObject = s;
      return el.video.play().then(function () {
        var caps = s.getVideoTracks()[0].getCapabilities ? s.getVideoTracks()[0].getCapabilities() : {};
        el.torch.hidden = !caps.torch;
        if ('BarcodeDetector' in global) {
          var det = new BarcodeDetector({ formats: ['ean_13', 'ean_8', 'upc_a'] });
          (function tick() {
            det.detect(el.video).then(function (r) { if (r[0]) handle(r[0].rawValue); }).catch(function () {});
            raf = requestAnimationFrame(tick);
          })();
        } else {
          return loadZXing().then(function () {
            var hints = new Map();
            hints.set(ZXing.DecodeHintType.POSSIBLE_FORMATS,
              [ZXing.BarcodeFormat.EAN_13, ZXing.BarcodeFormat.EAN_8, ZXing.BarcodeFormat.UPC_A]);
            hints.set(ZXing.DecodeHintType.TRY_HARDER, true);
            reader = new ZXing.BrowserMultiFormatReader(hints);
            reader.decodeFromVideoElement(el.video, function (r) { if (r) handle(r.getText()); });
          });
        }
      });
    }).catch(function () {
      var insecure = location.protocol === 'http:' && !/^(localhost|127\.)/.test(location.hostname);
      el.msgt.textContent = insecure ? 'The camera needs HTTPS. Open this site over https://.'
        : 'Allow the camera in your browser settings, then tap Allow camera.';
      el.msg.classList.add('show');
    });
  }

  function close() {
    cancelAnimationFrame(raf);
    if (reader) { reader.reset(); reader = null; }
    if (stream) { stream.getTracks().forEach(function (t) { t.stop(); }); stream = null; }
    torchOn = false; if (el.torch) el.torch.classList.remove('on');
    if (el.root) el.root.classList.remove('open');
  }

  function open(onFound) {
    if (typeof onFound === 'function') cfg.onFound = onFound;
    build(); el.root.classList.add('open'); start();
  }

  /* ---------- hook into the page ---------- */
  function attach() {
    document.addEventListener('click', function (e) {
      var t = e.target.closest && e.target.closest('[data-scan-book]');
      if (t) { e.preventDefault(); open(); }
    });
    if (cfg.searchInput) {
      var input = document.querySelector(cfg.searchInput);
      if (input && !input.parentNode.querySelector('.bs-trigger')) {
        var b = document.createElement('button');
        b.type = 'button'; b.className = 'bs-trigger'; b.setAttribute('aria-label', 'Scan book barcode');
        b.setAttribute('data-scan-book', ''); b.innerHTML = ICON;
        input.parentNode.style.display = input.parentNode.style.display || 'flex';
        input.parentNode.style.alignItems = 'center';
        input.parentNode.insertBefore(b, input.nextSibling);
      }
    }
  }

  global.BookScanner = {
    init: function (o) {
      for (var k in o) cfg[k] = o[k];
      if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', attach);
      else attach();
    },
    open: open, close: close, isValidIsbn: isIsbn
  };
})(window);
