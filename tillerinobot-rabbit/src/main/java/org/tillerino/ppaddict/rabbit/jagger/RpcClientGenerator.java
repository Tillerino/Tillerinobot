package org.tillerino.ppaddict.rabbit.jagger;

import static org.tillerino.jagger.processor.util.Code.c;
import static org.tillerino.jagger.processor.util.Expr.e;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.FieldSpec;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.RpcClient;
import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.concurrent.TimeoutException;
import javax.lang.model.element.Modifier;
import org.tillerino.jagger.processor.ext.PrototypeKind.CodeGeneratorContext;
import org.tillerino.jagger.processor.util.Expr;
import org.tillerino.jagger.processor.util.Expr.TypedVariable;
import org.tillerino.jagger.processor.util.InstantiatedVariable;
import org.tillerino.ppaddict.rabbit.RabbitRpc;
import org.tillerino.ppaddict.util.Result;

/** Generates the body of one generated RPC client method. */
final class RpcClientGenerator extends AbstractRpcGenerator<RpcClientGenerator> {
    private final RpcKind rpcMethod;

    RpcClientGenerator(CodeGeneratorContext context, RpcKind rpcMethod) {
        super(context);
        this.rpcMethod = rpcMethod;
    }

    CodeBlock.Builder build() {
        addJsonFactoryField();

        Expr connection = generatedClass.requiredField(type(Connection.class));
        Expr error = generatedClass.requiredField(rpcMethod.errorType());

        Expr rpcClient = lazyRpcClientField();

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

    private Expr lazyRpcClientField() {
        String fieldName = "rpcClient$" + rpcMethod.name();
        generatedClass.addField(FieldSpec.builder(RpcClient.class, fieldName, Modifier.PRIVATE, Modifier.VOLATILE)
                .build());
        return e(type(RpcClient.class), "this.$L", fieldName);
    }

    private TypedVariable callRpc(Expr rpcClient, Expr connection) {
        TypedVariable writer = defineVariable(type(StringWriter.class), "writer", c("new $T()", StringWriter.class));
        TypedVariable responseJson = declareVariable(ctx.commonTypes.string, "responseJson");

        TypedVariable generator = createVariable(JsonGenerator.class, "generator");
        beginControlFlow(
                        "try ($T $C = $L.createGenerator($C))",
                        JsonGenerator.class,
                        generator,
                        JSON_FACTORY_FIELD,
                        writer)
                .withBody(() -> {
                    ensureRpcClient(rpcClient, connection);
                    writeRequest(generator);
                });

        addStatement("$C = $C.stringCall($C.toString())", responseJson, rpcClient, writer);

        return responseJson;
    }

    private void ensureRpcClient(Expr rpcClient, Expr connection) {
        beginControlFlow("if ($C == null)", rpcClient).withBody(() -> {
            beginControlFlow("synchronized (this)").withBody(() -> {
                beginControlFlow("if ($C == null)", rpcClient).withBody(() -> {
                    addStatement(
                            "$C = $T.createRpcClient($C, $S, $L)",
                            rpcClient,
                            RabbitRpc.class,
                            connection,
                            rpcMethod.queue(),
                            rpcMethod.timeoutMillis());
                });
            });
        });
    }

    private void writeRequest(TypedVariable generator) {
        addStatement("$C.writeStartObject()", generator);
        addStatement("$C.writeStringField($S, $S)", generator, FIELD_METHOD, rpcMethod.name());
        addStatement("$C.writeFieldName($S)", generator, FIELD_ARGS);
        addStatement("$C.writeStartArray()", generator);
        for (InstantiatedVariable parameter : rpcMethod.parameters()) {
            writeValue(generator, parameter.type(), parameter);
        }
        addStatement("$C.writeEndArray()", generator);
        addStatement("$C.writeFieldName($S)", generator, FIELD_MDC);
        writeMdcSnapshot(generator);
        addStatement("$C.writeEndObject()", generator);
        addStatement("$C.flush()", generator);
    }

    private void readResponse(TypedVariable responseJson) {
        TypedVariable parser = createVariable(JsonParser.class, "parser");
        beginControlFlow(
                        "try ($T $C = $L.createParser($C))", JsonParser.class, parser, JSON_FACTORY_FIELD, responseJson)
                .withBody(() -> {
                    TypedVariable response = readResponseEnvelope(parser, rpcMethod);
                    addStatement("$C.mdc().apply()", response);
                    addStatement("return $C.result()", response);
                });
    }
}
