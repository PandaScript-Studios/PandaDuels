<p align="center">
  <img src=".github/assets/hero.png" alt="PandaDuels: duels and practice for Paper and Folia" width="820">
</p>

<p align="center">
  <a href="https://modrinth.com/plugin/pandaduels"><img alt="Download on Modrinth" src="https://img.shields.io/badge/Modrinth-download-1bd96a?logo=modrinth&logoColor=white"></a>
  <a href="https://github.com/PandaScript-Studios/PandaDuels/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/PandaScript-Studios/PandaDuels?label=release"></a>
  <a href="https://docs.pandascript.dev/pandaduels/"><img alt="Docs" src="https://img.shields.io/badge/docs-docs.pandascript.dev-346ddb"></a>
  <a href="LICENSE"><img alt="MIT licence" src="https://img.shields.io/github/license/PandaScript-Studios/PandaDuels"></a>
  <a href="https://discord.gg/CzJvE4G5cU"><img alt="Discord" src="https://img.shields.io/badge/Discord-PandaScript-5865f2?logo=discord&logoColor=white"></a>
</p>

<p align="center">
  <b>Duels and practice for Paper and Folia.</b><br>
  Arenas that reset themselves, kits with rules, ranked Elo queues, parties, tournaments and bets, in one free jar.<br>
  Minecraft 1.20.6 to 26.x · Java 21 · Paper API only, no NMS
</p>

<p align="center">
  <a href="https://docs.pandascript.dev/pandaduels/">Documentation</a> ·
  <a href="https://modrinth.com/plugin/pandaduels">Download</a> ·
  <a href="https://docs.pandascript.dev/pandaduels/installation/">Setup guide</a> ·
  <a href="https://discord.gg/CzJvE4G5cU">Support</a>
</p>

---

## Features

<img src=".github/assets/features.png" alt="PandaDuels features" width="100%">

- **Arenas that reset themselves.** Every changed block is written to disk as it happens and put back after the match, even after a crash.
- **Kits with 25 rules:** sumo, boxing, build, spleef, TNT run, combo, pearl cooldown, golden heads, void out and more.
- **Unranked and ranked queues** with Elo, divisions, placement matches and seasons.
- **`/duel`** with a kit menu, first-to-N rounds and money bets through Vault.
- **Stake duels:** fight with your own items, and the loser's items go to the winner.
- **Parties** (party vs party, free-for-all, split teams) and **single-elimination tournaments**.
- **Spectating, stats, leaderboards and match history**, plus a **kit layout editor** for players.
- **Lobby items, queue signs, a reconnect window** and **`/pd doctor`**, which lists setup problems in plain words.
- **PlaceholderAPI** placeholders and API events for developers.

## Safe when things go wrong

- **Crash mid-match:** items and player state are saved before a match changes anything and given back on the next join. Arenas are repaired at the next start.
- **Disconnects:** players get 20 seconds (configurable) to come back. Leaving while in combat counts as a loss.
- **Bets:** money is recorded before and after every step, and bets held when the server stopped are refunded at the next start.
- **Kit items can't leak:** they're removed wherever they turn up outside a match.

## Quick start

1. Put `PandaDuels.jar` in `plugins/` and start the server. Optional: [Vault](https://www.spigotmc.org/resources/vault.34315/) plus an economy plugin for bets, and [PlaceholderAPI](https://modrinth.com/plugin/placeholderapi).
2. Stand where players should return after a match and run `/pd setlobby`.
3. Build an arena, then:
   ```
   /pd arena create main
   /pd arena pos1 main        (one corner)
   /pd arena pos2 main        (the opposite corner)
   /pd arena spawn main 1     (team 1 start)
   /pd arena spawn main 2     (team 2 start)
   /pd arena spectator main
   /pd arena enable main
   ```
4. Put a kit on and run `/pd kit create nodebuff`. Add rules with `/pd kit rule nodebuff <rule>` and make it ranked with `/pd kit ranked nodebuff on`.
5. Run `/pd doctor` to check everything.

The full guide, every command, permission, config key and placeholder is in the [documentation](https://docs.pandascript.dev/pandaduels/).

## What players see

<img src=".github/assets/chat.png" alt="PandaDuels chat messages" width="100%">

| Command | What it does |
|---|---|
| `/duel <player> [kit] [rounds] [$bet]` | Challenge someone. `3` = first to 3 rounds, `$500` = bet |
| `/duel <player> own stake` | Fight with your own items; the loser's go to the winner |
| `/queue [kit] [ranked]` | Join a queue, or open the queue menu |
| `/party ...` | Create, invite, duel, free-for-all and split |
| `/spectate`, `/stats`, `/leaderboard`, `/duelhistory` | Watch matches and check numbers |
| `/kiteditor [kit]` | Rearrange a kit's items |
| `/leave` | Leave a queue, forfeit, stop spectating or leave a tournament |

Staff commands live under `/pd`. See [Commands and permissions](https://docs.pandascript.dev/pandaduels/commands-and-permissions/).

## For developers

`PandaDuelsPlugin.get()` gives access to matches, queues, profiles and more. Events in `dev.pandascript.pandaduels.api`: `MatchStartEvent`, `MatchEndEvent` and `QueueJoinEvent` (cancellable). Details and an example: [Placeholders and API](https://docs.pandascript.dev/pandaduels/placeholders-and-api/).

## Building

```
JAVA_HOME=$(brew --prefix openjdk@25) mvn package    # builds against the 1.20.6 API
mvn -Pmc26 compile                                   # checks the code against the 26.x API
```

The `lab/` folder runs the plugin on a local Paper or Canvas (Folia) server with bots: `lab/start.sh`, then `node lab/harness.js all` (see the top of `harness.js`).

PandaDuels collects anonymous usage stats with [bStats](https://bstats.org/plugin/bukkit/PandaDuels/35803). Server owners can turn this off in `plugins/bStats/config.yml`.

## Licence

[MIT](LICENSE). Made by [PandaScript](https://pandascript.dev).
