package org.tillerino.ppaddict.chat.irc;

import org.tillerino.jagger.annotations.JsonConfig;
import org.tillerino.ppaddict.chat.GameChatClient;

/** Generated RPC client used by the IRC integration tests. */
@JsonConfig(implement = JsonConfig.ImplementationMode.DO_IMPLEMENT, uses = IrcRpcTemplates.class)
interface TestGameChatClient extends GameChatClient {}
