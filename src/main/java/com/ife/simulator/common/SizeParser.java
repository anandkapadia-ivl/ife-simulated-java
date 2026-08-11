package com.ife.simulator.common;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses human-entered artifact sizes ("500MB", "1.5GB", "768MiB") into exact byte counts.
 * Supports decimal (KB/MB/GB, base 1000) and binary (KiB/MiB/GiB, base 1024) units.
 */
public final class SizeParser {

    private static final Pattern SIZE_PATTERN =
            Pattern.compile("^\\s*([0-9]+(?:\\.[0-9]+)?)\\s*([A-Za-z]+)\\s*$");

    private SizeParser() {
    }

    public static long parseToBytes(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new IllegalArgumentException("INVALID_SIZE: size value must not be blank");
        }
        Matcher matcher = SIZE_PATTERN.matcher(rawValue);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("INVALID_SIZE: unparseable size value '" + rawValue + "'");
        }
        double numeric = Double.parseDouble(matcher.group(1));
        if (numeric <= 0 || Double.isNaN(numeric) || Double.isInfinite(numeric)) {
            throw new IllegalArgumentException("INVALID_SIZE: size value must be a positive finite number, got '" + rawValue + "'");
        }
        String unit = matcher.group(2).toUpperCase();
        long multiplier = switch (unit) {
            case "B" -> 1L;
            case "KB" -> 1_000L;
            case "MB" -> 1_000_000L;
            case "GB" -> 1_000_000_000L;
            case "KIB" -> 1_024L;
            case "MIB" -> 1_024L * 1_024L;
            case "GIB" -> 1_024L * 1_024L * 1_024L;
            default -> throw new IllegalArgumentException("INVALID_SIZE: unsupported unit '" + matcher.group(2) + "' in '" + rawValue + "'");
        };
        double bytes = numeric * multiplier;
        if (bytes > Long.MAX_VALUE) {
            throw new IllegalArgumentException("INVALID_SIZE: size value overflows a 64-bit byte count: '" + rawValue + "'");
        }
        return Math.round(bytes);
    }

    public static String toHumanReadable(long bytes) {
        if (bytes >= 1_000_000_000L) {
            return String.format("%.2fGB", bytes / 1_000_000_000.0);
        }
        if (bytes >= 1_000_000L) {
            return String.format("%.2fMB", bytes / 1_000_000.0);
        }
        if (bytes >= 1_000L) {
            return String.format("%.2fKB", bytes / 1_000.0);
        }
        return bytes + "B";
    }
}
