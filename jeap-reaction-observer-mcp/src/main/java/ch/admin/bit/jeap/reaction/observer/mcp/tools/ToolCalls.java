package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import ch.admin.bit.jeap.mcp.McpErrorCode;
import ch.admin.bit.jeap.mcp.McpToolException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionTimedOutException;

import java.util.function.Supplier;

import static ch.admin.bit.jeap.reaction.observer.mcp.tools.ToolErrorCodes.SOURCE_UNAVAILABLE;

/**
 * What every tool does around a database query.
 */
@Slf4j
final class ToolCalls {

    private ToolCalls() {
    }

    /**
     * Tells failures to read the counts apart from missing data and from unexpected errors. A query cancelled at its
     * timeout is reported like an exceeded tool deadline.
     */
    static <T> T fromSource(Supplier<T> query) {
        try {
            return query.get();
        } catch (QueryTimeoutException | TransactionTimedOutException e) {
            log.warn("A reaction observer query exceeded its timeout during an MCP tool call", e);
            throw new McpToolException(McpErrorCode.TIMEOUT.name(),
                    "The query took too long. Narrow the filters or the window and try again.");
        } catch (DataAccessException | TransactionException e) {
            log.warn("Reading the reaction observer database failed during an MCP tool call", e);
            throw new McpToolException(SOURCE_UNAVAILABLE,
                    "The counts are currently not available. The call can be retried later.");
        }
    }
}
