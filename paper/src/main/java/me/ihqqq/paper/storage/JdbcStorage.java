package me.ihqqq.paper.storage;

import me.ihqqq.core.model.BlueprintInfo;
import me.ihqqq.core.model.Ownership;
import me.ihqqq.core.model.Placement;
import me.ihqqq.core.model.Vec3i;
import me.ihqqq.core.port.BlueprintRepository;
import me.ihqqq.core.port.ChestStore;
import me.ihqqq.core.port.OwnershipStore;
import me.ihqqq.core.port.SessionStore;
import me.ihqqq.core.transform.Mirror;
import me.ihqqq.core.transform.Rotation;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * SQL dùng chung cho SQLite và MySQL. Bản thiết kế được giữ trong RAM nên đọc trên luồng chính được;
 * mọi phương thức khác chặn luồng.
 */
public final class JdbcStorage implements BlueprintRepository, OwnershipStore, SessionStore, ChestStore {

    private static final int VERSION = 1;

    private static final String[] SCHEMA = {
            "CREATE TABLE IF NOT EXISTS gb_schema (version INT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS gb_blueprints (id VARCHAR(32) PRIMARY KEY, file VARCHAR(255) NOT NULL, "
                    + "sx INT NOT NULL, sy INT NOT NULL, sz INT NOT NULL, blocks INT NOT NULL, "
                    + "price DOUBLE NOT NULL, max_placements INT)",
            "CREATE TABLE IF NOT EXISTS gb_ownership (player VARCHAR(36) NOT NULL, blueprint VARCHAR(32) NOT NULL, "
                    + "remaining INT NOT NULL, PRIMARY KEY (player, blueprint))",
            "CREATE TABLE IF NOT EXISTS gb_perm_uses (player VARCHAR(36) NOT NULL, blueprint VARCHAR(32) NOT NULL, "
                    + "remaining INT NOT NULL, PRIMARY KEY (player, blueprint))",
            "CREATE TABLE IF NOT EXISTS gb_sites (player VARCHAR(36) NOT NULL, blueprint VARCHAR(32) NOT NULL, "
                    + "world VARCHAR(36) NOT NULL, x INT NOT NULL, y INT NOT NULL, z INT NOT NULL, "
                    + "mirror VARCHAR(8) NOT NULL, rotation VARCHAR(8) NOT NULL, PRIMARY KEY (player, blueprint))",
            // Bảng mới, chỉ thêm nên không cần tăng phiên bản schema
            "CREATE TABLE IF NOT EXISTS gb_sessions (player VARCHAR(36) PRIMARY KEY, blueprint VARCHAR(32) NOT NULL, "
                    + "world VARCHAR(36) NOT NULL, x INT NOT NULL, y INT NOT NULL, z INT NOT NULL, "
                    + "mirror VARCHAR(8) NOT NULL, rotation VARCHAR(8) NOT NULL, layer INT NOT NULL, "
                    + "saved_at BIGINT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS gb_chests (player VARCHAR(36) NOT NULL, world VARCHAR(36) NOT NULL, "
                    + "x INT NOT NULL, y INT NOT NULL, z INT NOT NULL, token VARCHAR(36) NOT NULL, "
                    + "PRIMARY KEY (player, world, x, y, z))",
            "CREATE TABLE IF NOT EXISTS gb_ledger (id VARCHAR(36) PRIMARY KEY, created BIGINT NOT NULL, "
                    + "type VARCHAR(16) NOT NULL, player VARCHAR(36) NOT NULL, other VARCHAR(36), "
                    + "blueprint VARCHAR(32) NOT NULL, amount DOUBLE NOT NULL, state VARCHAR(16) NOT NULL)"
    };

    private interface Work<T> {
        T run(Connection connection) throws SQLException;
    }

    private final DataSource source;
    private final Map<String, BlueprintInfo> blueprints = new ConcurrentSkipListMap<>();

    public JdbcStorage(DataSource source) {
        this.source = source;
        transaction(c -> {
            try (Statement statement = c.createStatement()) {
                for (String sql : SCHEMA) {
                    statement.execute(sql);
                }
                try (ResultSet rows = statement.executeQuery("SELECT version FROM gb_schema")) {
                    if (!rows.next()) {
                        statement.execute("INSERT INTO gb_schema VALUES (" + VERSION + ")");
                    } else if (rows.getInt(1) != VERSION) {
                        throw new SQLException("Phiên bản database không được hỗ trợ: " + rows.getInt(1));
                    }
                }
                try (ResultSet rows = statement.executeQuery("SELECT * FROM gb_blueprints")) {
                    while (rows.next()) {
                        int max = rows.getInt("max_placements");
                        Integer maxPlacements = rows.wasNull() ? null : max;
                        blueprints.put(rows.getString("id"), new BlueprintInfo(rows.getString("id"),
                                rows.getString("file"),
                                new Vec3i(rows.getInt("sx"), rows.getInt("sy"), rows.getInt("sz")),
                                rows.getInt("blocks"), maxPlacements));
                    }
                }
            }
            return null;
        });
    }

