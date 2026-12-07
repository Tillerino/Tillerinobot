package org.tillerino.ppaddict.rabbit.jagger;

import static org.tillerino.jagger.processor.util.Code.c;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.FieldSpec;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.RpcClient;
import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import javax.lang.model.element.Modifier;
import org.apache.commons.lang3.exception.ContextedRuntimeException;
import org.tillerino.jagger.api.DeserializationContext;
import org.tillerino.jagger.api.SerializationContext;
import org.tillerino.jagger.processor.AbstractCodeGenerator;
import org.tillerino.jagger.processor.JaggerContext;
import org.tillerino.jagger.processor.JaggerPrototype;
import org.tillerino.jagger.processor.databind.DatabindPrototypeKind;
import org.tillerino.jagger.processor.databind.DatabindPrototypeKind.Direction;
import org.tillerino.jagger.processor.ext.JaggerPlugin;
import org.tillerino.jagger.processor.ext.PrototypeDetector;
import org.tillerino.jagger.processor.ext.PrototypeKind;
import org.tillerino.jagger.processor.ext.PrototypeKind.CodeGeneratorContext;
import org.tillerino.jagger.processor.features.Delegation.Delegatee;
import org.tillerino.jagger.processor.util.Annotations.AnnotationMirrorWrapper;
import org.tillerino.jagger.processor.util.Code;
import org.tillerino.jagger.processor.util.EhType;
import org.tillerino.jagger.processor.util.EhType.DeclaredEhType;
import org.tillerino.jagger.processor.util.Expr;
import org.tillerino.jagger.processor.util.Expr.TypedVariable;
import org.tillerino.jagger.processor.util.InstantiatedMethod;
import org.tillerino.jagger.processor.util.InstantiatedVariable;
import org.tillerino.ppaddict.rabbit.RabbitRpc;
import org.tillerino.ppaddict.rabbit.Rpc;
import org.tillerino.ppaddict.rabbit.RpcCallResponse;
import org.tillerino.ppaddict.util.MdcUtils;
import org.tillerino.ppaddict.util.Result;

/**
 * Jagger plugin which generates client implementations for interfaces that contain methods annotated with
 * {@code @org.tillerino.ppaddict.rabbit.Rpc}.
 *
 * <p>For each annotated method, the generated body performs the RPC directly using RabbitMQ and Jackson's streaming
 * parser/generator API. The generated class receives a {@link com.rabbitmq.client.Connection} and the method's error
 * type through its constructor.
 *
 * <p>Serialization is done through Jagger databind. The RPC interface must make a suitable serialization prototype
 * reachable.
 */
public class RabbitRpcClientPlugin implements JaggerPlugin {
    static final String JSON_FACTORY_FIELD = "JSON_FACTORY";

    @Override
    public Collection<String> getSupportedAnnotationTypes() {
        return List.of(Rpc.class.getCanonicalName());
    }

    @Override
    public void configure(JaggerContext ctx) {
        ctx.register(new PrototypeDetector() {
            @Override
            public Collection<String> supportedAnnotationTypes() {
                return List.of(Rpc.class.getCanonicalName());
            }

            @Override
            public Optional<PrototypeKind> detect(InstantiatedMethod m, AnnotationMirrorWrapper annotation) {
                if (!(m.returnType() instanceof DeclaredEhType resultType)
                        || !resultType.element().getQualifiedName().contentEquals(Result.class.getCanonicalName())
                        || resultType.typeArguments().size() != 2) {
                    throw new IllegalArgumentException("@Rpc method " + m + " must return "
                            + Result.class.getCanonicalName() + "<Response, Error> but returns " + m.returnType());
                }

                return Optional.of(new RpcKind(
                        annotation.requiredMethod("queue").asString(),
                        annotation.requiredMethod("timeout").asInt(),
                        resultType.typeArguments().get(0),
                        resultType.typeArguments().get(1)));
            }
        });
    }

    record RpcKind(String queue, int timeoutMillis, EhType responseType, EhType errorType) implements PrototypeKind {
        @Override
        public CodeBlock.Builder generateCode(CodeGeneratorContext context) {
            validateErrorTypeConsistency(context, errorType);
            return new RpcCallGenerator(context, queue, timeoutMillis, responseType, errorType).build();
        }
    }

