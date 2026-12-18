<div align="center">

# Nimm Essentials

Set homes, share warps and handle teleport requests on a dedicated Minecraft server.

`0.1.1-alpha` · `Minecraft 1.21.1` · `NeoForge 21.1.265` · `Java 21`

[**Install**](#install-on-a-test-server) · [**Player commands**](#player-commands) · [**Administration**](#administration) · [**LuckPerms**](#luckperms) · [**Configuration**](#configuration)

</div>

**Server only.** Players can use travel commands without installing Nimm Essentials. Review the [verification record and staging checklist](docs/IMPLEMENTATION.md) before testing this alpha.

## Install on a test server

1. Stop the test server. Back up the entire world and config directories.
2. Put one copy of `Nimm-Essentials-0.1.1-alpha.jar` in the server’s `mods/` directory. Nimm Essentials adds no client payloads or client installation requirement. Other mods may have their own client requirements.
3. Start the server. Look for each integration binding and `Nimm Essentials travel ready`. Check command conflicts in the log.
4. Edit `config/nimm_essentials.json`. Use `/nimmessentials reload` and check for the completion message. Use `/setspawn` while standing on a safe surface.

The default install runs without optional mods. **On a server relying on claims, permissions, battles or session checks, set `requiredMods` before inviting players**. This prevents accidental removal of a dependency from disabling its checks on the next start. For the requested stack, use this JSON field in the settings object.

```json
"requiredMods": ["luckperms", "openpartiesandclaims", "cobblemon", "cobblesafari"]
```

A missing optional mod produces a log warning. A missing required mod or incompatible installed adapter prevents startup of travel. An integration exception during use suspends travel and cancels outstanding jobs. Fix the issue before reloading. Installing or removing a mod requires a restart.

## Player commands

| Command | Behavior |
| --- | --- |
| `/sethome [name]`, `/home [name]` | Save or visit your current character’s home. The default name is `home`. |
| `/homes [page]` | Browse clickable homes, ten per page. |
| `/delhome <name>`, `/renamehome <old> <new>` | Delete or rename a home. |
| `/spawn` | Visit the server travel spawn, falling back to the Overworld spawn column. |
| `/back` | Return to your position before your last successful Essentials teleport. Death locations are opt-in. |
| `/rtp` | Search for a safe random surface in the configured annulus around X/Z zero. |
| `/tpa <player>` | Ask to visit a player. |
| `/tpahere <player>` | Invite a player to visit you. The recipient must accept to move. |
| `/tpaccept [player]`, `/tpdeny [player]` | Respond in chat or by clicking the request. Specify the sender if more than one request is pending. |
| `/tpacancel`, `/tpatoggle` | Withdraw your pending request or toggle incoming requests. Muting clears incoming requests. |
| `/warp <name>`, `/warps [page]` | Visit a warp or browse clickable accessible entries. |

Names use 1–32 ASCII letters, digits, underscores or hyphens and are stored in lowercase. Saving or renaming onto an existing name is rejected. Tab completion suggests existing names, players and pending senders. Existing command roots registered before this mod are left intact. Use the namespaced forms such as `/nimmessentials:home` or `/nimmessentials:nimmessentials reload` in a conflict. Clickable actions use these forms. Check both aliases if multiple mods compete for the same command.

## Administration

| Command | Behavior |
| --- | --- |
| `/setspawn` | Replace the travel spawn at your feet. Vanilla respawn rules remain unchanged. |
| `/setwarp <name>` | Add a global warp at your feet. |
| `/delwarp <name>`, `/renamewarp <old> <new>` | Remove or rename a warp. Update name-based grants and private warp settings when renaming. |
| `/nimmessentials version`, `/nimmessentials reload` | Report the version or asynchronously validate and apply settings. Successful reload cancels warmups and pending requests. Invalid reload keeps the last working settings. |

A permission-level 2 or higher server console can delete or rename warps, reload and query the version. Commands using a location require a player.

## LuckPerms

**Upgrading from 0.1.0-alpha** — Replace the server JAR while stopped. Leave the LuckPerms JAR, database and configuration in place. The old default version message is updated in memory. A custom message can use `{0}` for the installed version.

With LuckPerms NeoForge **5.4.140** the log should show `Enabled per-player LuckPerms 5.4.140 login fix`. Nimm Essentials keeps the LuckPerms user capability on each server player and prepares it before Cobblemon checks the command list. Permission checks still go through LuckPerms. The fix is inactive for other versions and when LuckPerms is absent. Avoid stacking multiple fixes for the same provider. Test one authenticated account first, including disconnect, reconnect, death, a denied permission and a granted permission. See the [verification record](docs/IMPLEMENTATION.md) for the exact limits.

All nodes start with **`nimm.essentials.`**. The mod checks the user’s cached contextual permissions. Explicit true or false on the specific node wins over the fallback. Without LuckPerms, the fallback applies. When LuckPerms is installed, an unavailable user cannot execute protected actions.

| Node after prefix | Default |
| --- | --- |
| `command.<command>` | Player commands allowed. Admin commands inherit `admin`. Use `command.reload` and `command.version` for the two subcommands. |
| `admin` | Vanilla permission level 2 or higher. |
| `warp.<lowercase-name>` | Allowed unless listed in `privateWarps`. Requires `command.warp` to travel. |
| `homes.limit.<number>` | Highest granted tier in `homeLimits` replaces `homes`. Reducing the limit preserves existing homes. |
| `homes.unlimited` | Off. Removes the home count limit. |
| `bypass.warmup`, `bypass.cooldown`, `bypass.request` | Off. Skip warmup, travel cooldowns or the sender’s request cooldown respectively. |

Example grants are `/lp group vip permission set nimm.essentials.homes.limit.10 true` and `/lp group staff permission set nimm.essentials.warp.staff true`. Put `staff` in `privateWarps` first. Timing bypasses never override battle checks, claim access, instance policy, destination safety or consent.

## Configuration

The generated UTF-8 JSON file contains all default messages. Durations are in seconds. Warmup uses server ticks at 20 ticks per second. Expiry and persisted cooldowns use wall time.

| Keys | Defaults and meaning |
| --- | --- |
| `homes`, `homeLimits` | 5 homes. Tiers 1, 3, 5, 10, 15, 20, 25, 50 and 100. |
| `warmup`, `cooldown` | 3, 30. A successful RTP also starts the shared cooldown. |
| `requestExpiry`, `requestCooldown`, `maxIncomingRequests` | 60, 10, 5. One pending outgoing request per player. |
| `cancelOnMove`, `cancelOnDamage` | Both true. Position changes and health damage interrupt warmup. Looking around is fine. A moving TPA destination invalidates the accepted location. |
| `crossDimension`, `deathBack` | True, false respectively. Unsafe death points can still be refused. |
| `rtpDimension`, `rtpMin`, `rtpMax` | `minecraft:overworld`, 500, 5000. Choose a world with an open sky. |
| `rtpCooldown`, `rtpAttempts`, `maxChunkLoads` | 60, 12 candidates (1–64), 4 concurrent loads (1–16). |
| `denyIncoming`, `denyOutgoing` | Empty lists of exact dimension IDs. Entry and exit are checked independently, including local trips. |
| `instanceDimensions` | Extra exact IDs to mark exit-only, for example a custom dungeon dimension. |
| `allowWithinSession` | False. If true, only peer requests inside a verified live CobbleSafari session can use a managed destination. Never grants outside access. |
| `privateWarps`, `requiredMods` | Empty lists. Use lowercase names and exact mod IDs. |
| `prefix`, `messages` | The default prefix starts with ✦. Use `#RRGGBB` inline and retain positional placeholders such as `{0}` and `{1}`. |

## Safety and data

- Cobblemon’s participating-player battle registry is checked for both participants. OPAC’s chunk access API checks the traveler at the destination, including footprint boundaries. Check the actual claim settings on staging.
- CobbleSafari 0.4.1’s namespace and registered dungeons and timer dimensions are protected. Safari, dungeon, Hyperspace and Ultra Space exits to ordinary permitted worlds are allowed. The mod rejects saving inside these dimensions or creating a return path into them. Portal countdowns, boss participation, warp rides and Union Room sessions must finish through their own mechanics.
- The service rechecks permissions, cooldowns, participants, dimension availability, destination identity, border, claim and landing safety before transfer. It rejects hazardous surfaces, obstructions, liquids and unsupported landings. Pending loads have expiring tickets and explicit cleanup. Each candidate gets up to 200 ticks. A job gets 1,200 ticks after warmup. Custom hazardous blocks and unusual player sizes need staging checks.
- Each world has `nimm_essentials/<uuid>.json` for homes, return point, request preferences and cooldowns, and `nimm_essentials/world.json` for spawn and warps. Pending requests and warmups are ephemeral. All travel locations retain their dimension, coordinates and rotation.
- One worker reads and writes detached snapshots with owner and checksum validation. It forces temporary files before atomic replacement, preserves a `.bak`, and flushes on orderly shutdown. Use a filesystem supporting atomic rename. Interrupted writes can leave a `.tmp`. On recovery the first intact primary, temporary or backup is used and corrupt primaries are preserved. No valid copy means disabled data access. Check the logs and restore a verified backup with the server stopped. A sudden process or power failure may lose recent unsaved changes.
- For rollback, stop the test server, remove the alpha JAR, and keep the world data and config together. Restore the pre-test world backup if needed.

## Build and verification

**Mod ID** `nimm_essentials` · **Package** `dev.nimm.essentials` · **License** MIT

Run `gradle build --no-daemon` with Java 21 and Gradle 8.12. The existing GitHub Actions workflow runs that command and uploads `build/libs/*.jar`. The build includes the standalone regression suite. Run `gradle -PtravelGameTests runTravelTest` separately for a disposable NeoForge GameTest with simulated players. It runs under `build/travel-test`. Use `gradle clean` before a fresh test cycle.

To exercise the login regression, place the NeoForge 5.4.140 LuckPerms JAR in `build/travel-test/mods/` after cleaning and before running the GameTest. Use a disposable default LuckPerms database with its required libraries available. The test runs the actual LuckPerms configuration task over an embedded connection and checks user separation, permission decisions and reconnects. Only run this fixture against a disposable test instance.

To check method bindings locally, pass `-PapiJars` with a platform-separated classpath of Cobblemon, CobbleSafari, LuckPerms, OPAC and Kotlin standard library JARs to `gradle travelRegression`. Optional mods are never packaged into this mod.
