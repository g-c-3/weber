package io.github.g_c_3.ardour

// DECISIONS.md 309. The page view sits below Ardour's top bar and overlaps no bar or cutout, yet the engine reports a safe area of
// 52 css px at the top to pages whose viewport tag asks for viewport-fit=cover (3.7.5 to 3.8.0 traces); the chat site's menu then
// loses that padding when its full page replaces its shell. This script, run before the page's own scripts in the top frame, turns
// that one value into viewport-fit=auto, now and whenever the page sets its tag again, so the page's safe area is zero. Nothing
// else in the tag changes, nothing is read from the page and nothing is sent. After 20 rewrites it stops, like the desktop
// viewport script (DECISIONS.md 89).
object ViewportFit {
    const val SCRIPT = """
(function () {
  if (window.top !== window) return;
  var obs;
  var n = 0;
  var done = false;
  function fix() {
    if (done) return;
    var list = document.querySelectorAll('meta[name="viewport" i]');
    for (var i = 0; i < list.length; i++) {
      var m = list[i];
      var c = m.getAttribute('content');
      if (c && /viewport-fit\s*=\s*cover/i.test(c)) {
        if (++n > 20) { done = true; obs.disconnect(); return; }
        m.setAttribute('content', c.replace(/viewport-fit\s*=\s*cover/gi, 'viewport-fit=auto'));
      }
      obs.observe(m, { attributes: true, attributeFilter: ['content'] });
    }
  }
  obs = new MutationObserver(function () {
    fix();
    if (!done && document.head) obs.observe(document.head, { childList: true });
  });
  function setup() {
    if (!document.documentElement) return false;
    obs.observe(document.documentElement, { childList: true });
    if (document.head) obs.observe(document.head, { childList: true });
    fix();
    return true;
  }
  if (!setup()) {
    new MutationObserver(function (muts, o) { if (setup()) o.disconnect(); }).observe(document, { childList: true });
  }
})();
"""
}
