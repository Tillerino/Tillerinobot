package org.tillerino.ppaddict.rabbit;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.RpcClient;
import com.rabbitmq.client.RpcClientParams;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/** Utilities for creating RPC clients and server channels. The server itself is generated from {@link RpcHandler}. */
public class RabbitRpc {
    public static RpcClient createRpcClient(Connection connection, String queue, int timeoutMillis) throws IOException {
        Channel channel = createRpcChannel(connection, queue, timeoutMillis);

        RpcClientParams params = new RpcClientParams()
                .channel(channel)
                .correlationIdSupplier(() -> UUID.randomUUID().toString())
                .exchange("")
                .routingKey(queue)
                .replyTo(channel.queueDeclare().getQueue())
                .timeout(timeoutMillis);

        return new RpcClient(params);
    }

    public static Channel createRpcServerChannel(Connection connection, String queue, int timeoutMillis)
            throws IOException {
        Channel channel = createRpcChannel(connection, queue, timeoutMillis);
        channel.basicQos(1);
        return channel;
    }

    private static Channel createRpcChannel(Connection connection, String queue, int timeoutMillis) throws IOException {
        Channel channel = connection.createChannel();
        channel.queueDeclareNoWait(queue, true, false, false, Map.of("x-message-ttl", timeoutMillis));
        return channel;
    }
}
