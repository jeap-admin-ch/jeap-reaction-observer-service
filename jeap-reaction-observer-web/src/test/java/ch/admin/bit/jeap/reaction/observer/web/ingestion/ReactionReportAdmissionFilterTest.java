package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.web.config.TraceIds;
import ch.admin.bit.jeap.security.resource.semanticAuthentication.ServletSemanticAuthorization;
import ch.admin.bit.jeap.security.test.resource.JeapAuthenticationTestTokenBuilder;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.unit.DataSize;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class ReactionReportAdmissionFilterTest {

    private static final String SYSTEM = "reactionobserver";

    private final ReactionReportAdmissionFilter filter = new ReactionReportAdmissionFilter(
            new ServletSemanticAuthorization(SYSTEM),
            new IngestionProperties(DataSize.ofBytes(100), 1, Duration.ofMillis(1500)),
            new TraceIds(mock(ObjectProvider.class)));

    @BeforeEach
    void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(JeapAuthenticationTestTokenBuilder.create()
                .withUserRoles(SYSTEM + "_@reactions_#report").build());
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void bodyWithoutContentLength_longerThanTheLimit_isAnswered413() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/ingestion-api/reaction-reports/019ab3c4-5d6e-7f80-9a1b-2c3d4e5f6071");
        request.setContent("x".repeat(500).getBytes(StandardCharsets.UTF_8));
        // As a chunked request: the length is not known before the body is read
        var chunked = new HttpServletRequestWrapper(request) {
            @Override
            public long getContentLengthLong() {
                return -1;
            }

            @Override
            public int getContentLength() {
                return -1;
            }
        };
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(chunked, response, (req, res) -> req.getInputStream().readAllBytes());

        assertThat(response.getStatus()).isEqualTo(413);
    }

    @Test
    void bodyWithinTheLimit_isPassedOn() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/ingestion-api/reaction-reports/019ab3c4-5d6e-7f80-9a1b-2c3d4e5f6071");
        request.setContent("x".repeat(100).getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        byte[][] read = new byte[1][];

        filter.doFilter(request, response, (req, res) -> read[0] = req.getInputStream().readAllBytes());

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(read[0]).hasSize(100);
    }

    @Test
    void withoutTheReportRole_isAnswered403_beforeTheBodyIsRead() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(JeapAuthenticationTestTokenBuilder.create()
                .withUserRoles(SYSTEM + "_@reactions_#write").build());
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/ingestion-api/reaction-reports/019ab3c4-5d6e-7f80-9a1b-2c3d4e5f6071");
        request.setContent("{}".getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean[] passedOn = {false};

        filter.doFilter(request, response, (req, res) -> passedOn[0] = true);

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(passedOn[0]).isFalse();
    }

    @Test
    void retryAfter_isInWholeSecondsRoundedUp() {
        assertThat(new IngestionProperties(DataSize.ofBytes(1), 1, Duration.ofMillis(1500)).retryAfterHeaderValue())
                .isEqualTo("2");
        assertThat(new IngestionProperties(DataSize.ofBytes(1), 1, Duration.ZERO).retryAfterHeaderValue())
                .isEqualTo("1");
    }
}