    /**
     * The old dynamic proxy required all methods on one interface to use the same error type. The generated class has a
     * single error field, so we enforce the same rule when generating code.
     */
    private static void validateErrorTypeConsistency(CodeGeneratorContext context, EhType errorType) {
        for (JaggerPrototype prototype : context.generatedClass().blueprint.prototypes) {
            if (prototype.kind() instanceof RpcKind rpcKind
                    && !rpcKind.errorType().equals(errorType)) {
                throw new IllegalArgumentException("Return error types on one interface must be consistent. Found "
                        + errorType + " and " + rpcKind.errorType() + ".");
            }
        }
    }

    private static final class RpcCallGenerator extends AbstractCodeGenerator<RpcCallGenerator> {
        private final String queue;
        private final int timeoutMillis;
        private final EhType responseType;
        private final EhType errorType;

        RpcCallGenerator(
                CodeGeneratorContext context, String queue, int timeoutMillis, EhType responseType, EhType errorType) {
            super(context);
            this.queue = queue;
            this.timeoutMillis = timeoutMillis;
            this.responseType = responseType;
            this.errorType = errorType;
        }

        CodeBlock.Builder build() {
            addJsonFactoryField();

            Expr connection = generatedClass.requiredField(type(Connection.class));
            Expr error = generatedClass.requiredField(errorType);

            String rpcClientFieldName = "rpcClient$" + prototype.name();
            generatedClass.addField(
                    FieldSpec.builder(RpcClient.class, rpcClientFieldName, Modifier.PRIVATE, Modifier.VOLATILE)
                            .build());
            Expr rpcClient = Expr.e(type(RpcClient.class), "this.$L", rpcClientFieldName);

            beginControlFlow("try");

            TypedVariable responseJson = callRpc(rpcClient, connection);
            readResponse(responseJson);

            nextControlFlow("catch ($T __)", TimeoutException.class);
            addStatement("return $T.err($C)", Result.class, error);

            TypedVariable requestIoException = createVariable(IOException.class, "requestIoException");
            nextControlFlow("catch ($T $C)", IOException.class, requestIoException);
            addStatement("throw new $T($C)", UncheckedIOException.class, requestIoException);

            TypedVariable requestRuntimeException = createVariable(RuntimeException.class, "requestRuntimeException");
            nextControlFlow("catch ($T $C)", RuntimeException.class, requestRuntimeException);
            addStatement("throw $C", requestRuntimeException);

            TypedVariable requestException = createVariable(Exception.class, "requestException");
            nextControlFlow("catch ($T $C)", Exception.class, requestException);
            addStatement("throw new $T($C)", RuntimeException.class, requestException);
            endControlFlow();

            return code;
        }

        private TypedVariable callRpc(Expr rpcClient, Expr connection) {
            EhType mdcSnapshotType = type(MdcUtils.MdcSnapshot.class);
            TypedVariable writer =
                    defineVariable(type(StringWriter.class), "writer", c("new $T()", StringWriter.class));
            TypedVariable responseJson = declareVariable(ctx.commonTypes.string, "responseJson");

            TypedVariable generator = createVariable(JsonGenerator.class, "generator");
            beginControlFlow(
                            "try ($T $C = $L.createGenerator($C))",
                            JsonGenerator.class,
                            generator,
                            JSON_FACTORY_FIELD,
                            writer)
                    .withBody(() -> {
                        beginControlFlow("if ($C == null)", rpcClient).withBody(() -> {
                            beginControlFlow("synchronized (this)").withBody(() -> {
                                beginControlFlow("if ($C == null)", rpcClient).withBody(() -> {
                                    addStatement(
                                            "$C = $T.createRpcClient($C, $S, $L)",
                                            rpcClient,
                                            RabbitRpc.class,
                                            connection,
                                            queue,
                                            timeoutMillis);
                                });
                            });
                        });

                        addStatement("$C.writeStartObject()", generator);
                        addStatement("$C.writeStringField($S, $S)", generator, "method", prototype.name());
                        addStatement("$C.writeFieldName($S)", generator, "args");
                        addStatement("$C.writeStartArray()", generator);
                        for (InstantiatedVariable parameter : prototype.parameters()) {
                            Delegatee parameterWriter = databindDelegatee(Direction.OUTPUT, parameter.type());
                            addStatement(parameterWriter.call(
                                    prototype,
                                    List.of(parameter, generator, newExpr(SerializationContext.class)),
                                    generatedClass,
                                    avoidVariableNames()));
                        }
                        addStatement("$C.writeEndArray()", generator);
                        addStatement("$C.writeFieldName($S)", generator, "mdc");
                        Delegatee mdcWriter = databindDelegatee(Direction.OUTPUT, mdcSnapshotType);
                        addStatement(mdcWriter.call(
                                prototype,
                                List.of(
                                        Expr.e(mdcSnapshotType, "$T.getSnapshot()", MdcUtils.class),
                                        generator,
                                        newExpr(SerializationContext.class)),
                                generatedClass,
                                avoidVariableNames()));
                        addStatement("$C.writeEndObject()", generator);
                        addStatement("$C.flush()", generator);
                    });

            addStatement("$C = $C.stringCall($C.toString())", responseJson, rpcClient, writer);

            return responseJson;
        }

