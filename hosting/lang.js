// Мова сайту: українська для uk/ru/be (або якщо людина сама обрала), інакше англійська.
// На сторінці два блоки — data-lang="uk" і data-lang="en"; показуємо потрібний і додаємо перемикач UA/EN.
// Пошту для зв'язку англійський блок бере з українського (елементи .mail), щоб адреса була в одному місці.
(function () {
  var saved = null;
  try { saved = localStorage.getItem('dvoie_lang'); } catch (e) {}
  var q = /[?&]lang=(uk|en)/.exec(location.search);
  var lang = q ? q[1] : saved || (/^(uk|ru|be)/i.test(navigator.language || '') ? 'uk' : 'en');

  var src = document.querySelector('[data-lang="uk"] a[href^="mailto:"]');
  if (src) document.querySelectorAll('.mail').forEach(function (a) {
    a.href = src.href; a.textContent = src.href.replace(/^mailto:/, '').replace(/\?.*$/, '');
  });

  var titles = { uk: document.title, en: document.documentElement.getAttribute('data-title-en') || document.title };
  function apply(l) {
    lang = l;
    document.querySelectorAll('[data-lang]').forEach(function (b) { b.hidden = b.getAttribute('data-lang') !== l; });
    document.documentElement.lang = l;
    document.title = titles[l];
    btns.forEach(function (b) { b.textContent = l === 'en' ? 'Українська' : 'English'; });
    document.dispatchEvent(new CustomEvent('dvoie-lang', { detail: l }));
  }
  // Перемикачі — #langSwitch і .langSwitch (у шапці й у шторці nav.js); якщо жодного — плаваюча кнопка в кутку
  var btns = Array.prototype.slice.call(document.querySelectorAll('#langSwitch, .langSwitch'));
  if (!btns.length) {
    var b = document.createElement('button');
    b.style.cssText = 'position:fixed;right:14px;bottom:14px;z-index:9;border:1px solid rgba(128,128,128,.35);border-radius:12px;' +
      'padding:8px 14px;font:600 13px system-ui,sans-serif;cursor:pointer;background:rgba(30,28,48,.85);color:#fff;backdrop-filter:blur(8px)';
    document.body.appendChild(b);
    btns.push(b);
  }
  btns.forEach(function (b) {
    b.type = 'button';
    b.addEventListener('click', function () {
      var l = lang === 'en' ? 'uk' : 'en';
      try { localStorage.setItem('dvoie_lang', l); } catch (e) {}
      apply(l);
    });
  });
  apply(lang);
})();
