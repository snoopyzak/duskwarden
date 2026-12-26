package io.github.snoopyzak.duskwarden;

import static org.junit.Assert.*;
import java.time.*;
import java.util.*;
import org.junit.Test;

public class NextAlarmTest {
    private static final ZoneId Z = ZoneId.of("Africa/Casablanca");
    private static final Set<Integer> DAILY = Set.of(0, 1, 2, 3, 4, 5, 6);
    private static long ms(String t) { return LocalDateTime.parse(t).atZone(Z).toInstant().toEpochMilli(); }
    private static NextAlarm next(String now, String start, String time, int lead, Set<Integer> days, String... off) {
        return NextAlarm.after(ms(now), Z, start, time, lead, days, false, Set.of(off));
    }

    @Test public void oneOff() {
        assertEquals(ms("2026-12-24T18:00"), next("2026-12-24T12:00", "2026-12-24", "18:00", 0, Set.of()).at);
        assertNull(next("2026-12-24T18:00", "2026-12-24", "18:00", 0, Set.of()));
        assertNull(next("2026-12-24T12:00", "2026-12-24", "18:00", 0, Set.of(), "2026-12-24"));
    }
    @Test public void dailyMovesToTomorrowOnceRungOrDone() {
        assertEquals("2026-12-25", next("2026-12-24T18:00", "2026-12-01", "18:00", 0, DAILY).date);
        assertEquals("2026-12-25", next("2026-12-24T12:00", "2026-12-01", "18:00", 0, DAILY, "2026-12-24").date);
    }
    @Test public void weekdayAndFutureStart() {
        assertEquals("2026-12-27", next("2026-12-24T12:00", "2026-12-01", "09:00", 0, Set.of(0)).date); // Sunday
        assertEquals("2027-03-01", next("2026-12-24T12:00", "2027-03-01", "09:00", 0, DAILY).date);
    }
    @Test public void monthlyOnThe31stUsesTheLastDay() {
        NextAlarm n = NextAlarm.after(ms("2027-02-01T12:00"), Z, "2026-12-31", "09:00", 0, Set.of(), true, Set.of());
        assertEquals("2027-02-28", n.date);
    }
    @Test public void versions() {
        assertTrue(Versions.newer("1.10.0", "1.9.9"));
        assertFalse(Versions.newer("1.1.0", "1.1.0"));
        assertFalse(Versions.newer("garbage", "1.1.0"));
    }
    @Test public void leadCrossesMidnight() {
        NextAlarm n = next("2026-12-24T23:00", "2026-12-01", "00:15", 30, DAILY);
        assertEquals(ms("2026-12-24T23:45"), n.at);
        assertEquals("2026-12-25", n.date);
    }
}
