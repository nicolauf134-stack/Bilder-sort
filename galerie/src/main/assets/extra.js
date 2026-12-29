/* Galerie 1.11 – Zusatz: Wisch-Duell, Sternenhimmel, Zuletzt hinzugefügt, schöneres ⋮-Menü, Bild verbessern.
   Wird von der App nach dem Laden der Seite eingefügt (die Hauptseite bleibt unverändert). */
(function () {
  if (window.__extra) return; window.__extra = 1;
  const A = window.Android;
  const J = (s) => { try { return JSON.parse(s) } catch (e) { return null } };

  // ---------- Stil ----------
  const css = document.createElement('style');
  css.textContent = `
#ex{position:fixed;inset:0;z-index:55;background:var(--bg,#0b0d12);display:none;flex-direction:column}
#ex .exkopf{display:flex;align-items:center;gap:10px;padding:10px 12px;border-bottom:1px solid #1d2130}
#ex .exkopf h2{margin:0;font-size:18px;flex:1}
#ex .exkopf button{background:var(--panel2,#1d212c);border:1px solid var(--line,#272c39);color:inherit;border-radius:12px;padding:8px 12px;font-size:15px}
#ex .exinhalt{flex:1;overflow-y:auto;padding:10px 12px 30px}
.exreihe{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin-top:10px}
.exkachel{background:var(--panel,#151821);border:1px solid #232836;border-radius:16px;padding:12px 8px;text-align:center;cursor:pointer}
.exkachel:active{transform:scale(.97)}.exkachel .e{font-size:26px}.exkachel b{display:block;font-size:13.5px;margin-top:4px}.exkachel span{font-size:11.5px;color:#9097a8}
.dk2{position:relative;border-radius:18px;overflow:hidden;background:#000;height:calc((100dvh - 200px)/2);border:2px solid transparent;transition:transform .15s,opacity .25s,border-color .15s;margin-bottom:8px}
.dk2 img{width:100%;height:100%;object-fit:contain;display:block}.dk2.sieg{border-color:#3ecf8e;transform:scale(1.02)}.dk2.verl{opacity:.25;transform:scale(.97)}
.dk2 .gr{position:absolute;right:8px;top:8px;width:40px;height:40px;border-radius:12px;background:#000a;display:flex;align-items:center;justify-content:center;font-size:17px}
.exleiste{display:flex;gap:8px;flex-wrap:wrap;align-items:center}
.exleiste button{background:var(--panel2,#1d212c);border:1px solid var(--line,#272c39);color:inherit;border-radius:12px;padding:9px 12px;font-size:14px}
.exgrid{display:grid;grid-template-columns:repeat(3,1fr);gap:3px}
.exgrid div{position:relative;aspect-ratio:1;background:#151821;overflow:hidden;border-radius:4px}
.exgrid img{width:100%;height:100%;object-fit:cover}
.exgrid span{position:absolute;left:4px;bottom:4px;background:#000a;color:#fff;font-size:10.5px;padding:1px 5px;border-radius:6px}
.exhin{color:#9097a8;font-size:13px;line-height:1.4;margin:6px 0 10px}
#exhimmel{position:relative;flex:1;touch-action:none;background:radial-gradient(ellipse at 30% 20%,#1b1f3a 0%,#0a0c18 55%,#04050b 100%)}
#exhimmel canvas{position:absolute;inset:0;width:100%;height:100%}
#exhimmel .hl{position:absolute;left:10px;bottom:12px;display:flex;gap:8px}
#exhimmel .hl button{background:#1d212ccc;border:1px solid #39405a;color:#fff;border-radius:12px;padding:9px 13px;font-size:15px}
#exhimmel .info{position:absolute;left:10px;top:10px;right:10px;font-size:12px;color:#c9cff0;background:#0008;padding:6px 10px;border-radius:10px}
.menu2{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;padding:4px 12px 16px}
.menu2 h6{grid-column:1/-1;margin:10px 2px 0;font-size:11.5px;color:#9097a8;font-weight:600;text-transform:uppercase;letter-spacing:.04em}
.menu2 .k{display:flex;flex-direction:column;align-items:center;gap:6px;padding:13px 4px;border-radius:16px;background:var(--panel2,#1d212c);border:1px solid var(--line,#272c39);font-size:12.5px;text-align:center;cursor:pointer;line-height:1.2}
.menu2 .k:active{transform:scale(.96)}.menu2 .k .i{font-size:23px}.menu2 .k.rot{color:#ff8a96}
.vgl2{position:relative;border-radius:14px;overflow:hidden;background:#000;touch-action:none;margin:0 12px}
.vgl2 img{display:block;width:100%;max-height:58vh;object-fit:contain}.vgl2 .ob{position:absolute;inset:0;clip-path:inset(0 0 0 50%)}
.vgl2 .st{position:absolute;top:0;bottom:0;left:50%;width:3px;background:#fff;box-shadow:0 0 6px #000;transform:translateX(-50%)}
.vgl2 .lb2{position:absolute;top:8px;padding:3px 9px;border-radius:9px;background:#000a;font-size:12px}`;
  document.head.appendChild(css);

  const ex = document.createElement('div'); ex.id = 'ex';
  ex.innerHTML = '<div class="exkopf"><button id="exzu">‹</button><h2 id="extitel"></h2><span id="exrechts"></span></div><div class="exinhalt" id="exinhalt"></div>';
  document.body.appendChild(ex);
  const exAuf = (titel, html, rechts) => { if (window.HI2) HI2.aus = true; const i0 = document.getElementById('exinhalt'); i0.style.padding = ''; i0.style.display = ''; ex.style.display = 'flex'; document.getElementById('extitel').textContent = titel;
    document.getElementById('exrechts').innerHTML = rechts || ''; const i = document.getElementById('exinhalt'); i.innerHTML = html; i.scrollTop = 0; return i };
  const exZu = () => { ex.style.display = 'none'; if (window.HI2) HI2.aus = true; const i = document.getElementById('exinhalt'); if (i) { i.style.padding = ''; i.style.display = ''; i.innerHTML = '' } };
  document.getElementById('exzu').onclick = exZu;

  // Zurück-Taste & Sperre: zuerst unsere Ansicht schließen
  const altZurueck = window.zurueck;
  window.zurueck = function () {
    if (typeof gesperrt !== 'undefined' && gesperrt) return altZurueck();
    const lb = document.getElementById('lb'), menu = document.getElementById('menu');
    if ((lb && lb.style.display === 'flex') || (menu && menu.style.display === 'flex')) return altZurueck();
    if (ex.style.display === 'flex') { exZu(); return true }
    return altZurueck();
  };
  const altSperren = window.sperren;
  if (altSperren) window.sperren = function () { exZu(); return altSperren.apply(this, arguments) };

  // Foto groß ansehen (nutzt die normale Ansicht der App)
  function ansehen(id, liste) {
    try { aktuell = (liste || [id]).map(x => ({ id: x })); lbModus = 'aehnlich'; lbAufId(id) } catch (e) {}
  }
  function grid(ids, label) {
    return '<div class="exgrid">' + ids.map((o) => { const id = o.id || o; return `<div data-id="${id}"><img loading="lazy" src="/thumb/${id}">${label && o.p != null ? `<span>${o.p}</span>` : ''}</div>` }).join('') + '</div>';
  }
  function gridKlick(el, ids) {
    el.addEventListener('click', (e) => { const d = e.target.closest('[data-id]'); if (d) ansehen(+d.dataset.id, ids.map(o => o.id || o)) });
  }

  // ---------- Startseite: drei Kacheln ----------
  function kacheln() {
    if (document.getElementById('exreihe')) return;
    const k = document.querySelector('#app .kacheln'); if (!k) return;
    const nach = document.getElementById('kikarte') || k;
    const d = document.createElement('div'); d.className = 'exreihe'; d.id = 'exreihe';
    d.innerHTML = '<div class="exkachel" data-x="duell"><div class="e">⚔️</div><b>Wisch-Duell</b><span>Geschmack trainieren</span></div>' +
      '<div class="exkachel" data-x="himmel"><div class="e">✨</div><b>Sternenhimmel</b><span>Fotos als Galaxie</span></div>' +
      '<div class="exkachel" data-x="zuletzt"><div class="e">🕘</div><b>Zuletzt</b><span>100 neueste</span></div>';
    d.onclick = (e) => { const t = e.target.closest('[data-x]'); if (!t) return; ({ duell: zeigeDuell, himmel: zeigeHimmel, zuletzt: zeigeZuletzt })[t.dataset.x]() };
    nach.insertAdjacentElement('afterend', d);
  }
  new MutationObserver(kacheln).observe(document.getElementById('app') || document.body, { childList: true });
  kacheln();

  // ---------- Zuletzt hinzugefügt ----------
  function zeigeZuletzt() {
    const ids = J(A.zuletzt()) || [];
    const i = exAuf('🕘 Zuletzt hinzugefügt', `<div class="exhin">Die ${ids.length} neuesten Fotos. Kommt ein neues dazu, rutscht das älteste raus – die Originale bleiben, wo sie sind.</div>` + grid(ids));
    gridKlick(i, ids);
  }

  // ---------- Wisch-Duell ----------
  let DP = null, belegt = false;
  function zeigeDuell() {
    exAuf('⚔️ Wisch-Duell', '<div id="dfeld"></div><div class="exleiste"><button id="dgleich">🤷 Gleich / überspringen</button><button id="dzur">↩</button><button id="dbeste">🏆 Meine besten</button></div><div class="exhin" id="dstand"></div>');
    document.getElementById('dgleich').onclick = () => waehle(0);
    document.getElementById('dzur').onclick = () => { A.duellZurueck(); toast('↩ Letzte Wahl entfernt'); neu() };
    document.getElementById('dbeste').onclick = zeigeBeste;
    neu();
  }
  function neu() {
    DP = J(A.duellPaar()); belegt = false;
    const f = document.getElementById('dfeld'); if (!f) return;
    if (!DP || DP.fehler) { f.innerHTML = `<div class="exhin">${esc((DP && DP.fehler) || 'Fehler')}</div>`; return }
    f.innerHTML = [DP.a, DP.b].map((id, k) => `<div class="dk2" id="dd${k}" data-w="${id}"><img src="/bild/${id}"><span class="gr" data-g="${id}">🔍</span></div>`).join('');
    f.onclick = (e) => { const g = e.target.closest('[data-g]'); if (g) { ansehen(+g.dataset.g, [DP.a, DP.b]); return } const w = e.target.closest('[data-w]'); if (w) waehle(+w.dataset.w) };
    document.getElementById('dstand').textContent = `${fmt(DP.anzahl)} Duelle gespielt. Tippe das Foto an, das dir besser gefällt. Beim nächsten Verbinden mit dem PC lernt die KI daraus deinen Geschmack.`;
  }
  function waehle(g) {
    if (belegt || !DP || DP.fehler) return; belegt = true;
    if (g) { document.getElementById('dd' + (g === DP.a ? 0 : 1)).classList.add('sieg'); document.getElementById('dd' + (g === DP.a ? 1 : 0)).classList.add('verl') }
    A.duellSpeichern(DP.a, DP.b, g);
    setTimeout(neu, g ? 300 : 50);
  }
  function zeigeBeste() {
    const j = J(A.duellBeste()) || { bilder: [] };
    const i = exAuf('🏆 Deine besten Fotos', `<div class="exhin">${j.quelle === 'pc' ? 'Nach dem Geschmack, den die KI auf deinem PC aus deinen Duellen gelernt hat (Zahl = Punkte).' : 'Deine häufigsten Duell-Gewinner (Zahl = Siege). Mit dem PC verbunden lernt die KI deinen Geschmack und findet auch Fotos, die noch nie im Duell waren.'}</div>` +
      (j.bilder.length ? grid(j.bilder, true) : '<div class="exhin">Spiel erst ein paar Duelle. ⚔️</div>'),
      '<button id="dneuladen">↻</button>');
    gridKlick(i, j.bilder);
    const b = document.getElementById('dneuladen'); if (b) b.onclick = () => { A.abgleich(); toast('Gleiche mit dem PC ab …'); setTimeout(() => { if (ex.style.display === 'flex' && document.getElementById('dneuladen')) zeigeBeste() }, 6000) };
  }

  // ---------- Sternenhimmel ----------
  let HI2 = null; window.HI2 = null;
  function zeigeHimmel() {
    ex.style.display = 'flex'; document.getElementById('extitel').textContent = '✨ Sternenhimmel';
    document.getElementById('exrechts').innerHTML = '<button id="hlad">↻</button>';
    const inh = document.getElementById('exinhalt'); inh.style.padding = '0'; inh.style.display = 'flex';
    inh.innerHTML = '<div id="exhimmel" style="flex:1;min-height:100%"><canvas id="hc"></canvas><div class="info" id="hi"></div><div class="hl"><button id="hp">＋</button><button id="hm">－</button><button id="hr">⟳</button><button id="hz">🎲</button></div></div>';
    document.getElementById('hlad').onclick = () => { A.abgleich(); toast('Lade den Sternenhimmel vom PC …'); setTimeout(() => { if (ex.style.display === 'flex' && document.getElementById('exhimmel')) zeigeHimmel() }, 8000) };
    const d = J(A.himmel());
    if (!d || d.fehlt || !d.ids || !d.ids.length) {
      document.getElementById('hi').textContent = 'Der Sternenhimmel wird auf dem PC berechnet. Verbinde dich einmal mit dem PC (gleiches WLAN, Programm läuft) und tippe oben auf ↻.';
      return;
    }
    const n = d.ids.length;
    HI2 = window.HI2 = { d, n, aus: false, s: 1, ox: 0, oy: 0, cache: new Map(), x: Float32Array.from(d.x), y: Float32Array.from(d.y),
      farben: d.cl.map((c, i) => `hsl(${(i * 137.5) % 360} 80% ${62 + ((i * 7) % 14)}%)`),
      hinter: Array.from({ length: 160 }, () => [Math.random(), Math.random(), Math.random() * 1.1 + .2, Math.random()]) };
    let a = Infinity, b = -Infinity, c = Infinity, e = -Infinity;
    for (let i = 0; i < n; i++) { a = Math.min(a, HI2.x[i]); b = Math.max(b, HI2.x[i]); c = Math.min(c, HI2.y[i]); e = Math.max(e, HI2.y[i]) }
    HI2.box = [a, b, c, e]; HI2.zelle = 40; HI2.raster = new Map();
    for (let i = 0; i < n; i++) { const k = Math.floor(HI2.x[i] / 40) + ',' + Math.floor(HI2.y[i] / 40); if (!HI2.raster.has(k)) HI2.raster.set(k, []); HI2.raster.get(k).push(i) }
    document.getElementById('hi').textContent = `✨ ${fmt(n)} Fotos · ${d.cl.length} Sternhaufen · ziehen = bewegen · zwei Finger = zoomen · Stern antippen = Foto`;
    const cv = document.getElementById('hc');
    const reset = () => { const W = cv.clientWidth, H = cv.clientHeight; HI2.s = Math.min(W / (b - a + 40), H / (e - c + 40)); HI2.ox = W / 2 - (a + b) / 2 * HI2.s; HI2.oy = H / 2 - (c + e) / 2 * HI2.s };
    const zoom = (f, cx, cy) => { cx = cx ?? cv.clientWidth / 2; cy = cy ?? cv.clientHeight / 2; const s2 = Math.max(.02, Math.min(40, HI2.s * f)); HI2.ox = cx - (cx - HI2.ox) * s2 / HI2.s; HI2.oy = cy - (cy - HI2.oy) * s2 / HI2.s; HI2.s = s2 };
    document.getElementById('hp').onclick = () => zoom(1.6); document.getElementById('hm').onclick = () => zoom(1 / 1.6); document.getElementById('hr').onclick = reset;
    document.getElementById('hz').onclick = () => { const i = Math.floor(Math.random() * n); HI2.s = Math.max(HI2.s, 9); HI2.ox = cv.clientWidth / 2 - HI2.x[i] * HI2.s; HI2.oy = cv.clientHeight / 2 - HI2.y[i] * HI2.s; HI2.blink = i; HI2.blinkT = performance.now() };
    setTimeout(() => { reset(); requestAnimationFrame(malen) }, 30);
    const bild = (id) => { let im = HI2.cache.get(id); if (!im) { if (HI2.cache.size > 500) HI2.cache.delete(HI2.cache.keys().next().value); im = new Image(); im.src = '/thumb/' + id; HI2.cache.set(id, im) } return im };
    function malen(t) {
      if (!HI2 || HI2.aus || ex.style.display !== 'flex') return;
      const dpr = window.devicePixelRatio || 1, W = cv.clientWidth, H = cv.clientHeight;
      if (cv.width !== W * dpr || cv.height !== H * dpr) { cv.width = W * dpr; cv.height = H * dpr }
      const g = cv.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, W, H);
      for (const [hx, hy, r, p] of HI2.hinter) { g.globalAlpha = .25 + .35 * Math.abs(Math.sin(t / 1400 + p * 9)); g.fillStyle = '#cfd6ff'; g.beginPath(); g.arc(hx * W, hy * H, r, 0, 7); g.fill() }
      g.globalAlpha = 1;
      const s = HI2.s, ox = HI2.ox, oy = HI2.oy, F = HI2.farben, cc = d.c, gr = s * 7.5, mitBild = gr >= 26; let gemalt = 0;
      if (!mitBild) for (let k = 0; k < d.cl.length; k++) { const cl = d.cl[k], X = cl.x * s + ox, Y = cl.y * s + oy, R = cl.r * s * 1.25; if (X < -R || Y < -R || X > W + R || Y > H + R) continue;
        const rg = g.createRadialGradient(X, Y, 0, X, Y, R); rg.addColorStop(0, F[k].replace('hsl', 'hsla').replace(')', ' / .16)')); rg.addColorStop(1, 'transparent'); g.fillStyle = rg; g.beginPath(); g.arc(X, Y, R, 0, 7); g.fill() }
      const rs = Math.max(.8, Math.min(3.2, s * 1.1));
      for (let i = 0; i < n; i++) { const X = HI2.x[i] * s + ox, Y = HI2.y[i] * s + oy; if (X < -60 || Y < -60 || X > W + 60 || Y > H + 60) continue;
        if (mitBild && gemalt < 260) { const im = bild(d.ids[i]), q = Math.min(gr, 140); if (im.complete && im.naturalWidth) { const f = q / Math.max(im.naturalWidth, im.naturalHeight); g.drawImage(im, X - im.naturalWidth * f / 2, Y - im.naturalHeight * f / 2, im.naturalWidth * f, im.naturalHeight * f) } else { g.fillStyle = F[cc[i]]; g.fillRect(X - q / 4, Y - q / 4, q / 2, q / 2) } gemalt++; continue }
        g.fillStyle = F[cc[i]]; g.globalAlpha = .85; g.beginPath(); g.arc(X, Y, rs, 0, 7); g.fill() }
      g.globalAlpha = 1;
      if (!mitBild) { g.font = '600 12px system-ui'; g.textAlign = 'center'; for (const cl of d.cl) { if (!cl.name || cl.n < 8 || cl.r * s < 18) continue; const X = cl.x * s + ox, Y = (cl.y - cl.r) * s + oy - 6; if (X < 0 || Y < 0 || X > W || Y > H) continue; const w = g.measureText(cl.name).width + 12; g.fillStyle = '#000a'; g.fillRect(X - w / 2, Y - 13, w, 18); g.fillStyle = '#e8ebff'; g.fillText(cl.name, X, Y) } }
      if (HI2.blink != null) { const dt = t - HI2.blinkT; if (dt < 2500) { g.strokeStyle = '#fff'; g.lineWidth = 2; g.globalAlpha = 1 - dt / 2500; g.beginPath(); g.arc(HI2.x[HI2.blink] * s + ox, HI2.y[HI2.blink] * s + oy, 10 + dt / 60, 0, 7); g.stroke(); g.globalAlpha = 1 } }
      requestAnimationFrame(malen);
    }
    function treffer(px, py) { const s = HI2.s, wx = (px - HI2.ox) / s, wy = (py - HI2.oy) / s, rad = Math.max(8 / s, (s * 7.5 >= 26 ? Math.min(s * 7.5, 140) / 2 : 10) / s); let best = -1, bd = Infinity;
      for (let gx = Math.floor((wx - rad) / 40); gx <= Math.floor((wx + rad) / 40); gx++) for (let gy = Math.floor((wy - rad) / 40); gy <= Math.floor((wy + rad) / 40); gy++)
        for (const i of HI2.raster.get(gx + ',' + gy) || []) { const q = (HI2.x[i] - wx) ** 2 + (HI2.y[i] - wy) ** 2; if (q < bd && q <= rad * rad) { bd = q; best = i } }
      return best }
    const P = new Map(); let weg = 0, st = null;
    cv.addEventListener('pointerdown', (ev) => { cv.setPointerCapture(ev.pointerId); P.set(ev.pointerId, { x: ev.clientX, y: ev.clientY }); weg = 0; st = { t: Date.now() } });
    cv.addEventListener('pointermove', (ev) => { if (!P.has(ev.pointerId)) return; const alt = P.get(ev.pointerId), r = cv.getBoundingClientRect();
      if (P.size === 1) { HI2.ox += ev.clientX - alt.x; HI2.oy += ev.clientY - alt.y; weg += Math.abs(ev.clientX - alt.x) + Math.abs(ev.clientY - alt.y) }
      else if (P.size === 2) { const [p1, p2] = [...P.values()], o = p1 === alt ? p2 : p1, d0 = Math.hypot(alt.x - o.x, alt.y - o.y), d1 = Math.hypot(ev.clientX - o.x, ev.clientY - o.y);
        if (d0 > 10) zoom(d1 / d0, (ev.clientX + o.x) / 2 - r.left, (ev.clientY + o.y) / 2 - r.top); weg += 20 }
      P.set(ev.pointerId, { x: ev.clientX, y: ev.clientY }) });
    cv.addEventListener('pointerup', (ev) => { P.delete(ev.pointerId); if (st && weg < 8 && Date.now() - st.t < 500 && P.size === 0) { const r = cv.getBoundingClientRect(), i = treffer(ev.clientX - r.left, ev.clientY - r.top); if (i >= 0) ansehen(d.ids[i]); else zoom(1.8, ev.clientX - r.left, ev.clientY - r.top) } st = null });
    cv.addEventListener('pointercancel', (ev) => { P.delete(ev.pointerId); st = null });
  }

  // ---------- Schöneres ⋮-Menü + Bild verbessern ----------
  window.menuAuf = async function (id) {
    if (!id) return;
    const j = await api('/api/info?id=' + id); menuInfo = j;
    const o = j.ordner || [], normale = o.filter(x => !(PM[x.id] && PM[x.id].unwichtig)), inUnw = o.length > normale.length;
    const k = (ic, t, fn, kl) => `<div class="k ${kl || ''}" onclick="${fn}"><span class="i">${ic}</span>${t}</div>`;
    document.getElementById('menubox').innerHTML = '<div class="griff"></div><div class="menu2">' +
      '<h6>Foto</h6>' +
      k(j.favorit ? '💔' : '❤️', j.favorit ? 'Kein Favorit mehr' : 'Favorit', `menuFav(${id},${!j.favorit})`) +
      k('≈', 'Ähnliche', `menuZu();lbZu();location.hash='#/aehnlich/${id}/'`) +
      k('ℹ️', 'Details', `menuZu();detailsAuf(${id})`) +
      '<h6>Ordnen</h6>' +
      k('📁', o.length ? 'Verschieben' : 'Zuordnen', `menuVerschieben(${id})`) +
      (normale.length === 1 ? k('🖼️', 'Als Ordner-Bild', `menuCover(${id},${normale[0].id})`) : '') +
      (o.length === 1 ? k('↩️', 'Aus Ordner entfernen', `menuEntfernen(${id},${o[0].id})`) : '') +
      (inUnw ? '' : k('😴', 'Unwichtig', `menuUnwichtig(${id})`)) +
      '<h6>Bearbeiten (als Kopie)</h6>' +
      k('✨', 'Verbessern', `menuZu();verbessern2(${id},'auto')`) +
      k('☀️', 'Heller', `menuZu();verbessern2(${id},'hell')`) +
      k('🔪', 'Schärfer', `menuZu();verbessern2(${id},'scharf')`) +
      k('🌅', 'Wärmer', `menuZu();verbessern2(${id},'warm')`) +
      k('🦷', 'Gebiss', `menuZu();gebissAuf(${id})`) +
      k('⚔️', 'Im Duell', `menuZu();lbZu();duellMit2(${id})`) +
      k('🗑️', 'Löschen', `menuLoeschen(${id})`, 'rot') +
      '</div>' +
      (o.length > 1 ? `<div class="exhin" style="padding:0 14px 14px">In ${o.length} Ordnern: ${o.map(x => esc(x.name)).join(', ')} – zum Entfernen „Verschieben“ nutzen.</div>` : '');
    document.getElementById('menu').style.display = 'flex';
  };
  window.duellMit2 = function (id) { zeigeDuell(); const p = J(A.duellPaar()); if (p && !p.fehler) { DP = { ...p, a: id, b: p.b === id ? p.a : p.b }; const f = document.getElementById('dfeld');
    f.innerHTML = [DP.a, DP.b].map((x, k) => `<div class="dk2" id="dd${k}" data-w="${x}"><img src="/bild/${x}"><span class="gr" data-g="${x}">🔍</span></div>`).join('') } };
  window.verbessern2 = function (id, art) {
    toast('✨ Bearbeite eine Kopie …');
    setTimeout(() => {
      const r = J(A.verbessern(id, art));
      if (!r || r.fehler) { toast('Fehler: ' + ((r && r.fehler) || '?')); return }
      const box = document.getElementById('infobox');
      box.innerHTML = `<div class="griff"></div><div style="padding:4px 14px 8px;display:flex;justify-content:space-between;align-items:center"><b>✨ Vorher / Nachher</b><span class="exhin" style="margin:0">schieben zum Vergleichen</span></div>
<div class="vgl2" id="vg2"><img src="/bild/${id}"><img class="ob" src="${r.vorschau}"><div class="st"></div><span class="lb2" style="left:8px">Original</span><span class="lb2" style="right:8px">Verbessert</span></div>
<div class="exhin" style="padding:8px 14px 16px">Gespeichert als Kopie neben dem Original:<br><b>${esc(r.datei)}</b><br>${esc(r.ordner || '')}<br>Das Original bleibt unverändert.</div>`;
      document.getElementById('info').style.display = 'flex';
      const v = document.getElementById('vg2'), setz = (x) => { const b = v.getBoundingClientRect(), p = Math.max(0, Math.min(100, (x - b.left) / b.width * 100)); v.querySelector('.ob').style.clipPath = `inset(0 0 0 ${p}%)`; v.querySelector('.st').style.left = p + '%' };
      v.addEventListener('pointerdown', (e) => { v.setPointerCapture(e.pointerId); setz(e.clientX) }); v.addEventListener('pointermove', (e) => { if (e.buttons || e.pointerType === 'touch') setz(e.clientX) });
    }, 30);
  };
})();

