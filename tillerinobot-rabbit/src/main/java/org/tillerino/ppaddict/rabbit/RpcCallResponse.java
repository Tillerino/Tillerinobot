package org.tillerino.ppaddict.rabbit;

import org.tillerino.ppaddict.util.MdcUtils;
import org.tillerino.ppaddict.util.Result;

/** Response envelope for a generated RPC call. */
public record RpcCallResponse<T, E>(MdcUtils.MdcSnapshot mdc, Result<T, E> result) {}
