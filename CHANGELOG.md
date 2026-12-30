# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.6.0] - 2026-12-30

### Added

- Jeff greets new players: by day, when he sees somebody with less than an hour of play time, he walks up, says hello once and tells them that he is a bot. Only players within 32 blocks of him can read it.
- On a fresh installation Jeff joins by himself at the world spawn; `/pal spawn` is not needed any more.

### Fixed

- Jeff no longer gets trapped in a hole where the server refuses his blocks, for example in the spawn protection: he digs stairs and leaves, also at night, with `/pal follow` and with nobody online.

### Changed

- In the spawn protection he no longer chops, mines, digs a shelter or sets up a crafting table or furnace. He walks out of it first; only the way out of a hole is dug there. An old mine with its entrance in the protected area is not used any more, and a crafting table or furnace of his that stands there stays there.
- `/pal status` says when he is leaving the spawn protection and when he cannot place blocks.
- A new player no longer gets the list of his supplies before the greeting.

### Upgrading

- Replace the JAR in `plugins` and restart; the saved bot stays. Nothing changes in who is online: a bot removed with `/pal remove` stays away until `/pal spawn`.
- Players with less than an hour of play time are greeted once, also those who already know him.

## [0.5.2] - 2026-12-28

### Fixed

- Jeff no longer stands still for good in an abandoned mineshaft or in an open hole: he climbs or digs his way out, also with `/pal follow`. Planks and rails of a mineshaft no longer count as somebody's house, but he still does not break them.
- He gets out of a shelter in which he has put a torch, and no longer digs through planks above his head.
- At night he digs his shelter deeper when somebody's blocks are too close to mine.

### Changed

- `/pal status` says when he cannot dig because somebody's blocks are nearby.

### Upgrading

- Replace the JAR in `plugins` and restart; the saved bot stays.

## [0.5.1] - 2026-12-28

### Fixed

- Spawning a bot with another name no longer deletes the items, experience and mine of the saved one. Every bot is kept, and `/pal spawn` without a name brings back the last one instead of always Jeff.

### Upgrading

- Replace the JAR in `plugins` and restart; the saved bot from 0.5.0 stays. Bots that 0.5.0 has already overwritten cannot be recovered.

## [0.5.0] - 2026-12-28

The first public release. It needs Paper 26.3 (build 278) and Java 25; the plugin uses server internals, so other Paper versions need a rebuild.

### Added

- One bot player, by default called Jeff. He is a real server player: he has an inventory, gets hungry, takes damage, wears out his tools and follows the same rules as everybody else.
- By day he chops trees, hunts, cooks, crafts tools, mines stone and coal, visits players and wanders around.
- At night he closes himself in a shelter, digs stairs down from it and mines for iron. He only takes ore that he can see and does not break into caves.
- Wooden, stone and iron tools, leather and iron armour, bow and arrows.
- He fights back, shoots from a distance, and runs from creepers and when he is badly hurt.
- He hides and waits when nobody is online; `/pal idle off` turns this off.
- After a server restart he comes back to the same place with the same items, health and orders.
- He leaves alone log walls without natural leaves, named and leashed animals, and rock near planks, doors, beds, chests and similar blocks.
- Commands for operators (`pal.admin`): `/pal spawn`, `auto`, `follow`, `stay`, `idle`, `status` and `remove`.

[Unreleased]: https://github.com/BruceSpruce/pal/compare/v0.6.0...HEAD
[0.6.0]: https://github.com/BruceSpruce/pal/compare/v0.5.2...v0.6.0
[0.5.2]: https://github.com/BruceSpruce/pal/compare/v0.5.1...v0.5.2
[0.5.1]: https://github.com/BruceSpruce/pal/compare/v0.5.0...v0.5.1
[0.5.0]: https://github.com/BruceSpruce/pal/releases/tag/v0.5.0
