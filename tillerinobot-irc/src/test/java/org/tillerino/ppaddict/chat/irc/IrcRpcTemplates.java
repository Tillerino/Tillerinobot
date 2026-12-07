package org.tillerino.ppaddict.chat.irc;

import org.tillerino.jagger.annotations.JaggerTemplate;
import org.tillerino.ppaddict.rabbit.jagger.JsonReader;
import org.tillerino.ppaddict.rabbit.jagger.JsonWriter;

/** Auto-template holder for the generated RPC clients used by the IRC integration tests. */
@JaggerTemplate(
        templates = {JsonReader.class, JsonWriter.class},
        auto = true)
interface IrcRpcTemplates {}
