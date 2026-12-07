package org.tillerino.ppaddict.chat.impl;

import org.tillerino.jagger.annotations.JsonConfig;
import org.tillerino.ppaddict.CoreSerde;
import org.tillerino.ppaddict.chat.GameChatClient;

@JsonConfig(implement = JsonConfig.ImplementationMode.DO_IMPLEMENT, uses = CoreSerde.class)
public interface RemoteGameChatClient extends GameChatClient {}
