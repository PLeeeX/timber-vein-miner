# Timber & Vein Miner (`timbervein`)

> **日本語の解説・使い方ドキュメント**: [README.ja.md](README.ja.md)

A server-authoritative Fabric mod for **Minecraft 26.x** (Java 25) combining **tree felling** (with TPS-safe `<= 3s` leaf decay and XZ-locked log drops) and **same-type ore vein mining** in one lightweight, configurable package.

## Key Features
- **Tree Felling (Timber)**: Sneak-break (configurable via `invertSneak`) a natural tree trunk with an axe to fell connected logs cleanly.
- **XZ-Locked Log Drops**: Drops felled logs cleanly aligned on the trunk's XZ column to prevent item scatter.
- **TPS-Safe Fast Leaf Decay (`<= 3s`)**: Scheduled per-tree and global tick budgets clear leftover leaves rapidly without MSPT spikes.
- **Same-Type Ore Vein Miner**: Mines connected ore blocks of the exact same block type while respecting tool tier, Silk Touch / Fortune, and Unbreaking durability (`preventToolBreak` optional).
- **Raw Ore Storage Protection**: Automatically excludes raw ore storage blocks (`raw_iron_block`, `raw_copper_block`, `raw_gold_block`, etc.) from vein mining.
- **Server-Side Ready**: Works cleanly on dedicated servers even with vanilla clients (all command responses include English fallbacks alongside full `en_us` / `ja_jp` translations).

## Requirements
- **Minecraft**: `26.1` – `26.x` (`>=26.1 <27.0`; verified on `26.3` and built with `26.4.1`)
- **Mod Loader**: Fabric Loader `>=0.18.4`
- **Dependencies**: Fabric API
- **Java**: Java 25+

## Commands (OP / Gamemaster Required)
- `/timbervein` or `/timbervein status` — Displays active Timber, Leaf Decay, Vein Miner, Sneak, Durability, and Ore Target settings.
- `/timbervein reload` — Validates and reloads `config/timbervein.json`.

## Configuration
Generated automatically at `config/timbervein.json` (`configVersion: 1`) with validated `.bak` backup (`config/timbervein.json.bak`), atomic writes, boot-time backup recovery, safe server bounds clamping, and configurable ore tags, explicit ore blocks, and exclusions.

## Building & Verification
```bash
./gradlew clean build
```
Runs compilation, `verifyLogic` (config sanitization, raw ore block exclusion, Brigadier command & permission checks, language parity), and builds `build/libs/timbervein-<version>+mc26.x.jar`.

## AI Assistance Disclosure
This mod was designed, specified, reviewed, and tested by **yatztaki** with coding, documentation, and icon generation assistance from AI tools. All gameplay requirements, TPS safety budgets, MC 26.3 cross-version bytecode audits, and in-game verification were directed and validated by the author.

## License
MIT License — see [LICENSE](LICENSE).