/* 1.11.3: Bilder aus „Zähne Nahaufnahme“ werden beim Zuordnen verschoben – sie verlassen den Zähne-Ordner.
   Gilt beim Swipen und in der großen Ansicht (auch im Zähne-Ordner selbst). Rückgängig legt sie zurück. */
(function () {
  if (window.__zahnVerschieben || typeof swAktion !== 'function') return; window.__zahnVerschieben = 1;
  const zahnId = () => { const p = P.find(x => x.name === 'Zähne Nahaufnahme'); return p ? p.id : 0 };
  const zahnVon = (b) => { const z = zahnId(); return z && b && (b.z || (lbModus === 'person' && aktPid === z)) ? z : 0 };
  window.swAusZaehne = async function (b, ziel) { const z = zahnVon(b); if (!z || z === ziel) return 0; await api('/api/entfernen', { person: z, bilder: [b.id] }); return z };
  swAktion = async function (a) { const b = swList[swPos]; if (!b) return;
    if (a === 'weiter') { await swWeg('links'); swVerlauf.push({ id: b.id, a: 'weiter' }); swPos++; swRender() }
    else if (a === 'unw') { await swWeg('oben'); const j = await api('/api/unwichtig', { bilder: [b.id] }); const zp = await swAusZaehne(b, j.id); swVerlauf.push({ id: b.id, a: 'unw', ziel: j.id, zahn: zp }); swPos++; toast('💤 Unwichtig'); swRender() }
    else if (a === 'passt') { const v = vorP(b); if (!v) return; await swWeg('rechts'); await api('/api/hinzufuegen', { nach: v.id, bilder: [b.id] }); const zp = await swAusZaehne(b, v.id); merke(v.id); swVerlauf.push({ id: b.id, a: 'zu', ziel: v.id, zahn: zp }); swPos++; toast('✓ → ' + v.name); swRender() }
    else if (a === 'nein') { const v = vorP(b); if (!v) return; await swWeg('links'); await api('/api/ablehnen', { bild: b.id, person: v.id }); swVerlauf.push({ id: b.id, a: 'nein', obj: b, vs: b.vorschlag }); delete b.vorschlag; swPos++; swRender() }
    else if (a === 'zu') { const k = $('#karte'); if (k) { k.style.transition = 'transform .2s'; k.style.transform = 'translate(40px,0) rotate(3deg)' }
      const v = vorP(b); zuordnen([b.id], async z => { const zp = await swAusZaehne(b, z); await swWeg('rechts'); swVerlauf.push({ id: b.id, a: 'zu', ziel: z, zahn: zp }); swPos++; swRender() }, () => swZurueckSchnappen(), v && v.id) } };
  swRueck = async function () { const v = swVerlauf.pop(); if (!v) { toast('Nichts rückgängig zu machen'); return }
    if (v.a === 'del') { await api('/api/wiederherstellen', { bilder: [v.id] }); swList.splice(swPos, 0, v.obj); status(); toast('↶ Wiederhergestellt'); swRender(); return }
    if (v.a === 'nein') { await api('/api/ablehnen_zurueck', { bild: v.id, person: v.vs.person, sim: v.vs.sim }); v.obj.vorschlag = v.vs }
    if (v.zahn) await api('/api/hinzufuegen', { nach: v.zahn, bilder: [v.id] });
    if (v.a !== 'weiter' && v.a !== 'nein' && v.ziel) await api('/api/entfernen', { person: v.ziel, bilder: [v.id] });
    swPos = Math.max(0, swPos - 1); if (!swList[swPos] || swList[swPos].id !== v.id) { swList.splice(swPos, 0, v.obj || { id: v.id }) } toast('↶ Rückgängig'); swRender() };
  // Große Ansicht: ✓ (Vorschlag annehmen) und Zuordnen
  const altJa = window.lbJa;
  if (altJa) lbJa = async function () { const b = aktuell[lbI], v = vorP(b); if (!b || !v) return; const z = zahnVon(b); await altJa(); if (z && z !== v.id) await api('/api/entfernen', { person: z, bilder: [b.id] }) };
  lbZuordnen = function () { const b = aktuell[lbI]; if (!b) return; const v = vorP(b), z0 = zahnVon(b);
    zuordnen([b.id], async z => { if (z0 && z0 !== z) await api('/api/entfernen', { person: z0, bilder: [b.id] }); ausAnsichtNehmen([b.id]) }, null, v && v.id) };
})();

