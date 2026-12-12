package cz.maramat.model.xref;

import cz.maramat.model.Project;
import cz.maramat.model.xref.ProjectText.Field;
import cz.maramat.model.xref.ProjectText.Kind;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Project-wide find and replace over {@link ProjectText} fields. */
public final class ProjectSearch {

    /** What to look for and where; {@code pageIndex} -1 searches the whole project. */
    public record Query(String text, boolean matchCase, boolean wholeWord, boolean regex, Set<Kind> kinds, int pageIndex) {
    }

    /** One match: {@code start} and {@code end} index into the field's text; {@code line} is 1-based. */
    public record Hit(Field field, int start, int end, int line, String lineText, int lineStart) {
        public String matched() {
            return field.get().substring(Math.min(start, field.get().length()), Math.min(end, field.get().length()));
        }
    }

    private ProjectSearch() {
    }

    /** Throws {@link java.util.regex.PatternSyntaxException} for a bad regular expression. */
    public static Pattern compile(Query q) {
        String body = q.regex() ? q.text() : Pattern.quote(q.text());
        if (q.wholeWord()) body = "(?<![A-Za-z0-9_])" + body + "(?![A-Za-z0-9_])";
        int flags = q.matchCase() ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        return Pattern.compile(body, flags);
    }

    public static List<Hit> find(Project project, Query q) {
        List<Hit> hits = new ArrayList<>();
        if (q.text() == null || q.text().isEmpty()) return hits;
        Pattern p = compile(q);
        for (Field f : ProjectText.fields(project)) {
            if (!q.kinds().contains(f.kind())) continue;
            if (q.pageIndex() >= 0 && f.pageIndex() != q.pageIndex()) continue;
            String v = f.get();
            Matcher m = p.matcher(v);
            while (m.find()) {
                if (m.end() == m.start()) {
                    if (m.end() >= v.length()) break;
                    continue;
                }
                int ls = v.lastIndexOf('\n', m.start() - 1) + 1;
                int le = v.indexOf('\n', m.start());
                if (le < 0) le = v.length();
                int line = f.kind() == Kind.CODE ? countLines(v, m.start()) : 0;
                hits.add(new Hit(f, m.start(), m.end(), line, v.substring(ls, le), ls));
            }
        }
        return hits;
    }

    private static int countLines(String v, int upTo) {
        int n = 1;
        for (int i = 0; i < upTo; i++) if (v.charAt(i) == '\n') n++;
        return n;
    }

    /**
     * Replaces the given hits, which must come from a search with the same query. Read-only fields
     * are skipped. Returns the page indexes that changed, -1 for project-level fields.
     */
    public static Set<Integer> replace(List<Hit> hits, Query q, String replacement) {
        Pattern p = compile(q);
        Map<Field, List<Hit>> byField = new LinkedHashMap<>();
        for (Hit h : hits) if (h.field().editable()) byField.computeIfAbsent(h.field(), k -> new ArrayList<>()).add(h);
        Set<Integer> changed = new java.util.TreeSet<>();
        for (Map.Entry<Field, List<Hit>> e : byField.entrySet()) {
            Field f = e.getKey();
            String v = f.get();
            List<Hit> hs = new ArrayList<>(e.getValue());
            hs.sort(Comparator.comparingInt(Hit::start).reversed());
            StringBuilder sb = new StringBuilder(v);
            for (Hit h : hs) {
                if (h.end() > sb.length()) continue;
                Matcher m = p.matcher(v);
                m.region(h.start(), v.length());
                if (!m.lookingAt() || m.end() != h.end()) continue;
                String rep = q.regex() ? expand(m, replacement) : replacement;
                sb.replace(h.start(), h.end(), rep);
            }
            String next = sb.toString();
            if (!next.equals(v)) {
                f.set(next);
                changed.add(f.pageIndex());
            }
        }
        return changed;
    }

    /** $1 style group references for regex replacement. */
    private static String expand(Matcher m, String replacement) {
        StringBuilder sb = new StringBuilder();
        Matcher single = m.pattern().matcher(m.group());
        if (single.matches()) {
            single.appendReplacement(sb, replacement);
            return sb.toString();
        }
        return replacement;
    }
}
