# Implementation status

Foundation only; not yet compiled or tested. Do not deploy to production.

Target: Minecraft 1.21.1, NeoForge 21.1.265, Java 21. Server-only commands, no custom network payloads.

Next: UUID-keyed persistent homes, atomic storage, permission adapter, shared teleport validation, spawn, then teleport requests. Defaults: five homes, three-second warmup, thirty-second teleport cooldown, sixty-second request expiry, ten-second request cooldown. Cancel warmups on movement or damage.

Dungeon exits must be permitted. Incoming dungeon teleports and expired destinations require independent validation. Verify Cobblemon battle, CobbleSafari session and OPAC APIs before enabling player teleport commands. No blanket dungeon lockout.

Build with Gradle 8.12 and Java 21: gradle build. No wrapper included yet. Verify dependency resolution, compilation, dedicated server startup and unmodded-client connection before release.
