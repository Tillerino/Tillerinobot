package org.tillerino.ppaddict.rabbit;

import org.tillerino.jagger.annotations.JsonConfig;
import org.tillerino.ppaddict.util.Result;

/** Test-only generated RPC with multiple methods. */
@JsonConfig(implement = JsonConfig.ImplementationMode.DO_IMPLEMENT, uses = TestRpcTemplates.class)
interface TestMultiRpc extends TestSimpleRpc {
    @Rpc(queue = "simple_call", timeout = 1000)
    Result<Integer, String> parseString(String arg);
}
