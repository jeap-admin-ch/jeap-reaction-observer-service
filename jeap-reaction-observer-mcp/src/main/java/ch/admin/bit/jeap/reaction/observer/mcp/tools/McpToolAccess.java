package ch.admin.bit.jeap.reaction.observer.mcp.tools;

import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The authorization rule of every tool of the module, in one place: open to every caller, as the module also turns
 * on {@code jeap.mcp.security.anonymous-access}. {@code permitAll()} is the only rule the jEAP MCP starter lets an
 * anonymous caller pass. To require a role later, change this rule.
 * <p>
 * Put it on each tool class. The jEAP MCP starter fails the startup for a tool without an effective
 * {@code @PreAuthorize}, and accepts it as a meta-annotation.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@PreAuthorize("permitAll()")
public @interface McpToolAccess {
}
