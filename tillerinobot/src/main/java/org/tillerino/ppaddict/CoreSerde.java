package org.tillerino.ppaddict;

import org.tillerino.jagger.annotations.JaggerTemplate;
import org.tillerino.ppaddict.rabbit.jagger.JsonReader;
import org.tillerino.ppaddict.rabbit.jagger.JsonWriter;

/**
 * Jagger auto-template holder for the core module.
 *
 * <p>RPC trigger interfaces in this module use {@code uses = CoreSerde.class} to have databind readers and writers
 * generated for their payloads. The holder has to live in the same module as the triggers because
 * {@link JaggerTemplate} is only processed in the compilation round that contains it.
 */
@JaggerTemplate(
        templates = {JsonReader.class, JsonWriter.class},
        auto = true)
public interface CoreSerde {}
