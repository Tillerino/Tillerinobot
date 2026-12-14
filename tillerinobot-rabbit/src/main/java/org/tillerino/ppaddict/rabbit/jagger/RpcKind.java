package org.tillerino.ppaddict.rabbit.jagger;

import com.palantir.javapoet.CodeBlock;
import java.util.List;
import java.util.Optional;
import org.apache.commons.lang3.exception.ContextedRuntimeException;
import org.tillerino.jagger.processor.JaggerPrototype;
import org.tillerino.jagger.processor.ext.PrototypeKind;
import org.tillerino.jagger.processor.ext.PrototypeKind.CodeGeneratorContext;
import org.tillerino.jagger.processor.util.EhType;
import org.tillerino.jagger.processor.util.EhType.DeclaredEhType;
import org.tillerino.jagger.processor.util.InstantiatedMethod;
import org.tillerino.jagger.processor.util.InstantiatedVariable;
import org.tillerino.ppaddict.util.Result;

/**
 * A detected {@link org.tillerino.ppaddict.rabbit.Rpc} method.
 *
 * <p>This is the single source of truth for what a client has to send and what a server has to answer. The client
 * plugin returns this kind, the server plugin finds it again through Jagger's prototype mechanism, and both use the
 * same metadata to generate their respective side of the call.
 */
record RpcKind(InstantiatedMethod method, String queue, int timeoutMillis, EhType responseType, EhType errorType)
        implements PrototypeKind {
    /**
     * Builds the RPC metadata, or returns empty if the method does not have the signature shape of an {@code @Rpc}
     * method. Empty is Jagger's way of reporting "Signature unknown. Please see @Rpc for hints."
     */
    static Optional<RpcKind> of(InstantiatedMethod method, String queue, int timeoutMillis) {
        if (!(method.returnType() instanceof DeclaredEhType resultType)
                || !resultType.element().getQualifiedName().contentEquals(Result.class.getCanonicalName())
                || resultType.typeArguments().size() != 2) {
            return Optional.empty();
        }
        return Optional.of(new RpcKind(
                method,
                queue,
                timeoutMillis,
                resultType.typeArguments().get(0),
                resultType.typeArguments().get(1)));
    }

    String name() {
        return method.name();
    }

    List<InstantiatedVariable> parameters() {
        return method.parameters();
    }

    @Override
    public CodeBlock.Builder generateCode(CodeGeneratorContext context) {
        validateErrorTypeConsistency(context);
        return new RpcClientGenerator(context, this).build();
    }

    /**
     * The generated client stores the RPC interface's error value in a single field, so all methods on one interface
     * must agree on the error type. This is a semantic contract, not something javac can detect on its own.
     */
    private void validateErrorTypeConsistency(CodeGeneratorContext context) {
        for (RpcKind other : siblingMethods(context)) {
            if (!other.errorType().equals(errorType)) {
                throw new ContextedRuntimeException("All RPC methods on one interface must use the same error type.")
                        .addContextValue("errorType", errorType)
                        .addContextValue("otherErrorType", other.errorType());
            }
        }
    }

    private static List<RpcKind> siblingMethods(CodeGeneratorContext context) {
        return context.generatedClass().blueprint.prototypes.stream()
                .map(JaggerPrototype::kind)
                .filter(RpcKind.class::isInstance)
                .map(RpcKind.class::cast)
                .toList();
    }
}
