package io.github.snoopyzak.duskwarden;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Set;

/** Works out when a task should ring next. Plain Java, so it can be unit tested. */
final class NextAlarm {
    final long at;
    final String date;

    private NextAlarm(long at, String date) { this.at = at; this.date = date; }

    /** @param days weekdays it repeats on, 0 = Sunday; empty for a one-off task. */
    static NextAlarm after(long now, ZoneId zone, String start, String time, int lead, Set<Integer> days, Set<String> off) {
        LocalDate first = LocalDate.parse(start);
        LocalTime clock = LocalTime.parse(time);
        LocalDate today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        LocalDate day = days.isEmpty() || first.isAfter(today) ? first : today;
        int tries = days.isEmpty() ? 1 : 400;
        for (int i = 0; i < tries; i++, day = day.plusDays(1)) {
            if (off.contains(day.toString())) continue;
            if (!days.isEmpty() && !days.contains(day.getDayOfWeek().getValue() % 7)) continue;
            long at = day.atTime(clock).minusMinutes(lead).atZone(zone).toInstant().toEpochMilli();
            if (at > now) return new NextAlarm(at, day.toString());
        }
        return null;
    }
}
