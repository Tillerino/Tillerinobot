package org.tillerino.ppaddict.rabbit;

import com.rabbitmq.client.Connection;
import com.rabbitmq.client.RpcServer;
import java.io.IOException;
import org.tillerino.jagger.annotations.JsonConfig;
import org.tillerino.ppaddict.chat.GameChatWriter;

@JsonConfig(uses = TestRpcTemplates.class)
interface TestRpcServers {
    @RpcHandler
    RpcServer simple(Connection connection, TestSimpleRpc handler, String error) throws IOException;

    @RpcHandler
    RpcServer multi(Connection connection, TestMultiRpc handler, String error) throws IOException;

    @RpcHandler
    RpcServer defaultMethod(Connection connection, TestDefaultMethodRpc handler, String error) throws IOException;

    @RpcHandler
    RpcServer noArgs(Connection connection, TestNoArgsRpc handler, String error) throws IOException;

    @RpcHandler
    RpcServer echo(Connection connection, TestEchoRpc handler, GameChatWriter.Error error) throws IOException;
}
