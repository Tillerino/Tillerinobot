package org.tillerino.ppaddict.rabbit.jagger;

import com.rabbitmq.client.Connection;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.tillerino.jagger.processor.JaggerBlueprint;
import org.tillerino.jagger.processor.JaggerContext;
import org.tillerino.jagger.processor.JaggerPrototype;
import org.tillerino.jagger.processor.ext.JaggerPlugin;
import org.tillerino.jagger.processor.ext.PrototypeDetector;
import org.tillerino.jagger.processor.ext.PrototypeKind;
import org.tillerino.jagger.processor.util.Annotations.AnnotationMirrorWrapper;
import org.tillerino.jagger.processor.util.EhType;
import org.tillerino.jagger.processor.util.InstantiatedMethod;
import org.tillerino.jagger.processor.util.InstantiatedVariable;
import org.tillerino.ppaddict.rabbit.RpcHandler;

/** Jagger plugin which generates RabbitMQ RPC servers for methods annotated with {@link RpcHandler}. */
public class RabbitRpcServerPlugin implements JaggerPlugin {
    @Override
    public Collection<String> getSupportedAnnotationTypes() {
        return List.of(RpcHandler.class.getCanonicalName());
    }

    @Override
    public void configure(JaggerContext ctx) {
        ctx.register(new RpcServerDetector(ctx));
    }

    private static final class RpcServerDetector implements PrototypeDetector {
        private final JaggerContext ctx;

        private RpcServerDetector(JaggerContext ctx) {
            this.ctx = ctx;
        }

        @Override
        public Collection<String> supportedAnnotationTypes() {
            return List.of(RpcHandler.class.getCanonicalName());
        }

        @Override
        public Optional<PrototypeKind> detect(InstantiatedMethod method, AnnotationMirrorWrapper annotation) {
            List<InstantiatedVariable> parameters = method.parameters();
            if (parameters.size() != 3) {
                return Optional.empty();
            }

            EhType connectionType = ctx.commonTypes.eh(Connection.class);
            List<InstantiatedVariable> connections = parameters.stream()
                    .filter(parameter -> parameter.type().equals(connectionType))
                    .toList();
            if (connections.size() != 1) {
                return Optional.empty();
            }
            InstantiatedVariable connection = connections.get(0);

            InstantiatedVariable handler = null;
            List<RpcKind> methods = null;
            InstantiatedVariable error = null;
            for (InstantiatedVariable parameter : parameters) {
                if (parameter == connection) {
                    continue;
                }
                List<RpcKind> candidate = rpcMethods(parameter);
                if (!candidate.isEmpty()) {
                    if (handler != null) {
                        return Optional.empty();
                    }
                    handler = parameter;
                    methods = candidate;
                } else {
                    if (error != null) {
                        return Optional.empty();
                    }
                    error = parameter;
                }
            }

            if (handler == null || error == null) {
                return Optional.empty();
            }
            return Optional.of(RpcHandlerKind.of(connection, handler, error, methods));
        }

        private static List<RpcKind> rpcMethods(InstantiatedVariable parameter) {
            JaggerBlueprint blueprint = parameter.blueprint();
            if (blueprint == null) {
                return List.of();
            }
            return blueprint.prototypes.stream()
                    .map(JaggerPrototype::kind)
                    .filter(RpcKind.class::isInstance)
                    .map(RpcKind.class::cast)
                    .toList();
        }
    }
}
