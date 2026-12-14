package org.tillerino.ppaddict.rabbit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.only;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.tillerino.ppaddict.util.Result.err;
import static org.tillerino.ppaddict.util.Result.ok;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.RpcServer;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.MDC;
import org.tillerino.ppaddict.chat.GameChatWriter;
import org.tillerino.ppaddict.util.ExecutorServiceRule;
import org.tillerino.ppaddict.util.Result;

class RabbitRpcTest {
    @RegisterExtension
    @Order(1)
    public final ExecutorServiceRule<ExecutorService> exec = new ExecutorServiceRule<>(Executors::newCachedThreadPool);

    @RegisterExtension
    @Order(2)
    public final RabbitMqContainerConnection rabbit = new RabbitMqContainerConnection(null);

    private final TestRpcServers servers = new TestRpcServersImpl();

    @Test
    public void testTimeout() throws Exception {
        TestSimpleRpc client = new TestSimpleRpcImpl(rabbit.getConnection(), "Timeout");
        // no server running
        assertThat(client.aSimpleCall(1)).isEqualTo(err("Timeout"));

        Channel channel = rabbit.getConnection().createChannel();
        // wait for message TTL
        Awaitility.await().until(() -> channel.messageCount("simple_call") == 0L);

        // start server. we can't spy on a lambda, so full declaration here
        TestSimpleRpc handler = spy(new TestSimpleRpc() {
            @Override
            public Result<String, String> aSimpleCall(int arg) {
                System.out.println("SERVER: " + arg);
                return Result.ok("x" + arg);
            }
        });
        RpcServer rpcServer = servers.simple(rabbit.getConnection(), handler, "Error");
        exec.submit(rpcServer::mainloop);

        // now call is working
        assertThat(client.aSimpleCall(2)).isEqualTo(ok("x2"));
        // expired message never reached server
        verify(handler, only()).aSimpleCall(2);
    }

    @Test
    public void testMdc() throws Exception {
        TestSimpleRpc client = new TestSimpleRpcImpl(rabbit.getConnection(), "Timeout");
        RpcServer rpcServer = servers.simple(
                rabbit.getConnection(),
                x -> {
                    MDC.put("mdcserverkey", "mdcserverval" + x);
                    return ok("x" + x + MDC.get("mdckey"));
                },
                "Error");
        exec.submit(rpcServer::mainloop);

        MDC.clear();
        assertThat(client.aSimpleCall(1)).isEqualTo(ok("x1null"));
        assertThat(MDC.get("mdcserverkey")).isEqualTo("mdcserverval1");

        MDC.clear();
        MDC.put("mdckey", "mdcval");
        assertThat(client.aSimpleCall(2)).isEqualTo(ok("x2mdcval"));
        assertThat(MDC.get("mdcserverkey")).isEqualTo("mdcserverval2");
        MDC.clear();
    }

    @Test
    public void serverSideError() throws Exception {
        TestSimpleRpc client = new TestSimpleRpcImpl(rabbit.getConnection(), "Timeout");
        RpcServer rpcServer = servers.simple(
                rabbit.getConnection(),
                x -> {
                    throw new RuntimeException("failure for testing");
                },
                "Error");
        exec.submit(rpcServer::mainloop);

        assertThat(client.aSimpleCall(1)).isEqualTo(err("Error"));
    }

    @Test
    public void multipleMethods() throws Exception {
        TestMultiRpc client = new TestMultiRpcImpl(rabbit.getConnection(), "Timeout");
        RpcServer rpcServer = servers.multi(
                rabbit.getConnection(),
                new TestMultiRpc() {
                    @Override
                    public Result<String, String> aSimpleCall(int arg) {
                        return ok("" + arg);
                    }

                    @Override
                    public Result<Integer, String> parseString(String arg) {
                        return ok(Integer.valueOf(arg));
                    }
                },
                "Error");
        exec.submit(rpcServer::mainloop);

        assertThat(client.aSimpleCall(1)).isEqualTo(ok("1"));
        assertThat(client.parseString("2")).isEqualTo(ok(2));
    }

