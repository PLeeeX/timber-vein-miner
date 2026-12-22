# Changelog

All notable changes to **Timber & Vein Miner** (`timbervein`) are documented in this file.

## [1.0.0+mc26.x] - 2026-12-22
### Added
- Server-authoritative tree felling with axe check, leaf-presence validation, and XZ-locked log drop alignment.
- TPS-safe fast leaf decay scheduler (`<= 3s` default target) with per-tree and global per-tick budgets.
- Same-type ore vein mining respecting vanilla tool tier checks, enchantments, durability (`preventToolBreak` option), and raw ore storage block exclusion.
- Versioned JSON config (`config/timbervein.json`, `configVersion: 1`) with validated `.bak` backup, atomic writes, boot-time recovery, bounds clamping, and configurable ore tags/blocks/exclusions.
- OP-only `/timbervein [status|reload]` commands with English fallback text (`translatableWithFallback`) and `en_us` / `ja_jp` translations.
- Automated `verifyLogic` verification suite and cross-version compatibility verified on Minecraft `26.3`, `26.4`, and `26.4.1` (`>=26.3 <27.0`).
