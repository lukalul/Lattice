package net.h2020.minestom;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.scoreboard.Team;
import net.minestom.server.scoreboard.TeamManager;
import io.github.term4.polyp.platform.SharedTeam;

/** Lobby rank nametag prefix, using a scoreboard team per player (main's ScoreboardService.setNametag). */
public final class LobbyNametag {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private LobbyNametag() { }

    public static void apply(Player p, Profiles.Profile pr) {
        if (p == null) return;
        String prefix = pr.prefix();
        if (prefix.length() > 16) prefix = prefix.substring(0, 16);
        String teamName = "lb_" + p.getUuid().toString().substring(0, 8);
        TeamManager tm = MinecraftServer.getTeamManager();
        try {
            Team old = tm.getTeam(teamName);
            if (old != null) tm.deleteTeam(old);
            Team team = tm.createTeam(teamName);
            team.setTeamColor(net.minestom.server.color.TeamColor.values()[Character.digit(pr.rank.color.charAt(1), 16)]);
            team.setPrefix(LEGACY.deserialize(prefix));
            team.setCollisionRule(net.minestom.server.network.packet.server.play.TeamsPacket.CollisionRule.NEVER);
            team.sendUpdatePacket();
            team.addMember(p.getUsername());
        } catch (Throwable ignored) { }
    }

    /**
     * Polyp puts everybody who spawns into a team of its own, against pushing, and a client keeps a name in one team
     * only: out of that one and into {@code team} again.
     */
    static void keep(Player p, Team team) {
        if (team == null) return;
        Team shared = MinecraftServer.getTeamManager().getTeam("polyp_lib");
        if (shared == null || !shared.getMembers().contains(p.getUsername())) return;
        for (SharedTeam.Reason r : SharedTeam.Reason.values()) SharedTeam.set(p, r, false);
        team.addMember(p.getUsername());
    }

    /** The rank stays in front of the name in a lobby. */
    static void keep(Player p) {
        keep(p, MinecraftServer.getTeamManager().getTeam("lb_" + p.getUuid().toString().substring(0, 8)));
    }

    public static void clear(Player p) {
        if (p == null) return;
        String teamName = "lb_" + p.getUuid().toString().substring(0, 8);
        try {
            Team t = MinecraftServer.getTeamManager().getTeam(teamName);
            if (t != null) {
                t.removeMember(p.getUsername());
                MinecraftServer.getTeamManager().deleteTeam(t);
            }
        } catch (Throwable ignored) { }
    }
}