    @Override
    public Optional<BlueprintInfo> find(String id) {
        return Optional.ofNullable(blueprints.get(id));
    }

    @Override
    public Collection<BlueprintInfo> all() {
        return List.copyOf(blueprints.values());
    }

    @Override
    public synchronized void save(BlueprintInfo info) {
        transaction(c -> {
            update(c, "DELETE FROM gb_blueprints WHERE id = ?", info.id());
            update(c, "INSERT INTO gb_blueprints VALUES (?,?,?,?,?,?,?,?)", info.id(), info.fileName(),
                    info.size().x(), info.size().y(), info.size().z(), info.blockCount(),
                    -1, // cột price không còn dùng, giữ để database cũ vẫn chạy
                    info.maxPlacements());
            return null;
        });
        blueprints.put(info.id(), info);
    }

    @Override
    public Optional<Ownership> find(UUID player, String blueprintId) {
        return transaction(c -> ownership(c, player, blueprintId));
    }

    @Override
    public List<Ownership> list(UUID player) {
        return transaction(c -> {
            try (PreparedStatement s = prepare(c,
                    "SELECT blueprint, remaining FROM gb_ownership WHERE player = ? ORDER BY blueprint",
                    player.toString());
                 ResultSet rows = s.executeQuery()) {
                List<Ownership> result = new ArrayList<>();
                while (rows.next()) {
                    result.add(new Ownership(player, rows.getString(1), rows.getInt(2)));
                }
                return result;
            }
        });
    }

    @Override
    public boolean grant(UUID player, String blueprintId, int uses) {
        return transaction(c -> {
            Optional<Ownership> current = ownership(c, player, blueprintId);
            int remaining = current.map(Ownership::remaining).orElse(0);
            if (remaining < 0) {
                return false;
            }
            put(c, player, blueprintId, uses < 0 ? -1 : remaining + uses);
            log(c, "GIVE", player, blueprintId, uses);
            return true;
        });
    }

    @Override
    public boolean revoke(UUID player, String blueprintId) {
        return transaction(c -> {
            if (update(c, "DELETE FROM gb_ownership WHERE player = ? AND blueprint = ?",
                    player.toString(), blueprintId) == 0) {
                return false;
            }
            update(c, "DELETE FROM gb_sites WHERE player = ? AND blueprint = ?", player.toString(), blueprintId);
            update(c, "DELETE FROM gb_sessions WHERE player = ? AND blueprint = ?", player.toString(), blueprintId);
            log(c, "REVOKE", player, blueprintId, 0);
            return true;
        });
    }

    @Override
    public int permissionUses(UUID player, String blueprintId, int uses) {
        return transaction(c -> {
            try (PreparedStatement s = prepare(c,
                    "SELECT remaining FROM gb_perm_uses WHERE player = ? AND blueprint = ?",
                    player.toString(), blueprintId);
                 ResultSet rows = s.executeQuery()) {
                if (rows.next()) {
                    return rows.getInt(1);
                }
            }
            update(c, "INSERT INTO gb_perm_uses VALUES (?,?,?)", player.toString(), blueprintId, uses);
            return uses;
        });
    }

    @Override
    public boolean confirm(UUID player, Placement p, boolean viaPermission) {
        String table = viaPermission ? "gb_perm_uses" : "gb_ownership";
        return transaction(c -> {
            if (update(c, "UPDATE " + table + " SET remaining = remaining - 1 "
                    + "WHERE player = ? AND blueprint = ? AND remaining > 0",
                    player.toString(), p.blueprintId()) != 1) {
                return false;
            }
            update(c, "DELETE FROM gb_sites WHERE player = ? AND blueprint = ?",
                    player.toString(), p.blueprintId());
            update(c, "INSERT INTO gb_sites VALUES (?,?,?,?,?,?,?,?)", player.toString(), p.blueprintId(),
                    p.world().toString(), p.origin().x(), p.origin().y(), p.origin().z(),
                    p.mirror().name(), p.rotation().name());
            return true;
        });
    }

    @Override
    public Optional<Placement> site(UUID player, String blueprintId) {
        return transaction(c -> {
            try (PreparedStatement s = prepare(c, "SELECT * FROM gb_sites WHERE player = ? AND blueprint = ?",
                    player.toString(), blueprintId);
                 ResultSet rows = s.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                return Optional.of(new Placement(blueprintId, UUID.fromString(rows.getString("world")),
                        new Vec3i(rows.getInt("x"), rows.getInt("y"), rows.getInt("z")),
                        Mirror.valueOf(rows.getString("mirror")), Rotation.valueOf(rows.getString("rotation")), 0));
            }
        });
    }

