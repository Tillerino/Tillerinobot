package org.tillerino.ppaddict.rabbit;

import org.tillerino.jagger.annotations.JsonConfig;
import org.tillerino.ppaddict.util.Result;

/** Test-only generated RPC with a default method. */
@JsonConfig(implement = JsonConfig.ImplementationMode.DO_IMPLEMENT, uses = TestRpcTemplates.class)
interface TestDefaultMethodRpc extends TestSimpleRpc {
    default Result<String, String> outer(Integer arg) {
        return aSimpleCall(arg + 10);
    }
}
