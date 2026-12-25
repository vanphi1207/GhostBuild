package me.ihqqq.core.service;

import me.ihqqq.core.model.Placement;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.service.AccessService.Access;
import me.ihqqq.core.service.ResumeRules.Mode;
import me.ihqqq.core.transform.Mirror;
import me.ihqqq.core.transform.Rotation;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ResumeRulesTest {

    private static final Placement SAVED = new Placement("house", new UUID(0, 1), new Vec3i(1, 2, 3),
            Mirror.NONE, Rotation.NONE, 2);

    @Test
    void followsCurrentAccess() {
        Optional<Placement> paid = Optional.of(SAVED.withLayer(0));
        Optional<Placement> elsewhere = Optional.of(SAVED.withOrigin(new Vec3i(9, 9, 9)));
        assertEquals(Optional.of(Mode.UNLIMITED),
                ResumeRules.decide(SAVED, new Access(-1, false), Optional.empty(), false));
        assertEquals(Optional.of(Mode.PAID), ResumeRules.decide(SAVED, new Access(0, false), paid, false));
        assertEquals(Optional.of(Mode.PREVIEW), ResumeRules.decide(SAVED, new Access(1, false), elsewhere, false));
        assertTrue(ResumeRules.decide(SAVED, new Access(0, false), elsewhere, false).isEmpty());
        assertTrue(ResumeRules.decide(SAVED, null, paid, false).isEmpty());
    }

    @Test
    void expiresAfterKeepTime() {
        assertFalse(ResumeRules.expired(0, 59_999, 1));
        assertTrue(ResumeRules.expired(0, 60_000, 1));
        assertTrue(ResumeRules.expired(0, 0, 0));
    }
}
