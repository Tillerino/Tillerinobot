package org.tillerino.ppaddict.rabbit;

import org.tillerino.jagger.annotations.JaggerTemplate;
import org.tillerino.ppaddict.rabbit.jagger.JsonReader;
import org.tillerino.ppaddict.rabbit.jagger.JsonWriter;

/** Test-only auto-template holder. Must be compiled together with the test RPC interfaces. */
@JaggerTemplate(
        templates = {JsonReader.class, JsonWriter.class},
        auto = true)
interface TestRpcTemplates {}