        private void readResponse(TypedVariable responseJson) {
            TypedVariable parser = createVariable(JsonParser.class, "parser");
            beginControlFlow(
                            "try ($T $C = $L.createParser($C))",
                            JsonParser.class,
                            parser,
                            JSON_FACTORY_FIELD,
                            responseJson)
                    .withBody(() -> {
                        EhType rpcCallResponseType = EhType.from(
                                ctx.elements.getTypeElement(RpcCallResponse.class.getCanonicalName()),
                                List.of(responseType, errorType),
                                ctx);
                        Delegatee responseReader = databindDelegatee(Direction.INPUT, rpcCallResponseType);
                        TypedVariable response = defineVariable(
                                rpcCallResponseType,
                                "response",
                                responseReader.call(
                                        prototype,
                                        List.<Expr>of(parser, newExpr(DeserializationContext.class)),
                                        generatedClass,
                                        avoidVariableNames()));
                        addStatement("$C.mdc().apply()", response);
                        addStatement("return $C.result()", response);
                    });
        }

        private Delegatee databindDelegatee(Direction direction, EhType targetType) {
            boolean reader = direction == Direction.INPUT;

            DatabindPrototypeKind targetKind = new DatabindPrototypeKind(
                    direction,
                    List.of(targetType, type(reader ? JsonParser.class : JsonGenerator.class)),
                    List.of(),
                    type(reader ? DeserializationContext.class : SerializationContext.class));

            return ctx.delegation
                    .findDelegatee(targetKind, prototype, false, true, prototype.config(), generatedClass)
                    .orElseThrow(() -> new ContextedRuntimeException("No Jagger databind prototype available.")
                            .addContextValue("type", targetType.typeMirror())
                            .addContextValue("direction", direction));
        }

        private void addJsonFactoryField() {
            boolean alreadyPresent = generatedClass.fieldSpecs.stream()
                    .anyMatch(field -> field.name().equals(JSON_FACTORY_FIELD));
            if (alreadyPresent) {
                return;
            }
            generatedClass.addField(FieldSpec.builder(
                            JsonFactory.class, JSON_FACTORY_FIELD, Modifier.PRIVATE, Modifier.STATIC, Modifier.FINAL)
                    .initializer("new $T()", JsonFactory.class)
                    .build());
        }

        private TypedVariable declareVariable(EhType type, String name) {
            TypedVariable variable = createVariable(type, name);
            addStatement("$T $C", type, variable);
            return variable;
        }

        private TypedVariable defineVariable(EhType type, String name, Code value) {
            TypedVariable variable = createVariable(type, name);
            addStatement("$T $C = $C", type, variable, value);
            return variable;
        }

        private Expr newExpr(Class<?> clazz) {
            return Expr.e(type(clazz), "new $T()", clazz);
        }

        private TypedVariable createVariable(Class<?> clazz, String name) {
            return createVariable(type(clazz), name);
        }

        private EhType type(Class<?> clazz) {
            return EhType.from(ctx.elements.getTypeElement(clazz.getCanonicalName()), ctx);
        }
    }
}
