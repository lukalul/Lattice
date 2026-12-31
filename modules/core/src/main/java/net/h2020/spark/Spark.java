package net.h2020.spark;

import me.lucko.spark.common.SparkPlatform;
import me.lucko.spark.common.SparkPlugin;
import me.lucko.spark.common.command.sender.AbstractCommandSender;
import me.lucko.spark.common.monitor.ping.PlayerPingProvider;
import me.lucko.spark.common.platform.PlatformInfo;
import me.lucko.spark.common.tick.AbstractTickHook;
import me.lucko.spark.common.tick.AbstractTickReporter;
import me.lucko.spark.common.tick.TickHook;
import me.lucko.spark.common.tick.TickReporter;
import net.h2020.minestom.ManagementCommands;
import net.kyori.adventure.text.Component;
import net.minestom.server.MinecraftServer;
import net.minestom.server.command.CommandSender;
import net.minestom.server.command.builder.Command;
import net.minestom.server.command.builder.arguments.ArgumentStringArray;
import net.minestom.server.command.builder.arguments.ArgumentType;
import net.minestom.server.command.builder.suggestion.SuggestionEntry;
import net.minestom.server.entity.Player;
import net.minestom.server.event.EventListener;
import net.minestom.server.event.server.ServerTickMonitorEvent;
import net.minestom.server.timer.Task;
import net.minestom.server.timer.TaskSchedule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.stream.Stream;

/** The spark profiler on this server: what its library wants to know, and the command that leads to it. */
public final class Spark implements SparkPlugin {

    private static final Logger LOG = LoggerFactory.getLogger("spark");
    private static volatile Spark running;

    private final Path folder;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final Command command = new Command("spark");
    private SparkPlatform platform;

    private Spark(Path folder) { this.folder = folder; }

    public static synchronized void enable(Path folder) throws IOException {
        if (running != null) throw new IllegalStateException("spark runs already");
        Files.createDirectories(folder);
        Spark spark = new Spark(folder);
        spark.platform = new SparkPlatform(spark);
        spark.platform.enable();
        spark.listen();
        running = spark;
    }

    public static synchronized void disable() {
        if (running == null) return;
        MinecraftServer.getCommandManager().unregister(running.command);
        running.platform.disable();
        running.workers.shutdownNow();
        running = null;
    }

    public static boolean isEnabled() { return running != null; }

    public static SparkPlatform platform() {
        Spark spark = running;
        if (spark == null) throw new IllegalStateException("spark does not run");
        return spark.platform;
    }

    // ---------------------------------------------------------------- the command

    private void listen() {
        ArgumentStringArray words = ArgumentType.StringArray("words");
        words.setSuggestionCallback((sender, context, suggestion) -> {
            // the input so far, "/spark" first; an empty last word asks for everything that can follow
            String input = context.getInput();
            int space = input.indexOf(' ');
            String[] typed = space < 0 ? new String[0] : input.substring(space + 1).split(" ", -1);
            platform.tabCompleteCommand(new Sender(sender), typed).forEach(word -> suggestion.addEntry(new SuggestionEntry(word)));
        });
        command.setDefaultExecutor((sender, context) -> run(sender));
        command.addSyntax((sender, context) -> run(sender, context.get(words)), words);
        MinecraftServer.getCommandManager().register(command);
    }

    private void run(CommandSender sender, String... words) {
        platform.executeCommand(new Sender(sender), words).exceptionally(failure -> {
            LOG.error("/spark {}", String.join(" ", words), failure);
            sender.sendMessage("\u00a7cspark could not do this. The console says why.");
            return null;
        });
    }

    /** Somebody spark answers. The console may do everything, players when they are operators. */
    private static final class Sender extends AbstractCommandSender<CommandSender> {
        Sender(CommandSender who) { super(who); }

        @Override public String getName() { return delegate instanceof Player p ? p.getUsername() : "Console"; }
        @Override public UUID getUniqueId() { return delegate instanceof Player p ? p.getUuid() : null; }
        @Override public void sendMessage(Component line) { delegate.sendMessage(line); }
        @Override public boolean hasPermission(String node) { return !(delegate instanceof Player) || ManagementCommands.isOperator(delegate); }
    }

    // ---------------------------------------------------------------- what spark asks for

    @Override public String getVersion() { return "Lattice"; }
    @Override public Path getPluginDirectory() { return folder; }
    @Override public String getCommandName() { return "spark"; }
    @Override public void executeAsync(Runnable work) { workers.execute(work); }
    @Override public void executeSync(Runnable work) { MinecraftServer.getSchedulerManager().scheduleNextTick(work); }

    @Override
    public Stream<Sender> getCommandSenders() {
        Stream<CommandSender> players = MinecraftServer.getConnectionManager().getOnlinePlayers().stream().map(p -> p);
        return Stream.concat(Stream.of(MinecraftServer.getCommandManager().getConsoleSender()), players).map(Sender::new);
    }

    @Override public void log(Level level, String line) { log(level, line, null); }

    @Override
    public void log(Level level, String line, Throwable why) {
        if (level.intValue() >= Level.SEVERE.intValue()) LOG.error(line, why);
        else if (level.intValue() >= Level.WARNING.intValue()) LOG.warn(line, why);
        else LOG.info(line, why);
    }

    @Override
    public PlatformInfo getPlatformInfo() {
        return new PlatformInfo() {
            @Override public Type getType() { return Type.SERVER; }
            @Override public String getName() { return "Minestom"; }
            @Override public String getBrand() { return MinecraftServer.getBrandName(); }
            @Override public String getVersion() { return MinecraftServer.VERSION_NAME; }
            @Override public String getMinecraftVersion() { return MinecraftServer.VERSION_NAME; }
        };
    }

    @Override
    public PlayerPingProvider createPlayerPingProvider() {
        return () -> {
            Map<String, Integer> pings = new HashMap<>();
            for (Player p : MinecraftServer.getConnectionManager().getOnlinePlayers()) pings.put(p.getUsername(), p.getLatency());
            return pings;
        };
    }

    /** Called once a tick. */
    @Override
    public TickHook createTickHook() {
        return new AbstractTickHook() {
            private Task task;

            @Override public void start() {
                task = MinecraftServer.getSchedulerManager().buildTask(this::onTick).repeat(TaskSchedule.tick(1)).schedule();
            }

            @Override public void close() { if (task != null) task.cancel(); }
        };
    }

    /** Told after each tick how many milliseconds it took. */
    @Override
    public TickReporter createTickReporter() {
        return new AbstractTickReporter() {
            private final EventListener<ServerTickMonitorEvent> ticks =
                    EventListener.of(ServerTickMonitorEvent.class, e -> onTick(e.getTickMonitor().getTickTime()));

            @Override public void start() { MinecraftServer.getGlobalEventHandler().addListener(ticks); }
            @Override public void close() { MinecraftServer.getGlobalEventHandler().removeListener(ticks); }
        };
    }
}
