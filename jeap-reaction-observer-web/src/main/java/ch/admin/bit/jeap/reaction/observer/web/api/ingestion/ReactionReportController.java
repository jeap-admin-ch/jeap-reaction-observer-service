package ch.admin.bit.jeap.reaction.observer.web.api.ingestion;

import ch.admin.bit.jeap.reaction.observer.domain.ReactionObserverMetrics;
import ch.admin.bit.jeap.reaction.observer.web.api.TraceIds;
import ch.admin.bit.jeap.reaction.observer.web.api.ingestion.v1.ReactionReportV1;
import ch.admin.bit.jeap.reaction.observer.web.ingestion.ConflictingReportException;
import ch.admin.bit.jeap.reaction.observer.web.ingestion.IngestionConfig;
import ch.admin.bit.jeap.reaction.observer.web.ingestion.IngestionProperties;
import ch.admin.bit.jeap.reaction.observer.web.ingestion.InvalidReportException;
import ch.admin.bit.jeap.reaction.observer.web.ingestion.ReactionReportStore;
import ch.admin.bit.jeap.reaction.observer.web.ingestion.ReactionReportValidator;
import ch.admin.bit.jeap.reaction.observer.web.ingestion.ReportTooLargeException;
import ch.admin.bit.jeap.reaction.observer.web.ingestion.ValidatedReport;
import ch.admin.bit.jeap.security.resource.token.JeapAuthenticationToken;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The input of reaction reports over HTTP, for services that report without jEAP Messaging. It stores through the
 * same domain and tables as the event input, so nothing after it knows which input the data came by.
 * <p>
 * The role, the size of the report and the admission are checked by {@code ReactionReportAdmissionFilter} before
 * the body is read.
 */
@RestController
@Slf4j
@Tag(name = "Ingestion", description = "Reports of reactions over HTTP")
@SecurityRequirement(name = "OIDC")
public class ReactionReportController {

    /** How often a report with skipped entries is logged as a warning at most; the others are logged as debug. */
    private static final Duration SKIPPED_LOG_INTERVAL = Duration.ofMinutes(1);
    /** A UUID version 7 of the RFC 9562 variant in its canonical form, as documented in the contract. */
    private static final String REPORT_ID_PATTERN =
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-7[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$";

    private final ReactionReportValidator validator;
    private final ReactionReportStore store;
    private final ReactionObserverMetrics metrics;
    private final IngestionProperties properties;
    private final TraceIds traceIds;
    private final AtomicLong lastSkippedWarning = new AtomicLong();

    public ReactionReportController(ReactionReportValidator validator, ReactionReportStore store,
                                    ReactionObserverMetrics metrics, IngestionProperties properties,
                                    TraceIds traceIds) {
        this.validator = validator;
        this.store = store;
        this.metrics = metrics;
        this.properties = properties;
        this.traceIds = traceIds;
    }

    @PreAuthorize("hasRole('reactions', 'report')")
    @PutMapping(path = IngestionConfig.REACTION_REPORT_PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Report the reactions a component observed in one interval", description = """
            Stores the counts of a report and the definitions it carries, under the report id of the path. Requires \
            the semantic role <system-name>_@reactions_#report; the roles read and write do not allow reporting. \
            A report is stored once by its id: repeating it with the same content does not count again and is \
            answered with 204 as well. Entries that break a rule are skipped without feedback per entry, and the \
            report is still answered with 204. Every error answer carries the trace id of the request in the \
            property traceId, where the service traces it.""")
    @ApiResponse(responseCode = "204", description = """
            The report is handled: every entry that can be stored is committed or was stored before by the same \
            report. Skipped entries are included. The definitions of the report count as reported.""")
    @ApiResponse(responseCode = "400", description = """
            The report id or the envelope is invalid (JSON, types, required fields of the report, timeframe, \
            schemaVersion). Nothing is stored; repeating the report does not help.""",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "No valid bearer token.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The token does not have the role to report.",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = """
            A report with this id but other content is stored. Nothing of this report is stored; the reporter has \
            generated the same id for two reports, and repeating the report does not help.""",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "413", description = "The report is larger than the service accepts.",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "429", description = """
            The service is storing as many reports as it takes at a time. Repeat the report after Retry-After.""",
            headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before repeating the report",
                    schema = @Schema(type = "integer")),
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "503", description = """
            A transient technical error, e.g. no database connection. Nothing is stored; repeat the report after \
            Retry-After.""",
            headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds to wait before repeating the report",
                    schema = @Schema(type = "integer")),
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE, schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "500", description = "A technical error. Nothing is stored; the report can be repeated.",
            content = @Content)
    public ResponseEntity<Void> report(
            @Parameter(description = """
                    A UUID version 7 (RFC 9562) in its canonical form. The reporter generates one for each closed \
                    interval and keeps it for every repetition of the report. Its embedded time is not checked.""",
                    schema = @Schema(type = "string", format = "uuid", pattern = REPORT_ID_PATTERN),
                    example = "019ab3c4-5d6e-7f80-9a1b-2c3d4e5f6071")
            @PathVariable String reportId,
            @RequestBody ReactionReportV1 report) {
        ValidatedReport validated = validator.validate(reportId, report);
        store.store(validated);
        validated.skipped().forEach(metrics::reportEntriesSkipped);
        logSkipped(report, validated);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> invalidReport(InvalidReportException e) {
        return problem(HttpStatus.BAD_REQUEST, "The report is invalid: " + e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> conflictingReport(ConflictingReportException e) {
        log.warn("Refused a report: {} (client {})", e.getMessage(), clientId());
        return problem(HttpStatus.CONFLICT, "A report with this id but other content is stored already.");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unreadableReport(HttpMessageNotReadableException e) {
        if (ReportTooLargeException.isCause(e)) {
            return problem(HttpStatus.CONTENT_TOO_LARGE,
                    "The report is larger than " + properties.maxReportSize().toBytes() + " bytes.");
        }
        return problem(HttpStatus.BAD_REQUEST, "The report is not JSON of the expected types.");
    }

    @ExceptionHandler({TransientDataAccessException.class, CannotCreateTransactionException.class})
    ResponseEntity<ProblemDetail> transientFailure(Exception e) {
        log.warn("A report could not be stored because of a transient error, its reporter is asked to repeat it: {}",
                e.toString());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, properties.retryAfterHeaderValue())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(traceIds.problem(HttpStatus.SERVICE_UNAVAILABLE,
                        "The report could not be stored now. Repeat it later."));
    }

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(traceIds.problem(status, detail));
    }

    private void logSkipped(ReactionReportV1 report, ValidatedReport validated) {
        int skipped = validated.skippedTotal();
        if (skipped == 0) {
            return;
        }
        long now = System.nanoTime();
        long last = lastSkippedWarning.get();
        boolean warn = (last == 0 || now - last >= SKIPPED_LOG_INTERVAL.toNanos())
                       && lastSkippedWarning.compareAndSet(last, now);
        String message = "Skipped {} parts of the {} entries of the report {} of component {} (client {}): {}";
        Object[] arguments = {skipped, report.entries().size(), validated.reportId(), report.component(), clientId(),
                validated.skipped()};
        if (warn) {
            log.warn(message, arguments);
        } else {
            log.debug(message, arguments);
        }
    }

    private static String clientId() {
        return SecurityContextHolder.getContext().getAuthentication() instanceof JeapAuthenticationToken token
                ? token.getClientId() : null;
    }
}
