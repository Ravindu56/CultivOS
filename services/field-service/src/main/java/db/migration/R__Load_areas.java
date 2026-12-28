package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32;

/**
 * Loads the reference areas from {@code db/areas.csv}. Flyway runs this again whenever the file changes.
 * An area missing from the file becomes inactive and is never deleted, so existing fields keep it.
 * List a parent before its children. Values cannot contain commas.
 */
public class R__Load_areas extends BaseJavaMigration {

    private static final String FILE = "/db/areas.csv";
    private static final int COLUMNS = 6;

    private final String csv = read();

    @Override
    public Integer getChecksum() {
        CRC32 crc = new CRC32();
        crc.update(csv.getBytes(StandardCharsets.UTF_8));
        return (int) crc.getValue();
    }

    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            statement.executeUpdate("UPDATE registry.area SET active = false");
        }
        List<String> rows = csv.lines().skip(1).filter(line -> !line.isBlank()).toList();
        try (PreparedStatement insert = context.getConnection().prepareStatement("""
                INSERT INTO registry.area (id, type, name_en, name_si, name_ta, parent_id, active)
                VALUES (?, ?, ?, ?, ?, ?, true)
                ON CONFLICT (id) DO UPDATE SET type = excluded.type, name_en = excluded.name_en,
                    name_si = excluded.name_si, name_ta = excluded.name_ta,
                    parent_id = excluded.parent_id, active = true
                """)) {
            for (String row : rows) {
                String[] values = row.split(",", -1);
                if (values.length != COLUMNS) {
                    throw new IllegalStateException("Expected " + COLUMNS + " values in " + FILE + ": " + row);
                }
                insert.setObject(1, UUID.fromString(values[0]));
                for (int column = 1; column < COLUMNS - 1; column++) {
                    insert.setString(column + 1, values[column]);
                }
                insert.setObject(COLUMNS, values[COLUMNS - 1].isEmpty() ? null : UUID.fromString(values[COLUMNS - 1]));
                insert.executeUpdate();
            }
        }
    }

    private static String read() {
        try (InputStream in = R__Load_areas.class.getResourceAsStream(FILE)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
