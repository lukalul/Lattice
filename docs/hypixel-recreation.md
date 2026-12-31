# Compared with HypixelRecreation

[Swofty's HypixelRecreation](https://github.com/Swofty-Developments/HypixelRecreation) is another Minestom server that
recreates Hypixel. Its licence is AGPL-3.0, Lattice's is MIT, so what is marked "new" below was written anew after its
behaviour, without its code. The older files that had been ported from it (levels, statistics and Dream menus, tracker,
dropped items, spark, the Polyp set-up and six map files) were replaced by new ones on 31 December 2026; the old ones are
in the history. The three lobby worlds `swofty_lobby_*` still come from there. The table is as of its commit `05609c1b` (4 December 2026) and leaves out SkyBlock, hosting
and moderation.

"New" was added in this round, "yes" was there before.

| Feature there | In Lattice | Remark |
| --- | --- | --- |
| **Social** | | |
| Party: invite, accept, list, leave, disband, kick, transfer, promote, demote, warp, chat | new | `Party` |
| Party: offline grace of five minutes, line when somebody disconnects | new | |
| (absent there) party mute, poll, private games, all invite, kick offline, open to all | new | |
| Queueing as a party, size limits | new | also: on one team, bots give up their seats |
| Friends: requests, best friends, nicknames, notices, last seen | new | `FriendList`, kept in the profiles |
| Friends menu | new | `SocialMenu` |
| Private messages | new | with `/r`, conversations and `/block`, which are absent there |
| Chat channels all and party | new | the staff channel is left out: there is no staff |
| Privacy, visibility and chat settings (a stub there) | new | see "Settings" below |
| Guilds | no | large, and of little use on a server for a few friends |
| Hijacking a party | no | staff tool |
| **Lobby** | | |
| Several lobbies per game, selector | yes | |
| NPCs with texts, statistics and leaderboard menus, hotbar, profile menu | yes | |
| Launch pads | no | the lobby worlds have no pads marked |
| Parkour with checkpoints | no | the lobby worlds have no course marked |
| Rank colours, join line | yes | the join line can be switched off now |
| (absent there) flight for ranks | new | |
| Achievements, quests, challenges | no | next worthwhile step for the lobbies |
| Delivery Man, housing, store, boosters | no | nothing to deliver or sell |
| Limbo, AFK limbo | no | one server, nowhere to be moved from |
| Two languages | no | |
| **Bed Wars** | | |
| Generators with a floating, turning block and countdown | new | same heights and bob, turning eases in and out as on Hypixel; there it turns evenly |
| Shop, quick buy, upgrades, traps, team chest, tracker | yes | |
| Bridge egg, pop-up tower, fireball, TNT, sponge, golems, bed bugs | yes | |
| Rejoin, shout | yes | |
| Dragons in sudden death (absent there) | new | they fly, dive and tear blocks |
| Swappage, One Block, Lucky Blocks | yes | with Rush and Voidless |
| Shopkeeper skins, wood skins, prestige colours | part | see `Cosmetics` |
| **SkyWars** | | |
| Solo and doubles, normal and insane | yes | |
| Refill twice, time above looted chests | new | |
| Dragons at the end | new | |
| Kits | new | 27; about 50 there |
| Perks | part | strength and regeneration after a kill for all, as Bulldozer and Juggernaut give; there about nine to choose from |
| Souls, Soul Well | part | souls are counted, there is no well |
| Lucky blocks, mini, mega | no | no maps |
| Spectator teleporter and settings, play again | yes | the settings are new for SkyWars |
| **Other** | | |
| Murder Mystery | no | a game of its own |
| Replays | yes | |
| Duels, practice, bots, private games (absent there) | yes | |

## Settings

`/settings` has six pages. Every switch does something; ones that could not are not there.

| Page | Options |
| --- | --- |
| Privacy | who may message, befriend, invite to a party, challenge to a duel |
| Chat | chat, message sound, party sound, alerts when named, own join line |
| Social | friend notices, online status |
| Lobby | other players, pets, flight, `/lobby` twice in games, hub |
| Games | auto queue, map selector on the Play Again paper, blood, particle quality |
| Connection | simulated ping, Quick Buy import |

Left out, as there is nothing behind them here: guild privacy, guild chat and guild notices, SMP and housing invites,
language, profanity filter, gifts, API access, tips, map ratings, the store's options, and everything of SkyBlock.

## SkyWars: what still differs from Hypixel

- Perks cannot be chosen. Telekinesis, Ender Mastery and the others are missing.
- Kits without the behaviour they live from are left out: Armorsmith, Batguy, Disco, Enderchest, Engineer, Grenade,
  Guardian, Magician, Pig Rider, Princess, Sloth, Troll, Zookeeper, Archeologist, Fallen Angel, and the mythical ones.
- No Soul Well, Angel's Descent, heads or cage choice by level.
- Refills come at 3:00 and 5:00, the dragons at 8:00, the end at 10:00. Sources disagree about the times;
  `skywars.events` in `config.yml` changes them.
- Doubles have the times of solo.
- No Mega, Mini, Lucky Block or ranked modes.
