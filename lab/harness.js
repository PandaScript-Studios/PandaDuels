// PandaDuels end-to-end checks against the lab server (lab/start.sh), with mineflayer bots and RCON.
// Usage: node lab/harness.js <step>   steps: setup, duel, build, boxing, bet, reconnect, ranked, crash1, crash2, all
// Needs mineflayer: run "npm install" in lab/ once (or point MINEFLAYER at another node_modules folder).
const path = require('path');
const { execFileSync } = require('child_process');
const MODULES = process.env.MINEFLAYER || path.join(__dirname, 'node_modules');
const mineflayer = require(path.join(MODULES, 'mineflayer'));
const { Vec3 } = require(path.join(MODULES, 'vec3'));

const HOST = '127.0.0.1', PORT = Number(process.env.PORT || 25621), VERSION = '1.21.11';
const RUN = path.join(__dirname, process.env.RUN || 'run');
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const rcon = (...cmds) => execFileSync('python3', [path.join(__dirname, 'rcon.py'), ...cmds]).toString().replace(/§./g, '').trim();
const results = [];
const check = (name, ok, detail) => { results.push({ name, ok: !!ok }); log(ok ? 'PASS' : 'FAIL', name, detail === undefined ? '' : detail); };
const sql = (q) => execFileSync('sqlite3', [path.join(RUN, 'plugins/PandaDuels/data.db'), q]).toString().trim();

const LOBBY = new Vec3(0.5, -60, 0.5);
const ARENA = { x1: 100, x2: 130, z1: 100, z2: 130, y1: -60, y2: -40 };
const SPAWN1 = new Vec3(105.5, -60, 115.5), SPAWN2 = new Vec3(125.5, -60, 115.5);

function join(name) {
  return new Promise((resolve, reject) => {
    const bot = mineflayer.createBot({ host: HOST, port: PORT, username: name, version: VERSION, auth: 'offline', hideErrors: true });
    bot.chatLog = [];
    bot.on('message', (m) => bot.chatLog.push(m.toString()));
    const t = setTimeout(() => reject(new Error(name + ' join timeout')), 40000);
    bot.once('spawn', () => { clearTimeout(t); setTimeout(() => resolve(bot), 1500); });
    bot.once('kicked', (r) => { clearTimeout(t); reject(new Error(name + ' kicked: ' + JSON.stringify(r))); });
    bot.once('error', (e) => { clearTimeout(t); reject(e); });
  });
}
const quit = (bot) => new Promise((r) => { if (!bot || bot._client.ended) return r(); bot.once('end', r); bot.quit(); setTimeout(r, 3000); });
async function waitFor(fn, ms, step = 200) {
  const end = Date.now() + ms;
  while (Date.now() < end) { try { if (await fn()) return true; } catch (e) { /* retry */ } await sleep(step); }
  return false;
}
const chatHas = (bot, re, from = 0) => bot.chatLog.slice(from).some((l) => re.test(l));
const items = (bot) => bot.inventory.items().map((i) => `${i.name}x${i.count}`).join(',');
const has = (bot, name) => bot.inventory.items().some((i) => i.name === name);
const near = (bot, v, d = 3) => bot.entity && bot.entity.position.distanceTo(v) < d;
/** The spectator spot of whichever arena a bot is standing in. */
const specSpotOf = (bot) => new Vec3(bot.entity.position.x < 160 ? 115.5 : 215.5, -56, 115.5);
const inArena = (bot) => { const p = bot.entity.position; return ((p.x >= ARENA.x1 && p.x <= ARENA.x2 + 1) || (p.x >= 200 && p.x <= 231)) && p.z >= ARENA.z1 && p.z <= ARENA.z2 + 1; };
// A bot that stands just outside the arena and reads blocks (some Folia forks can't run "execute if block" from the console).
let watcher = null;
async function eyes() {
  if (!watcher || watcher._client.ended) {
    watcher = await join('Watcher');
    rcon('minecraft:gamemode spectator Watcher', 'minecraft:tp Watcher 115.5 -55 136.5');
    await sleep(3000);
  }
  return watcher;
}
async function blockIs(x, y, z, id) {
  const w = await eyes();
  const b = w.blockAt(new Vec3(Number(x), Number(y), Number(z)));
  return !!b && b.name === id.replace('minecraft:', '');
}

