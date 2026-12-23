// Спільна навігація сайту: шторка-меню (кнопка ☰) на всіх сторінках, а на сторінках без своєї шапки — ще й верхня смуга
// з поверненням на головну. Підключати ПЕРЕД lang.js: той сховає зайву мову в доданих тут блоках data-lang
// і оживить кнопки .langSwitch. На головній (index.html) пункти-вкладки відкриваються без перезавантаження через window.dvoieOpen.
(function () {
  function t(uk, en) { return '<span data-lang="uk">' + uk + '</span><span data-lang="en" hidden>' + en + '</span>'; }
  var path = location.pathname.replace(/index\.html$/, '');
  var home = path === '/';

  var css = document.createElement('style');
  css.textContent =
    '.dv-top{position:sticky;top:0;z-index:30;display:flex;align-items:center;gap:12px;padding:10px 16px;' +
      'background:rgba(14,12,34,.86);backdrop-filter:blur(16px);-webkit-backdrop-filter:blur(16px);border-bottom:1px solid rgba(255,255,255,.1);' +
      'color:#F3F1FF;font:15px/1.4 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}' +
    '.dv-top .dv-home{display:flex;align-items:center;gap:9px;color:#F3F1FF;text-decoration:none;font-weight:700;font-size:18px}' +
    '.dv-top .dv-home img{width:32px;height:32px;border-radius:9px}' +
    '.dv-top .dv-home small{font-weight:500;font-size:13px;color:#B4AED6;margin-left:2px}' +
    '.dv-top .dv-sp{flex:1}' +
    '.dv-top .langSwitch{background:none;border:1px solid rgba(255,255,255,.16);color:#B4AED6;border-radius:11px;padding:7px 12px;font:inherit;font-size:13px;cursor:pointer}' +
    '.dv-burger{flex:none;width:42px;height:42px;display:inline-flex;align-items:center;justify-content:center;border-radius:12px;cursor:pointer;' +
      'background:rgba(255,255,255,.06);border:1px solid rgba(255,255,255,.14);color:#F3F1FF;padding:0}' +
    '.dv-burger:hover{background:rgba(139,115,255,.22)}' +
    '.dv-veil{position:fixed;inset:0;z-index:60;background:rgba(5,3,20,.55);backdrop-filter:blur(4px);-webkit-backdrop-filter:blur(4px);opacity:0;pointer-events:none;transition:opacity .25s}' +
    '.dv-drawer{position:fixed;top:0;right:0;bottom:0;z-index:61;width:min(360px,88vw);display:flex;flex-direction:column;overflow-y:auto;' +
      'background:radial-gradient(420px 260px at 100% 0%,rgba(139,115,255,.32),transparent 70%),radial-gradient(360px 260px at 0% 100%,rgba(224,107,176,.2),transparent 70%),#151230;' +
      'color:#F3F1FF;border-left:1px solid rgba(255,255,255,.1);box-shadow:-30px 0 80px rgba(0,0,0,.5);transform:translateX(102%);' +
      'transition:transform .3s cubic-bezier(.2,.8,.2,1);font:16px/1.45 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;padding:16px 16px 24px}' +
    '.dv-open .dv-veil{opacity:1;pointer-events:auto}.dv-open .dv-drawer{transform:none}' +
    '.dv-drawer .dv-head{display:flex;align-items:center;gap:10px;margin-bottom:14px}' +
    '.dv-drawer .dv-head img{width:38px;height:38px;border-radius:11px}.dv-drawer .dv-head b{font-size:19px;flex:1}' +
    '.dv-drawer .dv-x{width:40px;height:40px;border-radius:12px;border:1px solid rgba(255,255,255,.14);background:rgba(255,255,255,.05);color:#F3F1FF;font-size:22px;cursor:pointer;line-height:1}' +
    '.dv-drawer h4{margin:18px 6px 6px;font-size:12px;letter-spacing:.8px;text-transform:uppercase;color:#8F88B8;font-weight:600}' +
    '.dv-drawer a.dv-i{display:flex;align-items:center;gap:13px;padding:11px 12px;border-radius:14px;color:#F3F1FF;text-decoration:none;font-size:16px}' +
    '.dv-drawer a.dv-i i{font-style:normal;width:34px;height:34px;flex:none;display:flex;align-items:center;justify-content:center;border-radius:10px;background:rgba(255,255,255,.07);font-size:17px}' +
    '.dv-drawer a.dv-i:hover{background:rgba(255,255,255,.06)}' +
    '.dv-drawer a.dv-i[aria-current]{background:rgba(139,115,255,.22)}' +
    '.dv-drawer a.dv-i.sm{padding:8px 12px;font-size:15px;color:#CFC9EE}' +
    '.dv-drawer .dv-cta{display:flex;align-items:center;justify-content:center;gap:8px;margin:16px 4px 4px;padding:14px;border-radius:16px;color:#fff;text-decoration:none;font-weight:650;' +
      'background:linear-gradient(135deg,#8B73FF,#E06BB0);box-shadow:0 12px 30px rgba(139,115,255,.35)}' +
    '.dv-drawer .dv-foot{margin-top:auto;padding:20px 6px 0;display:flex;align-items:center;gap:10px;color:#8F88B8;font-size:13px}' +
    '.dv-drawer .dv-foot .langSwitch{background:none;border:1px solid rgba(255,255,255,.16);color:#CFC9EE;border-radius:11px;padding:8px 14px;font:inherit;cursor:pointer}' +
    'html,body{overflow-x:clip}html.dv-lock,html.dv-lock body{overflow:hidden}';
  document.head.appendChild(css);

  // Пункти: [вкладка головної або null, адреса, значок, укр, англ]
  var main = [
    ['overview', '/', '🏠', 'Головна', 'Home'],
    ['features', '/#features', '✨', 'Можливості', 'Features'],
    ['privacy', '/#privacy', '🔒', 'Безпека', 'Privacy'],
    ['faq', '/#faq', '💬', 'Питання', 'FAQ'],
    ['contacts', '/#contacts', '✉️', 'Контакти', 'Contact']
  ];
  var docs = [
    ['/terms.html', 'Угода користувача', 'Terms of Use'],
    ['/privacy.html', 'Конфіденційність', 'Privacy Policy'],
    ['/delete-account.html', 'Видалення акаунта', 'Delete account'],
    ['/child-safety.html', 'Безпека дітей', 'Child safety'],
    ['/licenses.html', 'Ліцензії', 'Licenses']
  ];
  var curTab = home ? (location.hash.slice(1) || 'overview') : null;

  var veil = document.createElement('div');
  veil.className = 'dv-veil';
  var dr = document.createElement('nav');
  dr.className = 'dv-drawer';
  dr.setAttribute('aria-label', 'Menu');
  dr.setAttribute('aria-hidden', 'true');
  dr.innerHTML =
    '<div class="dv-head"><img src="/img/icon-192.png" alt=""><b>Dvoie</b><button class="dv-x" type="button" aria-label="Close">×</button></div>' +
    main.map(function (m) {
      return '<a class="dv-i" data-tab="' + m[0] + '" href="' + m[1] + '"' + (curTab === m[0] ? ' aria-current="page"' : '') + '><i>' + m[2] + '</i>' + t(m[3], m[4]) + '</a>';
    }).join('') +
    '<a class="dv-cta" href="https://play.google.com/store/apps/details?id=ua.dvoie.chat" target="_blank" rel="noopener">⬇️ ' + t('Встановити з Google Play', 'Get it on Google Play') + '</a>' +
    '<h4>' + t('Документи', 'Documents') + '</h4>' +
    docs.map(function (d) {
      return '<a class="dv-i sm" href="' + d[0] + '"' + (path === d[0] ? ' aria-current="page"' : '') + '>' + t(d[1], d[2]) + '</a>';
    }).join('') +
    '<a class="dv-i sm" href="https://github.com/guns96x/dvoie" target="_blank" rel="noopener">' + t('Код на GitHub ↗', 'Code on GitHub ↗') + '</a>' +
    '<div class="dv-foot"><button class="langSwitch" type="button">English</button><span>© 2026 Dvoie</span></div>';

  var burger = document.createElement('button');
  burger.className = 'dv-burger';
  burger.type = 'button';
  burger.setAttribute('aria-label', 'Menu');
  burger.setAttribute('aria-expanded', 'false');
  burger.innerHTML = '<svg width="20" height="20" viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M3 5h14M3 10h14M3 15h9"/></svg>';

  // Шапка: на головній — своя (.bar), на інших сторінках — смуга «‹ Dvoie · на головну»
  var bar = document.querySelector('header.top .bar');
  if (bar) bar.appendChild(burger);
  else {
    var top = document.createElement('header');
    top.className = 'dv-top';
    top.innerHTML = '<a class="dv-home" href="/"><img src="/img/icon-192.png" alt="">Dvoie<small>' + t('‹ на головну', '‹ home') + '</small></a>' +
      '<span class="dv-sp"></span><button class="langSwitch" type="button">English</button>';
    top.appendChild(burger);
    document.body.insertBefore(top, document.body.firstChild);
    // Смуга на всю ширину навіть там, де в body є відступи
    var cs = getComputedStyle(document.body), pt = cs.paddingTop, pl = cs.paddingLeft, pr = cs.paddingRight;
    top.style.margin = '-' + pt + ' -' + pr + ' ' + pt + ' -' + pl;
  }
  document.body.appendChild(veil);
  document.body.appendChild(dr);

  function setOpen(on) {
    document.documentElement.classList.toggle('dv-open', on);
    document.documentElement.classList.toggle('dv-lock', on);
    burger.setAttribute('aria-expanded', on);
    dr.setAttribute('aria-hidden', !on);
    if (on) dr.querySelector('.dv-x').focus();
  }
  burger.addEventListener('click', function () { setOpen(true); });
  veil.addEventListener('click', function () { setOpen(false); });
  dr.querySelector('.dv-x').addEventListener('click', function () { setOpen(false); });
  document.addEventListener('keydown', function (e) { if (e.key === 'Escape') setOpen(false); });

  // На головній вкладки відкриваються на місці; на інших сторінках — звичайний перехід за адресою
  dr.querySelectorAll('a[data-tab]').forEach(function (a) {
    a.addEventListener('click', function (e) {
      if (!window.dvoieOpen) return;
      e.preventDefault();
      setOpen(false);   // спершу зняти блокування прокрутки, інакше сторінка не доїде до вкладки
      window.dvoieOpen(a.dataset.tab);
    });
  });
  document.addEventListener('dvoie-tab', function (e) {
    dr.querySelectorAll('a[data-tab]').forEach(function (a) {
      if (a.dataset.tab === e.detail) a.setAttribute('aria-current', 'page'); else a.removeAttribute('aria-current');
    });
  });
  dr.querySelectorAll('a:not([data-tab])').forEach(function (a) { a.addEventListener('click', function () { setOpen(false); }); });
})();
