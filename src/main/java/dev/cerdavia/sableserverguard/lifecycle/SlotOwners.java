package dev.cerdavia.sableserverguard.lifecycle;

import java.io.IOException;
import java.util.UUID;

public interface SlotOwners {
    int sableGuard$nextUsed(int start);
    int sableGuard$nextFree(int start);
    UUID sableGuard$owner(int index) throws IOException;
}