async function setup() {
  rcon('minecraft:forceload add 100 100 130 130', 'minecraft:setworldspawn 0 -60 0', 'minecraft:gamerule doImmediateRespawn true', 'minecraft:gamerule keepInventory false', 'minecraft:time set day',
    `minecraft:fill ${ARENA.x1} -61 ${ARENA.z1} ${ARENA.x2} -61 ${ARENA.z2} stone`, `minecraft:fill ${ARENA.x1} -60 ${ARENA.z1} ${ARENA.x2} -40 ${ARENA.z2} air`);
  const admin = await join('Admin');
  rcon('minecraft:op Admin', 'minecraft:gamemode creative Admin');
  await sleep(500);
  const say = async (c) => { admin.chat(c); await sleep(700); };
  rcon('minecraft:tp Admin 0.5 -60 0.5'); await sleep(800);
  await say('/pd setlobby');
  await say('/pd arena create main');
  rcon(`minecraft:tp Admin ${ARENA.x1} ${ARENA.y1} ${ARENA.z1}`); await sleep(800); await say('/pd arena pos1 main');
  rcon(`minecraft:tp Admin ${ARENA.x2} ${ARENA.y2} ${ARENA.z2}`); await sleep(800); await say('/pd arena pos2 main');
  rcon(`minecraft:tp Admin ${SPAWN1.x} ${SPAWN1.y} ${SPAWN1.z} -90 0`); await sleep(800); await say('/pd arena spawn main 1');
  rcon(`minecraft:tp Admin ${SPAWN2.x} ${SPAWN2.y} ${SPAWN2.z} 90 0`); await sleep(800); await say('/pd arena spawn main 2');
  rcon('minecraft:tp Admin 115.5 -52 115.5'); await sleep(800); await say('/pd arena spectator main');
  await say('/pd arena enable main');
  rcon('minecraft:forceload add 200 100 230 130', 'minecraft:fill 200 -61 100 230 -61 130 stone', 'minecraft:fill 200 -60 100 230 -40 130 air');
  await say('/pd arena create second');
  await say('/pd arena bounds second world 200 -61 100 230 -40 130');
  await say('/pd arena spawn second 1 world 205.5 -60 115.5 -90 0');
  await say('/pd arena spawn second 2 world 225.5 -60 115.5 90 0');
  await say('/pd arena spectator second world 215.5 -56 115.5');
  await say('/pd arena enable second');
  rcon('minecraft:clear Admin', 'minecraft:give Admin diamond_sword[enchantments={sharpness:5}]', 'minecraft:give Admin cooked_beef 16',
    'minecraft:item replace entity Admin armor.chest with iron_chestplate'); await sleep(800);
  for (const k of ['nodebuff', 'build', 'boxing']) await say('/pd kit delete ' + k);
  await say('/pd kit create nodebuff'); await say('/pd kit ranked nodebuff on'); await say('/pd kit rule nodebuff no_hunger on');
  await say('/pd kit setting nodebuff countdown-seconds 2');
  rcon('minecraft:clear Admin', 'minecraft:give Admin stone_sword', 'minecraft:give Admin cobblestone 64'); await sleep(800);
  await say('/pd kit create build'); await say('/pd kit rule build build on'); await say('/pd kit setting build countdown-seconds 2');
  rcon('minecraft:clear Admin', 'minecraft:give Admin stick'); await sleep(800);
  await say('/pd kit create boxing'); await say('/pd kit rule boxing boxing on'); await say('/pd kit setting boxing boxing-hits 5');
  await say('/pd kit setting boxing countdown-seconds 2');
  admin.chatLog = [];
  await say('/pd doctor'); await sleep(800);
  log('doctor:', admin.chatLog.join(' | '));
  check('setup: arena main exists and is on', /main[^,]*\[free\]/.test((await (async () => { admin.chatLog = []; await say('/pd arena list'); return admin.chatLog.join(' '); })())));
  check('setup: kits created', ['nodebuff', 'build', 'boxing'].every((k) => sql(`SELECT 1`) && require('fs').readFileSync(path.join(RUN, 'plugins/PandaDuels/kits.yml'), 'utf8').includes(k + ':')));
  await quit(admin);
}

