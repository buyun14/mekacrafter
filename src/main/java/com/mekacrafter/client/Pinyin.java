package com.mekacrafter.client;

import com.ibm.icu.text.Transliterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class Pinyin {
    private record Keys(String full, String initials) {}
    private static final Map<String, Keys> CACHE = new LinkedHashMap<>(512, .75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String, Keys> entry) { return size() > 32768; }
    };
    private static class Chinese {
        static final Transliterator LATIN = Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower");
    }

    public static synchronized void clear() { CACHE.clear(); }

    public static synchronized boolean matches(String name, String query) {
        if (query.isBlank()) return true;
        Keys keys = CACHE.computeIfAbsent(name, Pinyin::index);
        String key = query.toLowerCase(Locale.ROOT).replace(" ", "");
        return keys.full.contains(key) || keys.initials.contains(key);
    }

    private static Keys index(String name) {
        String text = name.toLowerCase(Locale.ROOT).replace("重型", " zhong xing ")
            .replace("重力", " zhong li ").replace("重复", " chong fu ").replace("长剑", " chang jian ");
        if (text.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN)) {
            text = Chinese.LATIN.transliterate(text);
        }
        StringBuilder full = new StringBuilder(), initials = new StringBuilder();
        for (String word : text.split("[^a-z0-9]+")) {
            if (!word.isEmpty()) {
                full.append(word);
                initials.append(word.charAt(0));
            }
        }
        return new Keys(full.toString(), initials.toString());
    }
}