    @Test
    public void multipleMethodsErrorResponse() throws Exception {
        TestMultiRpc client = new TestMultiRpcImpl(rabbit.getConnection(), "Timeout");
        RpcServer rpcServer = servers.multi(
                rabbit.getConnection(),
                new TestMultiRpc() {
                    @Override
                    public Result<String, String> aSimpleCall(int arg) {
                        throw new RuntimeException("failure for testing");
                    }

                    @Override
                    public Result<Integer, String> parseString(String arg) {
                        return ok(Integer.valueOf(arg));
                    }
                },
                "Error");
        exec.submit(rpcServer::mainloop);

        // The server's shared error response is serialized with the other method's response type.
        assertThat(client.aSimpleCall(1)).isEqualTo(err("Error"));
    }

    @Test
    public void defaultMethod() throws Exception {
        TestDefaultMethodRpc client = new TestDefaultMethodRpcImpl(rabbit.getConnection(), "Timeout");
        RpcServer rpcServer = servers.defaultMethod(rabbit.getConnection(), x -> ok("x" + x), "Error");
        exec.submit(rpcServer::mainloop);

        assertThat(client.outer(1)).isEqualTo(ok("x11"));
    }

    @Test
    public void testNoArgs() throws Exception {
        TestNoArgsRpc client = new TestNoArgsRpcImpl(rabbit.getConnection(), "Timeout");
        RpcServer rpcServer = servers.noArgs(rabbit.getConnection(), () -> ok("x"), "Error");
        exec.submit(rpcServer::mainloop);

        assertThat(client.produceSomething()).isEqualTo(ok("x"));
    }

    @Test
    public void nonStringArgumentsAndResponses() throws Exception {
        TestEchoRpc.EchoPayload payload = new TestEchoRpc.EchoPayload(42L, "answer");
        RpcServer rpcServer =
                servers.echo(rabbit.getConnection(), request -> ok(request), new GameChatWriter.Error.Unknown());
        exec.submit(rpcServer::mainloop);

        TestEchoRpc client = new TestEchoRpcImpl(rabbit.getConnection(), new GameChatWriter.Error.Timeout());

        assertThat(client.echo(payload)).isEqualTo(ok(payload));
    }

    @Test
    @Disabled
    public void sequentialThroughput() throws Exception {
        TestSimpleRpc client = new TestSimpleRpcImpl(rabbit.getConnection(), "Timeout");
        RpcServer rpcServer = servers.simple(rabbit.getConnection(), x -> ok("x" + x), "Error");
        exec.submit(rpcServer::mainloop);

        long now = System.currentTimeMillis();
        for (int i = 0; i < 100000; i++) {
            assertThat(client.aSimpleCall(i)).isEqualTo(ok("x" + i));
        }
        System.out.println(System.currentTimeMillis() - now);
    }

    @Test
    @Disabled
    public void manyToOneThroughput() throws Exception {
        TestSimpleRpc client = new TestSimpleRpcImpl(rabbit.getConnection(), "Timeout");
        RpcServer rpcServer = servers.simple(rabbit.getConnection(), x -> ok("x" + x), "Error");
        exec.submit(rpcServer::mainloop);

        long now = System.currentTimeMillis();
        IntFunction<Future<?>> mapper = __ -> exec.submit(() -> {
            for (int i = 0; i < 10000; i++) {
                assertThat(client.aSimpleCall(i)).isEqualTo(ok("x" + i));
            }
        });
        List<Future<?>> futures = IntStream.range(0, 10).mapToObj(mapper).toList();
        for (Future<?> fut : futures) {
            fut.get();
        }
        System.out.println(System.currentTimeMillis() - now);
    }

    @Test
    @Disabled
    public void manyToManyThroughput() throws Exception {
        TestSimpleRpc client = new TestSimpleRpcImpl(rabbit.getConnection(), "Timeout");
        // start 10 servers
        for (int i = 0; i < 10; i++) {
            RpcServer rpcServer = servers.simple(rabbit.getConnection(), x -> ok("x" + x), "Error");
            exec.submit(rpcServer::mainloop);
        }

        long now = System.currentTimeMillis();
        IntFunction<Future<?>> mapper = __ -> exec.submit(() -> {
            for (int i = 0; i < 10000; i++) {
                assertThat(client.aSimpleCall(i)).isEqualTo(ok("x" + i));
            }
        });
        List<Future<?>> futures = IntStream.range(0, 10).mapToObj(mapper).toList();
        for (Future<?> fut : futures) {
            fut.get();
        }
        System.out.println(System.currentTimeMillis() - now);
    }
}
