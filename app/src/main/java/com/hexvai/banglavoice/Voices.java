package com.hexvai.banglavoice;

import java.util.Arrays;
import java.util.List;

/** Gemini prebuilt voice names and default casting. */
final class Voices {

    static final String[] ROLES = {"Female", "Male", "Narrator"};

    private static final String[] FEMALE = {
            "Kore", "Leda", "Aoede", "Sulafat", "Zephyr", "Autonoe", "Callirrhoe",
            "Despina", "Erinome", "Laomedeia", "Achernar", "Gacrux", "Pulcherrima",
            "Vindemiatrix"};
    private static final String[] MALE = {
            "Puck", "Fenrir", "Orus", "Algenib", "Charon", "Enceladus", "Iapetus",
            "Umbriel", "Algieba", "Rasalgethi", "Alnilam", "Schedar", "Achird",
            "Zubenelgenubi", "Sadachbia", "Sadaltager"};

    private Voices() {
    }

    static String[] all() {
        String[] all = Arrays.copyOf(FEMALE, FEMALE.length + MALE.length);
        System.arraycopy(MALE, 0, all, FEMALE.length, MALE.length);
        return all;
    }

    static String gender(String voice) {
        return Arrays.asList(FEMALE).contains(voice) ? "female" : "male";
    }

    static String guessRole(String speaker) {
        List<String> words = Arrays.asList(speaker.toLowerCase().split("\\s+"));
        for (String word : new String[] {"স্ত্রী", "বউ", "মা", "মেয়ে", "আপু", "দিদি", "দাদি",
                "wife", "mother", "girl"}) {
            if (words.contains(word)) {
                return "Female";
            }
        }
        for (String word : new String[] {"স্বামী", "বাবা", "ছেলে", "ভাই", "দাদা", "দাদু",
                "husband", "father", "boy"}) {
            if (words.contains(word)) {
                return "Male";
            }
        }
        return "Narrator";
    }

    /** First voice for the role that nobody else uses. */
    static String suggest(String role, java.util.Collection<String> taken) {
        String[] pool = role.equals("Female") ? FEMALE
                : role.equals("Male") ? MALE
                : new String[] {"Charon", "Gacrux", "Rasalgethi", "Sadaltager"};
        for (String voice : pool) {
            if (!taken.contains(voice)) {
                return voice;
            }
        }
        return pool[0];
    }
}
