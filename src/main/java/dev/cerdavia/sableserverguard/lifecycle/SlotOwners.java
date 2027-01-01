package dev.cerdavia.sableserverguard.lifecycle;

import java.io.IOException;
import java.util.UUID;

public interface SlotOwners {
    UUID sableGuard$owner(int index) throws IOException;
}
