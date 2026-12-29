package dev.cerdavia.sableserverguard.diagnostics;

import java.util.StringJoiner;
import java.util.concurrent.atomic.LongAdder;

public enum AviationCounters {
    MAGNET_SKIPS, ENGINE_SKIPS, LASER_CLAMPS, ROPE_READS_BLOCKED, NEIGHBOURS_PRUNED,
    TICKET_WAITS, BLOCKED_TICKETS, SOFT_BRAKES;

    private final LongAdder count = new LongAdder();

    public void record() { count.increment(); }
    public long total() { return count.sum(); }

    static void resetAll() {
        for (var counter : values()) counter.count.reset();
    }

    public static String status() {
        var line = new StringJoiner(", ", "[Aviation] ", "");
        for (var counter : values()) line.add(counter.name() + "=" + counter.total());
        return line.toString();
    }
}