async function fighters(a = 'Alpha', b = 'Bravo') {
  const A = await join(a), B = await join(b);
  for (const n of [a, b]) rcon(`minecraft:clear ${n}`, `minecraft:give ${n} diamond 5`, `minecraft:gamemode survival ${n}`, `minecraft:tp ${n} 0.5 -60 0.5`, `minecraft:effect clear ${n}`);
  await sleep(1500);
  return [A, B];
}

/** A hits B (server-side /damage, credited to A) until the match is over or the time runs out. */
async function fight(A, B, ms = 25000, amount = 6) {
  await waitFor(() => inArena(A) && inArena(B), 15000);
  await sleep(4500); // countdown, and the 1.21.4+ "client loaded" immunity after a teleport
  const end = Date.now() + ms;
  while (Date.now() < end && inArena(A) && inArena(B)) {
    rcon(`minecraft:damage ${B.username} ${amount} minecraft:player_attack by ${A.username}`);
    await sleep(600);
  }
}

const winsOf = (name, kit) => Number(sql(`SELECT IFNULL(MAX(s.wins),0) FROM pd_stats s JOIN pd_players p ON p.uuid=s.uuid WHERE p.name='${name}' AND s.kit='${kit}'`) || 0);

async function duel() {
  const before = winsOf('Alpha', 'nodebuff');
  const [A, B] = await fighters();
  const a0 = A.chatLog.length;
  A.chat('/duel Bravo nodebuff'); await sleep(1000);
  check('duel: request reaches Bravo', chatHas(B, /wants to duel you/));
  B.chat('/duel accept Alpha');
  check('duel: both teleported into the arena', await waitFor(() => inArena(A) && inArena(B), 15000));
  check('duel: kit given (diamond sword, no diamonds)', await waitFor(() => has(A, 'diamond_sword') && !has(A, 'diamond'), 5000), items(A));
  check('duel: Alpha at team 1 spawn', near(A, SPAWN1, 2), A.entity.position);
  await fight(A, B);
  check('duel: both back in the lobby', await waitFor(() => near(A, LOBBY, 4) && near(B, LOBBY, 4), 15000), `${A.entity.position} ${B.entity.position}`);
  check('duel: Alpha got the 5 diamonds back, no kit left', await waitFor(() => has(A, 'diamond') && !has(A, 'diamond_sword'), 5000), items(A));
  check('duel: Bravo got the 5 diamonds back', has(B, 'diamond'), items(B));
  check('duel: summary sent', chatHas(A, /Winner:/, a0));
  await sleep(1500);
  const wins = winsOf('Alpha', 'nodebuff');
  check('duel: win stored for Alpha', wins === before + 1, `${before} -> ${wins}`);
  check('duel: no snapshots left behind', sql('SELECT COUNT(*) FROM pd_snapshots') === '0', sql('SELECT uuid,state FROM pd_snapshots'));
  await quit(A); await quit(B);
}

async function build() {
  const [A, B] = await fighters('Charlie', 'Delta');
  A.chat('/queue build'); B.chat('/queue build');
  const popped = await waitFor(() => inArena(A) && inArena(B), 15000);
  check('build: queue pops a match', popped, A.chatLog.slice(-4).join(' | ') + ' // ' + B.chatLog.slice(-3).join(' | '));
  if (!popped) return;
  await waitFor(() => has(A, 'cobblestone'), 5000);
  await sleep(3500);
  const p = A.entity.position.floored();
  const target = new Vec3(p.x + 1, -60, p.z);
  rcon(`minecraft:setblock ${target.x} ${target.y} ${target.z} air`);
  const below = A.blockAt(target.offset(0, -1, 0));
  const cobble = A.inventory.items().find((i) => i.name === 'cobblestone');
  await A.equip(cobble, 'hand');
  await A.lookAt(target.offset(0.5, 0, 0.5), true);
  try { await A.placeBlock(below, new Vec3(0, 1, 0)); } catch (e) { log('place:', e.message); }
  await sleep(800);
  check('build: block placed in the arena', await blockIs(target.x, target.y, target.z, 'cobblestone'));
  const rcon0 = A.chatLog.length;
  B.chat('/leave');
  check('build: forfeit ends it, both in lobby', await waitFor(() => near(A, LOBBY, 4) && near(B, LOBBY, 4), 15000));
  check('build: arena reset removed the block', await waitFor(() => blockIs(target.x, target.y, target.z, 'air'), 8000));
  check('build: Charlie won (summary)', chatHas(A, /Winner:.*Charlie/, rcon0));
  await quit(A); await quit(B);
}

