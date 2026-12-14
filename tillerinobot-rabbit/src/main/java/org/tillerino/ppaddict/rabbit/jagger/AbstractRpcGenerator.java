package org.tillerino.ppaddict.rabbit.jagger;

import static org.tillerino.jagger.processor.util.Expr.e;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.palantir.javapoet.FieldSpec;
import java.util.List;
import java.util.Map;
import javax.lang.model.element.Modifier;
import org.apache.commons.lang3.exception.ContextedRuntimeException;
import org.tillerino.jagger.api.DeserializationContext;
import org.tillerino.jagger.api.SerializationContext;
import org.tillerino.jagger.processor.AbstractCodeGenerator;
import org.tillerino.jagger.processor.databind.DatabindPrototypeKind;
import org.tillerino.jagger.processor.databind.DatabindPrototypeKind.Direction;
import org.tillerino.jagger.processor.ext.PrototypeKind.CodeGeneratorContext;
import org.tillerino.jagger.processor.features.Delegation.Delegatee;
import org.tillerino.jagger.processor.util.Code;
import org.tillerino.jagger.processor.util.EhType;
import org.tillerino.jagger.processor.util.Expr;
import org.tillerino.jagger.processor.util.Expr.TypedVariable;
import org.tillerino.ppaddict.rabbit.RpcCallResponse;
import org.tillerino.ppaddict.util.MdcUtils;
import org.tillerino.ppaddict.util.MdcUtils.MdcSnapshot;

/**
 * Code generation primitives shared by the generated RPC client and server.
 *
 * <p>The request envelope has the fields {@code method}, {@code args}, and {@code mdc}, in that order. Responses use
 * {@link RpcCallResponse}. MDC snapshots are serialized with Jagger databind in both directions.
 */
abstract class AbstractRpcGenerator<SELF extends AbstractRpcGenerator<SELF>> extends AbstractCodeGenerator<SELF> {
    static final String JSON_FACTORY_FIELD = "JSON_FACTORY";

    static final String FIELD_METHOD = "method";
    static final String FIELD_ARGS = "args";
    static final String FIELD_MDC = "mdc";

    AbstractRpcGenerator(CodeGeneratorContext context) {
        super(context);
    }

    final EhType type(Class<?> clazz) {
        return EhType.from(ctx.elements.getTypeElement(clazz.getCanonicalName()), ctx);
    }

    final Expr newExpr(Class<?> clazz) {
        return e(type(clazz), "new $T()", clazz);
    }

    final TypedVariable createVariable(Class<?> clazz, String name) {
        return createVariable(type(clazz), name);
    }

    final TypedVariable declareVariable(EhType type, String name) {
        TypedVariable variable = createVariable(type, name);
        addStatement("$T $C", type, variable);
        return variable;
    }

    final TypedVariable defineVariable(EhType type, String name, Code value) {
        TypedVariable variable = createVariable(type, name);
        addStatement("$T $C = $C", type, variable, value);
        return variable;
    }

    final Delegatee databindDelegatee(Direction direction, EhType targetType) {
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

    /** Reads one value of the given type from the parser at its current position. */
    final Expr readValue(TypedVariable parser, EhType valueType) {
        return databindDelegatee(Direction.INPUT, valueType)
                .call(
                        prototype,
                        List.of(parser, newExpr(DeserializationContext.class)),
                        generatedClass,
                        avoidVariableNames());
    }

    /** Writes one value of the given type to the generator at its current position. */
    final void writeValue(TypedVariable generator, EhType valueType, Expr value) {
        addStatement(databindDelegatee(Direction.OUTPUT, valueType)
                .call(
                        prototype,
                        List.of(value, generator, newExpr(SerializationContext.class)),
                        generatedClass,
                        avoidVariableNames()));
    }

    final TypedVariable readMdcSnapshot(TypedVariable parser) {
        EhType mdcType = type(MdcSnapshot.class);
        return defineVariable(mdcType, "mdc", readValue(parser, mdcType));
    }

    final void writeMdcSnapshot(TypedVariable generator) {
        EhType mdcType = type(MdcSnapshot.class);
        writeValue(generator, mdcType, e(mdcType, "$T.getSnapshot()", MdcUtils.class));
    }

    final Expr emptyMdcSnapshot() {
        EhType mdcType = type(MdcSnapshot.class);
        return e(mdcType, "$T.create($T.of())", MdcSnapshot.class, Map.class);
    }

    final EhType rpcCallResponseType(RpcKind method) {
        return EhType.from(
                ctx.elements.getTypeElement(RpcCallResponse.class.getCanonicalName()),
                List.of(method.responseType(), method.errorType()),
                ctx);
    }

    final TypedVariable readResponseEnvelope(TypedVariable parser, RpcKind method) {
        EhType envelopeType = rpcCallResponseType(method);
        return defineVariable(envelopeType, "response", readValue(parser, envelopeType));
    }

    final void writeResponseEnvelope(TypedVariable generator, RpcKind method, Expr mdc, Expr result) {
        EhType envelopeType = rpcCallResponseType(method);
        Expr response = e(
                envelopeType,
                "new $T<$T, $T>($C, $C)",
                RpcCallResponse.class,
                method.responseType(),
                method.errorType(),
                mdc,
                result);
        writeValue(generator, envelopeType, response);
    }

    final void addJsonFactoryField() {
        if (generatedClass.fieldSpecs.stream().anyMatch(field -> field.name().equals(JSON_FACTORY_FIELD))) {
            return;
        }
        generatedClass.addField(FieldSpec.builder(
                        JsonFactory.class, JSON_FACTORY_FIELD, Modifier.PRIVATE, Modifier.STATIC, Modifier.FINAL)
                .initializer("new $T()", JsonFactory.class)
                .build());
    }
}
