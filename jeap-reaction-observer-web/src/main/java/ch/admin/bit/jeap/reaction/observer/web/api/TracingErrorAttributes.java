package ch.admin.bit.jeap.reaction.observer.web.api;

import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.error.ErrorAttributeOptions;
import org.springframework.boot.webmvc.error.DefaultErrorAttributes;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.WebRequest;

import java.util.Map;

/**
 * The default error answers of the service (e.g. 404, 500) with the trace id of the request, as the error answers of
 * the input of reaction reports have it.
 * <p>
 * Depends on the tracer only, not on {@link TraceIds} as a bean: the controller slice tests load the error
 * attributes without the other components.
 */
@Component
public class TracingErrorAttributes extends DefaultErrorAttributes {

    private final TraceIds traceIds;

    public TracingErrorAttributes(ObjectProvider<Tracer> tracer) {
        this.traceIds = new TraceIds(tracer);
    }

    @Override
    public Map<String, Object> getErrorAttributes(WebRequest webRequest, ErrorAttributeOptions options) {
        Map<String, Object> errorAttributes = super.getErrorAttributes(webRequest, options);
        String traceId = traceIds.current();
        if (traceId != null) {
            errorAttributes.put(TraceIds.PROPERTY, traceId);
        }
        return errorAttributes;
    }
}
