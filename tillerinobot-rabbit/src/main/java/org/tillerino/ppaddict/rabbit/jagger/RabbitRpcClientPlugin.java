package org.tillerino.ppaddict.rabbit.jagger;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.tillerino.jagger.processor.JaggerContext;
import org.tillerino.jagger.processor.ext.JaggerPlugin;
import org.tillerino.jagger.processor.ext.PrototypeDetector;
import org.tillerino.jagger.processor.ext.PrototypeKind;
import org.tillerino.jagger.processor.util.Annotations.AnnotationMirrorWrapper;
import org.tillerino.jagger.processor.util.InstantiatedMethod;
import org.tillerino.ppaddict.rabbit.Rpc;

/**
 * Jagger plugin which generates client implementations for interfaces that contain methods annotated with {@link Rpc}.
 *
 * <p>For each annotated method, the generated body performs the RPC directly using RabbitMQ and Jackson's streaming
 * parser/generator API. The generated class receives a {@link com.rabbitmq.client.Connection} and the method's error
 * type through its constructor.
 *
 * <p>Serialization is done through Jagger databind. The RPC interface must make a suitable serialization prototype
 * reachable.
 */
public class RabbitRpcClientPlugin implements JaggerPlugin {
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
                return RpcKind.of(
                                m,
                                annotation.requiredMethod("queue").asString(),
                                annotation.requiredMethod("timeout").asInt())
                        .<PrototypeKind>map(kind -> kind);
            }
        });
    }
}
