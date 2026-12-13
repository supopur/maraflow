package cz.maramat.model;

/**
 * One line of a protected project's history: what happened, when, by which OS user on which
 * workstation. The history travels inside the encrypted project, so students cannot edit it.
 */
public record AuditEntry(long timeMillis, String event, String user, String machine) {

    /** A single-line form with no '|' inside fields, for storing in the project properties. */
    public String encode() {
        return timeMillis + "|" + clean(event) + "|" + clean(user) + "|" + clean(machine);
    }

    public static AuditEntry decode(String s) {
        String[] f = s.split("\\|", -1);
        if (f.length < 4) return null;
        try {
            return new AuditEntry(Long.parseLong(f[0]), f[1], f[2], f[3]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('|', '/').replace('\n', ' ').replace('\r', ' ');
    }
}
