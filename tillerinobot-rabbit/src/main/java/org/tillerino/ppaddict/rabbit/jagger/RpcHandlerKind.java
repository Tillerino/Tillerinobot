package org.tillerino.ppaddict.rabbit.jagger;

import com.palantir.javapoet.CodeBlock;
import com.rabbitmq.client.RpcServer;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.commons.lang3.exception.ContextedRuntimeException;
import org.tillerino.jagger.processor.ext.PrototypeKind;
import org.tillerino.jagger.processor.util.InstantiatedVariable;
import org.tillerino.ppaddict.rabbit.RpcHandler;

/**
 * A detected {@link RpcHandler} method.
 *
 * @param connection the RabbitMQ connection used for the server's channel
 * @param handler the implementation behind the interface whose {@link RpcKind}s are served
 * @param error the response returned when a call cannot be handled
 * @param methods the RPC methods exposed through the handler interface
 * @param queue the queue shared by all methods, extracted from the first method
 * @param timeoutMillis the timeout shared by all methods, extracted from the first method
 */
record RpcHandlerKind(
        InstantiatedVariable connection,
        InstantiatedVariable handler,
        InstantiatedVariable error,
        List<RpcKind> methods,
        String queue,
        int timeoutMillis)
        implements PrototypeKind {
    /**
     * Validates that all methods can be served by one {@link RpcServer}, then uses the first method's shared queue and
     * timeout.
     */
    static RpcHandlerKind of(
            InstantiatedVariable connection,
            InstantiatedVariable handler,
            InstantiatedVariable error,
            List<RpcKind> methods) {
        RpcKind first = validatedFirstMethod(methods, error);
        return new RpcHandlerKind(
                connection, handler, error, List.copyOf(methods), first.queue(), first.timeoutMillis());
    }

    /**
     * Returns the method whose queue and timeout are shared by all methods, after checking that they agree on queue and
     * timeout and all use the handler's error type.
     */
    private static RpcKind validatedFirstMethod(List<RpcKind> methods, InstantiatedVariable error) {
        RpcKind first = methods.getFirst();
        Set<String> names = new HashSet<>();
        for (RpcKind method : methods) {
            if (!names.add(method.name())) {
                throw new ContextedRuntimeException("RPC method names must be unique within one handler.")
                        .addContextValue("method", method.name());
            }
            if (!method.queue().equals(first.queue())) {
                throw new ContextedRuntimeException("All RPC methods on one handler must use the same queue.")
                        .addContextValue("expected", first.queue())
                        .addContextValue("actual", method.queue())
                        .addContextValue("method", method.name());
            }
            if (method.timeoutMillis() != first.timeoutMillis()) {
                throw new ContextedRuntimeException("All RPC methods on one handler must use the same timeout.")
                        .addContextValue("expected", first.timeoutMillis())
                        .addContextValue("actual", method.timeoutMillis())
                        .addContextValue("method", method.name());
            }
            if (!method.errorType().equals(error.type())) {
                throw new ContextedRuntimeException("All RPC methods on one handler must use the handler's error type.")
                        .addContextValue("expected", error.type())
                        .addContextValue("actual", method.errorType())
                        .addContextValue("method", method.name());
            }
        }
        return first;
    }

    @Override
    public CodeBlock.Builder generateCode(CodeGeneratorContext context) {
        return new RpcServerGenerator(context, this).build();
    }
}
