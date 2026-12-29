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

/* 1.12.1: PC-Adresse einfach austauschen (ohne Übernehmen/Zurückholen) und schnellere Reaktion */
(function () {
  if (window.__pcVerbindung) return; window.__pcVerbindung = 1;
  // --- schneller: keine teuren Unschärfe-Effekte beim Scrollen, sofortige Rückmeldung beim Antippen ---
  const st = document.createElement('style');
  st.textContent = 'html{touch-action:manipulation}*{-webkit-tap-highlight-color:transparent}' +
    '.top,.leiste,nav,#lb .oben button,#lb .unten button,.vs,#sty .fuss button{backdrop-filter:none!important;-webkit-backdrop-filter:none!important}' +
    '.top{background:rgba(11,13,18,.97)!important}' +
    'button:active,.ph:active,.k:active,.exkachel:active,nav a:active{opacity:.6;transition:none!important}' +
    '#pcverb .zeile2{display:flex;gap:8px;margin-top:8px}#pcverb .zeile2 button{flex:1}';
  document.head.appendChild(st);

  // --- Einrichten: eigener Bereich „PC-Verbindung“ ganz oben ---
  function einbauen() {
    const pc = document.getElementById('pc'), code = document.getElementById('code');
    if (!pc || !code || document.getElementById('pcverb')) return;
    const altFeld = pc.closest('.feld'), main = altFeld && altFeld.parentElement; if (!main) return;
    const f = document.createElement('div'); f.className = 'feld'; f.id = 'pcverb';
    f.innerHTML = '<h3>🔌 PC-Verbindung</h3><div class="hinweis">Hat sich die Adresse des PCs geändert? Neue Adresse eintragen und <b>Speichern</b> tippen. ' +
      'Fotos, Ordner, Sortierung und Favoriten auf dem Handy bleiben dabei unverändert. Die Adresse steht am PC im schwarzen Fenster.</div>' +
      '<div class="zeile2"><button class="prim" id="pcspeichern">💾 Speichern</button><button id="pctesten">📡 Verbindung testen</button></div><div id="pcerg" style="margin-top:8px"></div>';
    const erstes = main.querySelector('.feld'); main.insertBefore(f, erstes);
    f.insertBefore(code, f.querySelector('.zeile2')); f.insertBefore(pc, code);
    const h = altFeld.querySelector('.hinweis'); if (h) h.innerHTML = 'Lädt die komplette Sortierung vom PC und <b>ersetzt</b> die Sortierung in der App. Adresse und Code stehen oben unter „PC-Verbindung“. Nur zum Einrichten nötig – nicht, wenn sich nur die Adresse geändert hat.';
    const erg = (t, ok) => { document.getElementById('pcerg').innerHTML = `<div class="${ok ? 'ok' : 'warn'}" style="font-size:14px">${t}</div>` };
    const speichern = async () => {
      const a = pc.value.trim(), c = code.value.trim();
      if (!a) { erg('Bitte die PC-Adresse eintragen, z. B. 192.168.178.20:8765'); return false }
      if (!/^(https?:\/\/)?[a-z0-9.\-]+(:\d{2,5})?\/?$/i.test(a)) { erg('Die Adresse sieht nicht richtig aus. Beispiel: 192.168.178.20:8765'); return false }
      await api('/api/einstellungen', { pc: a, code: c }); return true };
    document.getElementById('pcspeichern').onclick = async () => { if (await speichern()) { erg('✓ Gespeichert. Teste die Verbindung …', true); teste() } };
    const teste = async () => { try { const j = await api('/api/pc_merkmale');
      if (j.text === 'PC nicht erreichbar') erg('✕ PC nicht erreichbar. Läuft das Programm am PC, ist das Handy im selben WLAN und stimmen Adresse und Code?');
      else if (j.text === 'PC-Adresse fehlt') erg('Bitte zuerst eine Adresse speichern.');
      else erg('✓ Verbindung zum PC klappt.', true) } catch (e) { erg('✕ Test fehlgeschlagen') } };
    document.getElementById('pctesten').onclick = async () => { erg('Prüfe …', true); if (await speichern()) teste() };
  }
  new MutationObserver(einbauen).observe(document.getElementById('app') || document.body, { childList: true, subtree: true });
  einbauen();
})();

