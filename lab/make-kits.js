// Builds the standard practice kits on the lab server through a bot, so kits.yml can be copied to a real server
// running the same Minecraft version. Usage: node lab/make-kits.js
const path = require('path');
const { execFileSync } = require('child_process');
const mineflayer = require(path.join(__dirname, 'node_modules', 'mineflayer'));
const rcon = (...c) => execFileSync('python3', [path.join(__dirname, 'rcon.py'), ...c]).toString().replace(/§./g, '').trim();
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const prot = (n) => `[enchantments={protection:${n},unbreaking:3}]`;
const kits = {
  nodebuff: {
    name: 'NoDebuff',
    give: ['diamond_sword[enchantments={sharpness:3,unbreaking:3}]', 'ender_pearl 16', 'cooked_beef 64',
      'potion[potion_contents={potion:"minecraft:strong_swiftness"}] 1', ...Array(33).fill('splash_potion[potion_contents={potion:"minecraft:strong_healing"}]')],
    armor: { head: 'diamond_helmet' + prot(2), chest: 'diamond_chestplate' + prot(2), legs: 'diamond_leggings' + prot(2), feet: 'diamond_boots' + prot(2) },
    rules: ['pearl_cooldown', 'no_friendly_fire'], ranked: true,
  },
  crystal: {
    name: 'Crystal',
    give: ['netherite_sword[enchantments={sharpness:5,unbreaking:3}]', 'end_crystal 64', 'obsidian 64', 'respawn_anchor 16', 'glowstone 64',
      'golden_apple 64', 'ender_pearl 16', 'experience_bottle 64', 'totem_of_undying', 'totem_of_undying', 'totem_of_undying', 'totem_of_undying',
      'totem_of_undying', 'totem_of_undying', 'netherite_pickaxe[enchantments={efficiency:5}]'],
    armor: { head: 'netherite_helmet' + prot(4), chest: 'netherite_chestplate' + prot(4),
      legs: 'netherite_leggings[enchantments={blast_protection:4,unbreaking:3}]', feet: 'netherite_boots' + prot(4), offhand: 'totem_of_undying' },
    rules: ['build', 'build_height_limit', 'no_friendly_fire'], settings: { 'build-height': 30 }, ranked: true,
  },
  sumo: { name: 'Sumo', give: [], rules: ['sumo', 'no_hunger', 'no_friendly_fire'], settings: { 'countdown-seconds': 3 }, ranked: true },
  boxing: {
    name: 'Boxing', give: ['diamond_sword'], rules: ['boxing', 'no_hunger', 'no_friendly_fire'], effect: 'speed', settings: { 'boxing-hits': 100 }, ranked: true,
  },
  builduhc: {
    name: 'BuildUHC',
    give: ['diamond_sword[enchantments={sharpness:3}]', 'bow[enchantments={power:3}]', 'golden_apple 6', 'cobblestone 64', 'oak_planks 64',
      'water_bucket', 'lava_bucket', 'water_bucket', 'lava_bucket', 'diamond_pickaxe', 'diamond_axe', 'cooked_beef 32', 'arrow 32', 'cobblestone 64'],
    armor: { head: 'diamond_helmet' + prot(2), chest: 'diamond_chestplate' + prot(2), legs: 'diamond_leggings' + prot(2), feet: 'diamond_boots' + prot(2) },
    rules: ['build', 'build_height_limit', 'no_natural_regen', 'golden_heads', 'no_friendly_fire'], ranked: true,
  },
  gapple: {
    name: 'Gapple',
    give: ['diamond_sword[enchantments={sharpness:5,unbreaking:3}]', 'golden_apple 32', 'cooked_beef 32',
      'potion[potion_contents={potion:"minecraft:strong_strength"}]', 'potion[potion_contents={potion:"minecraft:strong_swiftness"}]'],
    armor: { head: 'diamond_helmet' + prot(4), chest: 'diamond_chestplate' + prot(4), legs: 'diamond_leggings' + prot(4), feet: 'diamond_boots' + prot(4) },
    rules: ['no_friendly_fire'], ranked: true,
  },
};

(async () => {
  const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25621, username: 'KitMaker', version: '1.21.11', auth: 'offline', hideErrors: true });
  const log = [];
  bot.on('message', (m) => log.push(m.toString()));
  await new Promise((r) => bot.once('spawn', r));
  await sleep(1500);
  rcon('minecraft:op KitMaker', 'minecraft:tp KitMaker 0.5 -60 0.5', 'minecraft:gamemode survival KitMaker');
  const say = async (c) => { bot.chat(c); await sleep(600); };
  for (const [id, k] of Object.entries(kits)) {
    await say('/pd kit delete ' + id);
    rcon('minecraft:clear KitMaker', 'minecraft:effect clear KitMaker');
    for (const g of k.give) {
      const [item, n] = g.match(/^(.*?)(?: (\d+))?$/).slice(1);
      const out = rcon(`minecraft:give KitMaker minecraft:${item} ${n || 1}`);
      if (!/^Gave/.test(out)) console.log(id, 'give failed:', item, out);
    }
    for (const [slot, item] of Object.entries(k.armor || {})) {
      const where = slot === 'offhand' ? 'weapon.offhand' : 'armor.' + slot;
      const out = rcon(`minecraft:item replace entity KitMaker ${where} with minecraft:${item}`);
      if (/rror|nknown/.test(out)) console.log(id, 'armor failed:', item, out);
    }
    if (k.effect) rcon(`minecraft:effect give KitMaker minecraft:${k.effect} infinite 1 true`);
    await sleep(800);
    await say('/pd kit create ' + id);
    await say(`/pd kit name ${id} ${k.name}`);
    for (const r of k.rules) await say(`/pd kit rule ${id} ${r} on`);
    for (const [key, v] of Object.entries(k.settings || {})) await say(`/pd kit setting ${id} ${key} ${v}`);
    if (k.ranked) await say(`/pd kit ranked ${id} on`);
    if (k.effect) await say(`/pd kit effects ${id}`);
  }
  for (const id of ['build', 'boxing_test']) await say('/pd kit delete ' + id);
  rcon('minecraft:clear KitMaker', 'minecraft:effect clear KitMaker', 'minecraft:deop KitMaker');
  console.log(log.filter((l) => /Kit|kit|rror/.test(l)).slice(-40).join('\n'));
  bot.quit();
  await sleep(1000);
  process.exit(0);
})();
