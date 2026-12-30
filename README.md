# Pal

A Paper plugin that adds one extra player to your Minecraft server: a bot that lives its own life next to you. By default it is called Jeff.

Jeff is a real server player, not an NPC. He has an inventory, gets hungry, takes damage, wears out his tools and obeys the same rules as everybody else: recipes need real ingredients, and blocks are broken and placed through the normal server events.

> Early version. It works on my own server; the behaviour and the saved data may still change.

## What he does

- **By day:** chops trees, hunts, cooks, crafts tools, mines stone and coal, visits you and wanders around.
- **New players:** when he sees somebody with less than an hour of play time by day, he walks up and greets them once, saying that he is a bot. Only players within 32 blocks of him can read it.
- **At night:** closes himself in a shelter, digs stairs down from it and mines for iron. He only takes ore he can see in the walls and does not break into caves.
- **Gear:** wooden, stone and iron tools, leather and iron armour, bow and arrows.
- **Danger:** fights back, shoots from a distance, runs from creepers and when he is badly hurt.
- **Nobody online:** hides and waits, so he does not explore the world without you (can be turned off).
- **After a restart:** comes back to the same place with the same items, health and orders.

He leaves alone: log walls without natural leaves, named and leashed animals, and rock within 4 blocks of planks, doors, beds, chests and similar. The planks and rails of an abandoned mineshaft do not keep him from digging next to them, but he does not break them either. In the spawn protection (`spawn-protection` in `server.properties`) he breaks and places nothing, like any player who is not an operator, and spends the night outside it; only when no path leads out, for example from a hole, does he dig stairs there. He does hunt unnamed farm animals and may dig near a house carved in bare rock, so protect those with a land claim plugin.

## Requirements

- Paper **26.3** (build 278) with Java 25. The plugin uses server internals, so other versions need a rebuild.

## Install

1. Download `pal-<version>.jar` from the [latest release](https://github.com/BruceSpruce/pal/releases/latest).
2. Copy it to the `plugins` directory of the server.
3. Restart the server. Jeff joins by himself at the world spawn.

If you do not want him around, run `/pal remove` as an operator: he stays away, also after a restart, until `/pal spawn`.

To update, delete the old `pal-<version>.jar` from `plugins`, copy the new one there and restart. Keep the directory `plugins/Pal`: it holds the bot with his items and orders. The [changelog](CHANGELOG.md) lists what is new.

## Build

You need Docker:

    ./gradle.sh build

The plugin is then in `build/libs/pal-<version>.jar`.

## Commands

All of them need the `pal.admin` permission (operators by default).

| Command | Effect |
| --- | --- |
| `/pal spawn [name]` | the bot joins, where you stand; without a name the last one, at first Jeff. Every name keeps its own items |
| `/pal auto` | lives on his own (default) |
| `/pal follow` | follows the nearest player |
| `/pal stay` | stays where he is |
| `/pal idle <on\|off>` | hide when nobody is online (default on) |
| `/pal status` | what he is doing, health, supplies |
| `/pal remove` | leaves and keeps the items for the next spawn |

## Known limits

- One bot per server, Overworld only.
- On the open sea he finds no shelter and swims all night.
- Not tested together with land claim plugins yet.

## Trying changes out

`test-server.sh` runs a separate server without open ports, see the comment at its top.

## License

[MIT](LICENSE). Not affiliated with Mojang, Microsoft or PaperMC.
