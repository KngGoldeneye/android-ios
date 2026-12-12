/* Lobby: the start menu and online-room screens that multiplayer games share.
 *
 *   Lobby.mount({
 *     title: 'Reversi', subtitle: 'Flip your opponent\'s discs.',
 *     players: [2, 2],                  // [min, max]; a range shows a "Players" picker for games on one phone
 *     accent: '#0a84ff', bg: '#0b1220',
 *     onLocal(n) { ... },               // start a game on this phone with n players
 *     onOnline(room, n) { ... },        // a full room is ready: room.id is my seat (0..n-1); see net.js for room.send / room.on
 *     online: true                      // false hides the online button
 *   });
 *   Lobby.menu();                       // show the menu again (leaving a game); it closes any open room
 *
 * Needs net.js (LiquidNet) loaded first. Styles are injected and prefixed lb-.
 */
(function () {
  const css = `
  .lb{position:fixed;inset:0;z-index:50;display:none;flex-direction:column;align-items:center;justify-content:center;gap:14px;padding:max(56px,env(safe-area-inset-top)) 16px 16px;text-align:center;color:#fff;font-family:-apple-system,Roboto,Helvetica,Arial,sans-serif}
  .lb.on{display:flex}
  .lb h1{font-size:34px;letter-spacing:-.5px}.lb p{opacity:.65;font-size:15px}
  .lb button{background:var(--lb-a);color:#fff;border:0;border-radius:16px;padding:14px 22px;font-size:17px;font-weight:600;min-width:220px;min-height:48px;font-family:inherit}
  .lb button.alt{background:rgba(255,255,255,.14)}
  .lb .seg{display:flex;gap:8px}.lb .seg button{min-width:64px;padding:10px 0;font-size:18px;background:rgba(255,255,255,.14)}.lb .seg button.sel{background:var(--lb-a)}
  .lb input{background:rgba(255,255,255,.12);color:#fff;border:0;border-radius:14px;padding:12px;font-size:26px;letter-spacing:6px;text-align:center;width:220px;text-transform:uppercase;font-family:inherit}
  .lb .code{font-size:46px;font-weight:800;letter-spacing:8px;opacity:1}`;
  const st = document.createElement('style'); st.textContent = css; document.head.appendChild(st);

  let cfg = null, n = 2, room = null, menuEl, lobbyEl, started = false;
  const el = (cls) => { const d = document.createElement('div'); d.className = 'lb ' + (cls || ''); document.body.appendChild(d); return d; };
  const noNet = 'Online play needs a server: set one in Games > Settings.';

  function show(which) { menuEl.classList.toggle('on', which === 'menu'); lobbyEl.classList.toggle('on', which === 'lobby'); }
  function closeRoom() { if (room) { room.close(); room = null; } started = false; }

  function drawMenu() {
    const [mn, mx] = cfg.players;
    menuEl.innerHTML = '<h1></h1><p class="sub"></p>' +
      (mn < mx ? '<p>Players</p><div class="seg">' + Array.from({ length: mx - mn + 1 }, (_, i) => `<button data-n="${mn + i}" class="${mn + i === n ? 'sel' : ''}">${mn + i}</button>`).join('') + '</div>' : '') +
      '<button class="go">Play on this phone</button>' + (cfg.online !== false ? '<button class="alt on">Play online</button><p class="note"></p>' : '');
    menuEl.querySelector('h1').textContent = cfg.title; menuEl.querySelector('.sub').textContent = cfg.subtitle || '';
    menuEl.querySelectorAll('.seg button').forEach(b => b.onclick = () => { n = +b.dataset.n; menuEl.querySelectorAll('.seg button').forEach(x => x.classList.toggle('sel', x === b)); });
    menuEl.querySelector('.go').onclick = () => { closeRoom(); menuEl.classList.remove('on'); cfg.onLocal(n); };
    const online = menuEl.querySelector('.alt'); if (online) online.onclick = openLobby;
    const note = menuEl.querySelector('.note'); if (note && !LiquidNet.available()) note.textContent = noNet;
  }

  function openLobby() {
    if (!LiquidNet.available()) { const note = menuEl.querySelector('.note'); if (note) note.textContent = noNet; return; }
    show('lobby');
    lobbyEl.innerHTML = '<h1>Play online</h1><div class="body" style="display:flex;flex-direction:column;align-items:center;gap:12px"><button class="mk"></button><p>or enter a friend\'s code</p><input maxlength="5" placeholder="CODE" autocomplete="off"><button class="alt jn">Join</button><p class="err"></p></div><button class="alt back">Back</button>';
    lobbyEl.querySelector('.mk').textContent = 'Create a room' + (cfg.players[0] < cfg.players[1] ? ' for ' + n : '');
    lobbyEl.querySelector('.mk').onclick = () => connect(() => LiquidNet.create(n));
    lobbyEl.querySelector('.jn').onclick = () => connect(() => LiquidNet.join(lobbyEl.querySelector('input').value));
    lobbyEl.querySelector('.back').onclick = () => { closeRoom(); show('menu'); };
  }

  function connect(open) {
    const err = lobbyEl.querySelector('.err'); err.textContent = 'Connecting…';
    open().then(r => {
      room = r; const size = r.n;
      const begin = () => { if (started) return; started = true; lobbyEl.classList.remove('on'); cfg.onOnline(room, size); };
      room.on('players', c => { const w = lobbyEl.querySelector('.wait'); if (w) w.textContent = 'Waiting for players (' + c + '/' + size + ')…'; if (c >= size) begin(); });
      if (room.players >= size) { begin(); return; }
      lobbyEl.querySelector('.body').innerHTML = '<p>Tell your friends this code</p><div class="code"></div><p class="wait">Waiting for players (' + room.players + '/' + size + ')…</p>';
      lobbyEl.querySelector('.code').textContent = room.code;
    }).catch(e => { err.textContent = e.message; });
  }

  window.Lobby = {
    mount(c) {
      cfg = c; n = c.players[0];
      document.documentElement.style.setProperty('--lb-a', c.accent || '#0a84ff');
      menuEl = el('menu'); lobbyEl = el('lobby'); menuEl.style.background = lobbyEl.style.background = c.bg || '#0b1220';
      drawMenu(); show('menu');
    },
    menu() { closeRoom(); drawMenu(); show('menu'); },
    get room() { return room; }
  };
})();