/* 1.13.0: Gesichtserkennung direkt auf dem Handy (Einrichten → „Gesichtserkennung“) */
(function () {
  if (window.__gesichter) return; window.__gesichter = 1;
  let timer = null, bildschirm = false, gefragt = false;
  // Einmal fragen, ob die unauffällige Meldung „Rechner“ gezeigt werden darf (die App fragt höchstens einmal überhaupt)
  const meldungFragen = () => { if (gefragt) return; gefragt = true; try { if (window.Android && Android.meldungErlauben) Android.meldungErlauben() } catch (e) {} };
  const anlassen = (an) => { if (an === bildschirm) return; bildschirm = an; try { if (window.Android && Android.bildschirmAn) Android.bildschirmAn(an) } catch (e) {} };
  function malen(s) {
    const e = document.getElementById('gsstatus');
    if (!e) { if (timer) { clearInterval(timer); timer = null } anlassen(false); return }
    const pz = s.gesamt ? Math.min(100, Math.round(s.fertig * 100 / s.gesamt)) : 0;
    e.innerHTML = (s.problem ? `<div class="warn">${esc(s.problem)}</div>` : '') +
      (s.text ? `<div style="font-size:14px">${s.laeuft ? '⟳ ' : ''}${esc(s.text)}</div>` : '') +
      (s.laeuft && s.gesamt ? `<div class="balken"><div style="width:${pz}%"></div></div>` : '') +
      `<div style="margin-top:8px">${fmt(s.bilder)} Fotos geprüft · ${fmt(s.gesichter)} Gesichter · ${fmt(s.personen)} Personen erkannt · <b>${fmt(s.vorschlaege)} Vorschläge</b></div>`;
    const k = document.getElementById('gsknopf');
    if (k) k.textContent = s.an ? '⏸ Pause' : (s.bilder ? '▶ Weiter' : '▶ Einschalten');
    anlassen(!!s.laeuft && !s.dienst);   // nur nötig, wenn Android den Hintergrund-Dienst nicht erlaubt hat
    if (s.an) meldungFragen();
    if (!s.laeuft && timer) { clearInterval(timer); timer = null }
  }
  async function holen() { try { malen(await api('/api/gesichter')) } catch (e) {} }
  const beobachten = () => { if (!timer) timer = setInterval(holen, 1500) };
  function einbauen() {
    const pc = document.getElementById('pc');
    if (!pc || document.getElementById('gsfeld')) return;
    const nach = document.getElementById('pcverb') || pc.closest('.feld'); if (!nach) return;
    const f = document.createElement('div'); f.className = 'feld'; f.id = 'gsfeld';
    f.innerHTML = '<h3>🙂 Gesichtserkennung</h3><div class="hinweis">Erkennt Gesichter direkt auf dem Handy und schlägt für unsortierte Fotos ' +
      'den passenden Personen-Ordner vor (⭐ in „Sortieren“, „Neu“ und beim Swipen). Läuft ohne Internet und ohne PC – die Fotos und ' +
      'die Gesichtsdaten verlassen das Handy nicht. Gelernt wird aus Ordnern, in denen eine Person klar überwiegt.</div>' +
      '<div class="hinweis" style="margin-top:6px">Der erste Durchlauf dauert je nach Anzahl der Fotos eine Weile – am besten am Ladekabel. ' +
      'Er läuft auch weiter, wenn die App gesperrt oder der Bildschirm aus ist; Android zeigt dabei eine unauffällige Meldung „Rechner“, ' +
      'die wieder verschwindet, sobald alles geprüft ist. Danach werden nur noch neue Fotos geprüft.</div>' +
      '<div id="gsstatus" class="hinweis" style="margin-top:8px">…</div>' +
      '<button class="prim voll" id="gsknopf" style="margin-top:8px">▶ Einschalten</button>' +
      '<button class="voll" id="gsneu" style="margin-top:6px">↻ Vorschläge neu berechnen</button>';
    nach.insertAdjacentElement('afterend', f);
    document.getElementById('gsknopf').onclick = async () => {
      const s = await api('/api/gesichter');
      if (!s.an) meldungFragen();
      await api(s.an ? '/api/gesichter_pause' : '/api/gesichter_start', {});
      holen(); beobachten();
    };
    document.getElementById('gsneu').onclick = async () => {
      await api('/api/gesichter_neu_rechnen', {}); toast('Vorschläge werden neu berechnet …');
      setTimeout(holen, 1500); setTimeout(holen, 5000);
    };
    holen(); beobachten();
  }
  new MutationObserver(einbauen).observe(document.getElementById('app') || document.body, { childList: true, subtree: true });
  einbauen();
  // Läuft die Erkennung (z. B. nach dem App-Start mit neuen Fotos), Bildschirm anlassen, auch außerhalb von Einrichten
  setInterval(async () => { if (timer) return; try { const s = await api('/api/gesichter'); anlassen(!!s.laeuft && !s.dienst) } catch (e) {} }, 10000);
})();