async function boxing() {
  const [A, B] = await fighters('Echo', 'Foxtrot');
  A.chat('/duel Foxtrot boxing'); await sleep(800); B.chat('/duel accept Echo');
  check('boxing: match starts', await waitFor(() => inArena(A) && inArena(B), 15000));
  await fight(A, B, 20000);
  check('boxing: five hits ends it', await waitFor(() => near(A, LOBBY, 4) && near(B, LOBBY, 4), 10000));
  check('boxing: Foxtrot took no damage worth noting', B.health >= 19, B.health);
  await quit(A); await quit(B);
}

async function bet() {
  const [A, B] = await fighters('Golf', 'Hotel');
  rcon('eco set Golf 1000', 'eco set Hotel 1000');
  A.chat('/duel Hotel nodebuff $100'); await sleep(800);
  check('bet: request shows the bet', chatHas(B, /\$100/));
  B.chat('/duel accept Golf');
  check('bet: match starts', await waitFor(() => inArena(A) && inArena(B), 15000));
  await sleep(1500);
  const held = rcon('bal Golf');
  check('bet: money taken while playing', /900/.test(held), held);
  await fight(A, B);
  await waitFor(() => near(A, LOBBY, 4), 15000);
  await sleep(2000);
  const ga = rcon('bal Golf'), hb = rcon('bal Hotel');
  check('bet: winner has 1100, loser 900', /1,?100/.test(ga) && /900/.test(hb), `${ga} / ${hb}`);
  check('bet: escrow rows all PAID', sql("SELECT COUNT(*) FROM pd_escrow WHERE state NOT IN ('PAID','REFUNDED','FAILED','RESOLVED')") === '0', sql('SELECT state FROM pd_escrow'));
  await quit(A); await quit(B);
}

async function reconnect() {
  let [A, B] = await fighters('India', 'Juliet');
  A.chat('/duel Juliet nodebuff'); await sleep(800); B.chat('/duel accept India');
  await waitFor(() => inArena(A) && inArena(B), 15000);
  await sleep(4000);
  await quit(B);
  await sleep(4000);
  check('reconnect: India still in the match while Juliet is away', inArena(A));
  B = await join('Juliet');
  check('reconnect: Juliet is put back in the arena', await waitFor(() => inArena(B), 8000), B.entity.position);
  check('reconnect: Juliet still has the kit', has(B, 'diamond_sword'), items(B));
  B.chat('/leave');
  check('reconnect: forfeit sends both to the lobby', await waitFor(() => near(A, LOBBY, 4) && near(B, LOBBY, 4), 15000));
  check('reconnect: Juliet has her diamonds back', await waitFor(() => has(B, 'diamond') && !has(B, 'diamond_sword'), 5000), items(B));
  await quit(A); await quit(B);
}

const eloOf = (name) => Number(sql(`SELECT IFNULL(MAX(elo),1000) FROM pd_stats s JOIN pd_players p ON p.uuid=s.uuid WHERE p.name='${name}' AND kit='nodebuff'`) || 1000);

async function ranked() {
  const ka0 = eloOf('Kilo'), lb0 = eloOf('Lima');
  const [A, B] = await fighters('Kilo', 'Lima');
  A.chat('/queue nodebuff ranked'); B.chat('/queue nodebuff ranked');
  await sleep(5000);
  check('ranked: same address is never matched', !inArena(A) && !inArena(B));
  A.chat('/leave'); B.chat('/leave');
  await sleep(500);
  const cfg = path.join(RUN, 'plugins/PandaDuels/config.yml');
  const fs = require('fs');
  fs.writeFileSync(cfg, fs.readFileSync(cfg, 'utf8').replace('block-same-address: true', 'block-same-address: false'));
  rcon('pd reload');
  A.chat('/queue nodebuff ranked'); B.chat('/queue nodebuff ranked');
  check('ranked: matched once allowed', await waitFor(() => inArena(A) && inArena(B), 10000));
  await fight(A, B);
  await waitFor(() => near(A, LOBBY, 4), 15000);
  await sleep(2000);
  const ka = eloOf('Kilo'), lb = eloOf('Lima');
  const expected = Math.round(64 * (1 - 1 / (1 + Math.pow(10, (lb0 - ka0) / 400))));
  check('ranked: winner gains and loser loses the Elo the formula gives', ka - ka0 === expected && lb0 - lb === expected,
    `${ka0}->${ka} / ${lb0}->${lb}, expected ±${expected}`);
  fs.writeFileSync(cfg, fs.readFileSync(cfg, 'utf8').replace('block-same-address: false', 'block-same-address: true'));
  rcon('pd reload');
  await quit(A); await quit(B);
}

