package com.ife.simulator.domain;

import java.time.Instant;

public record TimelineEvent(String timestamp, String phase, String detail) {

    public static TimelineEvent now(String phase, String detail) {
        return new TimelineEvent(Instant.now().toString(), phase, detail);
    }
}
