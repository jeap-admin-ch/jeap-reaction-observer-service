package ch.admin.bit.jeap.reaction.observer.web.api;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;

/**
 * The trace id of the current request, for the error answers of the service: a client that reports an error can
 * name the trace, and the logs and traces of the request are found by it.
 */
@Component
public class TraceIds {

    /** The name of the property in an error answer. */
    public static final String PROPERTY = "traceId";

    private final ObjectProvider<Tracer> tracer;

    public TraceIds(ObjectProvider<Tracer> tracer) {
        this.tracer = tracer;
    }

    /** The trace id of the current span, or null if there is none. */
    public String current() {
        Tracer current = tracer.getIfAvailable();
        Span span = current == null ? null : current.currentSpan();
        return span == null ? null : span.context().traceId();
    }

    /** A problem detail with the trace id of the current span, if there is one. */
    public ProblemDetail problem(HttpStatusCode status, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        String traceId = current();
        if (traceId != null) {
            problem.setProperty(PROPERTY, traceId);
        }
        return problem;
    }
}
