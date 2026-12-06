# Shifts

An all-in-one Paper SMP plugin featuring **28 automated daily world twists ("Daily Shifts")**, an interactive **sPhone GUI hub**, **Security Camera chunk claims with offline Discord alerts**, **Grace Period & End Unlock scheduling**, **Death Safe Tokens**, **anti-explosive PvP restrictions**, **Discord account age gating**, and **full English / Simplified Chinese (EN / ZH) localization**.

---

## Features

- **28 Daily Shifts (Automated Roulette Rotation):**
  Rotates 1–3 simultaneous gameplay twists daily (configurable durations, dual/triple-event odds, and interactive roulette animation), including *Lifesteal*, *Villager Carry*, *Double Ore Drop*, *Rush*, *Double XP*, *Feather Leap*, *Double Mob Loot*, *Auto-Smelt*, *Lucky Fishing*, *Bountiful Harvest*, *Hero Deals*, *Ocean Blessing*, *Treasure Hunter*, *Endless Feast*, *Blood Moon*, *Timber*, *Vein Miner*, *Master Forge*, *Spawner Heist*, *Sky Glider*, *Magnet*, *mcMMO Surge*, *Flamewalker*, *Spelunker*, *Builder*, *Alchemist*, *Sharpshooter*, and *Soul Mend*.
- **sPhone Hub (`/e`):**
  Unified player GUI for Daily Shifts, Skills & Leaderboards, mcMMO Party management & custom hex tags, Waypoints & Recent Deaths, Private 1-on-1 / Group Voice Calls (`/call`), Offline Text Messaging (`/text`), Notes, Starter Guide Book, and Language switching.
- **Security Cameras & Chunk Protection (`/e cam`):**
  Craftable, upgradeable (Lv.1–Lv.4) base security cameras tied to mcMMO parties with chunk-buffer protection, reinforced block/door durability with regeneration, tier defenses (glowing, blindness, mining fatigue, siren), inactivity decay, and real-time in-game + Discord DM / group webhook raid alerts.
- **Grace Period & Scheduled End Unlock:**
  Configurable launch Grace Period (Overworld KeepInventory, PvP disabled, permanent Fire Resistance, Nether locked), newbie protection, and scheduled End dimension unlock with live countdowns.
- **Combat & Anti-Exploit Balance:**
  Configurable PvP blocks for Mace, End Crystal PvP, and Respawn Anchor PvP, plus **Death Safe Tokens** (craftable or rare chest loot that saves inventory on death).
- **Discord Integration & Account Age Gate:**
  Optional Discord webhooks for Shift/Grace/End announcements, ban notices, and staff alerts, plus a zero-API-call Discord Snowflake account age gate (via DiscordSRV) with whitelist and per-player bypasses.
- **Bilingual (English & Simplified Chinese):**
  Auto-detects client locale or switches on demand with `/e lang <en|zh|auto>`, updating menus, chat messages, holograms, and the starter guide book.

---

## Requirements

- **Server:** Paper `1.21.4+` (Java 21+)
- **Optional Integrations (soft-depends):**
  - [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/) — registers `%shifts_*%` placeholders
  - [TAB](https://github.com/NEZNAMY/TAB) — party tag and tablist styling
  - [DiscordSRV](https://github.com/DiscordSRV/DiscordSRV) — Discord DM camera alerts & Discord Account Age Gate
  - [mcMMO](https://github.com/mcMMO-Dev/mcMMO) — party claims, skills GUI, party levels & `mcMMO Surge`
  - [Simple Voice Chat](https://modrinth.com/plugin/simple-voice-chat) — `/call` voice calls & voice reminders
  - [PacketEvents](https://github.com/retrooper/packetevents) — party-only locator bar waypoints

---

## Building from Source

All compile dependencies are fetched from public Maven repositories — no local JARs required.

```bash
git clone https://github.com/h9wrd/Shifts.git
cd Shifts
./gradlew clean build
```

On Windows PowerShell:

```powershell
.\gradlew.bat clean build
```

The shaded plugin JAR is output to `build/libs/Shifts-1.0.0.jar`.

---

## Installation & Configuration

1. Drop `Shifts-1.0.0.jar` into your server's `plugins/` folder and start the server once to generate `plugins/Shifts/config.yml`, `messages_en.yml`, and `messages_zh.yml`.
2. Edit `plugins/Shifts/config.yml`:
   - Set `timezone` and `end-unlock.unlock-at`.
   - Set your server name and links under `links:` (`server-name`, `map-url`, `discord-url`).
   - Optionally paste your Discord webhook URLs and staff ping role ID under `discord:` (all webhooks safely no-op while blank).
   - Tune event odds, combat restrictions (`combat.*`), camera tiers, and Discord age-gate settings (`discord.age-gate.*`).
3. Apply config changes in-game with `/e admin reload`.

---

## Commands & Permissions

| Command | Aliases | Permission | Description |
| --- | --- | --- | --- |
| `/e` | `/shifts`, `/shift`, `/sphone`, `/phone` | `shifts.use` | Open sPhone hub or run subcommands (`event`, `cam`, `party`, `skills`, `top`, `grace`, `end`, `guide`, `lang`, `help`) |
| `/call <player\|group\|party\|add\|accept\|decline\|end>` | — | `shifts.use` | Start or manage voice calls (requires Simple Voice Chat) |
| `/text [player <message>]` | `/sms`, `/mail` | `shifts.use` | Send online/offline messages or open inbox |
| `/e admin <spin\|start\|stop\|grace\|end\|newbie\|token\|lifesteal\|schedule\|banannounce\|staffalert\|cosmetics\|discordage\|reload\|debug>` | — | `shifts.admin` | Administrative controls |

---

## License

Licensed under the [MIT License](LICENSE).
