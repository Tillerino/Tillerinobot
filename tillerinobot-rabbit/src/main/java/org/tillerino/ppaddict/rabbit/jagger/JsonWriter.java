package org.tillerino.ppaddict.rabbit.jagger;

import com.fasterxml.jackson.core.JsonGenerator;
import org.tillerino.jagger.annotations.JsonConfig;
import org.tillerino.jagger.annotations.JsonOutput;
import org.tillerino.jagger.api.SerializationContext;

/** Jagger auto-template that writes one value of type {@code T} to a Jackson generator. */
@JsonConfig(implement = JsonConfig.ImplementationMode.DO_NOT_IMPLEMENT)
public interface JsonWriter<T> {
    @JsonOutput
    void write(T value, JsonGenerator generator, SerializationContext context) throws Exception;
}
