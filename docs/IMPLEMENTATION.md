# Travel alpha verification

**Build 0.1.1-alpha** · Minecraft 1.21.1 · NeoForge 21.1.265 · Java 21 · Gradle 8.12

The starting point was commit `e82ebfe` of `eslithquinn-ux/Nimm-Essentials`. The ID, Java package, original MIT license and workflows are retained. The JAR includes the license. Source, integration signatures and server behavior were checked at different levels. No live server, GitHub release or production data was used.

## Verified locally

| Check | Result |
| --- | --- |
| Build | A clean `gradle build --no-daemon` passed. See [GitHub Actions](https://github.com/eslithquinn-ux/Nimm-Essentials/actions) for the corresponding push build. |
| Regression | 120 assertions passed, covering config rejection, both directions of travel policy, RTP sampling, permission fallbacks, requests, expiry, spam, rename conflicts, backup recovery, invalid UTF-8, partial writes and shutdown flush. The storage test cycled 64 profiles through overlapping writes and reconnects. |
| API resolution | All requested method signatures resolved against Cobblemon 1.8.4, CobbleSafari 0.4.1, Open Parties and Claims 0.34.1 and LuckPerms NeoForge 5.4.140. |
| NeoForge GameTest | Four simulated players exercised creation, duplicate rejection, listing, rename and deletion of homes, administrative checks, spawn setting, warp management, toggle, TPA acceptance and replay rejection, movement cancellation, changed landing conditions, cooldown and random travel. The packaged test also covered this scenario without optional mods. |
| Packaged JAR | A separate NeoForge GameTest project loaded the clean JAR from its mods directory. The four-player scenario passed with additional checks for reverse invitations, denial, cancellation, sender cooldown, actual damage interruption and subsequent spawn arrival. The mock player ignored ordinary damage, so the final fixture asserted a successful two-point void damage event before checking cancellation. |
| Packaged JAR with all integrations | A separate test project loaded the same JAR alongside the four integrations. Four embedded players joined. A fifth login task ran for the same guest UUID. Reconnect, respawn, game mode context and travel checks passed. The version command displayed 0.1.1-alpha with the previous default config. |
| Modded GameTest | The travel scenario also passed with LuckPerms, Cobblemon, CobbleSafari, Kotlin for Forge 5.13.0 and OPAC loaded. A temporary test fixture supplied the profile cache missing from Minecraft’s GameTest server. An OPAC claim allowed its owner and denied a visitor. |
| Timed exit | The test server has no generated Safari dungeons. The fixture registered the Nether as a timed CobbleSafari dimension, started a real timer, executed `/spawn`, observed Overworld arrival and verified the timer was inactive with remaining credit. |
| LuckPerms | After login, a simulated guest received tier 15 and the reload grant, an explicit warp denial and default admin denial. A second account retained public warp access and could not reload. The same checks passed after reconnect. |

The initial RTP check used an accelerated test clock. It exhausted the search deadline while the game was still generating terrain. The GameTest now paces the fixture during async generation. The alpha keeps its hard timeout. Test fixtures never enter the distributed JAR.

## LuckPerms login regression

The original 5.4.140 NeoForge provider created a fresh `UserCapabilityImpl` on each query. LuckPerms initialized one object, then queried another during context invalidation. The stack with Cobblemon failed even earlier. The server asked for Cobblemon command permissions when sending the command tree, before `PlayerLoggedInEvent`.

For that exact version, the server registers a provider ahead of LuckPerms. The first lookup delegates once to LuckPerms and stores the result in a transient entity attachment. A joining player's datapack sync prepares this object with the user already loaded by LuckPerms and its context manager. No user loads, file writes or network calls are added to the login handler. A failed user lookup stops login. A competing provider already registered before this fix prevents startup to avoid an ambiguous provider chain. No permission decisions are cached by the fix. The regular LuckPerms login event still runs.

On respawn, LuckPerms copies a cache bound to the old player and invalidates the original. The fix binds the new cache to the replacement entity and temporarily answers queries through the old player during command sync. It clears that link at the respawn event. Reconnecting with the same UUID starts with a fresh attachment.

The bridge uses the public `UserCapability.CAPABILITY` field and version-specific implementation methods including `ApiUser.cast` and `UserCapabilityImpl.initialise`. These methods were inspected in the test JAR. They are outside the stable LuckPerms API. [Upstream removed the capability](https://github.com/LuckPerms/LuckPerms/commit/b18717edefabae99a8aa75ee5f49cda2e2ee823c) in later code. The tested 5.4.140 JAR SHA-256 was `6b8097a7e1a27d870d3d472d00079fa958271db16b9433369dce6c7f62530b19`.

The regression uses embedded connections and runs the installed `luckperms:user_login` configuration task before `PlayerList.placeNewPlayer`. It checks four player sessions, transient grants, explicit denial, isolation, a same-UUID reconnect and a replacement player whose game mode changes after respawn. The test-only configuration task wait is bounded to ten seconds. Follow the [build instructions](../TECHNICAL.md#build-and-verification) to repeat with LuckPerms alone.

## Limitations and safeguards

- Use one authenticated client before group testing. Confirm login, reconnect, death, a game mode or dimension change and both allowed and denied commands. Embedded connections do not exercise Mojang authentication, the full packet exchange or a remote client. The workaround activates only for the NeoForge 5.4.140 build. A different build, fork, competing capability provider or other modpack needs separate validation.
- The lab logged an unavailable Mojang public key service. The modded test also logged two CobbleSafari loot parsing errors, skipped trades and an OPAC client-only mixin warning. Cobblemon reported missing backup files for new synthetic profiles in the disposable world. Existing player data was never used. These are separate from the travel assertions. Live account authentication, full modpack networking, actual active battles, client UI and large-scale performance have not been verified.
- The 64-profile test checks file ordering and completeness. Server TPS with 64 players remains unmeasured. Custom hazards, modded player dimensions, world-generation speed and other teleport listeners can change results.
- The optional bindings in `Hooks` and `Safari` resolve public methods once during startup or reload. CobbleSafari’s session methods are version-specific. Other versions of that mod disable travel pending review. A failed transfer cannot commit a return point or consume a session. An error after successful transfer is logged and suspends the service for investigation.
- Temporary tickets are bounded and removed on completion, denial, timeout, cancellation, disconnect, reload and shutdown. An independent 240-tick expiry limits orphan tickets. The main thread checks chunk readiness with `getChunkNow`. Loading does not join chunk futures.
- The server thread owns request indexes, locations, cooldowns and jobs. Disk operations run on a single worker. Reconnecting before a pending save finishes reuses the same slot. A write failure retains dirty data and suspends that slot during retry. The slot budget is 2,048 players plus one global record. The shutdown barrier waits for pending writes. Monitor logs and disk space.

## Staging checklist

1. Back up the staging world. Start with `requiredMods` set. Connect an ordinary account and an administrator using the target client pack. Confirm that no client copy of Nimm Essentials is needed. Verify the four binding log entries and test a missing required dependency on a second disposable instance.
2. Check explicit denies, per-warp visibility and clicks, context changes during warmup, admin inheritance, five-home default, configured limits, unlimited access and all timing bypasses. Check namespaced commands with another travel mod installed.
3. Exercise normal and reverse requests with three simultaneous senders, expiry, cancel, deny, toggle, duplicate clicks, logout and reconnect. Verify the moving player alone receives a cooldown and return point.
4. Trigger damage, death, mounts, movement, a wild battle and a PvP battle during countdown. Try both TPA directions while either participant is battling. Check death-back in both modes.
5. For Safari, Hyperspace, Ultra Space, nested and ordinary dungeons, compare the pre-exit timer, return credit, membership and HUD with an ordinary portal exit. Try a closed portal, an expired or reused instance and a second occupant. Test attempted re-entry using a stale home, warp, request and back. Check that other occupants retain their sessions.
6. Exercise real party trust and OPAC permissions, including revocation mid-warmup. Test borders, void, slabs, liquids, fire, custom hazards, blocked headroom, cold chunks and failed generation. Compare ticket counts after cancellation, timeout, logout, reload and restart.
7. Restart after edits, validate data by UUID and test backup recovery using copies. Check corrupt-primary-and-backup failure and read-only storage. Test at least 50 real concurrent players under normal and burst travel. Record TPS, tick latency, heap and chunk generation before approving deployment.

See the [technical notes](../TECHNICAL.md) for installation, permissions, settings and rollback.
