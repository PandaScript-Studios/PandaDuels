# PandaDuels

Duels and practice for Paper and Folia, by PandaScript. One jar for Minecraft 1.20.6 through 26.x, Java 21.

Full documentation: **https://docs.pandascript.dev/pandaduels/** · Download: [Modrinth](https://modrinth.com/plugin/pandaduels)

Everything a practice server needs is in the base plugin: arenas that reset themselves, kits with rules, unranked and
ranked queues with Elo, direct duels with rounds and money bets, own-item stake duels, parties, tournaments, spectating,
stats, leaderboards, match history, a kit layout editor, lobby items, queue signs and PlaceholderAPI.

## Install

1. Put `PandaDuels.jar` in `plugins/` and start the server. Optional: Vault plus an economy plugin (bets), PlaceholderAPI.
2. Stand where players should return after a match: `/pd setlobby`.
3. Build an arena, then: `/pd arena create main`, stand in one corner `/pd arena pos1 main`, the opposite corner
   `/pd arena pos2 main`, each team's start `/pd arena spawn main 1` and `/pd arena spawn main 2`, a viewing spot
   `/pd arena spectator main`, then `/pd arena enable main`.
4. Put a kit on (armour, offhand, hotbar) and `/pd kit create nodebuff`. Add rules with `/pd kit rule nodebuff <rule>`,
   make it ranked with `/pd kit ranked nodebuff on`.
5. `/pd doctor` lists anything that's wrong in plain words.

The arena must allow PvP (WorldGuard and similar plugins still apply). Arenas must not overlap; the doctor checks.

## Players

| Command | What it does |
|---|---|
| `/duel <player> [kit] [rounds] [$bet]` | Challenge someone. No kit opens a menu. `3` = first to 3 rounds, `$500` = bet. |
| `/duel <player> own stake` | Fight with your own items; the loser's items go to the winner. |
| `/duel accept <player>`, `/duel deny <player>` | Answer a challenge (also clickable in chat). |
| `/duel rematch`, `/duel toggle`, `/duel claim` | Same opponent again, turn requests off, collect stake winnings. |
| `/queue [kit] [ranked]` | Queue, or open the queue menu. A party leader queues their party of 2. |
| `/leave` | Leave the queue, forfeit a match, stop spectating or leave a tournament. |
| `/party ...` | create, invite, accept, leave, kick, promote, disband, chat, duel, ffa, split. |
| `/spectate <player>`, `/stats [player] [kit]`, `/leaderboard [kit]`, `/duelhistory [player]` | |
| `/kiteditor [kit] [reset]` | Rearrange a kit's items; used in every match of that kit. |
| `/tournament [join\|leave\|info]` | |

## Kit rules

`no_hunger`, `no_natural_regen`, `no_fall_damage`, `no_damage`, `sumo` (out in water or off the platform), `boxing`
(first to N hits), `build`, `break_placed_only`, `break_any`, `no_ender_pearls`, `pearl_cooldown`, `no_end_crystals`,
`no_item_drops`, `combo` (no hit delay), `spleef`, `tnt_run`, `golden_heads`, `no_potions`, `no_bows`, `health_scale`,
`void_out`, `build_height_limit`, `no_friendly_fire`, `instant_respawn_rounds`, `own_inventory`.

Numbers per kit: `/pd kit setting <kit> <rounds-to-win|time-limit-seconds|boxing-hits|pearl-cooldown-seconds|build-height|max-health|countdown-seconds> <value>`.

## Staff

`/pd tournament start <kit> [team size] [signup seconds]`, `/pd matches`, `/pd end <player>` (no result, bets
refunded), `/pd season reset confirm`, `/pd escrow`, `/pd goldenhead [amount]`, `/pd resetstats <player>`, `/pd reload`.

## What happens when things go wrong

- **Server crash or kill mid-match.** Every player's items and state are saved to the database before the match
  changes anything, and given back when they next join. Every block changed in an arena is written to a file as it
  happens; at the next start those arenas are put back before anyone can use them.
- **Disconnect.** A player has `match.reconnect-seconds` (20) to come back and carries on where they were. Leaving
  while recently hit counts as a loss at once.
- **Bets.** Money is written down before and after every step (taking it, holding it, paying it out). Bets held when
  the server stopped are refunded at the next start. If the server stopped in the middle of a single economy call,
  nobody can know whether it went through, so that bet is listed in `/pd escrow` for staff instead of being guessed.
- **Kit items** are marked and are removed wherever they turn up outside a match (dropped, picked up, hoppers, a
  player's inventory at join). Containers in arenas can't be opened during matches unless you allow it.
- **Arena resets** put back changed blocks and remove items, arrows, crystals and anything else that appeared. An
  arena isn't given to a new match until its reset has finished.

## Placeholders

`%pandaduels_elo%`, `_elo_<kit>`, `_wins[_kit]`, `_losses[_kit]`, `_kills[_kit]`, `_deaths[_kit]`, `_streak[_kit]`,
`_beststreak[_kit]`, `_winrate[_kit]`, `_division[_kit]`, `_in_match`, `_opponent`, `_queued_<kit>[_ranked]`,
`_playing[_kit]`, `_top_<elo|wins|kills|best_streak>_<kit|all>_<n>_<name|value>`.

## For developers

`PandaDuelsPlugin.get()` gives access to everything (`matches()`, `queues()`, `profiles()`, ...). Events:
`MatchStartEvent`, `MatchEndEvent`, `QueueJoinEvent` (cancellable), in `dev.pandascript.pandaduels.api`.

## Building

`JAVA_HOME=$(brew --prefix openjdk@25) mvn package` builds against the 1.20.6 API. `mvn -Pmc26 compile` checks the
code against the 26.x API.

The `lab/` folder runs the plugin on a local Paper or Canvas (Folia) server with bots: `lab/start.sh`, then
`node lab/harness.js all` (see the top of `harness.js`).
