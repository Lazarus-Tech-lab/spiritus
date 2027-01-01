package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** #697: каталог заметок «Что нового» — classpath {@code release-notes/<версия>.md}; версии сравниваются по числам. */
@Component
public class ReleaseNotesCatalog {
    private static final Logger log = LoggerFactory.getLogger(ReleaseNotesCatalog.class);
    public static final Pattern VERSION = Pattern.compile("^\\d+(\\.\\d+){0,3}$");
    public static final Comparator<String> ORDER = ReleaseNotesCatalog::compare;

    private final TreeMap<String, String> notes = new TreeMap<>(ORDER);

    /** Для тестов: готовый набор заметок. */
    ReleaseNotesCatalog(java.util.Map<String, String> fixed) { notes.putAll(fixed); }

    @org.springframework.beans.factory.annotation.Autowired
    public ReleaseNotesCatalog() {
        try {
            for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath*:release-notes/*.md")) {
                String name = r.getFilename();
                if (name == null) continue;
                String version = name.substring(0, name.length() - 3);
                if (!VERSION.matcher(version).matches()) continue;
                String text = new String(r.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
                if (!text.isEmpty()) notes.put(version, text);
            }
        } catch (Exception e) {
            log.warn("не удалось прочитать release-notes: {}", e.toString());
        }
    }

    /** Версии по возрастанию. */
    public List<String> versions() { return new ArrayList<>(notes.keySet()); }

    public Optional<String> text(String version) { return Optional.ofNullable(notes.get(version)); }

    public Optional<String> latest() { return notes.isEmpty() ? Optional.empty() : Optional.of(notes.lastKey()); }

    /** Числовое сравнение по компонентам: 1.9 &lt; 1.10, 1.2 == 1.2.0. */
    public static int compare(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long p = i < x.length ? Long.parseLong(x[i]) : 0, q = i < y.length ? Long.parseLong(y[i]) : 0;
            if (p != q) return Long.compare(p, q);
        }
        return 0;
    }
}
