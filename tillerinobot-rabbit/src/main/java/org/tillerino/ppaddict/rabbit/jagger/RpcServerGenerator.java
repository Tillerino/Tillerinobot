package org.tillerino.ppaddict.rabbit.jagger;

import static org.tillerino.jagger.processor.util.Code.c;
import static org.tillerino.jagger.processor.util.Expr.e;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.palantir.javapoet.*;
import com.rabbitmq.client.AMQP.BasicProperties;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.RpcServer;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import javax.lang.model.element.Modifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.tillerino.jagger.processor.ext.PrototypeKind.CodeGeneratorContext;
import org.tillerino.jagger.processor.util.Expr;
import org.tillerino.jagger.processor.util.Expr.TypedVariable;
import org.tillerino.jagger.processor.util.InstantiatedVariable;
import org.tillerino.ppaddict.rabbit.RabbitRpc;
import org.tillerino.ppaddict.util.MdcUtils;
import org.tillerino.ppaddict.util.MdcUtils.MdcSnapshot;
import org.tillerino.ppaddict.util.Result;

/** Generates the body of one {@code @RpcHandler} method. */
final class RpcServerGenerator extends AbstractRpcGenerator<RpcServerGenerator> {
    private static final String LOGGER_FIELD = "log";
    private static final String ERROR_RESPONSE_METHOD = "errorResponse";

    private final CodeGeneratorContext context;
    private final RpcHandlerKind kind;

    RpcServerGenerator(CodeGeneratorContext context, RpcHandlerKind kind) {
        super(context);
        this.context = context;
        this.kind = kind;
    }

    CodeBlock.Builder build() {
        addJsonFactoryField();
        addLoggerField();

        TypedVariable channel = declareChannel();
        TypeSpec server = TypeSpec.anonymousClassBuilder("$L, $S", channel.name(), kind.queue())
                .superclass(RpcServer.class)
                .addMethod(buildHandleCallMethod())
                .addMethod(buildErrorResponseMethod())
                .build();
        addStatement("return $L", server);
        return code;
    }

    private void addLoggerField() {
        if (generatedClass.fieldSpecs.stream().anyMatch(field -> field.name().equals(LOGGER_FIELD))) {
            return;
        }
        ClassName generatedClassName = ClassName.get(
                generatedClass.blueprint.className.packageName(),
                generatedClass.blueprint.className.nameInCompilationUnit() + "Impl");
        generatedClass.addField(
                FieldSpec.builder(Logger.class, LOGGER_FIELD, Modifier.PRIVATE, Modifier.STATIC, Modifier.FINAL)
                        .initializer("$T.getLogger($T.class)", LoggerFactory.class, generatedClassName)
                        .build());
    }

    private TypedVariable declareChannel() {
        return defineVariable(
                type(Channel.class),
                "channel",
                c(
                        "$T.createRpcServerChannel($C, $S, $L)",
                        RabbitRpc.class,
                        kind.connection(),
                        kind.queue(),
                        kind.timeoutMillis()));
    }

    private MethodSpec buildHandleCallMethod() {
        MethodSpec.Builder method = MethodSpec.methodBuilder("handleCall")
                .addAnnotation(Override.class)
                .addModifiers(Modifier.PUBLIC)
                .returns(ArrayTypeName.of(TypeName.BYTE))
                .addParameter(ArrayTypeName.of(TypeName.BYTE), "requestBody")
                .addParameter(ClassName.get(BasicProperties.class), "replyProperties");

        // Fresh generator for a separate code buffer, scoped to this method's variables.
        RpcServerGenerator body = new RpcServerGenerator(context, kind);
        body.variables.push(
                new LinkedHashSet<>(List.of("requestBody", "replyProperties", JSON_FACTORY_FIELD, LOGGER_FIELD)));
        method.addCode(body.buildHandleCallBody().build());
        body.variables.pop();
        return method.build();
    }

