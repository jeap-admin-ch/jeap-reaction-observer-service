package ch.admin.bit.jeap.reaction.observer.web.ingestionapi;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

/**
 * A trigger or an action of a reaction, as the reporter observed it. The service takes the id as it is and stores
 * the interface by its type and FQN.
 */
@Schema(name = "ReportObservation", description = """
        A trigger or an action of a reaction. The id is computed by the reporter and stored as it is; the service \
        does not compute or normalize it again. The id of an observation is its type and FQN separated by a colon, \
        followed by a hash of its properties where it has some; in an http_request, the colons of the FQN are \
        encoded as %3A.""")
public record ReportObservation(

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                example = "http_request:jme-ros-partner-service POST /api/partners/{}/credit-reservations",
                description = "The id of the observation, at most 4096 characters.")
        String id,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "http_request", description = """
                        The type of the observation: event, command, http_request or any other value, at most 1024 \
                        characters. A type the service does not know is stored as a generic interface.""")
        String type,

        @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                example = "jme-ros-partner-service POST /api/partners/{}/credit-reservations", description = """
                        The name of the interface: the message type of an event or command, the component, method \
                        and route of an HTTP operation. At most 1024 characters, and type and FQN together at most \
                        2400 bytes in UTF-8.""")
        String fqn,

        @Schema(description = """
                Properties of the observation, as text. The topic of a message (property topic) is part of the \
                identity of its interface. A key or value is at most 1024 characters long.""")
        Map<String, String> props) {
}
