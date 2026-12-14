package org.tillerino.ppaddict.rabbit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method that creates a RabbitMQ RPC server for an RPC interface.
 *
 * <p>The annotated method must return {@code com.rabbitmq.client.RpcServer} and declare {@code throws
 * java.io.IOException} or a supertype, as required by the generated implementation. The handler parameter must be
 * declared as the interface type with at least one {@link Rpc} method. All {@link Rpc} methods on that interface must
 * use the same queue and timeout, their method names must be unique, and the error parameter must have their error
 * type.
 *
 * <p>The enclosing type is a Jagger blueprint. To make serialization available, it should use the module's serde
 * holder, e.g. {@code @JsonConfig(uses = CoreSerde.class)}.
 */
@Documented
@Retention(RetentionPolicy.SOURCE)
@Target(ElementType.METHOD)
public @interface RpcHandler {}
