import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.h2020.minestom.MapCatalog;
import net.h2020.minestom.MapInfo;
import net.h2020.minestom.SlimeReader;
import net.h2020.minestom.SlimeWorldBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Takes measured Bed Wars points (one JSON file a map) over into maps/bedwars, where they fit the world we have.
 *
 * <p>Usage: java -cp LatticeMinestom.jar tools/BedsImport.java &lt;json folder&gt; &lt;repository&gt; [--write] [--only=Name,Name]
 *
 * <p>Without --write nothing is changed. A map fits when every bed of the file is a bed in our world, head and foot, after
 * one move (and quarter turns) that is the same for all of them. Then the points are checked one by one: somebody can
 * stand at a spawn and at a shop, a generator is over its pad. A map with one bad point is left alone and named.
 * --fresh=bedwars/Name,skywars/Name first writes the files of those maps anew from the blocks of their worlds.
 */
public final class BedsImport {

    /** The world of a map, with what is needed of it. */
    static final class World {
        final Map<Long, Integer> blocks = new HashMap<>();
        final List<int[]> heads = new ArrayList<>(); // x, y, z, and the way from foot to head

        World(Path file) throws Exception {
            for (SlimeReader.Section s : SlimeReader.read(file)) for (int i = 0; i < 4096; i++) {
                if (s.blocks[i] == 0) continue;
                int x = s.worldChunkX * 16 + (i & 15), z = s.worldChunkZ * 16 + (i >> 4 & 15), y = s.sectionY * 16 + (i >> 8);
                int data = s.data[i >> 1] >> ((i & 1) * 4) & 15;
                blocks.put(key(x, y, z), s.blocks[i] << 4 | data);
                if (s.blocks[i] == 26 && (data & 8) != 0) heads.add(new int[]{x, y, z, data & 3});
            }
        }

        static long key(int x, int y, int z) { return (long) (x & 0x3FFFFFF) << 38 | (long) (z & 0x3FFFFFF) << 12 | y & 0xFFF; }

        int id(int x, int y, int z) { return blocks.getOrDefault(key(x, y, z), 0) >> 4; }

        /** Blocks one can walk through: air, plants, torches, rails, signs, carpets, plates, vines, snow. */
        boolean open(int x, int y, int z) {
            return switch (id(x, y, z)) {
                case 0, 6, 27, 28, 30, 31, 32, 36, 37, 38, 39, 40, 50, 51, 55, 59, 63, 65, 66, 68, 69, 70, 72, 75, 76, 77, 78, 83, 93, 94, 104, 105,
                     106, 115, 131, 132, 141, 142, 143, 147, 148, 149, 150, 157, 166, 171, 175 -> true;
                default -> false;
            };
        }

        /** The height of feet over the first ground at or under a place, or NaN when there is none within four blocks. */
        double ground(double x, double y, double z) {
            int bx = floor(x), bz = floor(z);
            for (int by = floor(y + 0.01); by > floor(y) - 5; by--) {
                int id = id(bx, by, bz);
                if (id == 44 || id == 126 || id == 182) return (blocks.get(key(bx, by, bz)) & 8) == 0 ? by + 0.5 : by + 1;
                if (!open(bx, by, bz)) return by + 1;
            }
            return Double.NaN;
        }

        /** Wool, clay, glass and carpet in a team's colour around its spawn. */
        int coloured(double[] at, String team) {
            List<Integer> dyes = switch (team) { case "red" -> List.of(14); case "blue" -> List.of(11); case "green" -> List.of(5, 13); case "yellow" -> List.of(4);
                case "aqua" -> List.of(3, 9); case "white" -> List.of(0); case "pink" -> List.of(6); default -> List.of(7, 8); };
            int n = 0;
            for (int x = -14; x <= 14; x++) for (int z = -14; z <= 14; z++) for (int y = -6; y <= 14; y++) {
                int b = blocks.getOrDefault(key(floor(at[0]) + x, floor(at[1]) + y, floor(at[2]) + z), 0), id = b >> 4;
                if ((id == 35 || id == 95 || id == 159 || id == 160 || id == 171) && dyes.contains(b & 15)) n++;
            }
            return n;
        }

