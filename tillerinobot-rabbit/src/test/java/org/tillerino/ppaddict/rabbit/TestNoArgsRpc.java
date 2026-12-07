package org.tillerino.ppaddict.rabbit;

import org.tillerino.jagger.annotations.JsonConfig;
import org.tillerino.ppaddict.util.Result;

/** Test-only generated RPC with a zero-arg method. */
@JsonConfig(implement = JsonConfig.ImplementationMode.DO_IMPLEMENT, uses = TestRpcTemplates.class)
interface TestNoArgsRpc {
    @Rpc(queue = "producer", timeout = 1000)
    Result<String, String> produceSomething();
}
