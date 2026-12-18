# RankManager

## Build (any one of these)
1. Install JDK 17+ and Maven, then in this folder run:   mvn package
   The plugin is created at: target/RankManager.jar
2. Or upload this folder to GitHub: the included Action builds the jar for you
   (Actions -> Build -> Artifacts -> RankManager).

Put RankManager.jar in your server's plugins/ folder (Spigot/Paper 1.18+, Java 17+) and restart.

## Commands (permission: rankmanager.admin, OP by default)
/setrank <rank> <player> [30d]     give a preset rank (optionally timed: 30d, 12h, 1w, 1d12h)
/setprefix <player> <prefix|off>   custom prefix, e.g. /setprefix Ali &7[&bPolice&7]
/per <player> <perm|alias>         give a personal permission (e.g. tp, gamemode)
/unper <player> <perm|alias>       remove it
/addrank <rank> <group>            add a group to a preset rank, e.g. /addrank police zone
/addper <rank> <perm|alias>        add a permission to a preset rank
/removerank <player> [all]         remove a player's rank
/createrank <rank> <prefix>        create a new preset rank
/rank list                         list preset ranks
/player rank list                  list all players that have a rank

Edit plugins/RankManager/config.yml (aliases such as tp, zone, showcoordinates)
and ranks.yml (preset ranks). Use & for colors (&b = aqua).
