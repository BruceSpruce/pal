# Repository Guidelines

Paper plugin with one autonomous bot player. Code, comments, commands and chat are in English.

## Rules
- Fair play: no teleporting, no items out of nothing, no looking for ore through walls. Recipes via `Bukkit.craftItem`, blocks via `breakBlock` / `useItemOn`, so that land protection applies. The server does not check the spawn protection when the bot digs: choose blocks only where `mayUse` allows them, and shelters where `mayBuild` does. Only the stairs up may dig there, when no path leads out.
- Never damage what players built; keep the checks in `isTree`, `inhabited`, `nearestPrey` and `clearShot`.
- `Pal.tick()` runs on the main thread every tick. Path and block searches are throttled with `nextPath`.
- Never block the main thread: Jev and other network calls run asynchronously, and results return to the main thread before touching the world.
- FakePlayerPlugin has a proprietary licence: do not copy from it.
- `context/` (PRD, plans, change logs) is local only: it is in `.gitignore` and must not go to the public repo. Do not quote it in commits or issues.

## Commands
- `./gradle.sh build`: Gradle on Java 25 in Docker, no local JDK needed.
- `EULA=TRUE ./test-server.sh start`, `./test-server.sh cmd "pal status"`, `./test-server.sh stop`.
- `EULA=TRUE ./test-server.sh upgrade`: checks that an update from 0.5.0 and from the latest release keeps the bot and the `/pal` commands.
- `EULA=TRUE ./test-server.sh protection [pal.jar]`: checks on two fresh servers that the bot gets out of a hole in the spawn protection and spends the night outside it.
- `./deploy.sh`: builds, restarts the server from `.env` with the new JAR and checks its log; `./deploy.sh <pal.jar>` installs that JAR. Refuses while a human is online.

## Releasing
1. Raise `version` in `build.gradle.kts` and turn `[Unreleased]` in `CHANGELOG.md` into `## [X.Y.Z] - YYYY-MM-DD`; update the links at its bottom.
2. Run `EULA=TRUE ./test-server.sh upgrade`. Do not release when it fails.
3. Commit and push to `main`, wait for the Build workflow.
4. Run the Release workflow on `main`: `gh workflow run release.yml`. It creates a draft.
5. The author reviews the draft and publishes it. Never replace the file of a published version.

A change that saves new data in `pal.yml` also extends `test-data/upgrade-pal.yml`, otherwise the check misses it.

## Code map (`src/main/java/io/github/brucespruce/pal`)
- `PalPlugin`: commands, spawn, respawn, saving. `Memory`: `plugins/Pal/pal.yml`.
- `BotPlayer`, `BotConnection`: `ServerPlayer` without a client; `isClientAuthoritative()` is false, so the server computes physics.
- `Pal`: reflexes, goals, crafting, mining, movement. `Mine`: state of the night mine. `Navigation`: A*. `Planner`: rules that pick the next goal. `Greeting`: who is new and what the bot says to them, without server types.

## Testing by hand
- Unit tests in `src/test/java` (JUnit) run with every `./gradle.sh build`; so far they cover only `Greeting`. Everything else is checked on a server.
- With no human online the bot hides: use `/pal idle off` on the test server.
- `tick rate 200` speeds the game up; `time set night` tests the shelter and the mine.
- After a `tp` in a test run `/pal auto`, otherwise the bot follows its old path.
- Old test tunnels look like caves to the mine code: use fresh ground.
- The spawn protection works only on a server with at least one operator, and not for a bot that is one. `start` has none.
- Do not override `checkFallDamage` (stack overflow).
