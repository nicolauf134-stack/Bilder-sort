// Zusatz zur Oberfläche: Knopf "Ordner löschen" unten in jedem Ordner.
// Gelöscht wird nur der Ordner – die Bilder bleiben erhalten.
(()=>{const alt=zeigePerson;
zeigePerson=async function(id){await alt(id);const p=PM[id];const m=document.querySelector('#app main');if(!p||!m||aktPid!==id)return;
const r=document.createElement('div');r.className='reihe';r.style.marginTop='18px';
r.innerHTML='<button class="rot" style="width:100%">🗑 Ordner löschen</button>';r.firstChild.onclick=()=>ordnerLoeschen(id);m.appendChild(r)};
window.ordnerLoeschen=async function(id){const p=PM[id];if(!p)return;
if(!confirm(`Ordner „${p.name}“ löschen?\n\nNur der Ordner wird gelöscht – die ${p.anzahl} Bilder bleiben erhalten. Bilder, die in keinem anderen Ordner liegen, erscheinen danach wieder unter „Nicht zugeordnet“.`))return;
await api('/api/ordner_loeschen',{id});toast('Ordner „'+p.name+'“ gelöscht – Bilder bleiben erhalten');await laden();location.replace('#/')}})();
