package ch.admin.bit.jeap.reaction.observer.web.ingestion;

import ch.admin.bit.jeap.reaction.observer.web.api.TraceIds;
import ch.admin.bit.jeap.security.resource.semanticAuthentication.ServletSemanticAuthorization;
import ch.admin.bit.jeap.security.resource.token.JeapAuthenticationToken;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Semaphore;

/**
 * Decides whether a report is taken at all, before its body is read: in the order of the contract, the role of the
 * reporter ({@code 403}), the size of the report ({@code 413}) and the number of reports the instance is storing
 * already ({@code 429} with {@code Retry-After}).
 * <p>
 * Runs after the security filter chain, which has authenticated the bearer token ({@code 401}). The role is checked
 * here and not only by the handler, because the body is parsed before the handler's {@code @PreAuthorize} runs: a
 * caller without the role must not make the service read a report. The handler checks it again.
 * <p>
 * The permit of a report is held until it is stored and answered. Each report holds a database connection while it
 * is stored, so the limit protects the connection pool the API, the MCP tools, the jobs and the Kafka input share.
 */
@Slf4j
public class ReactionReportAdmissionFilter extends OncePerRequestFilter {

    static final String RESOURCE = "reactions";
    static final String REPORT_OPERATION = "report";

    /** Writes a problem detail as Spring MVC does: its properties, e.g. the trace id, at the top level. */
    private static final JsonMapper PROBLEM_JSON = JsonMapper.builder()
            .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class)
            .build();

    private final ServletSemanticAuthorization authorization;
    private final IngestionProperties properties;
    private final TraceIds traceIds;
    private final Semaphore permits;

    public ReactionReportAdmissionFilter(ServletSemanticAuthorization authorization, IngestionProperties properties,
                                         TraceIds traceIds) {
        this.authorization = authorization;
        this.properties = properties;
        this.traceIds = traceIds;
        this.permits = new Semaphore(properties.maxConcurrentReports());
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"PUT".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!hasReportRole()) {
            reject(request, response, HttpStatus.FORBIDDEN, "The token does not have the role to report reactions.", false);
            return;
        }
        long maxBytes = properties.maxReportSize().toBytes();
        if (request.getContentLengthLong() > maxBytes) {
            reject(request, response, HttpStatus.CONTENT_TOO_LARGE, "The report is larger than " + maxBytes + " bytes.", false);
            return;
        }
        if (!permits.tryAcquire()) {
            log.debug("Rejected a report: {} reports are being stored already", properties.maxConcurrentReports());
            reject(request, response, HttpStatus.TOO_MANY_REQUESTS,
                    "The service is storing as many reports as it takes at a time. Repeat the report later.", true);
            return;
        }
        try {
            chain.doFilter(new BoundedRequest(request, maxBytes), response);
        } catch (IOException | ServletException | RuntimeException e) {
            if (!ReportTooLargeException.isCause(e) || response.isCommitted()) {
                throw e;
            }
            reject(request, response, HttpStatus.CONTENT_TOO_LARGE, "The report is larger than " + maxBytes + " bytes.", false);
        } finally {
            permits.release();
        }
    }

    private boolean hasReportRole() {
        return SecurityContextHolder.getContext().getAuthentication() instanceof JeapAuthenticationToken
               && authorization.hasRole(RESOURCE, REPORT_OPERATION);
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String detail,
                        boolean retryAfter) throws IOException {
        response.resetBuffer();
        response.setStatus(status.value());
        if (retryAfter) {
            response.setHeader(HttpHeaders.RETRY_AFTER, properties.retryAfterHeaderValue());
        }
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        ProblemDetail problem = traceIds.problem(status, detail);
        problem.setInstance(URI.create(request.getRequestURI()));
        response.getWriter().write(PROBLEM_JSON.writeValueAsString(problem));
    }

    /** A request whose body fails with {@link ReportTooLargeException} once it is longer than the limit. */
    private static final class BoundedRequest extends HttpServletRequestWrapper {

        private final long maxBytes;
        private ServletInputStream inputStream;

        BoundedRequest(HttpServletRequest request, long maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            if (inputStream == null) {
                inputStream = new BoundedInputStream(super.getInputStream(), maxBytes);
            }
            return inputStream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            return new BufferedReader(new InputStreamReader(getInputStream(),
                    getCharacterEncoding() == null ? StandardCharsets.UTF_8.name() : getCharacterEncoding()));
        }
    }

    private static final class BoundedInputStream extends ServletInputStream {

        private final ServletInputStream delegate;
        private final long maxBytes;
        private long read;

        BoundedInputStream(ServletInputStream delegate, long maxBytes) {
            this.delegate = delegate;
            this.maxBytes = maxBytes;
        }

        @Override
        public int read() throws IOException {
            int b = delegate.read();
            if (b >= 0) {
                count(1);
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = delegate.read(buffer, offset, length);
            if (n > 0) {
                count(n);
            }
            return n;
        }

        private void count(int n) throws ReportTooLargeException {
            read += n;
            if (read > maxBytes) {
                throw new ReportTooLargeException(maxBytes);
            }
        }

        @Override
        public boolean isFinished() {
            return delegate.isFinished();
        }

        @Override
        public boolean isReady() {
            return delegate.isReady();
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            delegate.setReadListener(readListener);
        }
    }
}
