package org.tillerino.ppaddict.rabbit;

import org.tillerino.jagger.annotations.JsonConfig;
import org.tillerino.ppaddict.util.Result;

/** Test-only generated RPC used by {@link RabbitRpcTest}. */
@JsonConfig(implement = JsonConfig.ImplementationMode.DO_IMPLEMENT, uses = TestRpcTemplates.class)
interface TestSimpleRpc {
    @Rpc(queue = "simple_call", timeout = 1000)
    Result<String, String> aSimpleCall(int arg);
}