    @Override
    public void suspend(UUID player, Placement p, long now) {
        transaction(c -> {
            update(c, "DELETE FROM gb_sessions WHERE player = ?", player.toString());
            update(c, "INSERT INTO gb_sessions VALUES (?,?,?,?,?,?,?,?,?,?)", player.toString(), p.blueprintId(),
                    p.world().toString(), p.origin().x(), p.origin().y(), p.origin().z(),
                    p.mirror().name(), p.rotation().name(), p.layer(), now);
            return null;
        });
    }

    @Override
    public Optional<Saved> suspended(UUID player) {
        return transaction(c -> {
            try (PreparedStatement s = prepare(c, "SELECT * FROM gb_sessions WHERE player = ?", player.toString());
                 ResultSet rows = s.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                Placement placement = new Placement(rows.getString("blueprint"),
                        UUID.fromString(rows.getString("world")),
                        new Vec3i(rows.getInt("x"), rows.getInt("y"), rows.getInt("z")),
                        Mirror.valueOf(rows.getString("mirror")), Rotation.valueOf(rows.getString("rotation")),
                        rows.getInt("layer"));
                return Optional.of(new Saved(placement, rows.getLong("saved_at")));
            }
        });
    }

    @Override
    public void discard(UUID player) {
        transaction(c -> update(c, "DELETE FROM gb_sessions WHERE player = ?", player.toString()));
    }

    @Override
    public void purge(long before) {
        transaction(c -> update(c, "DELETE FROM gb_sessions WHERE saved_at <= ?", before));
    }

    @Override
    public List<Link> chests(UUID player) {
        return transaction(c -> {
            try (PreparedStatement s = prepare(c, "SELECT * FROM gb_chests WHERE player = ?", player.toString());
                 ResultSet rows = s.executeQuery()) {
                List<Link> result = new ArrayList<>();
                while (rows.next()) {
                    result.add(new Link(UUID.fromString(rows.getString("world")),
                            new Vec3i(rows.getInt("x"), rows.getInt("y"), rows.getInt("z")),
                            rows.getString("token")));
                }
                return result;
            }
        });
    }

    @Override
    public void link(UUID player, Link link) {
        transaction(c -> {
            deleteChest(c, player, link.world(), link.position());
            update(c, "INSERT INTO gb_chests VALUES (?,?,?,?,?,?)", player.toString(), link.world().toString(),
                    link.position().x(), link.position().y(), link.position().z(), link.token());
            return null;
        });
    }

    @Override
    public void unlink(UUID player, UUID world, Vec3i position) {
        transaction(c -> deleteChest(c, player, world, position));
    }

    @Override
    public void unlinkAll(UUID player) {
        transaction(c -> update(c, "DELETE FROM gb_chests WHERE player = ?", player.toString()));
    }

    private static int deleteChest(Connection c, UUID player, UUID world, Vec3i p) throws SQLException {
        return update(c, "DELETE FROM gb_chests WHERE player = ? AND world = ? AND x = ? AND y = ? AND z = ?",
                player.toString(), world.toString(), p.x(), p.y(), p.z());
    }

    private static void log(Connection c, String type, UUID player, String blueprintId, int uses)
            throws SQLException {
        update(c, "INSERT INTO gb_ledger VALUES (?,?,?,?,?,?,?,'DONE')", UUID.randomUUID().toString(),
                System.currentTimeMillis(), type, player.toString(), null, blueprintId, uses);
    }

    private static void put(Connection c, UUID player, String blueprintId, int remaining) throws SQLException {
        update(c, "DELETE FROM gb_ownership WHERE player = ? AND blueprint = ?", player.toString(), blueprintId);
        update(c, "INSERT INTO gb_ownership VALUES (?,?,?)", player.toString(), blueprintId, remaining);
    }

    private static Optional<Ownership> ownership(Connection c, UUID player, String blueprintId)
            throws SQLException {
        try (PreparedStatement s = prepare(c,
                "SELECT remaining FROM gb_ownership WHERE player = ? AND blueprint = ?",
                player.toString(), blueprintId);
             ResultSet rows = s.executeQuery()) {
            return rows.next()
                    ? Optional.of(new Ownership(player, blueprintId, rows.getInt(1))) : Optional.empty();
        }
    }

    private static PreparedStatement prepare(Connection c, String sql, Object... values) throws SQLException {
        PreparedStatement statement = c.prepareStatement(sql);
        for (int i = 0; i < values.length; i++) {
            statement.setObject(i + 1, values[i]);
        }
        return statement;
    }

    private static int update(Connection c, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = prepare(c, sql, values)) {
            return statement.executeUpdate();
        }
    }

    private <T> T transaction(Work<T> work) {
        try (Connection connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                T result = work.run(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi database: " + e.getMessage(), e);
        }
    }
}
