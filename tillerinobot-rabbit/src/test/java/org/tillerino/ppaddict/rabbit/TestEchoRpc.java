package org.tillerino.ppaddict.rabbit;

import org.tillerino.jagger.annotations.JsonConfig;
import org.tillerino.ppaddict.chat.GameChatWriter;
import org.tillerino.ppaddict.util.Result;

/** Test-only RPC interface with a non-String argument and response type. */
@JsonConfig(implement = JsonConfig.ImplementationMode.DO_IMPLEMENT, uses = TestRpcTemplates.class)
interface TestEchoRpc {
    record EchoPayload(long value, String label) {}

    @Rpc(queue = "test_echo_rpc", timeout = 1000)
    Result<EchoPayload, GameChatWriter.Error> echo(EchoPayload payload);
}
