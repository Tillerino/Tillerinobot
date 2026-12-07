package org.tillerino.ppaddict.rabbit.jagger;

import com.fasterxml.jackson.core.JsonParser;
import org.tillerino.jagger.annotations.JsonConfig;
import org.tillerino.jagger.annotations.JsonInput;
import org.tillerino.jagger.api.DeserializationContext;

/** Jagger auto-template that reads one value of type {@code T} from a Jackson parser. */
@JsonConfig(implement = JsonConfig.ImplementationMode.DO_NOT_IMPLEMENT)
public interface JsonReader<T> {
    @JsonInput
    T read(JsonParser parser, DeserializationContext context) throws Exception;
}
