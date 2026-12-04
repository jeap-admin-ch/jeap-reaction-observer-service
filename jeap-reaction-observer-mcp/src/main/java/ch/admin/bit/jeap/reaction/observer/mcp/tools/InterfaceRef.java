package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.reaction.observer.domain.models.graph.HttpOperation;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Interface;
import ch.admin.bit.jeap.reaction.observer.domain.models.graph.Message;

/**
 * An interface a reaction is triggered by or acts on. {@code interfaceType} and {@code fqn} are its identity as it
 * was reported; {@code kind} says how it is presented: MESSAGE (with {@code messageType} and {@code variant}),
 * HTTP_OPERATION (with {@code provider}, {@code method} and {@code path}) or INTERFACE.
 */
public record InterfaceRef(String id, String interfaceType, String fqn, String kind, String messageType,
                           String variant, String provider, String method, String path) {

    static final String MESSAGE = "MESSAGE";
    static final String HTTP_OPERATION = "HTTP_OPERATION";
    static final String INTERFACE = "INTERFACE";

    static InterfaceRef of(Interface iface) {
        String id = Ids.anInterface(iface.id());
        if (iface instanceof Message message) {
            return new InterfaceRef(id, iface.type(), iface.fqn(), MESSAGE, message.messageType(), message.variant(),
                    null, null, null);
        }
        if (iface instanceof HttpOperation operation) {
            return new InterfaceRef(id, iface.type(), iface.fqn(), HTTP_OPERATION, null, null, operation.provider(),
                    operation.method(), operation.path());
        }
        return new InterfaceRef(id, iface.type(), iface.fqn(), INTERFACE, null, null, null, null, null);
    }
}
