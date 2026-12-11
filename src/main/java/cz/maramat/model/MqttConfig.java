package cz.maramat.model;

import java.util.ArrayList;
import java.util.List;

/**
 * MQTT telemetry publisher settings and publish map of a PLC unit (MaraProt opcodes 0x55..0x58).
 * Topics are {@code <baseTopic>/<unitName>/<topicName>}; the broker password is never read back
 * from the PLC and never saved in the project file.
 */
public class MqttConfig {

    /** Byte limits of the firmware fields (UTF-8, excluding the terminating NUL). */
    public static final int MAX_HOST_BYTES = 47;
    public static final int MAX_CLIENT_ID_BYTES = 23;
    public static final int MAX_USER_BYTES = 31;
    public static final int MAX_PASSWORD_BYTES = 31;
    public static final int MAX_BASE_TOPIC_BYTES = 47;
    public static final int MAX_TOPIC_NAME_BYTES = 22;
    public static final int MAX_ENTRIES = 32;

    public enum Trigger {
        INTERVAL("Interval"),
        ON_CHANGE("On change"),
        BOTH("Interval + on change");

        private final String label;

        Trigger(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public static final class PublishEntry {
        private String targetRef;
        private String topicName;
        private boolean retain;
        private double deadband;
        private int decimals;

        public PublishEntry(String targetRef, String topicName, boolean retain, double deadband, int decimals) {
            setTargetRef(targetRef);
            setTopicName(topicName);
            this.retain = retain;
            setDeadband(deadband);
            setDecimals(decimals);
        }

        public PublishEntry copy() {
            return new PublishEntry(targetRef, topicName, retain, deadband, decimals);
        }

        public String getTargetRef() { return targetRef; }
        public void setTargetRef(String targetRef) {
            this.targetRef = (targetRef == null || targetRef.isBlank()) ? "DI2" : targetRef.trim();
        }

        public String getTopicName() { return topicName; }
        public void setTopicName(String topicName) {
            this.topicName = sanitizeTopic(topicName, MAX_TOPIC_NAME_BYTES);
        }

        public boolean isRetain() { return retain; }
        public void setRetain(boolean retain) { this.retain = retain; }

        public double getDeadband() { return deadband; }
        public void setDeadband(double deadband) {
            this.deadband = (Double.isFinite(deadband) && deadband > 0) ? deadband : 0.0;
        }

        public int getDecimals() { return decimals; }
        public void setDecimals(int decimals) { this.decimals = Math.clamp(decimals, 0, 6); }
    }

    /** Live publisher state as reported by MQTT_CONFIG_GET. */
    public record Status(int state, int lastError, long publishCount) {
        public String describe() {
            String s = switch (state) {
                case 0 -> "Disabled";
                case 1 -> "No network (Ethernet down or unit in USB mode)";
                case 2 -> "Resolving broker host";
                case 3 -> "Connecting";
                case 4 -> "Connected";
                case 5 -> "Retrying after error";
                default -> "Unknown (" + state + ")";
            };
            if (state != 4 && lastError != 0) {
                s += " - " + describeError(lastError);
            }
            return s + ", " + publishCount + " messages sent since boot";
        }

        private static String describeError(int err) {
            return switch (err) {
                case 1 -> "broker refused: protocol version";
                case 2 -> "broker refused: client ID";
                case 3 -> "broker unavailable";
                case 4 -> "broker refused: bad username or password";
                case 5 -> "broker refused: not authorized";
                case -3 -> "timeout";
                case -6 -> "host name not found";
                case -15 -> "connection closed";
                default -> "lwIP error " + err;
            };
        }
    }

    private boolean enabled = false;
    private String brokerHost = "";
    private int brokerPort = 1883;
    private String clientId = "";
    private String username = "";
    /** null = keep the password stored in the PLC; "" = clear it. */
    private String password = null;
    private boolean passwordStoredOnUnit = false;
    private String baseTopic = "plc";
    private Trigger trigger = Trigger.BOTH;
    private int intervalMs = 5000;
    private int minGapMs = 200;
    private int keepAliveSec = 60;
    private Status lastStatus = null;
    private final List<PublishEntry> publishMap = new ArrayList<>();

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getBrokerHost() { return brokerHost; }
    public void setBrokerHost(String brokerHost) {
        this.brokerHost = truncateUtf8(brokerHost == null ? "" : brokerHost.trim(), MAX_HOST_BYTES);
    }

    public int getBrokerPort() { return brokerPort; }
    public void setBrokerPort(int brokerPort) {
        this.brokerPort = (brokerPort >= 1 && brokerPort <= 65535) ? brokerPort : 1883;
    }

    public String getClientId() { return clientId; }
    public void setClientId(String clientId) { this.clientId = sanitizeTopic(clientId, MAX_CLIENT_ID_BYTES); }

    public String getUsername() { return username; }
    public void setUsername(String username) {
        this.username = truncateUtf8(username == null ? "" : username.trim(), MAX_USER_BYTES);
    }

    public String getPassword() { return password; }
    public void setPassword(String password) {
        this.password = password == null ? null : truncateUtf8(password, MAX_PASSWORD_BYTES);
    }

    public boolean isPasswordStoredOnUnit() { return passwordStoredOnUnit; }
    public void setPasswordStoredOnUnit(boolean stored) { this.passwordStoredOnUnit = stored; }

    public String getBaseTopic() { return baseTopic; }
    public void setBaseTopic(String baseTopic) { this.baseTopic = sanitizeTopic(baseTopic, MAX_BASE_TOPIC_BYTES); }

    public Trigger getTrigger() { return trigger; }
    public void setTrigger(Trigger trigger) { this.trigger = trigger == null ? Trigger.BOTH : trigger; }

    public int getIntervalMs() { return intervalMs; }
    public void setIntervalMs(int intervalMs) { this.intervalMs = Math.clamp(intervalMs, 100, 86_400_000); }

    public int getMinGapMs() { return minGapMs; }
    public void setMinGapMs(int minGapMs) { this.minGapMs = Math.clamp(minGapMs, 0, 65535); }

    public int getKeepAliveSec() { return keepAliveSec; }
    public void setKeepAliveSec(int keepAliveSec) { this.keepAliveSec = Math.clamp(keepAliveSec, 0, 65535); }

    public Status getLastStatus() { return lastStatus; }
    public void setLastStatus(Status lastStatus) { this.lastStatus = lastStatus; }

    public List<PublishEntry> getPublishMap() { return publishMap; }

    /** Full topic as the PLC builds it, for previews. */
    public String topicFor(String unitName, PublishEntry e) {
        String base = baseTopic.replaceAll("/+$", "");
        String unit = (unitName == null || unitName.isBlank()) ? "plc" : truncateUtf8(unitName.trim(), 15);
        String prefix = base.isEmpty() ? unit : base + "/" + unit;
        String name = e.getTopicName().isEmpty() ? defaultName(e.getTargetRef()) : e.getTopicName();
        return prefix + "/" + name;
    }

    private static String defaultName(String ref) {
        String u = ref.toUpperCase();
        if (u.startsWith("BOOL:")) return "b" + u.substring(5);
        if (u.startsWith("INT:")) return "i" + u.substring(4);
        if (u.startsWith("FLOAT:")) return "f" + u.substring(6);
        if (u.matches("(DI|DO|AI|AO)\\d+")) return u.toLowerCase();
        return "<slot>";
    }

    /** Removes MQTT wildcards and control characters, then trims to the firmware byte limit. */
    public static String sanitizeTopic(String s, int maxBytes) {
        if (s == null) return "";
        String clean = s.trim().replaceAll("[+#\\p{Cntrl}]", "_");
        return truncateUtf8(clean, maxBytes);
    }

    public static String truncateUtf8(String s, int maxBytes) {
        if (s == null) return "";
        byte[] b = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (b.length <= maxBytes) return s;
        int end = s.length();
        while (end > 0 && s.substring(0, end).getBytes(java.nio.charset.StandardCharsets.UTF_8).length > maxBytes) {
            end--;
        }
        return s.substring(0, end);
    }
}