    private CodeBlock.Builder buildHandleCallBody() {
        TypedVariable methodName = defineVariable(ctx.commonTypes.string, "methodName", c("null"));
        beginControlFlow("try");
        addStatement("$T.clear()", MDC.class);

        TypedVariable parser = createVariable(JsonParser.class, "parser");
        beginControlFlow(
                "try ($T $C = $L.createParser($L))", JsonParser.class, parser, JSON_FACTORY_FIELD, "requestBody");
        addStatement("$C.nextToken()", parser); // start of the request object
        addStatement("$C.nextToken()", parser); // field name "method"
        addStatement("$C = $C.nextTextValue()", methodName, parser);
        addStatement("$C.nextToken()", parser); // field name "args"
        addStatement("$C.nextToken()", parser); // start of the arguments array
        beginControlFlow("switch ($C != null ? $C : $S)", methodName, methodName, "");
        for (RpcKind rpcMethod : kind.methods()) {
            beginControlFlow("case $S ->", rpcMethod.name()).withBody(() -> handleRequest(rpcMethod, parser));
        }
        beginControlFlow("default ->").withBody(() -> addStatement("return $L()", ERROR_RESPONSE_METHOD));
        endControlFlow();
        endControlFlow();

        TypedVariable exception = createVariable(Exception.class, "exception");
        nextControlFlow("catch ($T $C)", Exception.class, exception);
        addStatement(
                "$L.error($S, $L.getCorrelationId(), $C)",
                LOGGER_FIELD,
                "error handling RPC with correlation id {}",
                "replyProperties",
                exception);
        addStatement("return $L()", ERROR_RESPONSE_METHOD);

        nextControlFlow("finally");
        addStatement("$T.clear()", MDC.class);
        endControlFlow();

        return code;
    }

    private void handleRequest(RpcKind rpcMethod, TypedVariable parser) {
        addStatement("$C.nextToken()", parser); // first argument or end of the arguments array

        List<Expr> args = new ArrayList<>();
        for (InstantiatedVariable parameter : rpcMethod.parameters()) {
            args.add(defineVariable(parameter.type(), parameter.name(), readValue(parser, parameter.type())));
        }

        addStatement("$C.nextToken()", parser); // field name "mdc"
        addStatement("$C.nextToken()", parser); // start of the mdc object
        TypedVariable mdc = readMdcSnapshot(parser);
        addStatement("$C.apply()", mdc);

        TypedVariable result = defineVariable(
                rpcMethod.method().returnType(), "result", rpcMethod.method().call(kind.handler(), args));

        TypedVariable out =
                defineVariable(type(ByteArrayOutputStream.class), "out", c("new $T()", ByteArrayOutputStream.class));
        TypedVariable generator = createVariable(JsonGenerator.class, "generator");
        beginControlFlow(
                        "try ($T $C = $L.createGenerator($C))", JsonGenerator.class, generator, JSON_FACTORY_FIELD, out)
                .withBody(() -> {
                    writeResponseEnvelope(
                            generator,
                            rpcMethod,
                            e(type(MdcSnapshot.class), "$T.getSnapshot()", MdcUtils.class),
                            result);
                    addStatement("$C.flush()", generator);
                    addStatement("return $C.toByteArray()", out);
                });
    }

    private MethodSpec buildErrorResponseMethod() {
        MethodSpec.Builder method = MethodSpec.methodBuilder(ERROR_RESPONSE_METHOD)
                .addModifiers(Modifier.PRIVATE)
                .returns(ArrayTypeName.of(TypeName.BYTE));

        // Fresh generator for a separate code buffer, scoped to this method's variables.
        RpcServerGenerator body = new RpcServerGenerator(context, kind);
        body.variables.push(new LinkedHashSet<>(List.of(JSON_FACTORY_FIELD)));
        method.addCode(body.buildErrorResponseBody().build());
        body.variables.pop();
        return method.build();
    }

    private CodeBlock.Builder buildErrorResponseBody() {
        TypedVariable out =
                defineVariable(type(ByteArrayOutputStream.class), "out", c("new $T()", ByteArrayOutputStream.class));
        TypedVariable generator = createVariable(JsonGenerator.class, "generator");
        beginControlFlow(
                "try ($T $C = $L.createGenerator($C))", JsonGenerator.class, generator, JSON_FACTORY_FIELD, out);
        // Error responses don't contain the response type, so any method's envelope works.
        RpcKind method = kind.methods().getFirst();
        Expr error = e(kind.error().type(), "$L", kind.error().name());
        writeResponseEnvelope(
                generator,
                method,
                emptyMdcSnapshot(),
                e(method.method().returnType(), "$T.err($C)", Result.class, error));
        addStatement("$C.flush()", generator);

        TypedVariable exception = createVariable(Exception.class, "exception");
        nextControlFlow("catch ($T $C)", Exception.class, exception);
        addStatement("throw new $T($C)", RuntimeException.class, exception);
        endControlFlow();

        addStatement("return $C.toByteArray()", out);
        return code;
    }
}