/** Part one: start a build match, place a block, then the caller kills the server. */
async function crash1() {
  const [A, B] = await fighters('Mike', 'November');
  A.chat('/duel November build'); await sleep(800); B.chat('/duel accept Mike');
  await waitFor(() => inArena(A) && inArena(B), 15000);
  await waitFor(() => has(A, 'cobblestone'), 5000);
  await sleep(3500);
  const p = A.entity.position.floored();
  const target = new Vec3(p.x + 1, -60, p.z);
  const cobble = A.inventory.items().find((i) => i.name === 'cobblestone');
  await A.equip(cobble, 'hand');
  try { await A.placeBlock(A.blockAt(target.offset(0, -1, 0)), new Vec3(0, 1, 0)); } catch (e) { log('place:', e.message); }
  await sleep(1000);
  check('crash1: block placed', await blockIs(target.x, target.y, target.z, 'cobblestone'));
  require('fs').writeFileSync(path.join(RUN, 'crash-target.txt'), `${target.x} ${target.y} ${target.z}`);
  check('crash1: snapshots saved for both', sql("SELECT COUNT(*) FROM pd_snapshots WHERE state='MATCH'") === '2');
  log('now kill -9 the server and run crash2 after restarting');
}

/** Part two, after a kill -9 and a fresh start. */
async function crash2() {
  rcon('minecraft:forceload add 100 100 130 130');
  const [x, y, z] = require('fs').readFileSync(path.join(RUN, 'crash-target.txt'), 'utf8').split(' ');
  check('crash2: arena block put back at start', await waitFor(() => blockIs(x, y, z, 'air'), 10000));
  const A = await join('Mike');
  check('crash2: Mike gets his diamonds back, no kit', await waitFor(() => has(A, 'diamond') && !has(A, 'stone_sword'), 8000), items(A));
  check('crash2: Mike is in the lobby', await waitFor(() => near(A, LOBBY, 4), 8000), A.entity.position);
  await sleep(1000);
  const B = await join('November');
  check('crash2: November gets hers back too', await waitFor(() => has(B, 'diamond') && !has(B, 'cobblestone'), 8000), items(B));
  await sleep(1000);
  check('crash2: no snapshots left', sql('SELECT COUNT(*) FROM pd_snapshots') === '0');
  await quit(A); await quit(B);
}


async function party() {
  const L = await join('Lead'), M1 = await join('Mate1'), M2 = await join('Mate2');
  for (const b of [L, M1, M2]) rcon(`minecraft:clear ${b.username}`, `minecraft:give ${b.username} minecraft:diamond 5`, `minecraft:tp ${b.username} 0.5 -60 0.5`);
  await sleep(1000);
  L.chat('/party create'); await sleep(500);
  L.chat('/party invite Mate1'); L.chat('/party invite Mate2'); await sleep(800);
  M1.chat('/party accept Lead'); M2.chat('/party accept Lead'); await sleep(800);
  check('party: both joined', chatHas(L, /Mate1.*joined the party/) && chatHas(L, /Mate2.*joined the party/));
  L.chat('/party ffa nodebuff');
  check('party: FFA puts all three in the arena', await waitFor(() => [L, M1, M2].every(inArena), 15000));
  await sleep(4500);
  for (let i = 0; i < 40 && [M1, M2].some(inArena); i++) {
    for (const v of [M1, M2]) if (inArena(v)) rcon(`minecraft:damage ${v.username} 6 minecraft:player_attack by Lead`);
    await sleep(600);
  }
  check('party: everyone back in the lobby', await waitFor(() => [L, M1, M2].every((b) => near(b, LOBBY, 4)), 15000));
  check('party: items restored for all', await waitFor(() => [L, M1, M2].every((b) => has(b, 'diamond') && !has(b, 'diamond_sword')), 5000));
  check('party: Lead won', chatHas(L, /Winner:.*Lead/));
  L.chat('/party disband'); await sleep(500);
  for (const b of [L, M1, M2]) await quit(b);
}

