package net.h2020.minestom.via;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A headless 1.8 client for tests: logs in through the translation listener and keeps the part of the world a 1.8
 * client would draw, by the rules that client uses. A player spawn whose profile is not in the tab list is counted in
 * {@link #unknownSpawns}: the real client cannot draw it.
 */
public final class LegacyTestClient implements AutoCloseable {

    /** One player as the client sees it. */
    public static final class Seen {
        public final int id;
        public final String name;
        public final boolean skin;
        public volatile double x, y, z;
        public volatile int yaw, pitch, headYaw;
        public volatile int flags;
        public volatile String label = "";
        public volatile boolean labelShown, invisible;
        /** Item ids by 1.8 slot: held, boots, leggings, chestplate, helmet. */
        public final int[] worn = new int[5];
        public volatile int moves, swings, hurts, equips, sneaks;

        Seen(int id, String name, boolean skin) { this.id = id; this.name = name; this.skin = skin; }
    }

    /** Totals per player name, which outlive a despawn. */
    public static final class Totals {
        public int spawns, despawns, moves, swings, hurts, equips, sneaks;
        public boolean skin;
    }

    /**
     * Anything with a place, kept with what decides whether a 1.8 client draws it: an entity belongs to the chunk
     * object it was put in. One whose chunk is dropped waits until the chunk is there again; one whose chunk is sent
     * a second time over the first is not drawn any more until it moves to another section or is spawned anew.
     */
    public static final class Thing {
        public final int id, kind;
        public volatile double x, y, z;
        public volatile String label = "";
        public volatile boolean labelShown, lost, settled;
        public volatile int head = -1, yaw;

        Thing(int id, int kind) { this.id = id; this.kind = kind; }

        public boolean drawn() { return settled && !lost; }
        long chunk() { return key((int) Math.floor(x / 16), (int) Math.floor(z / 16)); }
    }

    private static long key(int cx, int cz) { return (long) cx << 32 | cz & 0xFFFFFFFFL; }

    /** {@code kind} -1 is a player, otherwise the number of the mob or thing. */
    public final Map<Integer, Thing> things = new ConcurrentHashMap<>();
    private final java.util.Set<Long> chunks = ConcurrentHashMap.newKeySet();
    private int dimension;
    /** Hurt animations by entity id, from the entity status and from the animation packet. */
    public final Map<Integer, Integer> hurt = new ConcurrentHashMap<>();
    /** Teams whose members' names are not shown. */
    public final java.util.Set<String> nameless = ConcurrentHashMap.newKeySet();

    private Thing thing(int id, int kind, ViaClientProbe.Cursor c) throws IOException {
        Thing t = new Thing(id, kind);
        t.x = c.readInt() / 32.0; t.y = c.readInt() / 32.0; t.z = c.readInt() / 32.0;
        t.settled = chunks.contains(t.chunk());
        things.put(id, t);
        return t;
    }

    private void place(int id, double x, double y, double z) {
        Thing t = things.get(id);
        if (t == null) return;
        long chunk = t.chunk();
        int section = (int) Math.floor(t.y / 16);
        t.x = x; t.y = y; t.z = z;
        if (chunk == t.chunk() && section == (int) Math.floor(y / 16)) return;
        t.lost = false;
        t.settled = chunks.contains(t.chunk());
    }

    /** Chunks sent over one that was there. */
    public volatile int doubled;

    private void chunk(long at, boolean there) {
        boolean again = there && chunks.contains(at);
        if (again) doubled++;
        for (Thing t : things.values()) if (t.chunk() == at) {
            if (again && t.settled) t.lost = true;
            t.settled = there;
        }
        if (there) chunks.add(at); else chunks.remove(at);
    }

    private void label(Thing t, Seen from) {
        if (t == null) return;
        if (!from.label.isEmpty()) t.label = from.label;
        t.labelShown |= from.labelShown;
    }

    public final Map<Integer, Seen> players = new ConcurrentHashMap<>();
    public final Map<String, Totals> totals = new ConcurrentHashMap<>();
    public final Map<Integer, String> mobLabels = new ConcurrentHashMap<>();
    public final Map<UUID, String[]> tab = new ConcurrentHashMap<>();
    /** Name tag text by player name, from the scoreboard teams: prefix, suffix. */
    public final Map<String, String[]> tags = new ConcurrentHashMap<>();
    public final Map<String, Integer> sounds = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Integer>> scores = new ConcurrentHashMap<>();
    private final Map<String, String> boardTitles = new ConcurrentHashMap<>();
    private volatile String sidebar = "";

    /** The sidebar as it is drawn, the title first, then from the highest score down. */
    public java.util.List<String> sidebar() {
        java.util.List<String> out = new java.util.ArrayList<>();
        Map<String, Integer> lines = scores.get(sidebar);
        if (lines == null) return out;
        out.add(boardTitles.getOrDefault(sidebar, ""));
        lines.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).forEach(e -> {
            String[] tag = tags.get(e.getKey());
            out.add(tag == null ? e.getKey() : tag[0] + e.getKey() + tag[1]);
        });
        return out;
    }
    /** {@code malformed}: fields the real client would drop the connection over. */
    public volatile int unknownSpawns, blockChanges, objects, cracks, particles, malformed;
    public volatile double x, y, z;
    public volatile String closedBy;
    /** Chat, titles and window titles as they arrived, in the 1.8 text format. */
    public final java.util.List<String> chat = new java.util.concurrent.CopyOnWriteArrayList<>();
    public volatile String title = "", windowTitle = "";
    /** Item ids of the open window (or, with id 0, of the own inventory), -1 for an empty slot. */
    public final Map<Integer, Integer> window = new ConcurrentHashMap<>(), own = new ConcurrentHashMap<>();
    /** How many the client shows in each slot of its own inventory. */
    public final Map<Integer, Integer> amounts = new ConcurrentHashMap<>();
    public volatile int windowId, gameMode = -1, food = -1, teleports, respawns, abilities;
    public volatile int level = -1;
    public volatile float health = -1;
    /** Block changes as sent, by packed 1.8 position: the last id and data of each. */
    public final Map<Long, Integer> blocks = new ConcurrentHashMap<>();
    /** Movement speed with every modifier, 0.1 when walking. */
    public volatile double walkSpeed = 0.1;
    /** Effects the client shows on its own player. */
    /** Numbers the open window shows, such as the offers of an enchanting table. */
    public final Map<Integer, Integer> properties = new ConcurrentHashMap<>();
    public final java.util.Set<Integer> effects = ConcurrentHashMap.newKeySet();
    /** How often the client was told to move itself, by a velocity or an explosion, and the last speed in blocks a tick. */
    public volatile int pushes;
    public volatile double pushed;
    private volatile int self = -1;

    private final Socket sock = new Socket();
    private final OutputStream out;
    private final DataInputStream in;
    private boolean compressed;
    private int threshold = -1;
    private volatile boolean closed;

    public LegacyTestClient(String username) throws IOException {
        ViaSettings s = ViaRuntime.activeSettings();
        if (s == null) throw new IOException("the 1.8 listener is not running");
        String host = s.loopbackHost();
        int port = s.bindPort();
        sock.connect(new InetSocketAddress(host, port), 5000);
        sock.setSoTimeout(8000); // a server that has just started takes its time
        out = sock.getOutputStream();
        in = new DataInputStream(sock.getInputStream());
        ViaClientProbe.handshake(out, 47, host, port, 2);
        ByteArrayOutputStream login = new ByteArrayOutputStream();
        ViaClientProbe.writeVarInt(login, 0x00);
        ViaClientProbe.writeString(login, username);
        ViaClientProbe.send(out, login.toByteArray(), false, -1);
        while (true) {
            ViaClientProbe.Packet p = ViaClientProbe.readPacket(in, compressed);
            if (p.id == 0x03) {
                threshold = new ViaClientProbe.Cursor(p.data, p.offset).readVarInt();
                compressed = true;
            } else if (p.id == 0x02) {
                break;
            } else {
                throw new IOException("login refused, packet " + p.id);
            }
        }
        sock.setSoTimeout(1500);
        String to = System.getProperty("lattice.play.dump");
        if (to != null) dump = new DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(to + "/" + username + ".packets", true)));
        Thread.ofVirtual().name("legacy-test-client").start(this::readLoop);
    }

    /** Ping in ms, all of it on the way to the client. */
    public volatile int lag;
    private record Late(long due, ViaClientProbe.Packet packet) { }
    private final java.util.concurrent.LinkedBlockingQueue<Late> late = new java.util.concurrent.LinkedBlockingQueue<>();

    private void lateLoop() {
        try {
            while (!closed) {
                Late next = late.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS);
                if (next == null) continue;
                long wait = next.due - System.currentTimeMillis();
                if (wait > 0) Thread.sleep(wait);
                handle(next.packet);
            }
        } catch (Throwable t) {
            if (!closed) closedBy = t.toString();
        }
    }

    /** What touches the client's own player and world, with the time in ms; recorded while not null. */
    public volatile java.util.List<String> trail;
    /** Places the client was put at while a chunk within 32 blocks was missing: it does not move until all are there. */
    public volatile int blind;
    /** Worlds it was told to forget, by going through another dimension. */
    public volatile int worlds;

    private void trail(String what) {
        java.util.List<String> to = trail;
        if (to != null) to.add(System.currentTimeMillis() % 100000 + " " + what);
    }

    /** Sends what a client that stands still sends: one packet a tick, every twentieth with its place. */
    public void stand(long ms) throws IOException, InterruptedException {
        for (long n = 0; n < ms / 50; n++) {
            boolean place = n % 20 == 0;
            write(place ? 0x04 : 0x03, b -> {
                if (place) for (double d : new double[]{x, y, z}) ViaClientProbe.writeDouble(b, d);
                b.write(1);
            });
            Thread.sleep(50);
        }
    }

    /** How many chunks within 32 blocks of a place the client lacks. */
    public int missing(double x, double z) {
        int n = 0, bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        for (int i = bx - 32 >> 4; i <= bx + 32 >> 4; i++) for (int j = bz - 32 >> 4; j <= bz + 32 >> 4; j++) if (!chunks.contains(key(i, j))) n++;
        return n;
    }

    private void readLoop() {
        Thread.ofVirtual().name("legacy-test-client-late").start(this::lateLoop);
        try {
            while (!closed) {
                try {
                    ViaClientProbe.Packet p = ViaClientProbe.readPacket(in, compressed);
                    late.add(new Late(System.currentTimeMillis() + lag, p));
                } catch (SocketTimeoutException ignored) { }
            }
        } catch (Throwable t) {
            if (!closed) closedBy = t.toString();
        }
    }

    /** Everything received, each packet with its length in front, for a check by something that knows 1.8 better. */
    private DataOutputStream dump;

    private void handle(ViaClientProbe.Packet p) throws IOException {
        if (dump != null) {
            dump.writeInt(p.data.length - p.offset + 1);
            dump.write(p.id); // one byte, there are fewer than 128
            dump.write(p.data, p.offset, p.data.length - p.offset);
        }
        ViaClientProbe.Cursor c = new ViaClientProbe.Cursor(p.data, p.offset);
        if (trail != null) trailOf(p);
        switch (p.id) {
            case 0x00 -> ViaClientProbe.sendKeepAlive(out, c.readVarInt(), compressed, threshold);
            case 0x01 -> {
                ByteArrayOutputStream cs = new ByteArrayOutputStream();
                ViaClientProbe.writeVarInt(cs, 0x15);
                ViaClientProbe.writeString(cs, "en_US");
                cs.write(new byte[]{8, 0, 1, 0x7F});
                ViaClientProbe.send(out, cs.toByteArray(), compressed, threshold);
                self = c.readInt();
                gameMode = c.readUnsignedByte() & 7;
                dimension = c.readByte();
            }
            case 0x02 -> { String line = c.readString(); if (c.readByte() != 2) chat.add(line); }
            case 0x06 -> { health = c.readFloat(); food = c.readVarInt(); }
            case 0x07 -> {
                int to = c.readInt();
                if (to != dimension) { things.clear(); chunks.clear(); players.clear(); worlds++; }
                dimension = to;
                c.readByte(); gameMode = c.readUnsignedByte() & 7; respawns++; effects.clear();
            }
            case 0x1A -> { int id = c.readInt(); if (c.readByte() == 2) hurt.merge(id, 1, Integer::sum); }
            case 0x21 -> {
                long at = key(c.readInt(), c.readInt());
                boolean whole = c.readBoolean();
                c.readUnsignedShort();
                if (whole) chunk(at, c.readVarInt() > 0);
            }
            case 0x1F -> { c.readFloat(); level = c.readVarInt(); }
            case 0x2B -> { if (c.readUnsignedByte() == 3) gameMode = (int) c.readFloat(); }
            case 0x2D -> { windowId = c.readUnsignedByte(); c.readString(); windowTitle = c.readString(); window.clear(); }
            case 0x2E -> { windowId = 0; windowTitle = ""; }
            case 0x2F -> {
                int w = c.readByte(), slot = (short) c.readUnsignedShort(), item = (short) c.readUnsignedShort();
                if (w == 0) { own.put(slot, item); amounts.put(slot, item < 0 ? 0 : c.readByte()); }
                else if (w == windowId) window.put(slot, item);
            }
            case 0x30 -> {
                int w = c.readUnsignedByte(), n = c.readUnsignedShort();
                Map<Integer, Integer> into = w == 0 ? own : window;
                for (int i = 0; i < n && c.remaining() >= 2; i++) {
                    int item = (short) c.readUnsignedShort();
                    into.put(i, item);
                    if (item < 0) { if (w == 0) amounts.put(i, 0); continue; }
                    int amount = c.readByte();
                    if (w == 0) amounts.put(i, amount);
                    c.readUnsignedShort();
                    c.skipNbt();
                }
            }
            case 0x31 -> { c.readUnsignedByte(); int property = c.readUnsignedShort(); properties.put(property, (int) (short) c.readUnsignedShort()); }
            case 0x39 -> abilities = c.readUnsignedByte();
            case 0x45 -> { if (c.readVarInt() == 0) title = c.readString(); }
            case 0x04 -> {
                int of = c.readVarInt();
                Seen e = players.get(of);
                int slot = c.readUnsignedShort();
                int item = (short) c.readUnsignedShort();
                if (slot == 4 && things.get(of) != null) things.get(of).head = item;
                if (item >= 0) {
                    c.readByte();
                    c.readUnsignedShort();
                    int tag = c.readUnsignedByte();
                    if (tag != 0 && tag != 10 || tag == 0 && c.remaining() != 0) malformed++;
                }
                if (e == null || slot > 4) return;
                e.worn[slot] = Math.max(0, item);
                e.equips++;
                totals.get(e.name).equips++;
            }
            case 0x08 -> {
                x = c.readDouble(); y = c.readDouble(); z = c.readDouble();
                teleports++;
                if (missing(x, z) > 0) blind++;
                float yaw = c.readFloat(), pitch = c.readFloat();
                ByteArrayOutputStream pos = new ByteArrayOutputStream();
                ViaClientProbe.writeVarInt(pos, 0x06);
                ViaClientProbe.writeDouble(pos, x);
                ViaClientProbe.writeDouble(pos, y);
                ViaClientProbe.writeDouble(pos, z);
                ViaClientProbe.writeFloat(pos, yaw);
                ViaClientProbe.writeFloat(pos, pitch);
                pos.write(0);
                ViaClientProbe.send(out, pos.toByteArray(), compressed, threshold);
            }
            case 0x0B -> {
                int of = c.readVarInt();
                Seen e = players.get(of);
                int kind = c.readUnsignedByte();
                if (kind == 1) hurt.merge(of, 1, Integer::sum);
                if (e == null) return;
                if (kind == 0) { e.swings++; totals.get(e.name).swings++; }
                if (kind == 1) { e.hurts++; totals.get(e.name).hurts++; }
            }
            case 0x0C -> {
                int id = c.readVarInt();
                UUID uuid = new UUID(c.readLong(), c.readLong());
                String[] profile = tab.get(uuid);
                if (profile == null) { unknownSpawns++; return; }
                Seen e = new Seen(id, profile[0], profile[1] != null);
                Thing t0 = thing(id, -1, c);
                at(e, t0.x, t0.y, t0.z);
                e.yaw = c.readByte(); e.pitch = c.readByte();
                int held = c.readUnsignedShort();
                e.worn[0] = held;
                players.put(id, e);
                Totals t = totals.computeIfAbsent(e.name, k -> new Totals());
                t.spawns++;
                t.skin |= e.skin;
                meta(e, c);
            }
            case 0x0E -> { objects++; thing(c.readVarInt(), c.readByte(), c); }
            case 0x0F -> {
                int id = c.readVarInt();
                Thing t = thing(id, c.readUnsignedByte(), c);
                c.readBytes(9);
                Seen other = new Seen(id, "", false);
                meta(other, c);
                label(t, other);
            }
            case 0x13 -> {
                for (int n = c.readVarInt(); n > 0; n--) {
                    int id = c.readVarInt();
                    Seen e = players.remove(id);
                    mobLabels.remove(id);
                    things.remove(id);
                    if (e != null) totals.get(e.name).despawns++;
                }
            }
            case 0x15, 0x17 -> {
                int of = c.readVarInt();
                Seen e = players.get(of);
                double dx = c.readByte() / 32.0, dy = c.readByte() / 32.0, dz = c.readByte() / 32.0;
                Thing t = things.get(of);
                if (t != null) place(of, t.x + dx, t.y + dy, t.z + dz);
                if (e == null) return;
                at(e, e.x + dx, e.y + dy, e.z + dz);
                if (p.id == 0x17) { e.yaw = c.readByte(); e.pitch = c.readByte(); }
                moved(e);
            }
            case 0x16 -> {
                Seen e = players.get(c.readVarInt());
                if (e != null) { e.yaw = c.readByte(); e.pitch = c.readByte(); }
            }
            case 0x12 -> { if (c.readVarInt() == self) push((short) c.readUnsignedShort() / 8000.0, (short) c.readUnsignedShort() / 8000.0, (short) c.readUnsignedShort() / 8000.0); }
            case 0x18 -> {
                int of = c.readVarInt();
                Seen e = players.get(of);
                double tx = c.readInt() / 32.0, ty = c.readInt() / 32.0, tz = c.readInt() / 32.0;
                place(of, tx, ty, tz);
                int turn = c.readByte();
                if (things.get(of) != null) things.get(of).yaw = turn;
                if (e == null) return;
                at(e, tx, ty, tz);
                e.yaw = turn; e.pitch = c.readByte();
                moved(e);
            }
            case 0x19 -> {
                Seen e = players.get(c.readVarInt());
                if (e != null) e.headYaw = c.readByte();
            }
            case 0x1C -> {
                int id = c.readVarInt();
                Seen e = players.get(id);
                if (e != null) meta(e, c);
                else {
                    Seen other = new Seen(id, "", false);
                    meta(other, c);
                    if (other.labelShown) mobLabels.put(id, other.label);
                    label(things.get(id), other);
                }
            }
            case 0x1D, 0x1E -> {
                int id = c.readVarInt(), effect = c.readByte();
                if (id == self) { if (p.id == 0x1D) effects.add(effect); else effects.remove(effect); }
                Seen e = players.get(id);
                if (e != null && effect == 14) e.invisible = p.id == 0x1D;
            }
            case 0x20 -> {
                if (c.readVarInt() != self) return;
                for (int n = c.readInt(); n > 0; n--) {
                    boolean speed = c.readString().equals("generic.movementSpeed");
                    double value = c.readDouble(), times = 1;
                    for (int m = c.readVarInt(); m > 0; m--) {
                        c.readLong(); c.readLong();
                        double by = c.readDouble();
                        int how = c.readByte();
                        if (how == 0) value += by; else times *= 1 + by;
                    }
                    if (speed) walkSpeed = value * times;
                }
            }
            case 0x22 -> {
                blockChanges++;
                int cx = c.readInt(), cz = c.readInt();
                for (int n = c.readVarInt(); n > 0; n--) {
                    int at = c.readUnsignedShort(), y = at & 255;
                    blocks.put(((long) (cx * 16 + (at >> 12)) & 0x3FFFFFF) << 38 | ((long) y & 0xFFF) << 26 | (cz * 16 + (at >> 8 & 15)) & 0x3FFFFFF, c.readVarInt());
                }
            }
            case 0x23 -> { blockChanges++; blocks.put(c.readLong(), c.readVarInt()); }
            case 0x25 -> cracks++;
            case 0x27 -> {
                for (int i = 0; i < 4; i++) c.readFloat();
                for (int n = c.readInt() * 3; n > 0; n--) c.readByte();
                push(c.readFloat(), c.readFloat(), c.readFloat());
            }
            case 0x29 -> sounds.merge(c.readString(), 1, Integer::sum);
            case 0x2A -> particles++;
            case 0x3B -> {
                String name = c.readString();
                int mode = c.readByte();
                if (mode == 1) { scores.remove(name); return; }
                boardTitles.put(name, c.readString());
                scores.computeIfAbsent(name, k -> new ConcurrentHashMap<>());
            }
            case 0x3C -> {
                String line = c.readString();
                int mode = c.readByte();
                String of = c.readString();
                if (mode == 1) scores.values().forEach(m -> m.remove(line));
                else scores.computeIfAbsent(of, k -> new ConcurrentHashMap<>()).put(line, c.readVarInt());
            }
            case 0x3D -> { if (c.readByte() == 1) sidebar = c.readString(); }
            case 0x38 -> tabList(c);
            case 0x3E -> team(c);
            case 0x40 -> closedBy = "kicked: " + c.readString();
            default -> { }
        }
    }

    private void trailOf(ViaClientProbe.Packet p) throws IOException {
        ViaClientProbe.Cursor c = new ViaClientProbe.Cursor(p.data, p.offset);
        switch (p.id) {
            case 0x07 -> trail("respawn dimension " + c.readInt());
            case 0x08 -> {
                double px = c.readDouble(), py = c.readDouble(), pz = c.readDouble();
                trail("place " + px + " " + py + " " + pz + " chunks missing " + missing(px, pz));
            }
            case 0x12 -> { if (c.readVarInt() == self) trail("velocity"); }
            case 0x15, 0x16, 0x17, 0x18, 0x19 -> { if (c.readVarInt() == self) trail("own entity moved, " + Integer.toHexString(p.id)
                    + (p.id == 0x18 ? " to " + c.readInt() / 32.0 + " " + c.readInt() / 32.0 + " " + c.readInt() / 32.0 : "")); }
            case 0x1C -> { if (c.readVarInt() == self) trail("own look " + java.util.HexFormat.of().formatHex(p.data, p.offset, p.data.length)); }
            case 0x20 -> { if (c.readVarInt() == self) trail("attributes " + java.util.HexFormat.of().formatHex(p.data, p.offset, p.data.length)); }
            case 0x21 -> {
                int cx = c.readInt(), cz = c.readInt();
                c.readBoolean();
                trail((c.readUnsignedShort() == 0 ? "unload " : "chunk ") + cx + " " + cz);
            }
            case 0x2B -> trail("state " + c.readUnsignedByte() + " " + c.readFloat());
            case 0x39 -> trail("abilities " + c.readUnsignedByte() + " " + c.readFloat() + " " + c.readFloat());
            default -> { }
        }
    }

    private void push(double x, double y, double z) {
        double speed = Math.sqrt(x * x + y * y + z * z);
        if (speed < 1e-3) return;
        pushed = speed;
        pushes++;
    }

    private static void at(Seen e, double x, double y, double z) { e.x = x; e.y = y; e.z = z; }

    private void moved(Seen e) { e.moves++; totals.get(e.name).moves++; }

    private void meta(Seen e, ViaClientProbe.Cursor c) throws IOException {
        while (true) {
            int head = c.readUnsignedByte();
            if (head == 0x7F) return;
            int type = head >> 5, index = head & 0x1F;
            switch (type) {
                case 0 -> {
                    int v = c.readByte();
                    if (index == 0) {
                        if ((v & 2) != 0 && (e.flags & 2) == 0) {
                            e.sneaks++;
                            Totals t = totals.get(e.name);
                            if (t != null) t.sneaks++;
                        }
                        e.flags = v;
                        e.invisible = (v & 0x20) != 0;
                    } else if (index == 3) e.labelShown = v != 0;
                }
                case 1 -> c.readUnsignedShort();
                case 2 -> c.readInt();
                case 3 -> c.readFloat();
                case 4 -> {
                    String s = c.readString();
                    if (index == 2) e.label = s;
                }
                default -> { return; }   // an item: nothing after it is of interest here
            }
        }
    }

    /** Prefix and suffix of every team, with members or without. */
    private final Map<String, String[]> teamLooks = new ConcurrentHashMap<>();

    private void team(ViaClientProbe.Cursor c) throws IOException {
        String team = c.readString();
        int action = c.readByte();
        if (action == 1) { teamLooks.remove(team); tags.values().removeIf(tag -> tag[2].equals(team)); return; }
        if (action == 3 || action == 4) {
            String[] as = teamLooks.get(team);
            for (int n = c.readVarInt(); n > 0; n--) {
                String who = c.readString();
                if (action == 3) tags.put(who, as == null ? new String[]{"", "", team} : new String[]{as[0], as[1], team});
                else tags.remove(who);
            }
            return;
        }
        if (action != 0 && action != 2) return;
        String shown = c.readString(), prefix = c.readString(), suffix = c.readString();
        if (team.length() > 16 || shown.length() > 32 || prefix.length() > 16 || suffix.length() > 16) malformed++;
        c.readByte();
        if (c.readString().equals("never")) nameless.add(team); else nameless.remove(team);
        c.readByte();
        teamLooks.put(team, new String[]{prefix, suffix});
        if (action == 2) {
            for (String[] tag : tags.values()) if (tag[2].equals(team)) { tag[0] = prefix; tag[1] = suffix; }
            return;
        }
        for (int n = c.readVarInt(); n > 0; n--) tags.put(c.readString(), new String[]{prefix, suffix, team});
    }

    private void tabList(ViaClientProbe.Cursor c) throws IOException {
        int action = c.readVarInt();
        for (int n = c.readVarInt(); n > 0; n--) {
            UUID id = new UUID(c.readLong(), c.readLong());
            if (action == 0) {
                String name = c.readString(), texture = null;
                for (int props = c.readVarInt(); props > 0; props--) {
                    String key = c.readString(), value = c.readString();
                    if (c.readBoolean()) c.readString();
                    if (key.equals("textures")) texture = value;
                }
                c.readVarInt();
                c.readVarInt();
                if (c.readBoolean()) c.readString();
                tab.put(id, new String[]{name, texture});
            } else if (action == 4) {
                tab.remove(id);
            } else {
                return;
            }
        }
    }

    /** Writes one packet body: the id, then what {@code body} adds. */
    private void write(int id, Body body) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ViaClientProbe.writeVarInt(b, id);
        body.to(b);
        ViaClientProbe.send(out, b.toByteArray(), compressed, threshold);
    }

    private interface Body { void to(ByteArrayOutputStream b) throws IOException; }

    private static void two(ByteArrayOutputStream b, int v) { b.write(v >> 8); b.write(v); }

    public void say(String text) throws IOException { write(0x01, b -> ViaClientProbe.writeString(b, text)); }

    /** What the respawn button sends. */
    public void respawn() throws IOException { write(0x16, b -> b.write(0)); }

    public void moveTo(double x, double y, double z, float yaw, float pitch, boolean ground) throws IOException {
        this.x = x; this.y = y; this.z = z;
        write(0x06, b -> {
            for (double d : new double[]{x, y, z}) ViaClientProbe.writeDouble(b, d);
            ViaClientProbe.writeFloat(b, yaw);
            ViaClientProbe.writeFloat(b, pitch);
            b.write(ground ? 1 : 0);
        });
    }

    public void hold(int slot) throws IOException { write(0x09, b -> two(b, slot)); }

    /** Right click in the air with the held item. */
    public void use() throws IOException {
        write(0x08, b -> { for (int i = 0; i < 8; i++) b.write(0xFF); b.write(0xFF); two(b, -1); b.write(new byte[3]); });
    }

    private static long packed(int x, int y, int z) {
        return ((long) x & 0x3FFFFFF) << 38 | ((long) y & 0xFFF) << 26 | (long) z & 0x3FFFFFF;
    }

    private static void eight(ByteArrayOutputStream b, long v) { for (int i = 56; i >= 0; i -= 8) b.write((int) (v >> i)); }

    /** The last change of a block this client was told, id in the upper bits and data in the lower four; -1 for none. */
    public int block(int x, int y, int z) { return blocks.getOrDefault(packed(x, y, z), -1); }

    /** Right click on a face of a block: 0 bottom, 1 top, 2 north, 3 south, 4 west, 5 east. */
    public void useOn(int x, int y, int z, int face) throws IOException {
        write(0x08, b -> { eight(b, packed(x, y, z)); b.write(face); two(b, -1); b.write(new byte[]{8, 8, 8}); });
        write(0x0A, b -> { });
    }

    /** {@code status}: 0 start digging, 1 stop, 2 done, 3 drop the stack, 4 drop one, 5 let go of the item. */
    public void dig(int status, int x, int y, int z, int face) throws IOException {
        write(0x07, b -> { b.write(status); eight(b, packed(x, y, z)); b.write(face); });
    }

    /** {@code kind}: 0 right click, 1 hit. */
    public void entity(int id, int kind) throws IOException {
        if (kind == 1) write(0x0A, b -> { });
        write(0x02, b -> { ViaClientProbe.writeVarInt(b, id); ViaClientProbe.writeVarInt(b, kind); });
    }

    public void click(int slot, int button, int mode) throws IOException {
        write(0x0E, b -> { b.write(windowId); two(b, slot); b.write(button); two(b, 1); b.write(mode); two(b, -1); });
    }

    /** One of the three offers of an enchanting table. */
    public void button(int n) throws IOException { write(0x11, b -> { b.write(windowId); b.write(n); }); }

    /** A small packed packet that claims to unpack to {@code size} bytes. */
    public void big(int size) throws IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        ViaClientProbe.writeVarInt(b, size);
        b.write(new byte[]{0x78, (byte) 0x9C, 0x03, 0, 0, 0, 0, 1});
        synchronized (this) {
            java.io.ByteArrayOutputStream frame = new java.io.ByteArrayOutputStream();
            ViaClientProbe.writeVarInt(frame, b.size());
            b.writeTo(frame);
            out.write(frame.toByteArray());
            out.flush();
        }
    }

    public void closeWindow() throws IOException { int w = windowId; windowId = 0; write(0x0D, b -> b.write(w)); }

    @Override public void close() {
        closed = true;
        try { if (dump != null) dump.flush(); } catch (IOException ignored) { }
        try { sock.close(); } catch (IOException ignored) { }
    }
}
