// Share-link landing page (functions/exercise.html): opens the exercise or programme in the app.
// Served as a file (not inline) so the pages can use a strict Content-Security-Policy.
(function () {
  var ANDROID_PACKAGE = 'com.example.chorevo';

  // /exercise/<id> or /program/<id>
  var match = location.pathname.match(/^\/(exercise|program)\/([^\/?#]+)/);
  var kind = match ? match[1] : '';
  var raw = match ? match[2] : '';
  // Same format as the function's parseShareTarget (no "/" or odd characters).
  var id = /^[A-Za-z0-9_-]{1,128}$/.test(raw) ? raw : '';
  var params = new URLSearchParams(location.search);
  var isAndroid = /android/i.test(navigator.userAgent);

  var openBtn = document.getElementById('open');
  var hint = document.getElementById('hint');
  var copyBtn = document.getElementById('copy');
  // An unavailable item has no buttons: nothing to open.
  if (!openBtn || !kind || !id) return;

  var schemeUrl = 'chorevo://' + kind + '/' + id;
  var fallback = location.origin + location.pathname + '?app=missing';
  var intentUrl = 'intent://' + kind + '/' + id +
    '#Intent;scheme=chorevo;package=' + ANDROID_PACKAGE +
    ';S.browser_fallback_url=' + encodeURIComponent(fallback) + ';end';
  openBtn.href = isAndroid ? intentUrl : schemeUrl;

  if (params.get('app') === 'missing') {
    hint.textContent = 'PhysioLens isn’t installed on this device yet.';
  } else if (isAndroid) {
    location.replace(intentUrl);
  }

  copyBtn.addEventListener('click', function () {
    var link = location.origin + location.pathname;
    if (navigator.clipboard) {
      navigator.clipboard.writeText(link).then(function () { hint.textContent = 'Link copied'; });
    } else {
      hint.textContent = link;
    }
  });
})();
