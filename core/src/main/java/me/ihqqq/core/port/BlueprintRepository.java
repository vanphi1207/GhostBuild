package me.ihqqq.core.port;

import me.ihqqq.core.model.BlueprintInfo;

import java.io.IOException;
import java.util.Collection;
import java.util.Optional;

public interface BlueprintRepository {
    Optional<BlueprintInfo> find(String id);

    Collection<BlueprintInfo> all();

    void save(BlueprintInfo info) throws IOException;
}