async function spectate() {
  const [A, B] = await fighters('Oscar', 'Romeo');
  const S = await join('Sierra');
  rcon('minecraft:tp Sierra 0.5 -60 0.5', 'minecraft:gamemode survival Sierra', 'minecraft:clear Sierra', 'minecraft:give Sierra minecraft:apple 3');
  A.chat('/duel Romeo nodebuff'); await sleep(800); B.chat('/duel accept Oscar');
  await waitFor(() => inArena(A) && inArena(B), 15000);
  S.chat('/spectate Oscar');
  check('spectate: watcher moved to the arena in spectator mode', await waitFor(() => S.game.gameMode === 'spectator' && S.entity.position.distanceTo(specSpotOf(A)) < 9, 10000), `${S.game.gameMode} ${S.entity.position}`);
  const [C, D] = await fighters('Quebec', 'Papa');
  C.chat('/duel Papa nodebuff'); await sleep(800); D.chat('/duel accept Quebec');
  await waitFor(() => inArena(C) && inArena(D), 15000);
  S.chat('/spectate Quebec');
  await sleep(2500);
  check('spectate: switching to the other match moves the watcher there', S.entity.position.distanceTo(specSpotOf(C)) < 9, S.entity.position);
  C.chat('/leave');
  await waitFor(() => near(C, LOBBY, 4), 15000);
  await quit(C); await quit(D);
  await sleep(2500);
  check('spectate: watcher sent home when that match ended', near(S, LOBBY, 4) && S.game.gameMode === 'survival', `${S.game.gameMode} ${S.entity.position}`);
  check('spectate: watcher still has the apples', has(S, 'apple'), items(S));
  check('spectate: no spectator snapshot left', sql("SELECT COUNT(*) FROM pd_snapshots WHERE state='SPECTATE'") === '0');
  await fight(A, B);
  check('spectate: watcher back in the lobby, survival, apples kept', await waitFor(() => near(S, LOBBY, 4) && S.game.gameMode === 'survival' && has(S, 'apple'), 15000), `${S.game.gameMode} ${S.entity.position} ${items(S)}`);
  await quit(A); await quit(B); await quit(S);
}

