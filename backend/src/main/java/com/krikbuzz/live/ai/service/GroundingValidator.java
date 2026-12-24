package com.krikbuzz.live.ai.service;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates that LLM-generated commentary and Ask answers do not invent numbers or player names.
 */
public final class GroundingValidator {

    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final Pattern WORD_PATTERN = Pattern.compile("\\b[A-Z][a-z]+(?:\\s+[A-Z][a-z]+)?\\b");

    private static final Set<String> ALLOWED_COMMON_CAPITALIZED = Set.of(
            "In", "The", "A", "An", "It", "This", "That", "They", "He", "She", "No", "Not",
            "On", "At", "To", "For", "From", "With", "By", "Of", "As", "But", "And", "Or",
            "So", "Yet", "After", "Before", "Currently", "Overall", "So Far", "Total",
            "Innings", "Over", "Overs", "Ball", "Balls", "Runs", "Run", "Rate", "Score",
            "Wicket", "Wickets", "Fall", "Partnership", "Extras", "Wide", "Wides", "Four",
            "Fours", "Six", "Sixes", "Boundary", "Boundaries", "Top", "Scorer", "Taker",
            "Bowler", "Batter", "Batting", "Bowling", "Match", "Current", "Last", "Both",
            "Tied", "Only", "Zero", "One", "Two", "Three", "Five", "Yes",
            "What", "Who", "How", "There", "Here", "Between", "Against", "Each", "All",
            "India", "Australia", "Royal", "Hawks", "Storm", "Riders", "Team", "None", "Figures", "Economy", "Maiden", "Dot",
            "Caught", "Bowled", "Lbw", "Run Out", "Stumped", "Live", "Demo"
    );

    private GroundingValidator() {}

    public static Set<String> extractNumbers(String text) {
        Set<String> out = new HashSet<>();
        if (text == null || text.isBlank()) {
            return out;
        }
        Matcher m = NUMBER_PATTERN.matcher(text);
        while (m.find()) {
            out.add(normalizeNumber(m.group()));
        }
        return out;
    }

    public static boolean allNumbersAllowed(String output, Set<String> allowedNumbers) {
        Set<String> normalizedAllowed = new HashSet<>();
        for (String n : allowedNumbers) {
            normalizedAllowed.add(normalizeNumber(n));
        }
        for (String found : extractNumbers(output)) {
            if (!normalizedAllowed.contains(found)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks capitalized proper-noun phrases in output against allowed entity names (case-insensitive).
     * Sentence-initial common English/cricket words are allowed.
     */
    public static boolean allNamesAllowed(String output, Set<String> allowedNames) {
        if (output == null || output.isBlank()) {
            return true;
        }
        Set<String> allowedTokens = new HashSet<>();
        for (String name : allowedNames) {
            if (name == null || name.isBlank()) continue;
            for (String token : name.trim().split("\\s+")) {
                allowedTokens.add(token.toLowerCase(Locale.ROOT));
            }
        }

        // Split on sentence boundaries and strip punctuation so we can check capitalized tokens cleanly.
        String[] tokens = output.split("\\s+");
        for (String raw : tokens) {
            String cleaned = raw.replaceAll("^[^A-Za-z]+|[^A-Za-z]+$", "");
            if (cleaned.length() < 2) continue;
            if (!Character.isUpperCase(cleaned.charAt(0))) continue;
            // Ignore ALL-CAPS abbreviations like "XI", "LBW", "RR", "NO"
            if (cleaned.equals(cleaned.toUpperCase(Locale.ROOT))) continue;
            String lower = cleaned.toLowerCase(Locale.ROOT);
            if (allowedTokens.contains(lower)) continue;
            if (ALLOWED_COMMON_CAPITALIZED.contains(cleaned)) continue;
            return false;
        }
        return true;
    }

    public static String normalizeNumber(String raw) {
        try {
            return new BigDecimal(raw.trim()).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException ex) {
            return raw.trim();
        }
    }

    public static int wordCount(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        return text.trim().split("\\s+").length;
    }
}
