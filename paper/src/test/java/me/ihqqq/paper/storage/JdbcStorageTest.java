package me.ihqqq.paper.storage;

import me.ihqqq.core.model.BlueprintInfo;
import me.ihqqq.core.model.Placement;
import me.ihqqq.core.model.UsagePolicy;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.port.ChestStore;
import me.ihqqq.core.service.AccessService;
import me.ihqqq.core.service.AccessService.Access;
import me.ihqqq.core.transform.Mirror;
import me.ihqqq.core.transform.Rotation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JdbcStorageTest {

    private static final UUID A = new UUID(0, 1);
    private static final Placement SITE =
            new Placement("house", A, new Vec3i(1, 2, 3), Mirror.X, Rotation.CW_90, 0);

    @TempDir
    Path dir;
    private SQLiteDataSource source;
    private JdbcStorage storage;

    @BeforeEach
    void open() {
        source = new SQLiteDataSource();
        source.setUrl("jdbc:sqlite:" + dir.resolve("data.db"));
        storage = new JdbcStorage(source);
    }

    @Test
    void grantsAddUpAndRevokeRemovesTheSite() {
        assertTrue(storage.grant(A, "house", 1));
        assertTrue(storage.grant(A, "house", 2));
        assertEquals(3, storage.find(A, "house").orElseThrow().remaining());
        assertTrue(storage.confirm(A, SITE, false));
        assertEquals(SITE, storage.site(A, "house").orElseThrow());
        assertTrue(storage.grant(A, "house", -1));
        assertFalse(storage.grant(A, "house", 1));
        assertTrue(storage.revoke(A, "house"));
        assertFalse(storage.revoke(A, "house"));
        assertTrue(storage.site(A, "house").isEmpty());
    }

    @Test
    void permissionUsesAreNotRefilled() {
        AccessService access = new AccessService(storage);
        UsagePolicy once = new UsagePolicy(1);
        assertTrue(access.resolve(A, "house", false, once).isEmpty());
        assertEquals(new Access(1, true), access.resolve(A, "house", true, once).orElseThrow());
        assertTrue(storage.confirm(A, SITE, true));
        assertFalse(storage.confirm(A, SITE, true));
        assertEquals(new Access(0, true), access.resolve(A, "house", true, once).orElseThrow());
        assertEquals(new Access(-1, true),
                access.resolve(A, "house", true, UsagePolicy.UNLIMITED).orElseThrow());
        storage.grant(A, "house", 2);
        assertEquals(new Access(2, false), access.resolve(A, "house", true, once).orElseThrow());
    }

    @Test
    void suspendedPlacementSurvivesRestartUntilPurged() {
        Placement placement = SITE.withLayer(Placement.ALL_LAYERS);
        storage.suspend(A, SITE, 500);
        storage.suspend(A, placement, 1000);
        JdbcStorage reopened = new JdbcStorage(source);
        assertEquals(placement, reopened.suspended(A).orElseThrow().placement());
        reopened.purge(999);
        assertTrue(reopened.suspended(A).isPresent());
        reopened.purge(1000);
        assertTrue(reopened.suspended(A).isEmpty());
    }

    @Test
    void chestLinksSurviveRestartPerPlayer() {
        UUID other = new UUID(0, 2);
        var first = new ChestStore.Link(A, new Vec3i(1, 2, 3), "a");
        var second = new ChestStore.Link(A, new Vec3i(4, 5, 6), "b");
        storage.link(A, first);
        storage.link(A, first);
        storage.link(A, second);
        storage.link(other, first);
        assertEquals(2, new JdbcStorage(source).chests(A).size());
        storage.unlink(A, A, first.position());
        assertEquals(List.of(second), storage.chests(A));
        storage.unlinkAll(A);
        assertTrue(storage.chests(A).isEmpty());
        assertEquals(List.of(first), storage.chests(other));
    }

    @Test
    void blueprintsSurviveRestart() {
        BlueprintInfo info = new BlueprintInfo("house", "a.schem", new Vec3i(1, 2, 3), 4);
        storage.save(info);
        storage.save(info.withMaxPlacements(3));
        assertEquals(info.withMaxPlacements(3), new JdbcStorage(source).find("house").orElseThrow());
    }
}