/* 1.12.0: Großansicht wie bei Google Fotos – echtes Vollbild, Knöpfe erst nach einmal Antippen */
(function () {
  if (window.__vollbild || typeof lbAuf !== 'function') return; window.__vollbild = 1;
  const lb = document.getElementById('lb'); if (!lb) return;
  const st = document.createElement('style');
  st.textContent = '#lb .oben,#lb .unten,#lb .cap{transition:opacity .2s}' +
    '#lb.ruhig .oben,#lb.ruhig .unten,#lb.ruhig .cap{opacity:0;pointer-events:none}' +
    '#lb .oben{top:calc(12px + env(safe-area-inset-top))}#lb .unten{bottom:calc(16px + env(safe-area-inset-bottom))}';
  document.head.appendChild(st);
  const leisten = (an) => { try { if (window.Android && Android.vollbild) Android.vollbild(an) } catch (e) {} };
  const ruhig = (r) => { lb.classList.toggle('ruhig', r); leisten(r) };
  const altAuf = lbAuf, altZu = lbZu;
  lbAuf = function () { const r = altAuf.apply(this, arguments); ruhig(true); return r };
  lbZu = function () { const r = altZu.apply(this, arguments); lb.classList.remove('ruhig'); leisten(false); return r };
  const altSperren = window.sperren;
  if (altSperren) window.sperren = function () { lb.classList.remove('ruhig'); leisten(false); return altSperren.apply(this, arguments) };
  // Einmal antippen = Knöpfe ein/aus. Doppeltippen bleibt Zoomen, Wischen bleibt Blättern.
  let t0 = 0, x0 = 0, y0 = 0, warte = null, letzter = 0;
  lb.addEventListener('touchstart', (e) => { if (e.touches.length === 1) { t0 = Date.now(); x0 = e.touches[0].clientX; y0 = e.touches[0].clientY } else t0 = 0 }, { passive: true });
  lb.addEventListener('touchend', (e) => {
    if (!t0 || e.touches.length || e.target.closest('button')) return;
    const p = e.changedTouches[0]; if (Date.now() - t0 > 350 || Math.hypot(p.clientX - x0, p.clientY - y0) > 10) return;
    const jetzt = Date.now();
    if (warte && jetzt - letzter < 400) { clearTimeout(warte); warte = null; return }   // Doppeltippen
    letzter = jetzt; warte = setTimeout(() => { warte = null; ruhig(!lb.classList.contains('ruhig')) }, 320);
  }, { passive: true });
})();


