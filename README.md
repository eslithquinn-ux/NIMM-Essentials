<p align="center">
  <img src="src/main/resources/nimm_essentials_icon.png" alt="Nimm Essentials icon" width="128">
</p>

# Nimm Essentials

Homes, warps, teleport requests, `/back` and random teleport for your server.

`0.1.1-alpha` · `Minecraft 1.21.1` · `NeoForge 21.1.265` · `Server only`

## For players

You don't need to install anything.

| Command | What it does |
|---|---|
| `/sethome [name]`, `/home [name]` | Save a home, or go there |
| `/homes` | List your homes, click one to go there |
| `/delhome <name>`, `/renamehome <old> <new>` | Delete or rename a home |
| `/tpa <player>` | Ask to teleport to someone |
| `/tpahere <player>` | Ask someone to come to you |
| `/tpaccept`, `/tpdeny` | Answer a request, or click it in chat |
| `/tpacancel`, `/tpatoggle` | Take back your request, or turn requests off and on |
| `/warp <name>`, `/warps` | Go to a warp, or list them |
| `/spawn` | Go to spawn |
| `/back` | Go back to where you were before your last teleport |
| `/rtp` | Teleport to a random safe place |

By default you have 5 homes. Stand still for 3 seconds before a teleport: moving or taking damage cancels it. After it you wait 30 seconds, or 60 after `/rtp`. You can't teleport during a Cobblemon battle, into claims you have no access to, or into Safari and dungeon dimensions.

## For server owners

1. Stop the server and back up the world and the config folder.
2. Download the `.jar` from [Releases](https://github.com/eslithquinn-ux/NIMM-Essentials/releases) and put it in the server's `mods` folder.
3. Start the server, stand at your spawn and use `/setspawn`.
4. Change the settings in `config/nimm_essentials.json`, then run `/nimmessentials reload`.

| Command | What it does |
|---|---|
| `/setspawn` | Set the spawn where you stand |
| `/setwarp <name>` | Add a warp where you stand |
| `/delwarp <name>`, `/renamewarp <old> <new>` | Delete or rename a warp |
| `/nimmessentials reload` | Load changed settings |

> [!IMPORTANT]
> If you use LuckPerms, Open Parties and Claims, Cobblemon or CobbleSafari, add them to `requiredMods` in the config. Teleporting then stays off if one of them is missing, instead of skipping its checks.
>
> `"requiredMods": ["luckperms", "openpartiesandclaims", "cobblemon", "cobblesafari"]`

This is an alpha, so try it on a test server first. LuckPerms can give players more homes, private warps and shorter waits: see [permissions](TECHNICAL.md#luckperms) and [all settings](TECHNICAL.md#configuration).

[Technical notes](TECHNICAL.md) · [Licence (MIT)](LICENSE)
