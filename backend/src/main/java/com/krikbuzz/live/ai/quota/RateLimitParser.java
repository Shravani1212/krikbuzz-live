package com.krikbuzz.live.ai.quota;

import java.net.http.HttpHeaders;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses Groq/OpenAI rate-limit headers and HTTP 429 error bodies (RPD vs RPM + "try again in ...").
 */
public final class RateLimitParser {

    static final long RPD_BUFFER_MS = 5_000L;
    static final long RPM_MIN_COOLDOWN_MS = 10_000L;
    static final long DEFAULT_RPM_COOLDOWN_MS = 60_000L;
    static final long DEFAULT_RPD_COOLDOWN_MS = 3_600_000L;

    private static final Pattern TRY_AGAIN_PATTERN =
            Pattern.compile("try\\s+again\\s+in\\s+([0-9]+(?:\\.[0-9]+)?(?:d|h|m|ms|s)(?:\\s*[0-9]+(?:\\.[0-9]+)?(?:d|h|m|ms|s))*)",
                    Pattern.CASE_INSENSITIVE);
    private static final Pattern DURATION_PART_PATTERN =
            Pattern.compile("([0-9]+(?:\\.[0-9]+)?)(ms|d|h|m|s)", Pattern.CASE_INSENSITIVE);

    private RateLimitParser() {}

    /**
     * Identifies which limit was violated from a 429 error message/body:
     * RPD, RPM, TPD, TPM, or RATE_LIMIT.
     */
    public static String parseLimitType(String body) {
        if (body == null || body.isBlank()) {
            return "RATE_LIMIT";
        }
        String lower = body.toLowerCase(Locale.ROOT);
        if (lower.contains("requests per day") || lower.contains("(rpd)") || lower.contains(" rpd")) {
            return "RPD";
        }
        if (lower.contains("requests per minute") || lower.contains("(rpm)") || lower.contains(" rpm")) {
            return "RPM";
        }
        if (lower.contains("tokens per day") || lower.contains("(tpd)") || lower.contains(" tpd")) {
            return "TPD";
        }
        if (lower.contains("tokens per minute") || lower.contains("(tpm)") || lower.contains(" tpm")) {
            return "TPM";
        }
        return "RATE_LIMIT";
    }

    /**
     * Extracts the "try again in XmYs" text if present in a 429 error body.
     */
    public static Optional<String> extractTryAgainText(String body) {
        if (body == null || body.isBlank()) {
            return Optional.empty();
        }
        Matcher m = TRY_AGAIN_PATTERN.matcher(body);
        if (m.find()) {
            return Optional.of(m.group(1).trim());
        }
        return Optional.empty();
    }

    /**
     * Parses a duration string like "14m24s", "2h3m10.5s", "450ms", "1d2h" into milliseconds.
     */
    public static OptionalLong parseDurationMs(String raw) {
        if (raw == null || raw.isBlank()) {
            return OptionalLong.empty();
        }
        String s = raw.trim().replaceAll("\\s+", "");
        Matcher m = DURATION_PART_PATTERN.matcher(s);
        double totalMs = 0.0;
        int matchedChars = 0;
        while (m.find()) {
            double val = Double.parseDouble(m.group(1));
            String unit = m.group(2).toLowerCase(Locale.ROOT);
            totalMs += switch (unit) {
                case "d" -> val * 86_400_000.0;
                case "h" -> val * 3_600_000.0;
                case "m" -> val * 60_000.0;
                case "s" -> val * 1_000.0;
                case "ms" -> val;
                default -> 0.0;
            };
            matchedChars += m.group(0).length();
        }
        if (matchedChars == 0 || totalMs < 0) {
            return OptionalLong.empty();
        }
        return OptionalLong.of((long) Math.ceil(totalMs));
    }

    /**
     * Computes cooldown duration in milliseconds from a 429 body and limit type:
     * - RPD: parsed "try again in ..." + 5 s (or header reset + 5 s, or 1 h default).
     * - RPM: parsed "try again in ..." with minimum 10 s (or 60 s default).
     */
    public static long computeCooldownMs(String body, String limitType, long headerResetDelayMs) {
        Optional<String> tryAgainText = extractTryAgainText(body);
        OptionalLong parsed = tryAgainText.isPresent()
                ? parseDurationMs(tryAgainText.get())
                : OptionalLong.empty();

        if ("RPD".equals(limitType)) {
            if (parsed.isPresent()) {
                return parsed.getAsLong() + RPD_BUFFER_MS;
            }
            if (headerResetDelayMs > 0) {
                return headerResetDelayMs + RPD_BUFFER_MS;
            }
            return DEFAULT_RPD_COOLDOWN_MS;
        }
        if (parsed.isPresent()) {
            return Math.max(RPM_MIN_COOLDOWN_MS, parsed.getAsLong());
        }
        return DEFAULT_RPM_COOLDOWN_MS;
    }

    public static OptionalInt parseHeaderInt(HttpHeaders headers, String headerName) {
        if (headers == null || headerName == null) {
            return OptionalInt.empty();
        }
        Optional<String> val = headers.firstValue(headerName);
        if (val.isEmpty() || val.get().isBlank()) {
            return OptionalInt.empty();
        }
        try {
            return OptionalInt.of(Integer.parseInt(val.get().trim()));
        } catch (NumberFormatException ex) {
            return OptionalInt.empty();
        }
    }

    /**
     * Parses x-ratelimit-reset-requests (duration string like "14m24s" or numeric seconds)
     * into a relative delay in milliseconds.
     */
    public static OptionalLong parseResetDelayMs(HttpHeaders headers, String headerName) {
        if (headers == null || headerName == null) {
            return OptionalLong.empty();
        }
        Optional<String> val = headers.firstValue(headerName);
        if (val.isEmpty() || val.get().isBlank()) {
            return OptionalLong.empty();
        }
        String raw = val.get().trim();
        OptionalLong duration = parseDurationMs(raw);
        if (duration.isPresent()) {
            return duration;
        }
        try {
            double seconds = Double.parseDouble(raw);
            if (seconds >= 0) {
                return OptionalLong.of((long) Math.ceil(seconds * 1_000.0));
            }
        } catch (NumberFormatException ignored) {
            // Unrecognized header format
        }
        return OptionalLong.empty();
    }
}
