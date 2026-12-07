package ch.admin.bit.jeap.reaction.observer.domain;

/** The topic-prefixed identity of a stored message interface. An empty prefix means unknown. */
public final class MessageInterfaceFqn {
    private MessageInterfaceFqn() {}

    public static boolean isMessage(String type) {
        return "event".equalsIgnoreCase(type) || "command".equalsIgnoreCase(type);
    }

    public static String encode(String topic, String messageFqn) {
        java.util.Objects.requireNonNull(messageFqn, "messageFqn");
        String prefix = topic == null ? "" : topic.replace("%", "%25").replace(":", "%3A");
        return prefix + ":" + messageFqn;
    }

    public static String topic(String fqn) {
        int separator = fqn.indexOf(':');
        return separator < 0 ? null : fqn.substring(0, separator).replace("%3A", ":").replace("%25", "%");
    }

    public static String messageFqn(String fqn) {
        return fqn.substring(fqn.indexOf(':') + 1);
    }

}
