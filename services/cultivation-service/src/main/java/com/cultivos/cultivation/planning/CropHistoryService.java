package com.cultivos.cultivation.planning;

import com.cultivos.cultivation.common.InvalidInputException;
import com.cultivos.cultivation.planning.PastSeason.PastCrop;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
class CropHistoryService {

    private static final int EARLIEST_YEAR = 1950;

    private record SeasonKey(int year, Season season) {
    }

    private record Row(int seasonYear, Season season, PastCrop crop) {
    }

    private final FieldCopies fields;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;

    CropHistoryService(FieldCopies fields, JdbcClient jdbc, TransactionTemplate transaction) {
        this.fields = fields;
        this.jdbc = jdbc;
        this.transaction = transaction;
    }

    List<PastSeason> get(UUID ownerId, UUID fieldId, String token) {
        fields.require(ownerId, fieldId, token);
        return read(fieldId);
    }

    List<PastSeason> replace(UUID ownerId, UUID fieldId, List<PastSeason> seasons, String token) {
        check(seasons);
        fields.require(ownerId, fieldId, token);
        return transaction.execute(status -> {
            fields.lock(ownerId, fieldId);
            jdbc.sql("DELETE FROM cultivation.crop_history WHERE field_id = ?").param(fieldId).update();
            for (PastSeason season : seasons) {
                for (PastCrop crop : season.crops()) {
                    jdbc.sql("INSERT INTO cultivation.crop_history (field_id, season_year, season, crop) "
                                    + "VALUES (?, ?, ?, ?)")
                            .params(fieldId, season.seasonYear(), season.season().name(), crop.name()).update();
                }
            }
            return read(fieldId);
        });
    }

    private static void check(List<PastSeason> seasons) {
        Set<SeasonKey> seen = new HashSet<>();
        for (int i = 0; i < seasons.size(); i++) {
            PastSeason season = seasons.get(i);
            String name = "[" + i + "].";
            if (season.seasonYear() < EARLIEST_YEAR || season.seasonYear() > Seasons.currentYear()) {
                throw new InvalidInputException(name + "seasonYear", "Check the year");
            }
            if (!seen.add(new SeasonKey(season.seasonYear(), season.season()))) {
                throw new InvalidInputException(name + "season", "Enter each season once");
            }
            if (new HashSet<>(season.crops()).size() < season.crops().size()) {
                throw new InvalidInputException(name + "crops", "Choose each crop once");
            }
            if (season.crops().size() > 1 && season.crops().contains(PastCrop.NOT_CULTIVATED)) {
                throw new InvalidInputException(name + "crops", "Choose crops or \"not cultivated\", not both");
            }
        }
    }

    /** Newest season first. Maha starts after Yala in the same year. */
    private List<PastSeason> read(UUID fieldId) {
        Map<SeasonKey, List<PastCrop>> seasons = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT season_year, season, crop FROM cultivation.crop_history WHERE field_id = ?
                        ORDER BY season_year DESC, season = 'MAHA' DESC
                        """)
                .param(fieldId).query(Row.class).list()
                .forEach(row -> seasons.computeIfAbsent(new SeasonKey(row.seasonYear(), row.season()),
                        key -> new ArrayList<>()).add(row.crop()));
        return seasons.entrySet().stream().map(season -> new PastSeason(season.getKey().season(),
                season.getKey().year(), season.getValue().stream().sorted().toList())).toList();
    }
}
