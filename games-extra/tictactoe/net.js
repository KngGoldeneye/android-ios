/* LiquidNet: a tiny room client for turn-based online games (2 to 4 players).
 *
 * The relay server only passes small JSON messages between the people in one room, so a game just has to send moves:
 *
 *   if (LiquidNet.available()) {                       // a relay URL is set (Games > Settings, or ?relay=wss://...)
 *     const room = await LiquidNet.create(2);          // or: await LiquidNet.join('K7QX2')
 *     room.code; room.id; room.n; room.players;        // room code, my seat (0..n-1), seats in the room, people here now
 *     room.on('msg', (from, data) => { ... });         // a move from another seat
 *     room.on('players', count => { ... });            // someone joined or left
 *     room.on('closed', () => { ... });                // connection lost
 *     room.send({ col: 3 });                           // send a move to everyone else
 *     room.close();
 *   }
 *
 * Idle rooms cost almost nothing: there is one small keep-alive every 30 s and nothing else is sent between moves.
 */
(function () {
  function relayUrl() {
    try { if (window.LiquidHost && LiquidHost.relay) { const r = LiquidHost.relay(); if (r) return r; } } catch (e) {}
    try { const q = new URLSearchParams(location.search).get('relay'); if (q) return q; } catch (e) {}
    try { return localStorage.getItem('liquid.relay') || ''; } catch (e) { return ''; }
  }

  function open(first) {
    return new Promise((resolve, reject) => {
      const url = relayUrl();
      if (!url) return reject(new Error('No online server is set up.'));
      let ws;
      try { ws = new WebSocket(url); } catch (e) { return reject(new Error('Bad server address.')); }
      const handlers = {}; let ka = null, settled = false, room = null;
      const emit = (t, ...a) => (handlers[t] || []).forEach(f => { try { f(...a); } catch (e) {} });
      const fail = m => { if (!settled) { settled = true; reject(new Error(m)); } };
      const timeout = setTimeout(() => { fail('The server did not answer.'); try { ws.close(); } catch (e) {} }, 8000);
      ws.onopen = () => { ws.send(JSON.stringify(first)); };
      ws.onerror = () => fail('Could not reach the server.');
      ws.onclose = () => { clearInterval(ka); clearTimeout(timeout); fail('Connection closed.'); if (room) emit('closed'); };
      ws.onmessage = ev => {
        let m; try { m = JSON.parse(ev.data); } catch (e) { return; }
        if (m.t === 'error') { fail(m.m || 'Something went wrong.'); try { ws.close(); } catch (e) {} return; }
        if (!room && (m.t === 'created' || m.t === 'joined')) {
          clearTimeout(timeout); settled = true;
          room = {
            code: m.code, id: m.id, n: m.n, players: m.players,
            on(t, f) { (handlers[t] = handlers[t] || []).push(f); return room; },
            send(d) { if (ws.readyState === 1) ws.send(JSON.stringify({ t: 'msg', d })); },
            close() { try { ws.close(); } catch (e) {} }
          };
          ka = setInterval(() => { if (ws.readyState === 1) ws.send('{"t":"ping"}'); }, 30000);
          resolve(room); return;
        }
        if (!room) return;
        if (m.t === 'players') { room.players = m.players; emit('players', m.players); }
        else if (m.t === 'msg') emit('msg', m.from, m.d);
      };
    });
  }

  window.LiquidNet = {
    available() { return !!relayUrl(); },
    relay: relayUrl,
    create(n) { return open({ t: 'create', n: Math.max(2, Math.min(4, n | 0 || 2)) }); },
    join(code) { return open({ t: 'join', code: String(code || '').toUpperCase().replace(/[^A-Z0-9]/g, '') }); }
  };
})();