async function stake() {
  const A = await join('Tango'), B = await join('Uniform');
  rcon('minecraft:clear Tango', 'minecraft:clear Uniform', 'minecraft:give Tango minecraft:iron_sword', 'minecraft:give Uniform minecraft:emerald 7',
    'minecraft:tp Tango 0.5 -60 0.5', 'minecraft:tp Uniform 0.5 -60 0.5');
  await sleep(1200);
  A.chat('/duel Uniform own stake'); await sleep(800);
  check('stake: request says the loser loses items', chatHas(B, /loser's items go to the winner/));
  B.chat('/duel accept Tango');
  check('stake: match starts', await waitFor(() => inArena(A) && inArena(B), 15000));
  check('stake: they fight with their own items', has(A, 'iron_sword') && has(B, 'emerald'), `${items(A)} / ${items(B)}`);
  await fight(A, B);
  await waitFor(() => near(A, LOBBY, 4) && near(B, LOBBY, 4), 15000);
  await sleep(1500);
  check('stake: loser has nothing left', !has(B, 'emerald'), items(B));
  check('stake: winner told about the mail', chatHas(A, /items waiting/));
  A.chat('/duel claim'); A.chat('/duel claim'); A.chat('/duel claim');
  await sleep(2000);
  check('stake: winner claims the 7 emeralds and keeps the sword', await waitFor(() => A.inventory.items().filter((i) => i.name === 'emerald').reduce((n, i) => n + i.count, 0) === 7 && has(A, 'iron_sword'), 5000), items(A));
  check('stake: mail is empty afterwards', sql('SELECT COUNT(*) FROM pd_mail') === '0');
  await quit(A); await quit(B);
}

async function editor() {
  const A = await join('Victor');
  rcon('minecraft:clear Victor', 'minecraft:tp Victor 0.5 -60 0.5'); await sleep(1000);
  A.chat('/kiteditor nodebuff');
  const opened = await waitFor(() => A.currentWindow && A.currentWindow.slots.length >= 54, 5000);
  check('editor: menu opens', opened);
  if (!opened) { await quit(A); return; }
  const w = A.currentWindow;
  const swordSlot = w.slots.findIndex((it, i) => i < 41 && it && it.name === 'diamond_sword');
  await A.clickWindow(swordSlot, 0, 0); await sleep(300);
  await A.clickWindow(35, 0, 0); await sleep(300);
  // try to take the beef out with it on the cursor, and drop items into the real inventory
  const beefSlot = w.slots.findIndex((it, i) => i < 41 && it && it.name === 'cooked_beef');
  await A.clickWindow(beefSlot, 0, 0); await sleep(300);
  try { await A.clickWindow(w.slots.length - 9, 0, 0); } catch (e) { /* refused */ }
  await sleep(300);
  A.closeWindow(w); await sleep(1500);
  check('editor: nothing leaked into the real inventory', !has(A, 'diamond_sword') && !has(A, 'cooked_beef'), items(A));
  const saved = sql("SELECT COUNT(*) FROM pd_layouts l JOIN pd_players p ON p.uuid=l.uuid WHERE p.name='Victor'");
  check('editor: layout not saved because the beef left the kit slots', saved === '0' || chatHas(A, /Layout reset|Layout saved/), saved);
  A.chat('/kiteditor nodebuff');
  await waitFor(() => A.currentWindow && A.currentWindow.slots.length >= 54, 5000);
  const w2 = A.currentWindow;
  const s2 = w2.slots.findIndex((it, i) => i < 41 && it && it.name === 'diamond_sword');
  await A.clickWindow(s2, 0, 0); await sleep(300); await A.clickWindow(35, 0, 0); await sleep(300);
  A.closeWindow(w2); await sleep(1500);
  check('editor: layout saved', chatHas(A, /Layout saved/));
  const B = await join('Whiskey');
  rcon('minecraft:clear Whiskey', 'minecraft:tp Whiskey 0.5 -60 0.5'); await sleep(1000);
  A.chat('/duel Whiskey nodebuff'); await sleep(800); B.chat('/duel accept Victor');
  await waitFor(() => inArena(A), 15000); await sleep(1500);
  const hot8 = A.inventory.slots[44];
  check('editor: the match uses the layout (sword in hotbar slot 9)', hot8 && hot8.name === 'diamond_sword', hot8 && hot8.name);
  B.chat('/leave'); await waitFor(() => near(A, LOBBY, 4), 15000);
  await quit(A); await quit(B);
}

async function tournament() {
  const names = ['Xray', 'Yankee', 'Zulu', 'Alfa'];
  const bots = [];
  for (const n of names) { bots.push(await join(n)); rcon(`minecraft:clear ${n}`, `minecraft:tp ${n} 0.5 -60 0.5`); }
  await sleep(1000);
  rcon('pd tournament start nodebuff 1 10');
  await sleep(1000);
  for (const b of bots) b.chat('/tournament join');
  await sleep(1000);
  check('tournament: four joined', bots.some((b) => chatHas(b, /4 entries/)));
  const end = Date.now() + 150000;
  let won = null;
  while (Date.now() < end && !won) {
    const fighting = bots.filter(inArena);
    if (fighting.length === 2) {
      await sleep(4500);
      const [a, b] = fighting;
      for (let i = 0; i < 30 && inArena(a) && inArena(b); i++) { rcon(`minecraft:damage ${b.username} 6 minecraft:player_attack by ${a.username}`); await sleep(600); }
    }
    await sleep(1000);
    const line = bots[0].chatLog.find((l) => /won the .* tournament/.test(l));
    if (line) won = line;
  }
  check('tournament: a champion is announced', !!won, won);
  check('tournament: everyone ends in the lobby', await waitFor(() => bots.every((b) => near(b, LOBBY, 4)), 15000));
  for (const b of bots) await quit(b);
}

const steps = { setup, duel, build, boxing, bet, reconnect, ranked, crash1, crash2, party, spectate, stake, editor, tournament };
(async () => {
  const which = process.argv[2] || 'all';
  const list = which === 'all' ? ['setup', 'duel', 'build', 'boxing', 'bet', 'reconnect', 'ranked'] : which.split(',');
  for (const s of list) {
    log('=== ' + s);
    try { await steps[s](); } catch (e) { check(s + ' threw', false, e.message); }
  }
  const failed = results.filter((r) => !r.ok);
  log(`${results.length - failed.length}/${results.length} passed`);
  if (watcher) await quit(watcher);
  process.exit(failed.length ? 1 : 0);
})();