/* 1.14: „Mehr“ als Kacheln (jede Kachel eine kurze eigene Seite), Kopieren auf USB-Datenträger mit Fortsetzen,
   schnellere Oberfläche. Ersetzt die früheren Einschübe für PC-Verbindung (1.12.1) und Gesichtserkennung (1.13.0). */
(function () {
  if (window.__v114) return; window.__v114 = 1;
  const st = document.createElement('style');
  st.textContent = "html{touch-action:manipulation}*{-webkit-tap-highlight-color:transparent}*{backdrop-filter:none!important;-webkit-backdrop-filter:none!important}.top{background:rgba(11,13,18,.97)!important}.ph img{transition:none!important}.ph{content-visibility:auto;contain-intrinsic-size:auto 130px}button:active,.ph:active,.k:active,.exkachel:active,nav a:active,.kk:active,.kachel:active,.zeile2:active,.chip:active{opacity:.6;transition:none!important}.standk{background:var(--panel);border:1px solid #232836;border-radius:14px;padding:10px 13px;font-size:13.5px;color:var(--muted);display:flex;flex-wrap:wrap;gap:6px;align-items:center}.standk button{padding:5px 10px;font-size:13px}.kgr{font-size:11px;font-weight:600;color:var(--muted);text-transform:uppercase;letter-spacing:.06em;margin:11px 4px 6px}.kgrid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px}.kk{background:var(--panel);border:1px solid #232836;border-radius:16px;padding:9px 6px 8px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:4px;text-align:center;color:inherit;text-decoration:none;min-height:84px;cursor:pointer}.kk .ic{width:36px;height:36px;border-radius:12px;display:flex;align-items:center;justify-content:center;font-size:19px}.kk b{font-size:13.5px;line-height:1.15;font-weight:600}.kk span{font-size:11.5px;color:var(--muted);line-height:1.2;max-width:100%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.exziel{display:flex;align-items:center;gap:10px;margin:12px 0 4px;font-size:14.5px}.exziel span{flex:1;min-width:0}.exziel button{padding:8px 12px}.exhaken{display:flex;align-items:center;gap:10px;font-size:14.5px;margin:10px 2px 4px}.exhaken input{width:22px;height:22px;margin:0;flex:none}.reihe2{display:flex;gap:8px;margin-top:6px}.reihe2 button{flex:1}.feld .voll+.voll{margin-top:8px}";
  document.head.appendChild(st);
const EK=[
 ['Fotos',[
  ['#/neu','➕','g','Neu',s=>fmt(s.neu)+' neue'],
  ['#/favoriten','♥','r','Favoriten',s=>fmt(s.favoriten)+' Bilder'],
  ['#/papierkorb','🗑','r','Papierkorb',s=>fmt(s.papierkorb)+' Bilder'],
  ['#/benennen','✏️','a','Benennen',s=>'der Reihe nach'],
  ['#/einst/gesichter','🙂','b','Gesichter',s=>'…','gs'],
  ['#/einst/schaerfe','◎','v','Bildschärfe',s=>s.schaerfe&&s.schaerfe.fehlt?fmt(s.schaerfe.fehlt)+' offen':'✓ gemessen']]],
 ['Sichern',[
  ['#/einst/usb','💾','g','Auf USB kopieren',s=>'…','usb'],
  ['#/einst/sync','⟳','b','Mit PC abgleichen',s=>s.sync&&s.sync.laeuft?'⟳ läuft':'beide Richtungen'],
  ['#/einst/sicherung','🛟','a','Handy-Sicherung',s=>s.handy&&s.handy.zuletzt?'✓ '+new Date(s.handy.zuletzt).toLocaleDateString('de'):'noch nie']]],
 ['PC',[
  ['#/einst/pc','🔌','b','PC-Verbindung',s=>s.pc?esc(s.pc):'nicht eingerichtet'],
  ['#/einst/import','⇣','v','Vom PC übernehmen',s=>'Einrichten'],
  ['#/einst/pcaufgaben','🧠','v','Am PC berechnen',s=>s.merkmale&&s.merkmale.anzahl?fmt(s.merkmale.anzahl)+' mit Merkmalen':'Merkmale & Ordner']]],
 ['App',[
  ['#/einst/quellen','📁','a','Bilder-Ordner',s=>s.zugriff?fmt(s.quellen.length)+' Ordner':'<span class="warn">Zugriff fehlt</span>'],
  ['#/einst/pin','🔢','b','Geheimzahl',s=>'ändern']]]
];
const EB={
 usb:['Auf USB kopieren',s=>`<div class="feld"><h3>💾 Alle Fotos auf einen Datenträger</h3>
<div class="hinweis">USB-Stick oder Festplatte per USB-Kabel bzw. Adapter ans Handy stecken, <b>Ziel wählen</b> und dort den Datenträger antippen (danach einmal die Geheimzahl eingeben). Kopiert werden alle Fotos <b>1:1 mit ihren Ordnern</b> in den Ordner „Galerie“. Dazu kommt <b>„Fotos ansehen.html“</b>: am PC doppelt anklicken – dann siehst du alles wie in der App, ohne Installation und ohne Internet.</div>
<div class="hinweis"><b>Anhalten</b> geht jederzeit. <b>Weiter</b> kopiert nur, was noch fehlt – kein Foto doppelt, keins geht verloren. Auf dem Handy wird nichts verändert, auf dem Datenträger nie ein Foto gelöscht. Läuft auch bei gesperrtem Handy weiter.</div>
<div class="hinweis"><b>Vor dem Abziehen:</b> warten, bis hier „Fertig ✓“ oder „Angehalten“ steht, dann den Datenträger in der Android-Benachrichtigung <b>auswerfen</b>.</div>
<div class="exziel"><span id="exziel">…</span><button onclick="Android.exportZielWaehlen()">Ziel wählen</button></div>
<label class="exhaken"><input type="checkbox" id="exunsort" onchange="api('/api/export_unsortiert',{an:this.checked})"> Unsortierte und neue Fotos auch kopieren</label>
<button class="prim voll" id="exknopf" onclick="exKnopf()">▶ Kopieren starten</button>
<div id="exstatus" style="margin-top:10px"></div></div>`,()=>{exHolen();exTimer=setInterval(exHolen,1000)}],
 gesichter:['Gesichtserkennung',s=>`<div class="feld"><h3>🙂 Gesichtserkennung</h3>
<div class="hinweis">Erkennt Gesichter direkt auf dem Handy und schlägt für unsortierte Fotos den passenden Personen-Ordner vor (⭐ in „Sortieren“, „Neu“ und beim Swipen). Läuft ohne Internet und ohne PC – Fotos und Gesichtsdaten verlassen das Handy nicht.</div>
<div class="hinweis">Läuft auch bei gesperrter App weiter. Android zeigt dabei die unauffällige Meldung „Rechner“, bis alles geprüft ist.</div>
<div id="gsstatus" class="hinweis" style="margin-top:8px">…</div>
<button class="prim voll" id="gsknopf" onclick="gsKnopf()">▶ Einschalten</button><button class="voll" onclick="gsNeu()">↻ Vorschläge neu berechnen</button></div>`,()=>{gsHolen();gsTimer=setInterval(gsHolen,1500)}],
 schaerfe:['Bildschärfe',s=>`<div class="feld"><h3>◎ Bildschärfe</h3><div class="hinweis">Die Schärfe der unsortierten Bilder wird direkt auf dem Handy gemessen (0 = sehr unscharf, 100 = sehr scharf). ${s.schaerfe&&s.schaerfe.fehlt?`Noch offen: ${fmt(s.schaerfe.fehlt)} Bilder.`:'<span class="ok">✓ Alle unsortierten Bilder gemessen.</span>'}</div>
${s.schaerfe&&s.schaerfe.fehlt?`<button class="prim voll" onclick="api('/api/schaerfe',{}).then(()=>{toast('Schärfe wird berechnet …');route()})">◎ Schärfe jetzt berechnen</button>`:''}${s.schaerfe&&s.schaerfe.laeuft?`<div class="hinweis" style="margin-top:8px">⟳ läuft: ${fmt(s.schaerfe.fertig)} / ${fmt(s.schaerfe.gesamt)}</div>`:''}</div>`],
 sync:['Mit PC abgleichen',s=>`<div class="feld"><h3>⟳ Mit PC synchronisieren</h3><div class="hinweis">Gleicht in <b>beide Richtungen</b> ab: Umbenennen, Zuordnen, Verschieben, Zusammenführen, gelöschte und neue Ordner. Bei Widersprüchen gewinnt die neuere Änderung. Dabei kommen auch die ⭐ Vorschläge vom PC. Passiert auch automatisch beim Öffnen, wenn der PC erreichbar ist.</div>
<button class="prim voll" onclick="syncStart({})">⟳ Jetzt synchronisieren</button>
<div id="syncinfo" style="margin-top:10px">${s.sync&&s.sync.text?`<div class="hinweis" style="margin:0">${esc(s.sync.text)}</div>`:''}</div></div>`],
 sicherung:['Handy-Sicherung',s=>`<div class="feld"><h3>🛟 Handy-Sicherung am PC</h3><div class="hinweis">Beim Synchronisieren speichert der PC alles, was nur auf dem Handy ist: Geheimzahl, Bilder-Ordner, Ordner und Zuordnungen, ♥ Favoriten, Ordner-Bilder, Papierkorb-Liste und „Neu“. <b>Nach einer Neuinstallation:</b> unter „PC-Verbindung“ Adresse und Code eintragen und hier „Zurückholen“ tippen.</div>
<div class="hinweis" style="margin:0 2px 8px">${s.handy&&s.handy.zuletzt?`<span class="ok">✓ Zuletzt gesichert: ${new Date(s.handy.zuletzt).toLocaleString('de',{dateStyle:'medium',timeStyle:'short'})}</span>`:'Von diesem Handy noch nicht gesichert.'}${s.handy&&!s.handy.erlaubt?'<br><span class="warn">Automatisches Sichern ist aus, weil die App neu installiert wurde – erst „Zurückholen“ (oder „Jetzt sichern“, wenn du neu anfangen willst).</span>':''}</div>
<input type="hidden" id="pc" value="${esc(s.pc)}"><input type="hidden" id="code" value="${esc(s.code)}"><button class="voll" onclick="hsSichern()">⇡ Jetzt sichern</button><button class="prim voll" onclick="hsZurueck()">↺ Vom PC zurückholen</button><div id="hs" style="margin-top:10px"></div></div>`],
 pc:['PC-Verbindung',s=>`<div class="feld"><h3>🔌 PC-Verbindung</h3><div class="hinweis">Adresse und Code stehen am PC im schwarzen Fenster. Hat sich die Adresse geändert: neu eintragen und <b>Speichern</b> – Fotos, Ordner und Sortierung bleiben dabei unverändert.</div>
<input id="pc" placeholder="PC-Adresse, z. B. 192.168.178.20:8765" value="${esc(s.pc)}" inputmode="url"><input id="code" placeholder="Code" value="${esc(s.code)}" inputmode="numeric">
<div class="reihe2"><button class="prim" onclick="pcSpeichern()">💾 Speichern & testen</button></div><div id="pcerg" style="margin-top:8px"></div></div>`],
 import:['Vom PC übernehmen',s=>`<div class="feld"><h3>⇣ Sortierung vom PC übernehmen</h3><div class="hinweis">Lädt die komplette Sortierung vom PC (Ordner, Namen, Zuordnungen) und <b>ersetzt</b> die Sortierung in der App. Fehlende Bilder werden vom PC geladen. Nur zum Einrichten nötig – nicht, wenn sich nur die PC-Adresse geändert hat (dafür „PC-Verbindung“).</div>
<div class="hinweis" style="margin:0 2px 8px">PC: <b>${s.pc?esc(s.pc):'noch nicht eingetragen'}</b></div>
<input type="hidden" id="pc" value="${esc(s.pc)}"><input type="hidden" id="code" value="${esc(s.code)}"><button class="prim voll" onclick="if(confirm('Sortierung vom PC übernehmen?\\n\\nDas ersetzt die Ordner und Zuordnungen in der App durch den Stand vom PC. Was nur am Handy sortiert und noch nicht synchronisiert wurde, geht dabei verloren. Die Fotos selbst bleiben erhalten.'))importStart(false)">⇣ Sortierung vom PC übernehmen</button>
${s.fehlend?`<button class="voll" onclick="importStart(true)">Nur die ${fmt(s.fehlend)} fehlenden Bilder laden</button>`:''}<div id="imp" style="margin-top:10px"></div></div>`,s=>importAnzeige(s.import)],
 pcaufgaben:['Am PC berechnen',s=>`<div class="feld"><h3>🧠 Merkmale & ähnliche Bilder</h3><div class="hinweis">Der PC berechnet für jedes Bild Fingerabdrücke und Merkmale (Brille, Lächeln, Strand …). Danach gibt es bei jedem Foto „≈ Ähnliche“ und „ℹ Infos“ sowie die Suche. Der erste Durchlauf dauert <b>einmalig mehrere Stunden</b>, der PC muss dabei an bleiben.</div>
<div class="hinweis" style="margin:0 2px 8px">In der App: ${s.merkmale&&s.merkmale.anzahl?`<span class="ok">✓ ${fmt(s.merkmale.anzahl)} Bilder mit Merkmalen</span>`:'noch keine Merkmale geladen'}</div>
<button class="prim voll" onclick="if(confirm('Am PC die Merkmale aller Bilder berechnen? Einmalig mehrere Stunden – PC und PC-Programm müssen so lange laufen. Danach einmal synchronisieren.'))syncStart({merkmale:true})">🧠 Merkmale am PC berechnen</button>
<button class="voll" onclick="pcMerkmale()">Fortschritt am PC anzeigen</button><div id="pcm" style="margin-top:8px"></div></div>
<div class="feld"><h3>Am PC sortieren lassen</h3><div class="hinweis">Diese Aufgaben erledigt das PC-Programm. Danach einmal synchronisieren.</div>
<button class="voll" onclick="if(confirm('Am PC alle Gesichter, die zu keinem bestehenden Ordner passen, nach Ähnlichkeit in neue Ordner (Neu_001 …) packen? Bestehende Ordner bleiben, wie sie sind.'))syncStart({rest:true})">Übrige ähnliche Gesichter in neue Ordner</button>
<button class="voll" onclick="if(confirm('Am PC alle NICHT zugeordneten Bilder nach Nacktheit durchsuchen und Treffer in den abgetrennten Ordner „Explizit“ legen? Bilder, die schon in einem Ordner sind, bleiben unberührt.'))syncStart({explizit:true})">🔞 Explizit trennen</button></div>`],
 quellen:['Bilder-Ordner',s=>`<div class="feld"><h3>Speicherzugriff</h3>${s.zugriff?'<div class="ok">✓ Erlaubt</div>':'<div class="hinweis">Nötig, damit die App deine (auch versteckten) Bilder lesen und gelöschte Bilder in den Papierkorb legen kann.</div><button class="prim voll" onclick="Android.zugriffAnfragen()">Zugriff erlauben</button>'}</div>
<div class="feld"><h3>📁 Bilder-Ordner auf dem Handy</h3><div class="hinweis">Wo liegen deine Fotos? z. B. <b>.privacy_safe/picture</b> (🔒 = versteckt, steht oben in der Liste). Die Bilder werden nur gelesen.</div>
${s.quellen.map(q=>`<div class="it"><span>📁 ${esc(q.replace(/^\/storage\/emulated\/0/,'Interner Speicher'))}</span><button class="c rot" style="padding:6px 10px" onclick="quelleWeg(${esc(JSON.stringify(q))})">✕</button></div>`).join('')||'<div class="warn">Noch kein Ordner gewählt.</div>'}
<button class="voll" onclick="Android.ordnerWaehlen()" style="margin-top:8px">＋ Ordner wählen</button></div>`],
 pin:['Geheimzahl',s=>`<div class="feld"><h3>🔢 Taschenrechner-Geheimzahl</h3><div class="hinweis">Die App sieht aus wie ein Taschenrechner. Geheimzahl eintippen und <b>=</b> drücken öffnet die Galerie. Beim Verlassen sperrt sie sich wieder.</div>
<input id="pinalt" placeholder="Bisherige Geheimzahl" inputmode="numeric" type="password"><input id="pinneu" placeholder="Neue Geheimzahl (4–10 Ziffern)" inputmode="numeric" type="password">
<button class="prim voll" onclick="pinAendern()">Geheimzahl ändern</button></div>`]
};
  let gsTimer = null, exTimer = null;
window.zeigeEinst=async function(b){b=b||(location.hash.match(/^#\/einst\/(\w+)/)||[])[1];nav(5);leiste(null);ansichtNeu=()=>zeigeEinst(b);clearInterval(gsTimer);clearInterval(exTimer);const s=await status();
if(b&&EB[b]){const e=EB[b];$('#app').innerHTML=kopfzeile(e[0],'',true)+`<main>${e[1](s)}</main>`;if(e[2])e[2](s);window.scrollTo(0,0);return}
$('#app').innerHTML=kopfzeile('Mehr','',false)+`<main><div class="standk">${fmt(s.bilder)} Bilder · ${fmt(s.zugeordnet)} in Ordnern · ${fmt(s.ohne)} unsortiert${s.fehlend?` · <span class="warn">${fmt(s.fehlend)} fehlen</span> <button onclick="importStart(true);toast('Fehlende Bilder werden vom PC geladen …')">Vom PC laden</button>`:''}</div>
${EK.map(([g,ks])=>`<div class="kgr">${g}</div><div class="kgrid">${ks.map(([h,i,f,t,st,id])=>`<a class="kk" href="${h}"><div class="ic ${f}">${i}</div><b>${t}</b><span${id?` id="kk_${id}"`:''}>${st(s)}</span></a>`).join('')}</div>`).join('')}</main>`;
// Stand von Erkennung und Kopieren nachladen, ohne die Anzeige aufzuhalten
const pz=x=>x.gesamt?Math.min(100,Math.round(x.fertig*100/x.gesamt))+' %':'läuft';
api('/api/gesichter').then(g=>{const e=$('#kk_gs');if(e)e.textContent=g.laeuft?'⟳ '+pz(g):g.an?fmt(g.vorschlaege)+' Vorschläge':'aus'}).catch(()=>{});
api('/api/export').then(x=>{const e=$('#kk_usb');if(e)e.textContent=x.laeuft?'⟳ '+pz(x):x.zuletzt?'✓ '+new Date(x.zuletzt).toLocaleDateString('de'):x.ziel?'bereit':'Ziel wählen'}).catch(()=>{})};
window.pcDaten=function(){const a=$('#pc'),c=$('#code');return{pc:(a?a.value:(STATUS&&STATUS.pc)||'').trim(),code:(c?c.value:(STATUS&&STATUS.code)||'').trim()}}
window.pcSpeichern=async function(){const {pc,code}=pcDaten(),erg=(t,ok)=>{$('#pcerg').innerHTML=`<div class="${ok?'ok':'warn'}" style="font-size:14px">${t}</div>`};
if(!pc){erg('Bitte die PC-Adresse eintragen, z. B. 192.168.178.20:8765');return}
if(!/^(https?:\/\/)?[a-z0-9.\-]+(:\d{2,5})?\/?$/i.test(pc)){erg('Die Adresse sieht nicht richtig aus. Beispiel: 192.168.178.20:8765');return}
await api('/api/einstellungen',{pc,code});erg('✓ Gespeichert. Teste die Verbindung …',true);
try{const j=await api('/api/pc_merkmale');if(j.text==='PC nicht erreichbar')erg('✕ PC nicht erreichbar. Läuft das Programm am PC, ist das Handy im selben WLAN und stimmen Adresse und Code?');else erg('✓ Gespeichert – die Verbindung zum PC klappt.',true)}catch(e){erg('✕ Test fehlgeschlagen')}status()}
// ---- Gesichtserkennung ----
let gsAn=false,gsGefragt=false,bildschirm=false;
window.anlassen=function(an){if(an===bildschirm)return;bildschirm=an;try{Android.bildschirmAn(an)}catch(e){}}
window.meldungFragen=function(){if(gsGefragt)return;gsGefragt=true;try{Android.meldungErlauben()}catch(e){}}
window.gsHolen=async function(){if(location.hash!=='#/einst/gesichter'){clearInterval(gsTimer);return}if(gesperrt)return;let g;try{g=await api('/api/gesichter')}catch(e){return}const e=$('#gsstatus');if(!e)return;
const pz=g.gesamt?Math.min(100,Math.round(g.fertig*100/g.gesamt)):0;gsAn=g.an;
e.innerHTML=(g.problem?`<div class="warn">${esc(g.problem)}</div>`:'')+(g.text?`<div style="font-size:14px">${g.laeuft?'⟳ ':''}${esc(g.text)}</div>`:'')+(g.laeuft&&g.gesamt?`<div class="balken"><div style="width:${pz}%"></div></div>`:'')+
`<div style="margin-top:8px">${fmt(g.bilder)} Fotos geprüft · ${fmt(g.gesichter)} Gesichter · ${fmt(g.personen)} Personen · <b>${fmt(g.vorschlaege)} Vorschläge</b></div>`;
$('#gsknopf').textContent=g.an?'⏸ Pause':(g.bilder?'▶ Weiter':'▶ Einschalten');if(g.an)meldungFragen();anlassen(!!g.laeuft&&!g.dienst)}
window.gsKnopf=async function(){if(!gsAn)meldungFragen();await api(gsAn?'/api/gesichter_pause':'/api/gesichter_start',{});gsHolen()}
window.gsNeu=async function(){await api('/api/gesichter_neu_rechnen',{});toast('Vorschläge werden neu berechnet …');setTimeout(gsHolen,1500)}
// Läuft die Erkennung ausnahmsweise ohne Hintergrund-Dienst, den Bildschirm anlassen – auch außerhalb dieser Seite
setInterval(async()=>{if(gesperrt||location.hash==='#/einst/gesichter')return;try{const g=await api('/api/gesichter');anlassen(!!g.laeuft&&!g.dienst)}catch(e){}},10000);
// ---- Auf USB kopieren ----
let exStand={};
window.exportZiel=function(){if(gesperrt)return;toast('Ziel gespeichert');if(location.hash==='#/einst/usb')exHolen()}
window.mb=function(b){return b>=1073741824?(b/1073741824).toFixed(1).replace('.',',')+' GB':Math.round(b/1048576)+' MB'}
window.exHolen=async function(){if(location.hash!=='#/einst/usb'){clearInterval(exTimer);return}if(gesperrt)return;let x;try{x=await api('/api/export')}catch(e){return}exStand=x;const z=$('#exziel');if(!z)return;
z.innerHTML=x.ziel?`Ziel: <b>${esc(x.zielname||'Datenträger')}</b> → „Galerie“`:'<span class="warn">Noch kein Ziel gewählt</span>';
const u=$('#exunsort');if(u&&!u.dataset.g){u.checked=x.unsortiert;u.dataset.g=1}
const k=$('#exknopf');k.textContent=x.laeuft?'⏸ Anhalten':(x.fertig&&x.fertig<x.gesamt?'▶ Weiter kopieren':'▶ Kopieren starten');
const pz=x.gesamt?Math.min(100,Math.round(x.fertig*100/x.gesamt)):0;
$('#exstatus').innerHTML=(x.problem?`<div class="warn">${esc(x.problem)}</div>`:'')+(x.text?`<div style="font-size:14px">${x.laeuft?'⟳ ':''}${esc(x.text)}</div>`:'')+
(x.laeuft&&x.gesamt?`<div class="balken"><div style="width:${pz}%"></div></div><div class="hinweis" style="margin:6px 0 0">${pz} % · ${fmt(x.neu)} neu kopiert · ${mb(x.bytes)}</div>`:'')+
(x.zuletzt&&!x.laeuft?`<div class="ok" style="margin-top:6px;font-size:14px">✓ Zuletzt vollständig: ${new Date(x.zuletzt).toLocaleString('de',{dateStyle:'medium',timeStyle:'short'})}</div>`:'')}
window.exKnopf=async function(){const x=exStand||{};if(x.laeuft){await api('/api/export_stopp',{});toast('Wird angehalten …')}else if(!x.ziel){Android.exportZielWaehlen();return}else{await api('/api/export_start',{unsortiert:!!($('#exunsort')||{}).checked});toast('Kopieren läuft …')}setTimeout(exHolen,300)}

  // Unterseiten „#/einst/…“ selbst anzeigen, alles andere wie bisher
  const altRoute = window.route;
  window.removeEventListener('hashchange', altRoute);
  window.route = function () {
    const m = (location.hash || '').match(/^#\/einst\/(\w+)$/);
    if (!m) return altRoute();
    if (gesperrt) return;
    try { lbZu(); infoZu(); menuZu(); if ($('#sty').style.display === 'flex') stZu(); $('#pk').style.display = 'none';
      clearInterval(schTimer); clearInterval(neuTimer); auswahl = false; auswahlLeisteHtml = '' } catch (e) {}
    zeigeEinst(m[1]);
  };
  window.addEventListener('hashchange', window.route);
  window.beiRueckkehr = function () { if (gesperrt) return; if (/^#\/einst/.test(location.hash)) zeigeEinst() };
  window.ordnerGewaehlt = function () { toast('Ordner gewählt'); if (/^#\/einst/.test(location.hash)) zeigeEinst() };
  // Beispiel-Suchbegriffe neutral halten
  const neutral = () => { const e = document.getElementById('sq'); if (e) e.placeholder = 'z. B. Brille, Strand, Lächeln …';
    const w = document.createTreeWalker(document.getElementById('app') || document.body, NodeFilter.SHOW_TEXT);
    for (let n = w.nextNode(); n; n = w.nextNode()) if (n.nodeValue.includes('Zahnspange …')) n.nodeValue = n.nodeValue.replace('Strand, Zahnspange …', 'Strand, Lächeln …') };
  for (const f of ['zeigeSuche', 'zeigeStart']) { const alt = window[f]; if (typeof alt === 'function') window[f] = async function () { const r = await alt.apply(this, arguments); try { neutral() } catch (e) {} return r } }
  if (/^#\/einst/.test(location.hash) && !gesperrt) route();
})();

/* 1.15: Gebiss ausschneiden – findet den Mund automatisch, Rahmen bis höchstens zum Lippenrand, auf Wunsch entlang der
   Lippen freigestellt. Der Rahmen lässt sich nachziehen. Gespeichert wird immer ein neues Bild in voller Auflösung.
   Alle Längen sind Anteile der Fotobreite (auch senkrecht), siehe Gebiss.kt. */
(function () {
  if (window.__gebiss || typeof lbAuf !== 'function') return; window.__gebiss = 1;
  const st = document.createElement('style');
  st.textContent = `
#gb{position:fixed;inset:0;z-index:70;background:var(--bg,#0b0d12);display:none;flex-direction:column}
#gb .gk{display:flex;align-items:center;gap:10px;padding:10px 12px}#gb .gk h2{margin:0;font-size:18px;flex:1}
#gb .gi{flex:1;overflow-y:auto;padding:0 12px 14px;display:flex;flex-direction:column;gap:12px}
#gbbox{position:relative;width:100%;aspect-ratio:4/3;max-height:52vh;margin:0 auto;background:#000;border-radius:16px;overflow:hidden;touch-action:none;user-select:none}
#gbbox img{position:absolute;inset:0;width:100%;height:100%;pointer-events:none}
#gbbox svg{position:absolute;inset:0;width:100%;height:100%;pointer-events:none}
#gbr{position:absolute;border:2px solid #fff;box-shadow:0 0 0 2000px rgba(0,0,0,.5);pointer-events:none;display:none}
#gbr i{position:absolute;width:16px;height:16px;border-radius:50%;background:#fff;box-shadow:0 0 4px #000}
#gbr i:nth-child(1){left:-9px;top:-9px}#gbr i:nth-child(2){right:-9px;top:-9px}#gbr i:nth-child(3){left:-9px;bottom:-9px}#gbr i:nth-child(4){right:-9px;bottom:-9px}
#gbwarte{position:absolute;inset:0;display:flex;align-items:center;justify-content:center;color:#c9cee0;font-size:15px;text-align:center;padding:20px}
#gbtext{font-size:14px;line-height:1.35}
#gb .gz{display:flex;gap:8px;flex-wrap:wrap}#gb .gz button{flex:1;min-width:120px;padding:11px 8px;font-size:14px}
#gb .gz button.an{border-color:var(--acc,#6c8cff);background:rgba(108,140,255,.22)}#gb button:disabled{opacity:.4}
#gbm{display:none;gap:8px;overflow-x:auto}#gbm img{width:84px;height:56px;object-fit:cover;border-radius:10px;border:2px solid transparent;flex:none}#gbm img.an{border-color:var(--acc,#6c8cff)}
#gbv{display:flex;align-items:center;justify-content:center;height:104px;background:repeating-conic-gradient(#1b1f2a 0 25%,#12151d 0 50%) 0 0/16px 16px;border-radius:14px}
#gbv canvas{display:block}`;
  document.head.appendChild(st);
  const gb = document.createElement('div'); gb.id = 'gb';
  gb.innerHTML = `<div class="gk"><button id="gbzu" aria-label="Zurück">‹</button><h2>🦷 Gebiss ausschneiden</h2></div>
<div class="gi"><div id="gbbox"><img id="gbimg" alt=""><svg viewBox="0 0 1000 750" preserveAspectRatio="none"><path id="gbpfad" fill="none" stroke="#7de3b0" stroke-width="2.5" vector-effect="non-scaling-stroke"/></svg><div id="gbr"><i></i><i></i><i></i><i></i></div><div id="gbwarte"></div></div>
<div id="gbtext"></div><div id="gbm"></div>
<div class="gz"><button data-b="lippen">Mit Lippen</button><button data-b="zaehne">Nur Zähne</button></div>
<div class="gz"><button data-k="0">▭ Rechteck</button><button data-k="1">👄 Freigestellt</button><button id="gbnah">🔍 Näher ran</button></div>
<div id="gbv"><canvas></canvas></div>
<div class="gz"><button class="prim" id="gbsp">💾 Speichern</button><button id="gbord">📁 Anderer Ordner …</button></div></div>`;
  document.body.appendChild(gb);
  const q = (s) => gb.querySelector(s);
  const RAND = .015;               // hauchdünner Rand um den Lippenrand (Anteil der Mundbreite)
  let G = null;

  // Punkt im Foto ↔ Lage im gedrehten Ausschnitt „s“ (0,0 = Mitte)
  const hin = (s, x, y) => { const c = Math.cos(s.w), n = Math.sin(s.w), dx = x - s.x, dy = y - s.y; return [c * dx + n * dy, -n * dx + c * dy] };
  const her = (s, u, v) => { const c = Math.cos(s.w), n = Math.sin(s.w); return [s.x + c * u - n * v, s.y + n * u + c * v] };
  const url = (s, max) => `/gebiss?id=${G.id}&x=${s.x}&y=${s.y}&w=${s.w}&b=${s.b}&h=${s.h}&max=${max}`;

  /** Umriss als glatte geschlossene Kurve (Catmull-Rom) in Foto-Koordinaten */
  function kurve(p) {
    const n = p.length / 2, P = (i) => { i = (i + n) % n; return [p[2 * i], p[2 * i + 1]] }, aus = [];
    for (let i = 0; i < n; i++) { const a = P(i - 1), b = P(i), c = P(i + 1), d = P(i + 2);
      for (let k = 0; k < 6; k++) { const t = k / 6, t2 = t * t, t3 = t2 * t;
        aus.push([0, 1].map((j) => .5 * (2 * b[j] + (c[j] - a[j]) * t + (2 * a[j] - 5 * b[j] + 4 * c[j] - d[j]) * t2 + (3 * b[j] - a[j] - 3 * c[j] + d[j]) * t3))) } }
    return aus;
  }
  const mund = () => G.j.muender[G.m];
  const umriss = () => { const m = mund(); return m ? kurve(G.bereich === 'zaehne' ? m.innen : m.aussen) : null };
  /** Umriss innerhalb des Rahmens (0…1). Wird der Rahmen gezogen, dehnt sich der Umriss mit. */
  const form = () => { const o = G.r0; return umriss().map(([x, y]) => { const [u, v] = hin(G.s, x, y); return [(u - o.a) / (o.b - o.a), (v - o.c) / (o.d - o.c)] }) };

  /** Ansicht und Rahmen passend zum gewählten Mund */
  function aufMund() {
    const m = mund(), w = { x: 0, y: 0, w: m.w }, grenzen = (p) => { let a = 9e9, b = -9e9, c = 9e9, d = -9e9; for (const [x, y] of p) { const [u, v] = hin(w, x, y); a = Math.min(a, u); b = Math.max(b, u); c = Math.min(c, v); d = Math.max(d, v) } return [a, b, c, d] };
    const [a, b, c, d] = grenzen(kurve(m.aussen)), [x, y] = her(w, (a + b) / 2, (c + d) / 2);
    const sb = Math.max((b - a) * 1.8, (d - c) * 1.8 * 4 / 3);
    G.s = { x, y, w: m.w, b: sb, h: sb * .75 }; G.kontur = G.wahl && !m.nah; rahmenAufMund(); G.nah = false; ansicht();
  }
  function rahmenAufMund() {
    const m = mund(), r = m.b * RAND; let a = 9e9, b = -9e9, c = 9e9, d = -9e9;
    for (const [x, y] of umriss()) { const [u, v] = hin(G.s, x, y); a = Math.min(a, u); b = Math.max(b, u); c = Math.min(c, v); d = Math.max(d, v) }
    G.r = { a: a - r, b: b + r, c: c - r, d: d + r }; klemmen(); G.r0 = { ...G.r };
  }
  function ganz() { const b = Math.max(1, G.j.hoehe * 4 / 3); return { x: .5, y: G.j.hoehe / 2, w: 0, b, h: b * .75 } }
  /** So weit darf der Rahmen gehen: bis zum Rand der Ansicht, bei nicht gedrehten Fotos höchstens bis zum Bildrand */
  function rand() { const s = G.s, g = { a: -s.b / 2, b: s.b / 2, c: -s.h / 2, d: s.h / 2 };
    if (!s.w) { g.a = Math.max(g.a, -s.x); g.b = Math.min(g.b, 1 - s.x); g.c = Math.max(g.c, -s.y); g.d = Math.min(g.d, G.j.hoehe - s.y) } return g }
  function klemmen() { const r = G.r, g = rand(); r.a = Math.max(g.a, r.a); r.b = Math.min(g.b, r.b); r.c = Math.max(g.c, r.c); r.d = Math.min(g.d, r.d) }

  /** Näher an den Rahmen heran bzw. wieder zurück – der Rahmen bleibt, wo er ist */
  function zoomen() {
    const [x, y] = her(G.s, (G.r.a + G.r.b) / 2, (G.r.c + G.r.d) / 2), rb = G.r.b - G.r.a, rh = G.r.d - G.r.c;
    if (!G.nah) { const b = Math.max(rb, rh * 4 / 3) * 1.35; G.weit = G.s; G.s = { x, y, w: G.s.w, b, h: b * .75 } }
    else G.s = G.weit;
    const [u, v] = hin(G.s, x, y), du = u - (G.r.a + G.r.b) / 2, dv = v - (G.r.c + G.r.d) / 2, o = G.r0;
    if (o) G.r0 = { a: o.a + du, b: o.b + du, c: o.c + dv, d: o.d + dv };
    G.r = { a: u - rb / 2, b: u + rb / 2, c: v - rh / 2, d: v + rh / 2 }; klemmen(); G.nah = !G.nah; ansicht();
  }

  function ansicht() {
    const im = q('#gbimg'), g = G; warte('Lade …'); G.bild = false;
    im.onload = () => { if (G !== g) return; G.bild = true; warte(''); zeichnen() };
    im.onerror = () => { if (G === g) warte('Das Foto lässt sich nicht anzeigen.') };
    im.src = url(G.s, 1200); zeichnen();
  }
  function warte(t) { const w = q('#gbwarte'); w.textContent = t; w.style.display = t ? 'flex' : 'none'; q('#gbimg').style.opacity = t ? .25 : 1 }

  const frei = () => G.kontur && !!mund();
  function zeichnen() {
    const m = mund(), s = G.s, r = G.r, e = q('#gbr');
    gb.querySelectorAll('[data-b]').forEach((b) => { b.classList.toggle('an', !!m && b.dataset.b === G.bereich); b.disabled = !m });
    gb.querySelectorAll('[data-k]').forEach((b) => { b.classList.toggle('an', (b.dataset.k === '1') === frei()); if (b.dataset.k === '1') b.disabled = !m });
    q('#gbnah').textContent = G.nah ? '↔ Zurück' : '🔍 Näher ran'; q('#gbsp').disabled = q('#gbord').disabled = !G.bild || G.speichert;
    e.style.display = G.bild ? 'block' : 'none';
    e.style.left = (r.a / s.b + .5) * 100 + '%'; e.style.width = (r.b - r.a) / s.b * 100 + '%'; e.style.top = (r.c / s.h + .5) * 100 + '%'; e.style.height = (r.d - r.c) / s.h * 100 + '%';
    const p = frei() && G.bild ? form().map(([u, v]) => (((r.a + u * (r.b - r.a)) / s.b + .5) * 1000).toFixed(1) + ' ' + (((r.c + v * (r.d - r.c)) / s.h + .5) * 750).toFixed(1)) : null;
    q('#gbpfad').setAttribute('d', p ? 'M' + p.join('L') + 'Z' : '');
    const bp = Math.round((r.b - r.a) * G.j.breite_px), hp = Math.round((r.d - r.c) * G.j.breite_px); let t, ok = false;
    if (!m) t = 'Kein Mund gefunden. Zieh den Rahmen selbst über das Gebiss.';
    else if (m.nah) t = 'Kein ganzes Gesicht im Bild: Der Rahmen ist nur ein Vorschlag. Bitte prüfen und bei Bedarf nachziehen.';
    else if (!m.sicher) t = 'Nicht ganz sicher (von der Seite, verdeckt oder unscharf). Bitte Rahmen prüfen und bei Bedarf nachziehen.';
    else if (m.offen < .06) t = 'Mund gefunden, aber er ist fast geschlossen. Zähne sind kaum zu sehen.';
    else { t = '✓ Gebiss gefunden.'; ok = true }
    q('#gbtext').innerHTML = `<span class="${ok ? 'ok' : 'warn'}">${t}</span> <span style="color:var(--muted)">${fmt(bp)} × ${fmt(hp)} Pixel${bp < 150 ? ' – klein, wird vergrößert unscharf' : ''}</span>`;
    vorschau();
  }
  function vorschau() {
    const c = q('#gbv canvas'), im = q('#gbimg'); if (!G.bild || !im.naturalWidth) { c.width = c.height = 1; return }
    const s = G.s, r = G.r, f = im.naturalWidth / s.b, w = Math.max(1, Math.round((r.b - r.a) * f)), h = Math.max(1, Math.round((r.d - r.c) * f));
    const z = Math.min((c.parentNode.clientWidth - 24) / w, 92 / h); c.style.width = w * z + 'px'; c.style.height = h * z + 'px';
    c.width = w; c.height = h; const g = c.getContext('2d');
    if (frei()) { g.beginPath(); form().forEach(([u, v], i) => g[i ? 'lineTo' : 'moveTo'](u * w, v * h)); g.closePath(); g.clip() }
    g.drawImage(im, (r.a + s.b / 2) * f, (r.c + s.h / 2) * f, w, h, 0, 0, w, h);
  }

  // ---- Rahmen mit dem Finger ziehen: Ecken und Kanten ändern die Größe, innen verschiebt ----
  (() => {
    const box = q('#gbbox'); let z = null;
    const ort = (e) => { const b = box.getBoundingClientRect(); return [((e.clientX - b.left) / b.width - .5) * G.s.b, ((e.clientY - b.top) / b.height - .5) * G.s.h, G.s.b / b.width] };
    box.addEventListener('pointerdown', (e) => {
      if (!G || !G.bild || z) return; const [u, v, px] = ort(e), r = G.r, nah = 30 * px;
      if (u < r.a - nah || u > r.b + nah || v < r.c - nah || v > r.d + nah) return;
      // bei kleinem Rahmen bleibt die Mitte zum Verschieben frei
      const gx = Math.min(nah, (r.b - r.a) * .3), gy = Math.min(nah, (r.d - r.c) * .3);
      z = { id: e.pointerId, u, v, r: { ...r }, x: u < r.a + gx ? 'a' : u > r.b - gx ? 'b' : '', y: v < r.c + gy ? 'c' : v > r.d - gy ? 'd' : '' };
      box.setPointerCapture(e.pointerId); e.preventDefault();
    });
    box.addEventListener('pointermove', (e) => {
      if (!z || e.pointerId !== z.id || !G) return; const [u, v] = ort(e), du = u - z.u, dv = v - z.v, g = rand(), min = G.s.b * .04, r = { ...z.r };
      if (!z.x && !z.y) { const x = Math.max(g.a - r.a, Math.min(g.b - r.b, du)), y = Math.max(g.c - r.c, Math.min(g.d - r.d, dv)); r.a += x; r.b += x; r.c += y; r.d += y }
      if (z.x === 'a') r.a = Math.max(g.a, Math.min(r.b - min, r.a + du)); if (z.x === 'b') r.b = Math.min(g.b, Math.max(r.a + min, r.b + du));
      if (z.y === 'c') r.c = Math.max(g.c, Math.min(r.d - min, r.c + dv)); if (z.y === 'd') r.d = Math.min(g.d, Math.max(r.c + min, r.d + dv));
      G.r = r; zeichnen();
    });
    const los = (e) => { if (z && e.pointerId === z.id) z = null };
    box.addEventListener('pointerup', los); box.addEventListener('pointercancel', los);
  })();

  // ---- Öffnen, Schließen, Speichern ----
  window.gebissAuf = async function (id) {
    const g = G = { id, j: { muender: [], hoehe: .75, breite_px: 0 }, m: 0, s: { x: .5, y: .375, w: 0, b: 1, h: .75 }, r: { a: 0, b: 0, c: 0, d: 0 },
      bereich: 'lippen', kontur: false, wahl: lsGet('gebissForm', '0') === '1', r0: null, bild: false, nah: false };
    gb.style.display = 'flex'; q('.gi').scrollTop = 0; q('#gbimg').removeAttribute('src'); q('#gbm').style.display = 'none'; zeichnen();
    q('#gbtext').textContent = ''; warte('🦷 Suche das Gebiss …');
    let j; try { j = await api('/api/gebiss?id=' + id) } catch (e) { if (G === g) zu(); return }
    if (G !== g) return; G.j = j;
    if (!j.muender.length) { G.s = ganz(); G.r = { a: -.2, b: .2, c: -.1, d: .1 }; ansicht(); return }
    if (j.muender.length > 1) { const l = q('#gbm'); l.style.display = 'flex';
      l.innerHTML = j.muender.map((m, i) => { const n = m.aussen.length / 2; let x = 0, y = 0; for (let k = 0; k < n; k++) { x += m.aussen[2 * k] / n; y += m.aussen[2 * k + 1] / n }
        return `<img data-m="${i}" class="${i ? '' : 'an'}" alt="Mund ${i + 1}" src="${url({ x, y, w: m.w, b: m.b * 1.5, h: m.b }, 170)}">` }).join('') }
    aufMund();
  };
  function zu() { gb.style.display = 'none'; q('#gbimg').removeAttribute('src'); if (G) { G = null; if (!gesperrt) fetch('/api/gebiss_zu').catch(() => {}) } }
  window.gebissZu = zu;
  async function speichern(ziel) {
    if (!G || !G.bild || G.speichert) return; const g = G, s = G.s, r = G.r; G.speichert = true; zeichnen();
    const [x, y] = her(s, (r.a + r.b) / 2, (r.c + r.d) / 2), d = { id: G.id, x, y, w: s.w, b: r.b - r.a, h: r.d - r.c, ...ziel };
    if (frei()) d.form = form().flat();
    try {
      const j = await api('/api/gebiss_speichern', d); await laden(); status();
      toast(`🦷 Gespeichert in „${PM[j.ordner] ? PM[j.ordner].name : 'Gebiss-Ausschnitte'}“`, 'Ansehen', () => { lbZu(); location.hash = '#/p/' + j.ordner });
      if (G === g) { if (g.j.muender.length > 1) { g.speichert = false; zeichnen() } else zu() }
    } catch (e) { if (G === g) { g.speichert = false; zeichnen() } }
  }
  q('#gbzu').onclick = zu;
  q('#gbsp').onclick = () => speichern({});
  q('#gbord').onclick = () => { if (G && G.bild) picker({ titel: 'Ausschnitt speichern', hinweis: 'In welchen Ordner?', bild: '/thumb/' + G.id }, (z, neu) => speichern(neu ? { name: neu } : { nach: z })) };
  q('#gbnah').onclick = () => { if (G && G.bild) zoomen() };
  gb.addEventListener('click', (e) => {
    if (!G) return; const b = e.target.closest('[data-b]'), k = e.target.closest('[data-k]'), m = e.target.closest('[data-m]');
    if (b && mund() && G.bild) { G.bereich = b.dataset.b; aufMund() }
    if (k) { G.kontur = G.wahl = k.dataset.k === '1'; try { localStorage.setItem('gebissForm', k.dataset.k) } catch (x) {} zeichnen() }
    if (m) { G.m = +m.dataset.m; q('#gbm').querySelectorAll('img').forEach((i) => i.classList.toggle('an', i === m)); aufMund() }
  });
  // Zurück-Taste und Sperre: erst diese Ansicht schließen
  const offen = () => gb.style.display === 'flex', altZurueck = window.zurueck, altSperren = window.sperren;
  window.zurueck = function () { if (!gesperrt && offen() && $('#pk').style.display !== 'flex') { zu(); return true } return altZurueck.apply(this, arguments) };
  if (altSperren) window.sperren = function () { zu(); return altSperren.apply(this, arguments) };
})();
