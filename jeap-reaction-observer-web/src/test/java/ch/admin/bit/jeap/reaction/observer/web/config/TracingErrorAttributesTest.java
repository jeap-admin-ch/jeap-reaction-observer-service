package ch.admin.bit.jeap.reaction.observer.web.config;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.error.ErrorAttributeOptions;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TracingErrorAttributesTest {

    @SuppressWarnings("unchecked")
    private final ObjectProvider<Tracer> tracerProvider = mock(ObjectProvider.class);
    private final TracingErrorAttributes errorAttributes = new TracingErrorAttributes(tracerProvider);

    @Test
    void errorAttributes_containTheTraceIdOfTheCurrentSpan() {
        Tracer tracer = mock(Tracer.class);
        Span span = mock(Span.class);
        TraceContext context = mock(TraceContext.class);
        when(tracerProvider.getIfAvailable()).thenReturn(tracer);
        when(tracer.currentSpan()).thenReturn(span);
        when(span.context()).thenReturn(context);
        when(context.traceId()).thenReturn("4bf92f3577b34da6a3ce929d0e0e4736");

        assertThat(attributes()).containsEntry("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
    }

    @Test
    void errorAttributes_withoutASpan_haveNoTraceId() {
        when(tracerProvider.getIfAvailable()).thenReturn(mock(Tracer.class));

        assertThat(attributes()).doesNotContainKey("traceId");
    }

    @Test
    void errorAttributes_withoutATracer_haveNoTraceId() {
        assertThat(attributes()).doesNotContainKey("traceId");
    }

    private java.util.Map<String, Object> attributes() {
        return errorAttributes.getErrorAttributes(new ServletWebRequest(new MockHttpServletRequest()),
                ErrorAttributeOptions.defaults());
    }
}
