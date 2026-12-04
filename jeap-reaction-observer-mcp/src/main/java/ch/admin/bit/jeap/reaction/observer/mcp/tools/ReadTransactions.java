package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/**
 * Runs the database reads of a tool call in one read-only transaction with a timeout. The transaction timeout
 * becomes the statement timeout of the queries, so the database cancels a slow query itself instead of letting it
 * run on, holding its connection, after the MCP starter has given up on the call at the tool timeout. Keep it below
 * the tool timeouts ({@code jeap.mcp.tools.<name>.timeout}). {@code ReactionObserverMcpQueryTimeoutIT} verifies this
 * with the transaction manager and the driver of the service.
 */
@Component
class ReadTransactions {

    static final String TIMEOUT_PROPERTY = "jeap.reaction.observer.mcp.query-timeout-seconds";

    private final TransactionTemplate template;

    ReadTransactions(PlatformTransactionManager transactionManager,
                     @Value("${" + TIMEOUT_PROPERTY + ":8}") int timeoutSeconds) {
        this.template = new TransactionTemplate(transactionManager);
        this.template.setReadOnly(true);
        this.template.setTimeout(timeoutSeconds);
    }

    <T> T read(Supplier<T> query) {
        return ToolCalls.fromSource(() -> template.execute(status -> query.get()));
    }
}