        boolean stands(double[] p) {
            double y = ground(p[0], p[1], p[2]);
            return y >= p[1] - 1 && y <= p[1] + 0.6 && room(p[0], y, p[2]);
        }

        /** The place next to this one where somebody can stand, the one nearer to another point first. */
        double[] beside(double[] p, double[] to) {
            double[] best = null;
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                double[] q = {p[0] + d[0], p[1], p[2] + d[1]};
                if (stands(q) && (best == null || dist(q, to) < dist(best, to))) best = q;
            }
            return best;
        }

        boolean room(double x, double y, double z) {
            int by = floor(y + 0.51);
            return open(floor(x), by, floor(z)) && open(floor(x), by + 1, floor(z));
        }
    }

    /** Quarter turns around the origin and a move after them. */
    record Way(int turns, int dx, int dy, int dz, int beds) {
        double[] point(double x, double y, double z) {
            for (int i = 0; i < turns; i++) { double t = x; x = -z; z = t; }
            return new double[]{x + dx, y + dy, z + dz};
        }

        int[] block(int x, int y, int z) {
            double[] p = point(x + 0.5, y, z + 0.5);
            return new int[]{floor(p[0]), floor(p[1]), floor(p[2])};
        }

        boolean none() { return turns == 0 && dx == 0 && dy == 0 && dz == 0; }

        @Override public String toString() { return (turns == 0 ? "" : "turned " + turns * 90 + ", ") + "moved " + dx + " " + dy + " " + dz; }
    }

    static final List<String> COLOURS = List.of("red", "blue", "green", "yellow", "aqua", "white", "pink", "gray");

    static int floor(double d) { return (int) Math.floor(d); }

    static double[] at(JsonElement e) {
        JsonObject o = e.getAsJsonObject();
        if (o.has("at")) o = o.getAsJsonObject("at");
        return new double[]{o.get("x").getAsDouble(), o.get("y").getAsDouble(), o.get("z").getAsDouble(), o.has("yaw") ? o.get("yaw").getAsDouble() : 0};
    }

    static String plain(String name) { return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }

    static String colour(String team) {
        String t = plain(team);
        return switch (t) { case "lightblue", "cyan" -> "aqua"; case "lime" -> "green"; case "grey" -> "gray"; default -> t; };
    }

    /** The move that lays the most beds of the file on beds of the world. */
    static Way fit(JsonArray teams, World w) {
        Map<Long, int[]> heads = new HashMap<>();
        for (int[] h : w.heads) heads.put(World.key(h[0], h[1], h[2]), h);
        Way best = new Way(0, 0, 0, 0, 0);
        for (int turns = 0; turns < 4; turns++) {
            Map<List<Integer>, Integer> votes = new HashMap<>();
            for (JsonElement t : teams) {
                JsonObject bed = t.getAsJsonObject().getAsJsonObject("bed");
                double[] h = at(bed.get("head")), f = at(bed.get("foot"));
                Way turn = new Way(turns, 0, 0, 0, 0);
                int[] a = turn.block(floor(h[0]), floor(h[1]), floor(h[2])), b = turn.block(floor(f[0]), floor(f[1]), floor(f[2]));
                for (int[] our : w.heads) {
                    int[] toHead = switch (our[3]) { case 0 -> new int[]{0, 1}; case 1 -> new int[]{-1, 0}; case 2 -> new int[]{0, -1}; default -> new int[]{1, 0}; };
                    if (a[0] - b[0] == toHead[0] && a[2] - b[2] == toHead[1]) votes.merge(List.of(our[0] - a[0], our[1] - a[1], our[2] - a[2]), 1, Integer::sum);
                }
            }
            for (var v : votes.entrySet()) {
                Way way = new Way(turns, v.getKey().get(0), v.getKey().get(1), v.getKey().get(2), v.getValue());
                // the same place first, then the smaller move
                if (way.beds > best.beds || way.beds == best.beds && way.none()) best = way;
            }
        }
        return best;
    }

    /** What one file says about one of our maps, in our coordinates. */
    static final class Result {
        String map;
        Way way;
        int beds;
        final List<String> bad = new ArrayList<>(), notes = new ArrayList<>();
        final Map<String, List<double[]>> points = new LinkedHashMap<>();
        final Map<String, Integer> numbers = new LinkedHashMap<>();
        String speed;
        boolean fits() { return bad.isEmpty(); }
    }

    static Result read(JsonObject json, MapInfo map, World w) {
        Result r = new Result();
        r.map = map.name();
        JsonArray teams = json.getAsJsonArray("teams");
        r.beds = teams.size();
        r.way = fit(teams, w);
        if (r.way.beds < r.beds) { r.bad.add(r.way.beds + " of " + r.beds + " beds are in our world (" + r.way + ")"); return r; }
        // the file and our map sometimes call the same island by different colours: what is painted there decides
        Map<String, String> names = new HashMap<>();
        int theirs = 0, own = 0;
        for (JsonElement e : teams) {
            JsonObject t = e.getAsJsonObject();
            String c = colour(t.get("team").getAsString());
            double[] bed = cell(r.way, at(t.getAsJsonObject("bed").get("foot")));
            theirs += w.coloured(bed, c);
            for (String o : COLOURS) if (map.point("team." + o + ".bed") != null && dist(map.point("team." + o + ".bed"), bed) < 3) {
                names.put(c, o);
                own += w.coloured(bed, o);
            }
        }
        boolean differs = names.entrySet().stream().anyMatch(n -> !n.getKey().equals(n.getValue()));
        boolean keep = own > theirs && new java.util.HashSet<>(names.values()).size() == teams.size();
        if (differs) r.notes.add((keep ? "our colours kept" : "colours of the file") + ", " + theirs + " blocks for the file and " + own + " for ours");
        for (JsonElement e : teams) {
            JsonObject t = e.getAsJsonObject();
            String colour = colour(t.get("team").getAsString()), team = "team." + (keep ? names.get(colour) : colour);
            double[] s = at(t.get("spawn")), forge = at(t.getAsJsonArray("forge").get(0));
            JsonObject bed = t.getAsJsonObject("bed");
            double[] spawn = stand(r, w, team + " spawn", r.way.point(s[0], s[1], s[2]));
            double yaw = turn(s[3] + 90 * r.way.turns);
            r.points.put(team + ".bed", List.of(cell(r.way, at(bed.get("foot"))), cell(r.way, at(bed.get("head")))));
            r.points.put(team + ".spawn", List.of(new double[]{spawn[0], spawn[1], spawn[2], yaw}));
            double[] f = r.way.point(forge[0], forge[1], forge[2]);
            r.points.put(team + ".generator", List.of(f));
            JsonObject zones = t.getAsJsonObject("noBuildZones");
            for (String zone : zones.keySet()) if (zones.get(zone).isJsonArray()) zones.getAsJsonArray(zone).forEach(z -> box(r, z)); else box(r, zones.get(zone));
            for (String[] shop : new String[][]{{"itemShopkeeper", "shop"}, {"upgradesShopkeeper", "upgrades"}}) {
                if (!t.has(shop[0])) { r.bad.add(team + " has no " + shop[0]); continue; }
                double[] p = at(t.get(shop[0]));
                p = r.way.point(p[0], p[1], p[2]);
                double[] beside = w.stands(p) ? null : w.beside(p, spawn);
                if (beside != null) r.notes.add(team + " " + shop[1] + " is in a wall, taken one block aside");
                p = stand(r, w, team + " " + shop[1], beside == null ? p : beside);
                r.points.put(team + "." + shop[1], List.of(new double[]{p[0], p[1], p[2], towards(p, spawn, yaw)}));
            }
        }
        for (String kind : new String[]{"diamond", "emerald"}) {
            List<double[]> all = new ArrayList<>();
            for (JsonElement g : json.getAsJsonObject(kind + "Generators").getAsJsonArray("locations")) {
                double[] p = at(g);
                p = r.way.point(p[0], p[1], p[2]);
                int pad = kind.equals("diamond") ? 57 : 133, y = floor(p[1]);
                boolean found = false;
                for (int d = 0; d < 6 && !found; d++) found = w.id(floor(p[0]), y - d, floor(p[2])) == pad;
                if (!found) r.notes.add("no " + kind + " block under " + text(p));
                // the file has the height the drops appear at, we the top of the pad
                double top = p[1] - 1.5;
                all.add(new double[]{p[0], w.open(floor(p[0]), floor(top), floor(p[2])) ? top : top + 1, p[2]});
                box(r, g.getAsJsonObject().get("noBuildZone"));
            }
            r.points.put("gen." + kind, all);
        }
        if (json.has("waitingLobby")) {
            double[] p = at(json.getAsJsonObject("waitingLobby").get("spawn"));
            r.points.put("waiting.lobby", List.of(r.way.point(p[0], p[1], p[2])));
        }
        // the box of a base belongs to the island, not to the colour: each team gets the one its bed is in
        List<List<double[]>> boxes = new ArrayList<>();
        for (String c : COLOURS) if (map.pointsOf("team." + c + ".base").size() > 1) boxes.add(map.pointsOf("team." + c + ".base"));
        for (String c : COLOURS) {
            List<double[]> bed = r.points.get("team." + c + ".bed");
            if (bed == null || boxes.isEmpty()) continue;
            List<double[]> best = null;
            for (List<double[]> b : boxes) if (best == null || dist(middle(b), bed.getFirst()) < dist(middle(best), bed.getFirst())) best = b;
            r.points.put("team." + c + ".base", best);
        }
        // iron spawners of a forge: one, two, or three and more
        int most = 0;
        for (JsonElement e : teams) for (JsonElement f : e.getAsJsonObject().getAsJsonArray("forge"))
            if (f.getAsJsonObject().get("drops").getAsString().equals("iron"))
                for (var n : f.getAsJsonObject().getAsJsonObject("spawnersByMode").entrySet()) most = Math.max(most, n.getValue().getAsInt());
        r.speed = most >= 3 ? "Fast Iron" : most == 2 ? "Medium Iron" : "Slow Iron";
        if (!r.speed.equals(map.generatorSpeed())) r.notes.add(r.speed + ", ours said " + map.generatorSpeed());
        JsonObject build = json.getAsJsonObject("build");
        r.numbers.put("build-floor", build.get("floorY").getAsInt() + r.way.dy);
        r.numbers.put("build-limit", build.get("firstRefusedY").getAsInt() + r.way.dy);
        return r;
    }

    /** Where nobody may build: two corners, both of them inside. */
    static void box(Result r, JsonElement zone) {
        if (zone == null || !zone.isJsonObject()) return;
        double[] a = cell(r.way, at(zone.getAsJsonObject().get("min"))), b = cell(r.way, at(zone.getAsJsonObject().get("max")));
        List<double[]> all = r.points.computeIfAbsent("nobuild", k -> new ArrayList<>());
        all.add(new double[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2])});
        all.add(new double[]{Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2])});
    }

    static double[] middle(List<double[]> box) {
        double[] a = box.get(0), b = box.get(1);
        return new double[]{(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2};
    }

    static double[] stand(Result r, World w, String what, double[] p) {
        double y = w.ground(p[0], p[1], p[2]);
        if (Double.isNaN(y) || y < p[1] - 3 || y > p[1] + 0.6) r.bad.add(what + " has no ground: " + text(p));
        else {
            if (!w.room(p[0], y, p[2])) r.bad.add(what + " is inside a block: " + text(p));
            return new double[]{p[0], y, p[2]};
        }
        return p;
    }

    static double[] cell(Way way, double[] p) {
        int[] b = way.block(floor(p[0]), floor(p[1]), floor(p[2]));
        return new double[]{b[0], b[1], b[2]};
    }

    /** A shopkeeper looks across the way that leads from the forge to the bed. */
    static double towards(double[] shop, double[] spawn, double yaw) {
        double dx = spawn[0] - shop[0], dz = spawn[2] - shop[2];
        boolean alongZ = Math.abs(Math.cos(Math.toRadians(yaw))) > 0.7;
        if (alongZ ? Math.abs(dx) > 1 : Math.abs(dz) <= 1) return dx > 0 ? -90 : 90;
        return dz > 0 ? 0 : 180;
    }

    static double turn(double yaw) { return ((yaw + 180) % 360 + 360) % 360 - 180; }

    static double dist(double[] a, double[] b) { return Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2) + Math.pow(a[2] - b[2], 2)); }

    static String number(double d) { return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(Math.round(d * 1000) / 1000.0); }

    static String text(double[] p) { return number(p[0]) + " " + number(p[1]) + " " + number(p[2]); }

    public static void main(String[] args) throws Exception {
        List<String> plain = Arrays.stream(args).filter(a -> !a.startsWith("--")).toList();
        boolean write = Arrays.asList(args).contains("--write"), deltas = Arrays.asList(args).contains("--deltas");
        String only = Arrays.stream(args).filter(a -> a.startsWith("--only=")).findFirst().map(a -> "," + plain(a.substring(7).replace(",", "KOMMA")).replace("komma", ",") + ",").orElse(null);
        Path repo = Path.of(plain.get(1));
        Path worlds = repo.resolve("slime_worlds");
        System.setProperty("lattice.slime", worlds.toString());
        MapCatalog catalog = new MapCatalog(repo.resolve("maps"));
        catalog.reload();
        Map<String, List<MapInfo>> ours = new TreeMap<>();
        for (MapInfo m : catalog.allIncludingDisabled()) if (m.family().equals("BEDWARS") && !m.isLobby()) ours.computeIfAbsent(plain(m.name()), k -> new ArrayList<>()).add(m);
        // --fresh=bedwars/Name,skywars/Name: first a new file from the world alone
        for (String a : args) if (a.startsWith("--fresh=")) {
            for (String m : a.substring(8).split(",")) fresh(repo, m.substring(0, m.indexOf('/')).toUpperCase(Locale.ROOT), m.substring(m.indexOf('/') + 1));
            catalog.reload();
        }
        List<String> same = new ArrayList<>(), moved = new ArrayList<>(), not = new ArrayList<>(), none = new ArrayList<>();
        java.util.Set<String> covered = new java.util.HashSet<>();
        List<Path> files;
        try (var list = Files.list(Path.of(plain.get(0)))) { files = list.filter(f -> f.toString().endsWith(".json")).sorted().toList(); }
        Map<String, Map<String, Integer>> spread = new TreeMap<>();
        for (Path file : files) {
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            String name = json.get("name").getAsString();
            if (only != null && !only.contains("," + plain(name) + ",")) continue;
            // by name; a reskin of a map stands under its own name with the other in brackets
            List<MapInfo> found = new ArrayList<>(ours.getOrDefault(plain(name), List.of()));
            if (found.isEmpty()) for (var e : ours.entrySet()) for (MapInfo m : e.getValue())
                if (plain(m.name().replaceAll("\\(.*", "")).equals(plain(name)) || plain(m.name()).equals(plain(name.replaceAll("(?i)[ -]v\\d$", "")))) found.add(m);
            if (found.isEmpty()) { none.add(name); continue; }
            for (MapInfo map : found) {
                Path world = SlimeWorldBuilder.slimeFile(worlds, map.family(), map.name());
                if (world == null) { not.add(name + ": we have no world"); continue; }
                World w = new World(world);
                Result r = read(json, map, w);
                String line = map.name() + (r.notes.isEmpty() ? "" : " [" + String.join("; ", r.notes) + "]");
                if (!r.fits()) { not.add(line + ": " + String.join("; ", r.bad)); continue; }
                covered.add(map.name());
                (r.way.none() ? same : moved).add(r.way.none() ? line : line + ": " + r.way);
                if (deltas) compare(map, r, spread);
                if (write) save(catalog.folderOf(map).resolve("map.yml"), r);
            }
        }
        print("fit as they are", same);
        print("fit after a move", moved);
        print("do not fit", not);
        print("not among our maps", none);
        List<String> rest = new ArrayList<>();
        int rooms = 0;
        for (List<MapInfo> l : ours.values()) for (MapInfo m : l) if (!covered.contains(m.name())) {
            rest.add(m.name());
            Path world = only == null ? SlimeWorldBuilder.slimeFile(worlds, m.family(), m.name()) : null;
            if (world != null && room(m, new World(world), catalog.folderOf(m).resolve("map.yml"), write)) rooms++;
        }
        System.out.println("== waiting rooms put on their floor, maps without a file: " + rooms);
        if (only == null) print("our maps that take nothing from the files", rest);
        spread.forEach((k, v) -> System.out.println(k + " " + v.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(14).toList()));
    }

    static void print(String title, List<String> lines) {
        System.out.println("== " + title + ": " + lines.size());
        if (title.startsWith("our maps")) System.out.println(String.join(", ", lines));
        else lines.forEach(l -> System.out.println("  " + l));
    }

    /** How far the new points are from those in our file. */
    static void compare(MapInfo map, Result r, Map<String, Map<String, Integer>> spread) {
        for (var e : r.points.entrySet()) for (double[] p : e.getValue()) {
            double[] old = map.pointsOf(e.getKey()).stream().min(java.util.Comparator.comparingDouble(o -> dist(o, p))).orElse(null);
            String kind = e.getKey().replaceAll("^team\\.[a-z]+", "team");
            String d = old == null ? "none" : dist(old, p) > 6 ? "far" : "dy" + number(Math.round((p[1] - old[1]) * 2) / 2.0) + (Math.hypot(p[0] - old[0], p[2] - old[2]) < 0.75 ? "" : "+side");
            spread.computeIfAbsent(kind, k -> new HashMap<>()).merge(d, 1, Integer::sum);
        }
        r.numbers.forEach((k, v) -> spread.computeIfAbsent(k, x -> new HashMap<>())
                .merge(String.valueOf(v - (k.endsWith("limit") ? map.buildLimit() : map.buildFloor())), 1, Integer::sum));
    }

    /** Our map file with the new points and numbers in it; everything else stays as it is. */
    static void save(Path file, Result r) throws Exception {
        List<String> lines = new ArrayList<>(Files.readAllLines(file));
        lines.removeIf(l -> l.startsWith("build-floor-estimated:"));
        r.numbers.forEach((k, v) -> {
            lines.removeIf(l -> l.startsWith(k + ":"));
            lines.add(index(lines, "family:") + 1, k + ": " + v);
        });
        if (r.speed != null) {
            lines.removeIf(l -> l.startsWith("generator-speed:"));
            lines.add(index(lines, "family:") + 1, "generator-speed: " + r.speed);
        }
        // a team that is not there any more takes its points with it
        for (String c : COLOURS) if (!r.points.containsKey("team." + c + ".bed")) for (String what : new String[]{"bed", "spawn", "generator", "shop", "upgrades", "base"})
            drop(lines, "team." + c + "." + what);
        for (var e : r.points.entrySet()) {
            int at = drop(lines, e.getKey());
            if (at < 0) at = e.getKey().startsWith("team.") ? index(lines, "points:") + 1 : lines.size();
            List<String> block = new ArrayList<>(List.of("  " + e.getKey() + ":"));
            for (double[] p : e.getValue()) block.add("    - {x: " + number(p[0]) + ", y: " + number(p[1]) + ", z: " + number(p[2])
                    + (p.length > 3 && p[3] != 0 ? ", yaw: " + number(p[3]) : "") + "}");
            lines.addAll(at, block);
        }
        Files.writeString(file, String.join("\n", lines) + "\n");
    }

    static int index(List<String> lines, String start) {
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).startsWith(start)) return i;
        throw new IllegalStateException("no " + start);
    }

    /** Takes a point out; where it was, or -1. */
    static int drop(List<String> lines, String key) {
        int at = lines.indexOf("  " + key + ":");
        if (at < 0) return -1;
        lines.remove(at);
        while (at < lines.size() && (lines.get(at).startsWith("   ") || lines.get(at).startsWith("  - "))) lines.remove(at);
        return at;
    }

    /** A map file from nothing but the blocks of the world, by the rules of /lattice import. */
    static void fresh(Path repo, String family, String name) throws Exception {
        Path world = SlimeWorldBuilder.slimeFile(repo.resolve("slime_worlds"), family, name);
        net.h2020.minestom.MapImporter.Result r = net.h2020.minestom.MapImporter.derive(SlimeReader.read(world), Map.of(), name, family);
        double[] min = {1e9, 1e9}, max = {-1e9, -1e9};
        for (List<double[]> l : r.points.values()) for (double[] p : l) for (int i = 0; i < 2; i++) {
            min[i] = Math.min(min[i], Math.floor(p[i * 2]));
            max[i] = Math.max(max[i], Math.ceil(p[i * 2]));
        }
        double highest = r.points.values().stream().flatMap(List::stream).mapToDouble(p -> p[1]).max().orElse(0);
        List<String> lines = new ArrayList<>(List.of("# Points measured in the world of the map.", "name: \"" + name + "\"", "family: " + family,
                "teams: [" + r.teams + (family.equals("SKYWARS") && r.teams == 12 ? ", 8" : "") + "]", "build-limit: " + (family.equals("SKYWARS") ? (int) highest + 15 : r.buildCeiling)));
        if (r.buildFloor >= 0) lines.add("build-floor: " + r.buildFloor);
        lines.addAll(List.of("bounds:", "  min: {x: " + number(min[0] - 15) + ", y: 0, z: " + number(min[1] - 15) + "}",
                "  max: {x: " + number(max[0] + 15) + ", y: 255, z: " + number(max[1] + 15) + "}", "points:"));
        Path folder = repo.resolve("maps").resolve(family.toLowerCase(Locale.ROOT)).resolve(name);
        Files.writeString(folder.resolve("map.yml"), String.join("\n", lines) + "\n");
        Result all = new Result();
        r.points.forEach((k, v) -> { if (!v.isEmpty()) all.points.put(k, v); });
        List<String> keys = new ArrayList<>(all.points.keySet());
        java.util.Collections.reverse(keys); // save() puts each team point in front
        Result ordered = new Result();
        for (String k : keys) if (k.startsWith("team.")) ordered.points.put(k, all.points.get(k));
        for (String k : all.points.keySet()) if (!k.startsWith("team.")) ordered.points.put(k, all.points.get(k));
        save(folder.resolve("map.yml"), ordered);
        System.out.println("from the world: " + family + " " + name + ", " + r.teams + " teams, " + all.points.size() + " points");
    }

    /**
     * The room players wait in, for a map no file covers. The import rules put the point over the roof of the room that is in
     * the world; the measured maps have its floor 22 blocks further down.
     */
    static boolean room(MapInfo map, World w, Path file, boolean write) throws Exception {
        double[] p = map.point("waiting.lobby");
        if (p == null || !Double.isNaN(w.ground(p[0], p[1], p[2])) || w.ground(p[0], p[1] - 22, p[2]) != p[1] - 22 || !w.room(p[0], p[1] - 22, p[2])) return false;
        if (write) {
            Result r = new Result();
            for (String c : COLOURS) if (map.point("team." + c + ".bed") != null) r.points.put("team." + c + ".bed", map.pointsOf("team." + c + ".bed"));
            r.points.put("waiting.lobby", List.of(new double[]{p[0], p[1] - 22, p[2]}));
            save(file, r);
        }
        return true;
    }
}
