/*
 * Reklamsız Tube - reklam temizleyici
 * Sayfa kendi betiklerini çalıştırmadan ÖNCE enjekte edilir (MainActivity -> HTML içine gömülür).
 * Eski WebView'lerde de çalışsın diye bilerek ES5 sözdizimi (let/const/ok işareti/?. yok).
 *
 * Katmanlar:
 *  1) JSON.parse / fetch().json() / XHR(json) çıktısından reklam alanlarını siler
 *  2) ytInitialPlayerResponse gibi ilk yüklenen veriyi temizler
 *  3) Yedek: ekranda hâlâ reklam varsa "atla" düğmesine basar / reklamı sona sarar
 *
 * Konsol çıktıları logcat'te "RekTV" etiketiyle görünür (hata ayıklamak için).
 */
(function () {
  'use strict';
  if (window.__rekTvLoaded) { return; }
  window.__rekTvLoaded = true;

  function log(msg) {
    try { console.log('[RekTV] ' + msg); } catch (e) {}
  }

  // Nesneden komple silinecek anahtarlar (oynatıcı verisindeki reklam planı)
  var DROP_KEYS = {
    adPlacements: 1,
    adSlots: 1,
    playerAds: 1,
    adBreakHeartbeatParams: 1
  };

  // Listelerden çıkarılacak öğe türleri (ana sayfa/arama sonuçlarındaki reklam kartları)
  var DROP_ITEMS = {
    adSlotRenderer: 1,
    promotedSparklesWebRenderer: 1,
    promotedVideoRenderer: 1,
    compactPromotedVideoRenderer: 1,
    searchPyvRenderer: 1,
    displayAdRenderer: 1,
    mastheadAdRenderer: 1,
    videoMastheadAdV3Renderer: 1
  };

  // Hızlı ön kontrol: metinde bunlardan biri yoksa dolaşmaya gerek yok
  var MARKER = /adPlacements|adSlot|playerAds|adBreakHeartbeat|promotedSparkles|promotedVideo|compactPromoted|searchPyv|displayAd|mastheadAd|videoMastheadAd/;

  var removed = 0;

  function has(o, k) {
    return Object.prototype.hasOwnProperty.call(o, k);
  }

  function hasAdKey(o) {
    if (!o || typeof o !== 'object') { return false; }
    for (var k in DROP_ITEMS) {
      if (has(DROP_ITEMS, k) && has(o, k)) { return true; }
    }
    return false;
  }

  // Öğenin kendisi ya da bir-iki kat altındaki sarmalayıcısı reklam mı?
  function isAdItem(x) {
    if (!x || typeof x !== 'object') { return false; }
    if (hasAdKey(x)) { return true; }
    for (var k in x) {
      if (has(x, k)) {
        var c = x[k];
        if (c && typeof c === 'object' && (hasAdKey(c) || hasAdKey(c.content))) { return true; }
      }
    }
    return false;
  }

  function walk(o, depth) {
    if (!o || typeof o !== 'object' || depth > 14) { return; }

    if (Array.isArray(o)) {
      for (var i = o.length - 1; i >= 0; i--) {
        if (isAdItem(o[i])) {
          o.splice(i, 1);
          removed++;
        } else {
          walk(o[i], depth + 1);
        }
      }
      return;
    }

    for (var dk in DROP_KEYS) {
      if (has(DROP_KEYS, dk) && has(o, dk)) {
        delete o[dk];
        removed++;
      }
    }
    for (var key in o) {
      if (has(o, key)) {
        var v = o[key];
        if (v && typeof v === 'object') { walk(v, depth + 1); }
      }
    }
  }

  function clean(obj) {
    var before = removed;
    try { walk(obj, 0); } catch (e) { log('walk hatasi: ' + e); }
    if (removed !== before) { log('reklam alani silindi (toplam ' + removed + ')'); }
    return obj;
  }

  // 1a) JSON.parse
  try {
    var origParse = JSON.parse;
    JSON.parse = function (text) {
      var result = origParse.apply(this, arguments);
      try {
        if (typeof text === 'string' && MARKER.test(text)) { clean(result); }
      } catch (e) {}
      return result;
    };
  } catch (e) { log('JSON.parse kancasi kurulamadi: ' + e); }

  // 1b) fetch(...).json()
  try {
    if (window.Response && Response.prototype && Response.prototype.json) {
      var origJson = Response.prototype.json;
      Response.prototype.json = function () {
        return origJson.apply(this, arguments).then(function (r) { return clean(r); });
      };
    }
  } catch (e) { log('Response.json kancasi kurulamadi: ' + e); }

  // 1c) XMLHttpRequest, responseType = 'json'
  try {
    var desc = Object.getOwnPropertyDescriptor(XMLHttpRequest.prototype, 'response');
    if (desc && desc.get) {
      Object.defineProperty(XMLHttpRequest.prototype, 'response', {
        configurable: true,
        enumerable: desc.enumerable,
        get: function () {
          var v = desc.get.call(this);
          if (this.responseType === 'json' && v && typeof v === 'object' && !this.__rekDone) {
            this.__rekDone = true;
            clean(v);
          }
          return v;
        }
      });
    }
  } catch (e) { log('XHR kancasi kurulamadi: ' + e); }

  // 2) Sayfa içine gömülü ilk oynatıcı verisi
  try {
    var initial;
    Object.defineProperty(window, 'ytInitialPlayerResponse', {
      configurable: true,
      get: function () { return initial; },
      set: function (v) { initial = clean(v); }
    });
  } catch (e) {}

  // 3) Yedek katman: ekranda yine de reklam görünürse atla / sona sar.
  //    Seçiciler TAHMİNİDİR; logcat'teki "reklam goruldu" satırları gerçek sınıf
  //    adlarını gösterir, bir sonraki güncellemede seçicileri buna göre düzeltiriz.
  var SKIP_SELECTORS = [
    '.ytp-ad-skip-button',
    '.ytp-ad-skip-button-modern',
    '.ytp-skip-ad-button',
    'ytlr-skip-button-renderer',
    '[class*="skip-button"]'
  ];
  var AD_SELECTORS = [
    '.ad-showing',
    '.ytp-ad-player-overlay',
    '[class*="ad-interrupting"]',
    'ytlr-ad-player-overlay-renderer',
    'ytlr-ad-info-renderer'
  ];
  var lastAdLog = 0;
  var mutedByUs = false;

  function fallbackTick() {
    var adEl = null, i;
    for (i = 0; i < AD_SELECTORS.length; i++) {
      try { adEl = document.querySelector(AD_SELECTORS[i]); } catch (e) { adEl = null; }
      if (adEl) { break; }
    }
    if (!adEl) {
      // Reklam bitti: bizim kıstığımız sesi geri aç
      if (mutedByUs) {
        mutedByUs = false;
        var pv = document.querySelector('video');
        if (pv) { try { pv.muted = false; } catch (e4) {} }
      }
      return;
    }

    var now = Date.now();
    if (now - lastAdLog > 5000) {
      lastAdLog = now;
      log('reklam goruldu: <' + adEl.tagName.toLowerCase() + ' class="' + String(adEl.className).slice(0, 120) + '">');
    }

    for (i = 0; i < SKIP_SELECTORS.length; i++) {
      var btn = null;
      try { btn = document.querySelector(SKIP_SELECTORS[i]); } catch (e) {}
      if (btn && typeof btn.click === 'function') { try { btn.click(); } catch (e2) {} }
    }

    var v = document.querySelector('video');
    if (v && isFinite(v.duration) && v.duration > 0 && v.duration < 180) {
      try { v.muted = true; mutedByUs = true; v.currentTime = v.duration; } catch (e3) {}
    }
  }

  setInterval(fallbackTick, 600);
  log('yuklendi');
})();
